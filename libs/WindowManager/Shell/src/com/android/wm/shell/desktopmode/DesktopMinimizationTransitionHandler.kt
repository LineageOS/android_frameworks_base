/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.wm.shell.desktopmode

import android.animation.Animator
import android.content.Context
import android.graphics.PointF
import android.graphics.Rect
import android.os.Handler
import android.os.IBinder
import android.os.SystemProperties
import android.view.Display
import android.view.SurfaceControl.Transaction
import android.view.WindowManager.TRANSIT_TO_BACK
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_TASK_LIMIT_MINIMIZE
import com.android.wm.shell.desktopmode.animation.DesktopModeAnimationConfig
import com.android.wm.shell.desktopmode.api.ITaskbarIconPositionCallback
import com.android.wm.shell.desktopmode.api.ITaskbarIconPositionLocator
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.animation.MinimizeAnimator.create
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.transition.Transitions.TransitionFinishCallback
import java.time.Duration

/**
 * The [Transitions.TransitionHandler] that handles transitions for tasks that are:
 * - Closing or going to back as part of back navigation
 * - Going to back as part of minimization button usage.
 *
 * Note that this handler is used only for animating transitions.
 */
class DesktopMinimizationTransitionHandler(
    private val mainExecutor: ShellExecutor,
    private val animExecutor: ShellExecutor,
    private val displayController: DisplayController,
    private val animHandler: Handler,
    private val desktopModeAnimationConfig: DesktopModeAnimationConfig,
) : Transitions.TransitionHandler {

    private var iconPositionLocator: ITaskbarIconPositionLocator? = null

    fun setTaskbarIconPositionLocator(newIconPositionLocator: ITaskbarIconPositionLocator?) {
        iconPositionLocator = newIconPositionLocator
    }

    /** Shouldn't handle anything */
    override fun handleRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? = null

    /** Animates a transition with minimizing tasks */
    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: Transaction,
        finishTransaction: Transaction,
        finishCallback: TransitionFinishCallback,
    ): Boolean {
        val shouldAnimate =
            TransitionUtil.isClosingType(info.type) ||
                info.type == Transitions.TRANSIT_MINIMIZE ||
                info.type == TRANSIT_DESKTOP_MODE_TASK_LIMIT_MINIMIZE
        if (!shouldAnimate) return false

        val minimizeChanges =
            info.changes
                .filter { isMinimizeChangeMode(info, it) }
                .associateWithNotNull { getDisplayContext(it) }

        if (minimizeChanges.isEmpty()) return false

        minimizeChanges.forEach { finishTransaction.hide(it.key.leash) }
        createAndStartMinimizeAnimators(
            getStartAnimationDelay(info),
            finishCallback,
            minimizeChanges,
        )
        startTransaction.apply()
        return true
    }

    private fun createAndStartMinimizeAnimators(
        startAnimDelay: Duration,
        finishCallback: TransitionFinishCallback,
        minimizeChanges: Map<TransitionInfo.Change, Context>,
    ) {
        val animators = mutableListOf<Animator>()
        val onAnimFinish = createAnimationFinishCallback(animators, finishCallback)
        val positionLocator = iconPositionLocator
        if (positionLocator == null || !Flags.newAppWindowAnimationsFullOpacity()) {
            animators +=
                minimizeChanges.map {
                    createMinimizeAnimation(
                        it.key,
                        it.value,
                        onAnimFinish,
                        startAnimDelay,
                        targetPosition = null,
                    )
                }
            animExecutor.execute { animators.forEach(Animator::start) }
            return
        }
        val taskIds = minimizeChanges.mapNotNull { it.key.taskInfo?.taskId }
        check(
            taskIds.size == minimizeChanges.size,
            { "Unexpected null tasks in minimizeChanges=$minimizeChanges" },
        )
        val displayIds = minimizeChanges.map { it.value.displayId }
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "%s: createAndStartMinimizeAnimators, fetching icon positions for taskIds=%s",
            TAG,
            taskIds,
        )
        positionLocator.getIconBounds(
            taskIds.toIntArray(),
            displayIds.toIntArray(),
            object : ITaskbarIconPositionCallback.Stub() {
                override fun onTaskbarIconBoundsResult(iconBounds: List<Rect?>) {
                    mainExecutor.execute {
                        ProtoLog.v(
                            WM_SHELL_DESKTOP_MODE,
                            "%s: onTaskbarIconPositionResult iconBounds=%s",
                            TAG,
                            iconBounds,
                        )
                        val iconPositions =
                            iconBounds.map { bounds ->
                                bounds?.let { PointF(bounds.exactCenterX(), bounds.top.toFloat()) }
                            }
                        val positionMap = taskIds.zip(iconPositions).toMap()
                        animators +=
                            minimizeChanges.map { minimizeChange ->
                                createMinimizeAnimation(
                                    minimizeChange.key,
                                    minimizeChange.value,
                                    onAnimFinish,
                                    startAnimDelay,
                                    targetPosition =
                                        minimizeChange.key.taskInfo?.let { positionMap[it.taskId] },
                                )
                            }
                        animExecutor.execute { animators.forEach(Animator::start) }
                    }
                }
            },
        )
    }

    private fun createAnimationFinishCallback(
        animations: MutableList<Animator>,
        finishCallback: TransitionFinishCallback,
    ): (Animator) -> Unit = { animator ->
        mainExecutor.execute {
            // Animation completed
            animations.remove(animator)
            if (animations.isEmpty()) {
                // All animations completed, finish the transition
                finishCallback.onTransitionFinished(/* wct= */ null)
            }
        }
    }

    // Check change mode without windowing mode freeform checks because minimizing
    // desktop tasks can be fullscreen too, such as in some back-nav cases where
    // the task is reparented out into a touch-first TDA before being forcibly put
    // back into a desk as a minimized task by [DesktopBackBavTransitionObserver].
    // Also, fullscreen-in-desktop tasks for immersive or fullscreen app requests.
    private fun isMinimizeChangeMode(info: TransitionInfo, change: TransitionInfo.Change) =
        change.mode == info.type ||
            (info.type == Transitions.TRANSIT_MINIMIZE && change.mode == TRANSIT_TO_BACK) ||
            (info.type == TRANSIT_DESKTOP_MODE_TASK_LIMIT_MINIMIZE &&
                change.mode == TRANSIT_TO_BACK)

    private fun getStartAnimationDelay(info: TransitionInfo) =
        if (info.type == TRANSIT_DESKTOP_MODE_TASK_LIMIT_MINIMIZE) {
            TASK_LIMIT_ANIM_START_DELAY
        } else {
            Duration.ZERO
        }

    private fun getDisplayContext(change: TransitionInfo.Change): Context? {
        val displayContext =
            change.taskInfo?.let { displayController.getDisplayContext(it.displayId) }
        if (displayContext == null) {
            logW(
                "displayContext is null for taskId=%d, displayId=%d",
                change.taskInfo?.taskId,
                change.taskInfo?.displayId,
            )
            return null
        }
        return displayContext
    }

    private fun createMinimizeAnimation(
        change: TransitionInfo.Change,
        displayContext: Context,
        onAnimFinish: (Animator) -> Unit,
        startAnimDelay: Duration,
        targetPosition: PointF?,
    ): Animator {
        val displayId = change.taskInfo?.displayId ?: Display.DEFAULT_DISPLAY
        val duration = desktopModeAnimationConfig.getMinimizeWindowDuration(displayId)
        return create(
            displayContext,
            change,
            Transaction(),
            onAnimFinish,
            InteractionJankMonitor.getInstance(),
            animHandler,
            startAnimDelay,
            targetPosition = targetPosition,
            durationOverrideMs = duration,
        )
    }

    private companion object {
        // TODO(b/478792808): Remove suppression
        @SuppressWarnings("ProtoLogNonConstantFormat")
        private fun logW(msg: String, vararg arguments: Any?) {
            // protolog:skip-transform
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "%s: $msg", TAG, *arguments)
        }

        private inline fun <K, V> Iterable<K>.associateWithNotNull(
            valueSelector: (K) -> V?
        ): Map<K, V> = buildMap {
            for (key in this@associateWithNotNull) {
                val value = valueSelector(key) ?: continue
                this[key] = value
            }
        }

        private val TASK_LIMIT_ANIM_START_DELAY =
            Duration.ofMillis(
                SystemProperties.getLong(
                    "persist.wm.debug.desktop_transitions.minimize.start_delay_ms",
                    /* def= */ 0,
                )
            )

        const val TAG = "DesktopMinimizationTransitionHandler"
    }
}

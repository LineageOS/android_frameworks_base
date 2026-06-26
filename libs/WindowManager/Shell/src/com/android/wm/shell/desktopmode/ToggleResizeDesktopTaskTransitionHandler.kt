/*
 * Copyright (C) 2023 The Android Open Source Project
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
import android.animation.Keyframe
import android.animation.PropertyValuesHolder
import android.animation.RectEvaluator
import android.animation.ValueAnimator
import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.content.Context
import android.graphics.Rect
import android.os.IBinder
import android.view.Choreographer
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import androidx.core.animation.addListener
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.jank.Cuj
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE
import com.android.wm.shell.desktopmode.animation.DesktopModeAnimationConfig
import com.android.wm.shell.desktopmode.animation.VeilLessResizeAnimationHelper
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.animation.Interpolators
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener
import java.util.Optional
import java.util.function.Supplier

/** Handles the animation of quick resizing of desktop tasks. */
class ToggleResizeDesktopTaskTransitionHandler(
    private val context: Context,
    private val animationConfig: DesktopModeAnimationConfig,
    private val transitions: Transitions,
    private val transactionSupplier: Supplier<SurfaceControl.Transaction>,
    private val interactionJankMonitor: InteractionJankMonitor,
    private val desktopTasksTransitionObserver: Optional<DesktopTasksTransitionObserver>,
    private val desktopConfig: DesktopConfig,
) : Transitions.TransitionHandler {

    private val rectEvaluator = RectEvaluator(Rect())
    private lateinit var onTaskResizeAnimationListener: OnTaskResizeAnimationListener

    private val boundsAnimators = mutableMapOf<Int, Animator>()

    private val pendingTransitionSpecs = mutableMapOf<IBinder, PendingTransitionSpec>()

    private data class PendingTransitionSpec(
        val taskId: Int,
        val initialBounds: Rect?,
        val callback: (() -> Unit)?,
        val onAnimationStartCallback: ((Int, SurfaceControl.Transaction) -> Unit)?,
    )

    constructor(
        context: Context,
        animationConfig: DesktopModeAnimationConfig,
        transitions: Transitions,
        interactionJankMonitor: InteractionJankMonitor,
        desktopTasksTransitionObserver: Optional<DesktopTasksTransitionObserver>,
        desktopConfig: DesktopConfig,
    ) : this(
        context,
        animationConfig,
        transitions,
        Supplier { SurfaceControl.Transaction() },
        interactionJankMonitor,
        desktopTasksTransitionObserver,
        desktopConfig,
    )

    @VisibleForTesting
    fun setPendingTransitionForTest(transition: IBinder, taskId: Int) {
        pendingTransitionSpecs[transition] = PendingTransitionSpec(taskId, null, null, null)
    }

    /**
     * Starts a quick resize transition.
     *
     * @param wct WindowContainerTransaction that will update core about the task changes applied
     * @param taskId the ID of the task being resized
     * @param taskLeashBounds current bounds of the task leash (Note: not guaranteed to be the
     *   bounds of the actual task). This is provided so that the animation resizing can begin where
     *   the task leash currently is for smoother UX.
     */
    fun startTransition(
        wct: WindowContainerTransaction,
        taskId: Int,
        taskLeashBounds: Rect? = null,
        callback: (() -> Unit)? = null,
        isUserResize: Boolean = false,
        onAnimationStartCallback: ((Int, SurfaceControl.Transaction) -> Unit)? = null,
    ) {
        val t = transitions.startTransition(TRANSIT_DESKTOP_MODE_TOGGLE_RESIZE, wct, this)
        pendingTransitionSpecs[t] =
            PendingTransitionSpec(
                taskId = taskId,
                initialBounds = taskLeashBounds,
                callback = callback,
                onAnimationStartCallback = onAnimationStartCallback,
            )
        if (isUserResize) {
            desktopTasksTransitionObserver.ifPresent { it.addPendingUserBoundsChangeTransition(t) }
        }
    }

    fun setOnTaskResizeAnimationListener(listener: OnTaskResizeAnimationListener) {
        onTaskResizeAnimationListener = listener
    }

    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ): Boolean {
        val transitionSpec = pendingTransitionSpecs.remove(transition)
        val targetTaskId = transitionSpec?.taskId ?: return false
        val change = findRelevantChange(info, targetTaskId) ?: return false
        val leash = change.leash
        val taskInfo = checkNotNull(change.taskInfo)
        val taskId = taskInfo.taskId
        val startBounds = transitionSpec.initialBounds ?: change.startAbsBounds
        val endBounds = change.endAbsBounds

        val tx = transactionSupplier.get()
        boundsAnimators.remove(taskId)?.cancel()

        val isVeilLess = isVeilLessResizeAnimationEnabled(context, taskInfo, desktopConfig)
        val snapshot = change.snapshot
        val veilLessHelper =
            if (isVeilLess && snapshot != null) {
                val rootLeash = TransitionUtil.getRootFor(change, info).leash
                val isScaleUp =
                    endBounds.width() * endBounds.height() >
                        startBounds.width() * startBounds.height()
                VeilLessResizeAnimationHelper(
                        context,
                        leash,
                        snapshot,
                        isScaleUp,
                        taskInfo,
                        animationConfig,
                    )
                    .apply { start(startTransaction, rootLeash, startBounds) }
            } else {
                null
            }

        val surfaceControlPropertyValuesHolder =
            onTaskResizeAnimationListener.onAnimationCreate(taskId, startBounds, endBounds)

        val transitionCallback = transitionSpec.callback
        var startCallback = transitionSpec.onAnimationStartCallback
        if (Flags.enableTaskVisibilityDuringVeiledResize()) {
            startCallback?.invoke(taskId, startTransaction)
            startCallback = null
        }

        startTransaction
            .setPosition(leash, startBounds.left.toFloat(), startBounds.top.toFloat())
            .setWindowCrop(leash, startBounds.width(), startBounds.height())
            .show(leash)
        onTaskResizeAnimationListener.onAnimationStart(
            taskId,
            startTransaction,
            startBounds,
            shouldShowVeil = veilLessHelper == null,
        )
        startTransaction.apply()

        val boundsHolder =
            PropertyValuesHolder.ofKeyframe(
                    BOUNDS_PROPERTY,
                    Keyframe.ofObject(0f, startBounds),
                    Keyframe.ofObject(1f, endBounds).apply {
                        // Note: Keyframe interpolators are compounded with the base animator
                        // interpolator. The base animator must be set to LINEAR for this to
                        // behave as pure EMPHASIZED.
                        interpolator = Interpolators.EMPHASIZED
                    },
                )
                .apply { setEvaluator(rectEvaluator) }
        val holders =
            if (surfaceControlPropertyValuesHolder == null) arrayOf(boundsHolder)
            else arrayOf(boundsHolder, surfaceControlPropertyValuesHolder.propertyValuesHolder)
        val animator =
            ValueAnimator.ofPropertyValuesHolder(*holders)
                .setDuration(animationConfig.getToggleResizeDuration(taskInfo.displayId))
                .apply {
                    // Use a linear interpolator as the base so that keyframe-level interpolators
                    // do not get compounded with the default AccelerateDecelerateInterpolator of
                    // ValueAnimator.
                    interpolator = Interpolators.LINEAR
                    addListener(
                        onEnd = {
                            finishTransaction
                                .setPosition(
                                    leash,
                                    endBounds.left.toFloat(),
                                    endBounds.top.toFloat(),
                                )
                                .setWindowCrop(leash, endBounds.width(), endBounds.height())
                                .show(leash)
                            veilLessHelper?.cleanUp(finishTransaction)

                            onTaskResizeAnimationListener.onAnimationEnd(taskId)
                            finishCallback.onTransitionFinished(null)
                            val isLatestAnimator = boundsAnimators[taskId] === this
                            if (isLatestAnimator) {
                                boundsAnimators.remove(taskId)
                            }
                            interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_MAXIMIZE_WINDOW)
                            interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_UNMAXIMIZE_WINDOW)
                            interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_SNAP_RESIZE)
                            if (isLatestAnimator) {
                                transitionCallback?.invoke()
                            }
                        }
                    )
                    addUpdateListener { anim ->
                        val rect = anim.getAnimatedValue(BOUNDS_PROPERTY) as Rect
                        tx.setPosition(leash, rect.left.toFloat(), rect.top.toFloat())
                            .setWindowCrop(leash, rect.width(), rect.height())
                            .show(leash)
                            .setFrameTimeline(Choreographer.getInstance().getVsyncId())
                        surfaceControlPropertyValuesHolder?.let {
                            val propertyName = it.propertyValuesHolder.propertyName
                            val value = anim.getAnimatedValue(propertyName)
                            it.propertyUpdater.invoke(tx, propertyName, value)
                        }

                        // Calculate the fraction based on EMPHASIZED because EMPHASIZED is used
                        // as the keyframe interpolator for the boundsHolder.
                        val interpolatedFraction =
                            Interpolators.EMPHASIZED.getInterpolation(anim.animatedFraction)
                        veilLessHelper?.update(tx, interpolatedFraction, rect)

                        onTaskResizeAnimationListener.onBoundsChange(taskId, tx, rect)
                        tx.apply()
                    }
                }
        boundsAnimators[taskId] = animator
        animator.start()
        return true
    }

    override fun onTransitionConsumed(
        transition: IBinder,
        aborted: Boolean,
        finishTransaction: SurfaceControl.Transaction?,
    ) {
        val spec = pendingTransitionSpecs.remove(transition)
        if (spec != null) {
            onTaskResizeAnimationListener.onTransitionConsumed(spec.taskId)
        }
    }

    override fun handleRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? {
        return null
    }

    private fun findRelevantChange(
        info: TransitionInfo,
        taskIdToAnimate: Int,
    ): TransitionInfo.Change? {
        val matchingChanges =
            info.changes.filter { c ->
                !isWallpaper(c) &&
                    isValidTaskChange(c) &&
                    c.mode == TRANSIT_CHANGE &&
                    c.taskInfo?.taskId == taskIdToAnimate
            }
        if (matchingChanges.size != 1) {
            logE("Expected 1 relevant change but found: %d", matchingChanges.size)
            return null
        }
        return matchingChanges.first()
    }

    private fun isWallpaper(change: TransitionInfo.Change): Boolean =
        (change.flags and TransitionInfo.FLAG_IS_WALLPAPER) != 0

    private fun isValidTaskChange(change: TransitionInfo.Change): Boolean =
        change.taskInfo != null && change.taskInfo?.taskId != INVALID_TASK_ID

    /**
     * Returns whether the task with the given [taskId] is currently undergoing a toggle-resize
     * (maximize/restore/snap) transition.
     *
     * This checks both [pendingTransitionSpecs] (for the preparation phase before the animation
     * starts) and [boundsAnimators] (for the active animation phase) to cover the entire lifetime
     * of the transition.
     */
    fun isTransitioning(taskId: Int): Boolean =
        if (Flags.deferWindowDecorRelayoutDuringToggleResize()) {
            pendingTransitionSpecs.values.any { it.taskId == taskId } ||
                boundsAnimators.containsKey(taskId)
        } else {
            false
        }

    // TODO(b/478792808): Remove suppression
    @SuppressWarnings("ProtoLogNonConstantFormat")
    private fun logE(msg: String, vararg arguments: Any?) {
        // protolog:skip-transform
        ProtoLog.e(WM_SHELL_DESKTOP_MODE, "%s: $msg", TAG, *arguments)
    }

    companion object {
        private const val TAG = "ToggleResizeDesktopTaskTransitionHandler"
        private const val BOUNDS_PROPERTY = "bounds"
    }
}

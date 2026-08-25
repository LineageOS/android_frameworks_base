/*
 * Copyright (C) 2026 The Android Open Source Project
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

import android.annotation.IntDef
import android.content.Context
import android.graphics.PointF
import android.graphics.Rect
import android.os.Handler
import android.os.IBinder
import android.util.ArrayMap
import android.view.SurfaceControl
import android.view.SurfaceControl.Transaction
import android.window.TransitionInfo
import android.window.WindowAnimationState
import android.window.WindowContainerToken
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_RELEASE
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_ENTER_MODE_APP_HANDLE_MENU
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.protolog.ProtoLog
import com.android.internal.util.LatencyTracker
import com.android.wm.shell.animation.SpringBoundsChangeAnimation
import com.android.wm.shell.desktopmode.DesktopModeDragAndDropAnimatorHelper.Companion.POSITION_SPRING_DAMPING_RATIO
import com.android.wm.shell.desktopmode.DesktopModeDragAndDropAnimatorHelper.Companion.POSITION_SPRING_STIFFNESS
import com.android.wm.shell.desktopmode.DesktopModeDragAndDropAnimatorHelper.Companion.SIZE_SPRING_DAMPING_RATIO
import com.android.wm.shell.desktopmode.DesktopModeDragAndDropAnimatorHelper.Companion.SIZE_SPRING_STIFFNESS
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_END_DRAG_TO_DESKTOP
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.TRANSIT_ENTER_DESKTOP_FROM_APP_HANDLE_MENU_BUTTON
import com.android.wm.shell.desktopmode.animation.DesktopModeAnimationConfig
import com.android.wm.shell.desktopmode.animation.EnterDesktopTaskAnimator
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.animation.PhysicsAnimator
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.DetachResult
import com.android.wm.shell.transition.ITransitionAnimation
import com.android.wm.shell.transition.ITransitionPlanner
import com.android.wm.shell.transition.NoAnimation
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener
import java.util.concurrent.TimeUnit
import java.util.function.Supplier

/** Handles changes which are in or entering desktop-mode. */
class DesktopTransitionPlanner
@JvmOverloads
constructor(
    private val context: Context,
    private val desksOrganizer: DesksOrganizer,
    private val desktopUserRepositories: DesktopUserRepositories,
    @ShellMainThread private val mainHandler: Handler,
    private val interactionJankMonitor: InteractionJankMonitor,
    private val transactionSupplier: Supplier<SurfaceControl.Transaction> = Supplier {
        SurfaceControl.Transaction()
    },
    transitions: Transitions,
    shellInit: ShellInit,
    desktopState: DesktopState,
    private val desktopConfig: DesktopConfig,
    private val desktopAnimationConfig: DesktopModeAnimationConfig,
    // parameter for testing
    private val latencyTracker: LatencyTracker = LatencyTracker.getInstance(context),
) : ITransitionPlanner {
    /** Task listener for animation start, task bounds resize, and the animation finish */
    lateinit var onTaskResizeAnimationListener: OnTaskResizeAnimationListener
    private val activeLatencyTracks = ArrayMap<IBinder, MutableList<Int>>()

    init {
        if (desktopState.canEnterDesktopMode) {
            shellInit.addInitCallback({ transitions.addPlanner(this) }, this)
        }
    }

    /**
     * Record on this planner that we are tracking latency from an action until the corresponding
     * transition animation starts. The usage pattern is:
     * ```
     *     latencyTracker.onActionStart(SOME_ACTION)
     *     val transit = startTransition(...)
     *     desktopPlanner.trackLatency(transit, SOME_ACTION)
     * ```
     */
    fun trackLatency(transition: IBinder, @LatencyTracker.Action id: Int) {
        activeLatencyTracks.getOrPut(transition) { mutableListOf<Int>() }.add(id)
    }

    override fun plan(
        plan: AnimationPlan,
        fullInfo: TransitionInfo,
        transition: IBinder,
        plannableInfo: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
    ) {
        var boundsAnim: DesktopWindowAnim? = null
        var noAnim: NoAnimation? = null
        plannableInfo.changes.forEach { change ->
            val taskInfo = change.taskInfo ?: return@forEach
            if (TransitionUtil.isClosingMode(change.mode)) return@forEach
            val container = checkNotNull(change.container) { "change without container" }
            val repository: DesktopRepository = desktopUserRepositories.getProfile(taskInfo.userId)
            // Claim all desk roots (and make them immediately visible)
            if (desksOrganizer.isDeskChange(change)) {
                if (noAnim == null) {
                    noAnim = NoAnimation()
                }
                plan.setAnimation(container, noAnim)
                return@forEach
            }
            if (!repository.isActiveTask(taskInfo.taskId)) return@forEach
            logV("desktop window change: change=%s", change)
            if (boundsAnim == null) {
                boundsAnim = makeAnimator(transition, plannableInfo, change.leash)
            }
            plan.setAnimation(container, boundsAnim)
            if (
                change.startAbsBounds.width() != change.endAbsBounds.width() ||
                    change.startAbsBounds.height() != change.endAbsBounds.height()
            ) {
                // size is changing, so need to treat this as "resize" w/ veil n all
                boundsAnim.resizingTasks.add(container)
                // Since we don't know the initial bounds until animation, we can't show
                // veil yet, so prolong the snapshot visibility until then.
                change.snapshot?.let { startTransaction.reparent(it, change.leash) }
                // TODO(b/503397913): should be handled by setupStartState?
                startTransaction.setCrop(
                    change.leash,
                    Rect(change.startAbsBounds).also { it.offsetTo(0, 0) },
                )
            }
        }
        if (boundsAnim == null) {
            // No animation started, so cancel latency trackers
            activeLatencyTracks.remove(transition)?.forEach { latencyTracker.onActionCancel(it) }
        }
    }

    private fun makeAnimator(
        transition: IBinder,
        info: TransitionInfo,
        jankSurface: SurfaceControl,
    ): DesktopWindowAnim {
        @DesktopWindowAnim.Companion.AnimMethod
        val method =
            when (info.type) {
                TRANSIT_ENTER_DESKTOP_FROM_APP_HANDLE_MENU_BUTTON -> {
                    interactionJankMonitor.begin(
                        jankSurface,
                        context,
                        mainHandler,
                        CUJ_DESKTOP_MODE_ENTER_MODE_APP_HANDLE_MENU,
                    )
                    DesktopWindowAnim.ANIM_METHOD_AUTO
                }
                TRANSIT_DESKTOP_MODE_END_DRAG_TO_DESKTOP -> {
                    latencyTracker.onActionStart(
                        LatencyTracker.ACTION_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG
                    )
                    // Start a new jank interaction for the drag release to desktop window
                    // animation.
                    val jankConfigBuilder =
                        InteractionJankMonitor.Configuration.Builder.withSurface(
                                CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_RELEASE,
                                context,
                                jankSurface,
                                mainHandler,
                            )
                            .setTimeout(SPRING_ENTER_CUJ_TIMEOUT_MS)
                            .setTag("to_desktop")
                    interactionJankMonitor.begin(jankConfigBuilder)
                    DesktopWindowAnim.ANIM_METHOD_SPRING
                }
                else -> DesktopWindowAnim.ANIM_METHOD_AUTO
            }
        val interruptRunnable: () -> Unit = {
            interactionJankMonitor.cancel(CUJ_DESKTOP_MODE_ENTER_MODE_APP_HANDLE_MENU)
            interactionJankMonitor.cancel(CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_RELEASE)
        }
        return DesktopWindowAnim(
            method,
            onTaskResizeAnimationListener,
            desktopAnimationConfig,
            desktopConfig,
            context,
            activeLatencyTracks.remove(transition),
            latencyTracker,
            transactionSupplier,
            interruptRunnable,
        ) {
            interactionJankMonitor.end(CUJ_DESKTOP_MODE_ENTER_MODE_APP_HANDLE_MENU)
        }
    }

    override fun getDebugName(): String {
        return "DesktopPlanner"
    }

    companion object {
        // Timeout used for jank tracking of the spring-enter, this is longer than default since
        // spring duration is a bit undefined.
        private val SPRING_ENTER_CUJ_TIMEOUT_MS: Long = TimeUnit.SECONDS.toMillis(5L)

        // TODO(b/478792808): Remove suppression
        @SuppressWarnings("ProtoLogNonConstantFormat")
        private fun logV(msg: String, vararg arguments: Any?) {
            // protolog:skip-transform
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "%s: $msg", TAG, *arguments)
        }

        private const val TAG = "DesktopTransitionPlanner"
        /** The duration of the animation to commit or cancel the drag-to-desktop gesture. */
        @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
        const val DRAG_TO_DESKTOP_FINISH_ANIM_DURATION_MS = 336L
    }
}

private class DesktopWindowAnim(
    @AnimMethod val method: Int,
    val onTaskResizeAnimationListener: OnTaskResizeAnimationListener?,
    val desktopAnimationConfig: DesktopModeAnimationConfig,
    val desktopConfig: DesktopConfig,
    val context: Context,
    val latencyTracks: MutableList<Int>?,
    val latencyTracker: LatencyTracker,
    val transactionSupplier: Supplier<Transaction>,
    val interruptRunnable: () -> Unit,
    val finishRunnable: Runnable,
) : ITransitionAnimation {

    private val positionSpringConfig =
        PhysicsAnimator.SpringConfig(POSITION_SPRING_STIFFNESS, POSITION_SPRING_DAMPING_RATIO)

    private val sizeSpringConfig =
        PhysicsAnimator.SpringConfig(SIZE_SPRING_STIFFNESS, SIZE_SPRING_DAMPING_RATIO)

    val resizingTasks = ArrayList<WindowContainerToken>()

    private val active = ArrayList<ChangeState>()
    private var interrupted = false

    private lateinit var finishCb: ITransitionAnimation.IFinishedCallback

    private fun removeChange(ctnr: WindowContainerToken): ChangeState {
        val idx = active.indexOfFirst { it.container == ctnr }
        if (idx < 0) {
            throw IllegalStateException("animation ended twice")
        }
        return active.removeAt(idx)
    }

    @Suppress("UnusedParameter")
    private fun finishChange(chgState: ChangeState) {
        if (active.isEmpty()) {
            finishCb.onFinished(null)
            if (interrupted) interruptRunnable() else finishRunnable.run()
        }
    }

    override fun start(
        info: TransitionInfo,
        from: List<WindowAnimationState?>,
        onFinished: ITransitionAnimation.IFinishedCallback,
    ) {
        finishCb = onFinished

        latencyTracks?.forEach { latencyTracker.onActionEnd(it) }

        info.changes.withIndex().forEach { (i, change) ->
            val startAnimState = checkNotNull(from[i]) { "null start state" }
            val container = checkNotNull(change.container) { "change without container" }
            val taskInfo = checkNotNull(change.taskInfo) { "can't animate non-task" }
            val currentVelocity =
                PointF(checkNotNull(startAnimState.velocityPxPerMs) { "incomplete start state" })
            val startScale = startAnimState.scale
            val resizing = resizingTasks.contains(container)
            val changeState = ChangeState(container, taskInfo.taskId)
            val onEnd: () -> Unit = { finishChange(removeChange(container)) }

            @AnimMethod
            val animMethod: Int =
                if (method == ANIM_METHOD_AUTO) {
                    // Currently only SPRING is capable of continuing from arbitrary scale or
                    // velocity
                    if (startScale !in 0.999f..1.001f || !currentVelocity.equals(0f, 0f)) {
                        ANIM_METHOD_SPRING
                    } else {
                        ANIM_METHOD_INTERPOLATE
                    }
                } else method
            if (animMethod == ANIM_METHOD_SPRING) {
                startSpringAnim(change, startAnimState, changeState, resizing, onEnd)
            } else {
                startInterpolatedAnim(change, startAnimState, changeState, resizing, onEnd)
            }
            active.add(changeState)
        }
    }

    private fun startInterpolatedAnim(
        change: TransitionInfo.Change,
        from: WindowAnimationState,
        changeState: ChangeState,
        resizes: Boolean,
        onEnd: () -> Unit,
    ) {
        val anim =
            EnterDesktopTaskAnimator(
                context,
                desktopAnimationConfig,
                desktopConfig,
                { transactionSupplier.get() },
                if (resizes) onTaskResizeAnimationListener else null,
            )
        var snapshotRemoved = false
        anim.animate(
            change,
            from,
            { _, _, tx ->
                if (!snapshotRemoved) {
                    // The planner prolonged the visibility of the snapshot since incidentals (like
                    // the veil) can't be set-up until now (first frame) where we get the starting
                    // animation state. Now that we are on the first frame, the incidental content
                    // is ready so we can remove the snapshot to reveal it.
                    change.snapshot?.let {
                        snapshotRemoved = true
                        tx.reparent(it, null)
                    }
                }
            },
            onEnd,
        )
        changeState.endNow = { cancel ->
            if (cancel) {
                anim.cancel()
            } else {
                anim.end()
            }
            anim.animState
        }
    }

    private fun startSpringAnim(
        change: TransitionInfo.Change,
        from: WindowAnimationState,
        changeState: ChangeState,
        resizes: Boolean,
        onEnd: () -> Unit,
    ) {
        var snapshotRemoved = false
        val anim =
            SpringBoundsChangeAnimation(
                change,
                from,
                { transactionSupplier.get() },
                if (resizes) onTaskResizeAnimationListener else null,
                positionSpringConfig,
                sizeSpringConfig,
                { _, _, tx ->
                    if (!snapshotRemoved)
                        change.snapshot?.let {
                            snapshotRemoved = true
                            tx.reparent(it, null)
                        }
                },
                onEnd,
            )
        anim.start(null /* startTransaction */)
        changeState.endNow = { cancel ->
            if (cancel) {
                anim.cancel()
            } else {
                anim.end()
            }
            anim.animState
        }
    }

    override fun detach(
        containers: List<WindowContainerToken?>,
        startTransaction: SurfaceControl.Transaction,
    ): DetachResult {
        val outStates = ArrayList<WindowAnimationState>()
        for (ctnr in containers) {
            val chgState = removeChange(ctnr!!)
            interrupted = true
            outStates.add(chgState.endNow(/* cancel= */ true))
            finishChange(chgState)
        }
        return DetachResult(outStates)
    }

    override fun end() {
        // Treat an early-end as an interrupt since it is caused by a sleep interrupting all
        // animations.
        interrupted = true
        while (!active.isEmpty()) {
            val chgState = removeChange(active[0].container)
            chgState.endNow(/* cancel= */ false)
            finishChange(chgState)
        }
    }

    override fun getDebugName(): String {
        return "DesktopWindow"
    }

    private data class ChangeState(val container: WindowContainerToken, val taskId: Int) {
        lateinit var endNow: (cancel: Boolean) -> WindowAnimationState
    }

    companion object {
        const val ANIM_METHOD_AUTO = 0
        const val ANIM_METHOD_SPRING = 1
        const val ANIM_METHOD_INTERPOLATE = 2

        @Retention(AnnotationRetention.SOURCE)
        @IntDef(ANIM_METHOD_AUTO, ANIM_METHOD_SPRING, ANIM_METHOD_INTERPOLATE)
        annotation class AnimMethod
    }
}

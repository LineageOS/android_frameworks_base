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

package com.android.wm.shell.mixed

import android.app.ActivityManager
import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityOptions
import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.app.PendingIntent
import android.app.WindowConfiguration
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.IBinder
import android.os.SystemClock
import android.os.UserHandle
import android.util.Log
import android.view.Display
import android.view.SurfaceControl
import android.view.animation.AnimationUtils
import android.window.DesktopExperienceFlags
import android.window.TransitionInfo
import android.window.WindowAnimationState
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.protolog.ProtoLog
import com.android.internal.util.LatencyTracker
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes
import com.android.wm.shell.desktopmode.DesktopModeVisualIndicator
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopTransitionPlanner
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.mixed.DragAppHandleTransition.TransitionState
import com.android.wm.shell.protolog.ShellProtoLogGroup
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.desktopmode.DesktopModeTransitionSource
import com.android.wm.shell.shared.split.SplitScreenConstants
import com.android.wm.shell.splitscreen.SplitScreen
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.splitscreen.SplitScreenController.EXIT_REASON_DESKTOP_MODE
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.DetachResult
import com.android.wm.shell.transition.ITransitionAnimation
import com.android.wm.shell.transition.ITransitionPlanner
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.MoveToDesktopAnimator
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener
import java.util.concurrent.TimeUnit
import java.util.function.Supplier
import kotlin.collections.indexOfFirst

/**
 * Handles the interactive transition that represents a user dragging a task (via the window bar)
 * from one mode to another (eg. fullscreen -> desktop).
 *
 * This ONLY represents the drag/interactive part, the animation from the drag state into whatever
 * destination mode is expected to be handled by that destination mode.
 */
class DragAppHandleTransition
@JvmOverloads
constructor(
    private val context: Context,
    private val transitions: Transitions,
    private val desktopUserRepositories: DesktopUserRepositories,
    @ShellMainThread private val mainHandler: Handler,
    private val interactionJankMonitor: InteractionJankMonitor,
    private val desktopTransitionPlanner: DesktopTransitionPlanner,
    private val transactionSupplier: Supplier<SurfaceControl.Transaction> = Supplier {
        SurfaceControl.Transaction()
    },
) {
    private lateinit var splitScreenController: SplitScreenController
    private lateinit var desktopTasksController: DesktopTasksController
    private val latencyTracker: LatencyTracker = LatencyTracker.getInstance(context)

    private var active: DragAnimation? = null
    private var planned: StartDragPlanner? = null

    /** Whether a drag transition is in progress (planned or animating). */
    val inProgress: Boolean
        get() = planned != null || active != null

    /** The task id of the task currently being dragged. */
    val draggingTaskId: Int
        get() = planned?.state?.draggedTaskId ?: active?.state?.draggedTaskId ?: INVALID_TASK_ID

    /** Task listener for animation start, task bounds resize, and the animation finish */
    lateinit var onTaskResizeAnimationListener: OnTaskResizeAnimationListener

    /** Setter needed to avoid cyclic dependency. */
    fun setSplitScreenController(controller: SplitScreenController) {
        splitScreenController = controller
    }

    /** Setter needed to avoid cyclic dependency. */
    fun setDesktopController(controller: DesktopTasksController) {
        desktopTasksController = controller
    }

    private fun isSplitTask(taskId: Int): Boolean =
        splitScreenController.isTaskInSplitScreen(taskId)

    private fun getOtherSplitTask(taskId: Int): Int? {
        val splitPos = splitScreenController.getSplitPosition(taskId)
        if (splitPos == SplitScreenConstants.SPLIT_POSITION_UNDEFINED) return null
        val otherTaskPos =
            if (splitPos == SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT) {
                SplitScreenConstants.SPLIT_POSITION_TOP_OR_LEFT
            } else {
                SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT
            }
        return splitScreenController.getTaskInfo(otherTaskPos)?.taskId
    }

    /**
     * Starts a transition that performs a transient launch of Home so that Home is brought to the
     * front while still keeping the currently focused task that is being dragged resumed. This
     * allows the animation handler to reorder the task to the front and to scale it with the
     * gesture while Home and wallpaper appear behind it.
     */
    fun startDragTransition(
        taskInfo: ActivityManager.RunningTaskInfo,
        jankSurface: SurfaceControl,
        dragToDesktopAnimator: MoveToDesktopAnimator,
        visualIndicator: DesktopModeVisualIndicator?,
        dragInterruptListener: (() -> Unit)?,
        dragEndListener: (() -> Unit)?,
    ) {
        if (inProgress) {
            logV("Drag-app-handle transition already in progress.")
            return
        }

        val jankConfigBuilder =
            InteractionJankMonitor.Configuration.Builder.withSurface(
                    CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD,
                    context,
                    jankSurface,
                    mainHandler,
                )
                .setTimeout(APP_HANDLE_DRAG_CUJ_TIMEOUT_MS)
        interactionJankMonitor.begin(jankConfigBuilder)

        val wct = buildDragStartTransaction(taskInfo)

        val state =
            TransitionState(
                draggedTaskId = taskInfo.taskId,
                dragAnimator = dragToDesktopAnimator,
                otherSplitTask =
                    if (isSplitTask(taskInfo.taskId))
                        getOtherSplitTask(taskInfo.taskId)
                            ?: throw IllegalStateException(
                                "Expected split task to have a counterpart."
                            )
                    else -1,
                visualIndicator = visualIndicator,
                dragEndListener = dragEndListener,
                interactionJankMonitor = interactionJankMonitor,
                dragInterruptListener = dragInterruptListener,
            )
        val planner = StartDragPlanner(state)
        planned = planner
        state.transition =
            transitions.startMixpatcherTransition(
                DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP,
                wct,
                listOf(planner),
            )
    }

    private fun buildDragStartTransaction(
        taskInfo: ActivityManager.RunningTaskInfo
    ): WindowContainerTransaction {
        val launchHomeIntent =
            Intent(Intent.ACTION_MAIN).apply {
                if (taskInfo.displayId != Display.DEFAULT_DISPLAY) {
                    addCategory(Intent.CATEGORY_SECONDARY_HOME)
                } else {
                    addCategory(Intent.CATEGORY_HOME)
                }
            }
        val options =
            ActivityOptions.makeBasic().apply {
                setTransientLaunch()
                setSourceInfoNanos(
                    ActivityOptions.SourceInfo.TYPE_DESKTOP_ANIMATION,
                    SystemClock.uptimeNanos(),
                )
                pendingIntentCreatorBackgroundActivityStartMode =
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                if (DesktopExperienceFlags.ENABLE_BUG_FIXES_FOR_SECONDARY_DISPLAY.isTrue) {
                    launchDisplayId = taskInfo.displayId
                }
            }
        // If we are launching home for a profile of a user, just use the [userId] of that user
        // instead of the [profileId] to create the context.
        val userToLaunchWith =
            UserHandle.of(desktopUserRepositories.getUserIdForProfile(taskInfo.userId))
        val pendingIntent =
            PendingIntent.getActivityAsUser(
                context.createContextAsUser(userToLaunchWith, /* flags= */ 0),
                /* requestCode= */ 0,
                launchHomeIntent,
                PendingIntent.FLAG_MUTABLE or
                    PendingIntent.FLAG_ALLOW_UNSAFE_IMPLICIT_INTENT or
                    Intent.FILL_IN_COMPONENT,
                options.toBundle(),
                userToLaunchWith,
            )
        val wct = WindowContainerTransaction()
        // The app that is being dragged might cause new transitions, make this
        // launch transient to make sure those transitions can execute in parallel and thus won't
        // interrupt the end-drag transition.
        val intentOptions = ActivityOptions.makeBasic().setTransientLaunch()
        wct.sendPendingIntent(pendingIntent, launchHomeIntent, intentOptions.toBundle())
        return wct
    }

    private fun restoreOriginalLayout(wct: WindowContainerTransaction, state: TransitionState) {
        // There may have been tasks sent behind home that are not the dragged task (like
        // when the dragged task is translucent and that makes the task behind it visible).
        // Restore the order of those first.
        state.otherVisibleChanges
            ?.mapNotNull { it.container }
            ?.forEach { wc ->
                // TODO(b/322852244): investigate why even though these "other" tasks are
                //  reordered in front of home and behind the translucent dragged task, its
                //  surface is not visible on screen.
                wct.reorder(wc, /* onTop= */ true)
            }
        // Now move the dragged task to the top (even if it wasn't originally top, by interacting
        // with it, it will end-up on top)
        val wc =
            state.draggedTaskChange?.container
                ?: error("Dragged task should be non-null before cancelling")
        wct.reorder(wc, /* onTop= */ true)
        val homeWc =
            state.homeChange?.container ?: error("Home task should be non-null before cancelling")
        wct.restoreTransientOrder(homeWc)
    }

    private fun exitSplitIfApplicable(wct: WindowContainerTransaction, taskInfo: RunningTaskInfo) {
        if (!splitScreenController.isTaskInSplitScreen(taskInfo.taskId)) return
        splitScreenController.prepareExitSplitScreen(
            wct,
            splitScreenController.getStageOfTask(taskInfo.taskId),
            EXIT_REASON_DESKTOP_MODE,
        )
    }

    /**
     * Ends this transition now or schedules ending logic for once the transition is actually
     * planned (since the information in {@code state} isn't available until after planning).
     *
     * This is to handle situations where a drag gesture ends before the startTransition has been
     * processed by WM, become ready, and returned back to Shell. One example gesture would be a
     * fling. When this happens, we queue-up the corresponding end-transition until ready since, as
     * mentioned above, we don't have enough information until planning. This queued-up work can be
     * used as a signal to skip any start-drag animation since that whole interactive experience
     * will be skipped.
     */
    private fun requestEnd(endAction: (TransitionState) -> Unit) {
        val state =
            checkNotNull(planned?.state ?: active?.state) {
                "End requested without planned or active transition"
            }
        // Remove the interrupt listener so that it won't be called now that this is a "real" end.
        state.dragInterruptListener = null
        if (active == null) {
            val planner = checkNotNull(planned) { "Early end without planned transition" }
            planner.earlyEndRequest = endAction
            return
        }
        endAction(state)
    }

    /** Finish the ongoing drag operation into desktop. */
    fun finishDragToDesktop(taskInfo: ActivityManager.RunningTaskInfo) {
        val state = planned?.state ?: active?.state
        if (state == null) {
            logV("finishDragToDesktop: not in progress, returning")
            return
        }
        interactionJankMonitor.end(CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD)
        if (state.draggedTaskId != taskInfo.taskId) {
            Log.wtf(TAG, "finishDragToDesktop: taskInfo doesn't match dragged task")
            return
        }
        latencyTracker.onActionStart(LatencyTracker.ACTION_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG)
        requestEnd { _ ->
            val deskId =
                desktopTasksController.getOrCreateDefaultDeskId(taskInfo.displayId, taskInfo.userId)
            if (deskId == null) {
                ProtoLog.e(
                    WM_SHELL_DESKTOP_MODE,
                    "finishDragToDesktop: default desk not found for " +
                        "taskId=%d in displayId=%d of userId=%d",
                    taskInfo.taskId,
                    taskInfo.displayId,
                    taskInfo.userId,
                )
                return@requestEnd
            }
            val wct = WindowContainerTransaction()
            exitSplitIfApplicable(wct, taskInfo)
            val runOnTransitStart =
                desktopTasksController.moveRunningTaskToDeskAndActivate(
                    taskInfo,
                    deskId,
                    wct,
                    DesktopModeTransitionSource.TASK_DRAG,
                )
            val transition =
                transitions.startMixpatcherTransition(
                    DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_END_DRAG_TO_DESKTOP,
                    wct,
                    null, /* interest */
                )
            desktopTransitionPlanner.trackLatency(
                transition,
                LatencyTracker.ACTION_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG,
            )
            runOnTransitStart.invoke(transition)
        }
    }

    /** Finish the ongoing drag operation into fullscreen. */
    fun finishDragToFullscreen() {
        if (!inProgress) {
            logV("finishDragToFullscreen: not in progress, returning")
            return
        }
        interactionJankMonitor.end(CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD)
        requestEnd { state ->
            val wct = WindowContainerTransaction()
            // Start with the "before-drag" state.
            restoreOriginalLayout(wct, state)
            if (state.cameFromFullscreen()) {
                // Do nothing, already was in fullscreen.
            } else if (state.cameFromSplit()) {
                // Need to exit split-screen
                splitScreenController.prepareExitSplitScreen(
                    wct,
                    splitScreenController.getStageOfTask(draggingTaskId),
                    SplitScreenController.EXIT_REASON_DRAG_TO_FULLSCREEN,
                )
            } else {
                error("Unsupported drag origin state")
            }
            transitions.startMixpatcherTransition(
                DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_CANCEL_DRAG_TO_DESKTOP,
                wct,
                null, /* interest */
            )
        }
    }

    /**
     * Cancel the ongoing drag operation -- restoring the layout back to before the drag started.
     */
    fun cancelDrag() {
        if (!inProgress) {
            logV("cancelDrag: not in progress, returning")
            return
        }
        interactionJankMonitor.cancel(CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD)
        requestEnd { state ->
            val wct = WindowContainerTransaction()
            restoreOriginalLayout(wct, state)
            transitions.startMixpatcherTransition(
                DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_CANCEL_DRAG_TO_DESKTOP,
                wct,
                null, /* interest */
            )
        }
    }

    /**
     * Finish the ongoing drag operation into a bubble destination.
     *
     * @param left Whether the target bubble location is on the left-side vs right.
     */
    fun finishDragToBubble(left: Boolean) {
        if (!inProgress) {
            logV("finishDragToBubble: not in progress, returning")
            return
        }
        interactionJankMonitor.end(CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD)
        requestEnd { state -> }
        TODO("b/473881387")
    }

    /**
     * finish the ongoing drag operation into a split destination.
     *
     * @param stage Index of the target drag stage (for 2-way split, 0 is main-stage and 1 is
     *   side-stage)
     */
    fun finishDragToSplit(@SplitScreen.StageType stage: Int) {
        if (!inProgress) {
            logV("finishDragToSplit: not in progress, returning")
            return
        }
        interactionJankMonitor.end(CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD)
        requestEnd { state -> }
        TODO("b/544849609")
    }

    inner class StartDragPlanner(val state: TransitionState) : ITransitionPlanner {
        /**
         * If the drag ends before this reaches planning (before transition is processed/ready by
         * WM), the associated end transition will be deferred until we do reach this point. That
         * work is stored here and if detected in [plan], the work will be executed and a
         * "stationary" animation will be used instead of the normal interactive drag animation.
         */
        var earlyEndRequest: ((TransitionState) -> Unit)? = null

        override fun plan(
            plan: AnimationPlan,
            fullInfo: TransitionInfo,
            transition: IBinder,
            plannableInfo: TransitionInfo,
            startTransaction: SurfaceControl.Transaction,
        ) {
            if (transition != state.transition) return
            planned = null
            if (
                plannableInfo.type !=
                    DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP
            ) {
                error("Asked to plan startDrag with mismatched type")
            }
            logV("plan: state=%s", state.toSimpleString())

            // First ensure there is something to drag
            for (change in plannableInfo.changes) {
                val taskInfo = change.taskInfo ?: continue
                if (taskInfo.taskId != state.draggedTaskId) continue
                state.draggedTaskChange = change
                break
            }

            val draggedChange =
                state.draggedTaskChange
                    ?: run {
                        // problem with transition (maybe aborted by WM). Tear-down
                        ProtoLog.v(
                            WM_SHELL_DESKTOP_MODE,
                            "DragAppHandleTransition is no-op/aborted",
                        )

                        interactionJankMonitor.cancel(CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD)
                        state.dragInterruptListener?.invoke()
                        state.dragEndListener?.invoke()
                        if (earlyEndRequest != null) {
                            ProtoLog.w(
                                WM_SHELL_DESKTOP_MODE,
                                "DragAppHandleTransition aborted after an" +
                                    " early end request. Dropping end request",
                            )
                        }
                        return
                    }

            val cleanup: () -> Unit = { active = null }
            val dragAnim =
                if (earlyEndRequest != null) EarlyEndDragAnimation(state, cleanup)
                else DragAppHandleAnimation(state, transactionSupplier, cleanup)
            active = dragAnim

            extractTaskChanges(plan, dragAnim, plannableInfo, fullInfo, startTransaction)

            val taskInfo = checkNotNull(draggedChange.taskInfo) { "dragged change must be a task" }
            val transitionRoot =
                plannableInfo.getRoot(plannableInfo.findRootIndex(taskInfo.displayId))
            state.visualIndicator?.let {
                // Attach the indicator to the transition root so that it's removed at the end of
                // the transition regardless of whether we managed to release the indicator.
                it.reparentAndShowLeash(startTransaction, transitionRoot.leash)
            }

            earlyEndRequest?.invoke(state)
            earlyEndRequest = null
        }

        private fun extractTaskChanges(
            plan: AnimationPlan,
            anim: DragAnimation,
            info: TransitionInfo,
            fullInfo: TransitionInfo,
            startTransaction: SurfaceControl.Transaction,
        ) {
            info.changes.forEach { change ->
                val taskInfo = change.taskInfo ?: return@forEach
                val container = checkNotNull(change.container) { "change must have container" }
                // Since this is transient, take EVERYTHING.
                plan.setAnimation(container, anim)
                if (change == state.draggedTaskChange) {
                    logV("Drag change: change=%s", change)
                    state.dragLayer = fullInfo.changes.size * 3
                } else if (isHomeChange(change)) {
                    logV("Home change: change=%s", change)
                    state.homeChange = change
                    // Hide home during drag, it is only used for transient to load wallpaper.
                    startTransaction.setAlpha(change.leash, 0f)
                } else if (TransitionInfo.isIndependent(change, fullInfo)) {
                    logV(
                        "Independent change: taskId=%s, change=%s",
                        taskInfo.taskId.toString(),
                        change,
                    )
                    if (TransitionUtil.isVisibleAtEnd(change)) {
                        // It's possible to see an additional change that isn't the dragged
                        // task when the dragged task is translucent and so the task behind it
                        // is included in the transition since it was visible and is now being
                        // occluded by the Home task. Just layer it at the bottom and save it
                        // in case we need to restore order if the drag is cancelled.
                        state.otherVisibleChanges.add(change)
                    } else {
                        state.goingAwayChanges.add(change)
                    }
                } else {
                    logV(
                        "Dependent change: taskId=%s, change=%s",
                        taskInfo.taskId.toString(),
                        change,
                    )
                    state.dependentChanges.add(change)
                }
            }
        }

        override fun getDebugName(): String {
            return "DragAppHandle"
        }
    }

    data class TransitionState(
        val draggedTaskId: Int,
        val dragAnimator: MoveToDesktopAnimator,
        val visualIndicator: DesktopModeVisualIndicator?,
        val interactionJankMonitor: InteractionJankMonitor,
        val dragEndListener: (() -> Unit)?,
        var dragInterruptListener: (() -> Unit)?,
        var homeChange: TransitionInfo.Change? = null,
        var draggedTaskChange: TransitionInfo.Change? = null,
        var dragLayer: Int = 0,
        val otherVisibleChanges: MutableList<TransitionInfo.Change> = mutableListOf(),
        val goingAwayChanges: MutableList<TransitionInfo.Change> = mutableListOf(),
        val dependentChanges: MutableList<TransitionInfo.Change> = mutableListOf(),
        val otherSplitTask: Int = -1,
    ) {
        lateinit var transition: IBinder
        lateinit var dragAnimFinishCb: ITransitionAnimation.IFinishedCallback

        fun cameFromSplit(): Boolean {
            return otherSplitTask >= 0
        }

        fun cameFromFullscreen(): Boolean {
            return !cameFromSplit()
        }

        fun toSimpleString(): String = "draggedTaskId=$draggedTaskId"

        fun removeContainer(ctnr: WindowContainerToken): TransitionInfo.Change? {
            if (draggedTaskChange?.container == ctnr) {
                return draggedTaskChange.also { draggedTaskChange = null }
            } else if (homeChange?.container == ctnr) {
                return homeChange.also { homeChange = null }
            }
            var idx = otherVisibleChanges.indexOfFirst { it.container!! == ctnr }
            if (idx >= 0) return otherVisibleChanges.removeAt(idx)
            idx = goingAwayChanges.indexOfFirst { it.container!! == ctnr }
            if (idx >= 0) return goingAwayChanges.removeAt(idx)
            idx = dependentChanges.indexOfFirst { it.container!! == ctnr }
            if (idx >= 0) return dependentChanges.removeAt(idx)
            return null
        }
    }

    companion object {
        private const val TAG = "DragAppHandleTransition"

        // Timeout used for CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD/RELEASE, this is longer than
        // the default timeout to avoid timing out in the middle of a drag action.
        private val APP_HANDLE_DRAG_CUJ_TIMEOUT_MS: Long = TimeUnit.SECONDS.toMillis(10L)

        // TODO(b/478792808): Remove suppression
        @SuppressWarnings("ProtoLogNonConstantFormat")
        private fun logV(msg: String, vararg arguments: Any?) {
            // protolog:skip-transform
            ProtoLog.v(ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE, "%s: $msg", TAG, *arguments)
        }

        /** Checks if the change is a home task change */
        @VisibleForTesting
        fun isHomeChange(change: TransitionInfo.Change): Boolean {
            return change.taskInfo?.let {
                it.activityType == WindowConfiguration.ACTIVITY_TYPE_HOME &&
                    // Skip translucent wizard task with type home
                    // TODO(b/368334295): Remove when the multiple home changes issue is resolved
                    !(it.isTopActivityTransparent && it.numActivities == 1)
            } ?: false
        }
    }
}

private abstract class DragAnimation(val state: TransitionState) : ITransitionAnimation

private class DragAppHandleAnimation(
    state: TransitionState,
    val transactionSupplier: Supplier<SurfaceControl.Transaction>,
    val cleanup: () -> Unit,
) : DragAnimation(state) {

    override fun start(
        info: TransitionInfo,
        from: List<WindowAnimationState?>,
        onFinished: ITransitionAnimation.IFinishedCallback,
    ) {
        state.dragAnimFinishCb = onFinished

        state.visualIndicator?.fadeInIndicator()

        // Tasks (eg. if fullscreen) may not have a crop set, so ensure that it has a crop now.
        val t = transactionSupplier.get()
        val chgIdx = info.changes.indexOf(state.draggedTaskChange)
        if (chgIdx >= 0) {
            val chg = state.draggedTaskChange!!
            // need to reparent this into the root (only necessary for nested like split tho)
            t.reparent(chg.leash, TransitionUtil.getRootFor(chg, info).leash)
            t.setLayer(chg.leash, state.dragLayer)
            // TODO(b/508345950): formalize bounds vs crop coming from state.
            val bounds = from[chgIdx]!!.bounds!!
            t.setPosition(chg.leash, bounds.left, bounds.top)
            t.setCrop(
                chg.leash,
                Rect().also {
                    bounds.round(it)
                    it.offsetTo(0, 0)
                },
            )
        }
        for (chg in info.changes) {
            if (!state.goingAwayChanges.contains(chg)) continue
            t.setAlpha(chg.leash, 0.4f)
        }
        t.apply()
        t.close()

        state.dragAnimator.startAnimation()
    }

    override fun detach(
        containers: List<WindowContainerToken?>,
        startTransaction: SurfaceControl.Transaction,
    ): DetachResult {
        val outStates = ArrayList<WindowAnimationState?>()
        val dragChg = state.draggedTaskChange
        for (ctnr in containers) {
            val chg = state.removeContainer(ctnr!!)
            if (chg != null && chg == dragChg) {
                val outState = WindowAnimationState()
                outState.scale = state.dragAnimator.scale
                outState.bounds =
                    RectF(
                        state.dragAnimator.position.x,
                        state.dragAnimator.position.y,
                        state.dragAnimator.position.x + chg.endAbsBounds.width(),
                        state.dragAnimator.position.y + chg.endAbsBounds.height(),
                    )
                outState.alpha = 1.0f // since transient, hiding stuff is still visible
                outState.velocityPxPerMs = state.dragAnimator.computeCurrentVelocity()
                // dragAnimator velocity is per-second
                outState.velocityPxPerMs.x /= 1000.0f
                outState.velocityPxPerMs.y /= 1000.0f
                outState.timestamp = AnimationUtils.currentAnimationTimeMillis()
                outStates.add(outState)
                // TODO(b/503397913): this should probably be done by Mixpatcher instead of relying
                //                    on all detachers to do it. For CHANGE, bounds should be reset
                //                    to start.
                // reapply the bounds crop so that it can be interpolated (overriding whatever
                // WM has done to it in the startTransaction).
                startTransaction.setCrop(
                    chg.leash,
                    Rect(chg.endAbsBounds).also { it.offsetTo(0, 0) },
                )
            } else {
                // non-dragged, so consider it "stationary at end"
                outStates.add(null)
            }
        }
        // If the dragged task is taken, then end the animation.
        if (state.draggedTaskChange == null) {
            finishAnimation()
        }
        return DetachResult(outStates)
    }

    private fun finishAnimation() {
        state.dragAnimator.cancelAnimator()
        // If interrupt-listener is still in place, then invoke it. It means that the drag
        // was dismantled unexpectedly
        state.dragInterruptListener?.invoke()
        cleanup()
        state.dragEndListener?.invoke()
        state.dragAnimFinishCb.onFinished(null)
    }

    override fun end() {
        state.interactionJankMonitor.cancel(CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD)
        finishAnimation()
    }

    override fun getDebugName(): String {
        return "DragAppHandle"
    }
}

/**
 * Animation that is "stationary". Used when an end-request came in before the animation actually
 * started.
 */
private class EarlyEndDragAnimation(state: TransitionState, val cleanup: () -> Unit) :
    DragAnimation(state) {

    override fun start(
        info: TransitionInfo,
        from: List<WindowAnimationState?>,
        onFinished: ITransitionAnimation.IFinishedCallback,
    ) {
        state.dragAnimFinishCb = onFinished
    }

    override fun detach(
        containers: List<WindowContainerToken?>,
        startTransaction: SurfaceControl.Transaction,
    ): DetachResult {
        val outStates = ArrayList<WindowAnimationState?>()
        for (ctnr in containers) {
            val chg = state.removeContainer(ctnr!!)
            if (chg != null) {
                outStates.add(
                    TransitionUtil.getStartAnimState(
                        chg,
                        AnimationUtils.currentAnimationTimeMillis(),
                    )
                )
            } else {
                outStates.add(null)
            }
        }
        // If the dragged task is taken, then end the animation.
        if (state.draggedTaskChange == null) {
            finishAnimation()
        }
        return DetachResult(outStates)
    }

    private fun finishAnimation() {
        cleanup()
        state.dragEndListener?.invoke()
        state.dragAnimFinishCb.onFinished(null)
    }

    override fun end() {
        state.interactionJankMonitor.cancel(CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD)
        finishAnimation()
    }

    override fun getDebugName(): String {
        return "EarlyEndDragAppHandle"
    }
}

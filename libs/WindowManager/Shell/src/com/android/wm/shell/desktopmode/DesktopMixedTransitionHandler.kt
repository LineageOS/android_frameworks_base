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

import android.app.ActivityManager
import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.content.Context
import android.os.Handler
import android.os.IBinder
import android.view.DragEvent
import android.view.SurfaceControl
import android.view.WindowManager
import android.view.WindowManager.TRANSIT_OPEN
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import androidx.annotation.VisibleForTesting
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_TASK_LIMIT_MINIMIZE
import com.android.wm.shell.desktopmode.api.ITaskbarIconPositionLocator
import com.android.wm.shell.desktopmode.clientfullscreenrequest.DesktopFullscreenRequestHandler
import com.android.wm.shell.desktopmode.compatui.SystemModalsTransitionHandler
import com.android.wm.shell.desktopmode.desktopfirst.isDisplayDesktopFirst
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekTransitionHandler
import com.android.wm.shell.desktopmode.multidesks.DeskSwitchTransitionHandler
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.desktopmode.multidesks.DesksTransitionObserver
import com.android.wm.shell.freeform.FreeformTaskTransitionHandler
import com.android.wm.shell.freeform.FreeformTaskTransitionStarter
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.recents.RecentTasksController
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.MixedTransitionHandler
import com.android.wm.shell.transition.OneShotRemoteHandler
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.transition.Transitions.TransitionFinishCallback
import com.android.wm.shell.windowdecor.extension.isFullscreen
import java.util.Optional

/** The [Transitions.TransitionHandler] coordinates transition handlers in desktop windowing. */
class DesktopMixedTransitionHandler(
    private val context: Context,
    private val transitions: Transitions,
    private val desktopUserRepositories: DesktopUserRepositories,
    private val freeformTaskTransitionHandler: FreeformTaskTransitionHandler,
    private val closeDesktopTaskTransitionHandler: CloseDesktopTaskTransitionHandler,
    private val desktopImmersiveController: Optional<DesktopImmersiveController>,
    private val desktopFullscreenRequestHandler: DesktopFullscreenRequestHandler,
    private val desktopMinimizationTransitionHandler: DesktopMinimizationTransitionHandler,
    private val desktopModeDragAndDropTransitionHandler: DesktopModeDragAndDropTransitionHandler,
    private val systemModalsTransitionHandler: Optional<SystemModalsTransitionHandler>,
    private val desktopHomeScreenPeekTransitionHandler: DesktopHomeScreenPeekTransitionHandler,
    private val interactionJankMonitor: InteractionJankMonitor,
    @ShellMainThread private val handler: Handler,
    shellInit: ShellInit,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val desksTransitionObserver: DesksTransitionObserver,
    private val deskSwitchTransitionHandler: DeskSwitchTransitionHandler,
    private val slideToDeskFromFullscreenTransitionHandler:
        SlideToDeskFromFullscreenTransitionHandler,
    private val slideInFromDeskToFullscreenHandler: SlideInFromDeskToFullscreenHandler,
    private val desksOrganizer: DesksOrganizer,
    private val desktopToHomeAnimation: DesktopToHomeAnimation,
    private val recentTasksController: RecentTasksController?,
    private val transactionSupplier: TransactionSupplier,
) : MixedTransitionHandler, FreeformTaskTransitionStarter {

    init {
        shellInit.addInitCallback({ transitions.addHandler(this) }, this)
    }

    @VisibleForTesting val pendingMixedTransitions = mutableListOf<PendingMixedTransition>()

    /** Delegates starting transition to [FreeformTaskTransitionHandler]. */
    override fun startWindowingModeTransition(
        targetWindowingMode: Int,
        wct: WindowContainerTransaction?,
    ) = freeformTaskTransitionHandler.startWindowingModeTransition(targetWindowingMode, wct)

    /**
     * Starts a minimize transition for [taskId], with [isLastTask] which is true if the task going
     * to be minimized is the last visible task.
     */
    override fun startMinimizedModeTransition(
        wct: WindowContainerTransaction?,
        taskId: Int,
        isLastTask: Boolean,
    ): IBinder {
        requireNotNull(wct)
        return transitions
            .startTransition(Transitions.TRANSIT_MINIMIZE, wct, /* handler= */ this)
            .also { transition ->
                pendingMixedTransitions.add(
                    PendingMixedTransition.Minimize(transition, listOf(taskId), isLastTask)
                )
            }
    }

    /** Starts a task limit minimize transition for [taskIds]. */
    fun startTaskLimitMinimizeTransition(
        wct: WindowContainerTransaction,
        taskIds: List<Int>,
    ): IBinder {
        return transitions
            .startTransition(TRANSIT_DESKTOP_MODE_TASK_LIMIT_MINIMIZE, wct, /* handler= */ this)
            .also { transition ->
                pendingMixedTransitions.add(
                    PendingMixedTransition.Minimize(transition, taskIds, isLastTask = false)
                )
            }
    }

    /** Delegates starting PiP transition to [FreeformTaskTransitionHandler]. */
    override fun startPipTransition(wct: WindowContainerTransaction?): IBinder =
        freeformTaskTransitionHandler.startPipTransition(wct)

    /** Starts close transition and handles or delegates desktop task close animation. */
    override fun startRemoveTransition(
        wct: WindowContainerTransaction?,
        taskId: Int,
        taskToken: WindowContainerToken,
        useHideAndRemove: Boolean,
    ): IBinder {
        requireNotNull(wct)
        val isHideAndRemove = Flags.desktopHideAndRemove() && useHideAndRemove
        return transitions
            .startTransition(WindowManager.TRANSIT_CLOSE, wct, /* handler= */ this)
            .also { transition ->
                pendingMixedTransitions.add(
                    PendingMixedTransition.Close(transition, taskId, taskToken, isHideAndRemove)
                )
            }
    }

    /**
     * Starts a launch transition for [taskId], with an optional [exitingImmersiveTask] if it was
     * included in the [wct] and is expected to be animated by this handler.
     */
    fun startLaunchTransition(
        @WindowManager.TransitionType transitionType: Int,
        wct: WindowContainerTransaction,
        taskId: Int?,
        closingTopTransparentTaskId: Int? = null,
        exitingImmersiveTask: Int? = null,
        dragEvent: DragEvent? = null,
    ): IBinder {
        if (exitingImmersiveTask == null) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Starting mixed launch transition for task#%d",
                taskId,
            )
        } else {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Starting mixed launch transition for task#%d with immersive exit of task#%d",
                taskId,
                exitingImmersiveTask,
            )
        }
        return transitions.startTransition(transitionType, wct, /* handler= */ this).also {
            transition ->
            pendingMixedTransitions.add(
                PendingMixedTransition.Launch(
                    transition = transition,
                    launchingTask = taskId,
                    closingTopTransparentTask = closingTopTransparentTaskId,
                    exitingImmersiveTask = exitingImmersiveTask,
                    dragEvent = dragEvent,
                )
            )
        }
    }

    /** Starts a desk switch transition to be animated by this handler. */
    fun startSwitchDeskTransition(
        @WindowManager.TransitionType transitionType: Int,
        wct: WindowContainerTransaction,
        isPeeking: Boolean = false,
    ): IBinder {
        return transitions.startTransition(transitionType, wct, /* handler= */ this).also {
            transition ->
            pendingMixedTransitions.add(
                PendingMixedTransition.SwitchDesk(transition = transition, isPeeking = isPeeking)
            )
        }
    }

    fun setTaskbarIconPositionLocator(iconPositionLocator: ITaskbarIconPositionLocator?) =
        desktopMinimizationTransitionHandler.setTaskbarIconPositionLocator(iconPositionLocator)

    /** Notifies this handler that there is a pending transition for it to handle. */
    fun addPendingMixedTransition(pendingMixedTransition: PendingMixedTransition) {
        pendingMixedTransitions.add(pendingMixedTransition)
    }

    /** Checks if a pending mixed transition already exists for the given [transition]. */
    fun hasTransition(transition: IBinder): Boolean = pendingMixedTransitions.any {
        it.transition == transition
    }

    /** Checks if a pending hide and close transition exists that matches the given [transition]. */
    fun hasHideAndRemoveTransition(transition: IBinder): Boolean = pendingMixedTransitions.any {
        it.transition == transition && it is PendingMixedTransition.Close && it.isHideAndRemove
    }

    /** Returns null, as it only handles transitions started from Shell. */
    override fun handleRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? = null

    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
    ): Boolean {
        val pending =
            pendingMixedTransitions.find { pending -> pending.transition == transition }
                ?: return handleNonPendingTransition(
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    finishCallback,
                )
        pendingMixedTransitions.remove(pending)
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "Animating pending mixed transition: %s", pending)
        return when (pending) {
            is PendingMixedTransition.Close ->
                animateCloseTransition(
                    pending,
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    finishCallback,
                )
            is PendingMixedTransition.Launch ->
                animateLaunchTransition(
                    pending,
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    finishCallback,
                )
            is PendingMixedTransition.Minimize ->
                animateMinimizeTransition(
                    pending,
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    finishCallback,
                )
            is PendingMixedTransition.SwitchDesk ->
                animateSwitchDeskTransitionIfNeeded(
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    finishCallback,
                    pending.isPeeking,
                )
            is PendingMixedTransition.SlideToDeskFromFullscreen ->
                slideToDeskFromFullscreenTransitionHandler.startAnimation(
                    transition = transition,
                    info = info,
                    startTransaction = startTransaction,
                    finishTransaction = finishTransaction,
                    finishCallback = finishCallback,
                )
            is PendingMixedTransition.ClientEnterFullscreenFromDesktop ->
                animateClientEnterFullscreenFromDesktopTransition(
                    pending,
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    finishCallback,
                )
            is PendingMixedTransition.ClientExitFullscreenToDesktop ->
                animateClientExitFullscreenToDesktopTransition(
                    pending,
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    finishCallback,
                )
            is PendingMixedTransition.SlideFromDeskToFullscreen -> {
                if (
                    pending.isPeeking &&
                        pending.deskId != null &&
                        animateUnpeekAndSlideToFullscreen(
                            transition,
                            info,
                            startTransaction,
                            finishTransaction,
                            finishCallback,
                            displayId = pending.displayId,
                            deskId = pending.deskId,
                        )
                ) {
                    true
                } else {
                    slideInFromDeskToFullscreenHandler.startAnimation(
                        transition,
                        info,
                        startTransaction,
                        finishTransaction,
                        finishCallback,
                    )
                }
            }

            is PendingMixedTransition.RemoteUnpeekTransition ->
                handleRemoteUnpeekTransition(
                    pending,
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    finishCallback,
                )
        }
    }

    private fun handleNonPendingTransition(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
    ): Boolean {
        if (
            desktopToHomeAnimation.handleTransition(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            ) { finishCb ->
                dispatchToLeftoverHandler(
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    finishCb,
                )
            }
        ) {
            return true
        }
        // This might be a core based transition that might cause a desk switch.
        return animateSwitchDeskTransitionIfNeeded(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )
            .also { animated ->
                if (!animated) {
                    ProtoLog.v(WM_SHELL_DESKTOP_MODE, "No pending desktop transition")
                }
            }
    }

    private fun animateCloseTransition(
        pending: PendingMixedTransition.Close,
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
    ): Boolean {
        val closeChange =
            findCloseDesktopTaskChange(info) ?: findHideAndRemoveDesktopTaskChange(info, pending)
        if (closeChange == null) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "Should have closing desktop task")
            return false
        }
        val closeTaskInfo = closeChange.taskInfo
        if (
            Flags.desktopHideAndRemove() &&
                pending.isHideAndRemove &&
                closeTaskInfo?.taskId == pending.taskId &&
                closeChange.mode == WindowManager.TRANSIT_TO_BACK
        ) {
            removeTaskAfterHidingTransition(closeTaskInfo.taskId, closeTaskInfo.token)
        }
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "Animating mixed close transition task#%d",
            closeChange.taskInfo?.taskId ?: INVALID_TASK_ID,
        )
        if (isWallpaperActivityClosing(info)) {
            // If the wallpaper activity is closing then the desktop is closing, animate the closing
            // desktop by dispatching to other transition handlers.
            return dispatchCloseLastDesktopTaskAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )
        }

        if (!com.android.wm.shell.Flags.enableBubblePinning()) {
            // Animate close desktop task transition with [CloseDesktopTaskTransitionHandler].
            return closeDesktopTaskTransitionHandler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
                pending.isHideAndRemove,
            )
        }

        val closeChanges =
            closeDesktopTaskTransitionHandler.getCloseChanges(pending.isHideAndRemove, info.changes)
        val hasLeftovers = info.changes.size > closeChanges.size
        val syncedFinishCallback =
            createFinishCallback(animCount = 1 + (if (hasLeftovers) 1 else 0), finishCallback)

        if (
            !closeDesktopTaskTransitionHandler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                syncedFinishCallback,
                pending.isHideAndRemove,
            )
        ) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "Close handler wasn't able to start the animation")
            return false
        }

        // There may be other changes to process; let other handlers process them.
        info.changes.removeAll(closeChanges)
        if (info.changes.isEmpty()) {
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "No changes remaining after closing the desktop task")
            return true
        }
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "Dispatch leftover changes after handling close change")
        return dispatchToLeftoverHandler(
            transition,
            info,
            startTransaction,
            finishTransaction,
            syncedFinishCallback,
        )
    }

    private fun animateLaunchTransition(
        pending: PendingMixedTransition.Launch,
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
    ): Boolean {
        // Check if there's also an immersive change during this launch.
        val immersiveExitChange =
            pending.exitingImmersiveTask?.let { exitingTask -> findTaskChange(info, exitingTask) }
        val closeTopTransparentFullscreenTaskChange =
            pending.closingTopTransparentTask?.let { closingTopTransparentTask ->
                findTaskChange(info, closingTopTransparentTask)
            }
        val changingTopTransparentTaskChanges =
            pending.changingTopTransparentTask?.let { taskId ->
                info.changes.filter { change ->
                    change.taskInfo?.taskId == taskId ||
                        change.activityTransitionInfo?.taskId == taskId
                }
            }

        val launchChange =
            findDesktopTaskLaunchChange(info, pending.launchingTask)
                ?: findFullscreenTaskLaunchChange(info, pending.launchingTask)

        val launchActivityChange =
            if (launchChange == null) {
                // TODO(b/525152579): Needed in cases where task is not collected in transition
                // changes.
                // Can be removed once missing task resolved.
                findActivityLaunchChange(info, pending.launchingTask)
            } else {
                null
            }

        if (launchChange == null && launchActivityChange == null) {
            check(immersiveExitChange == null)
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "No launch Change, returning")
            return false
        }

        var topTransparentAnimationCount = 0
        var totalSubAnimationCount = -1
        var finishedSubAnimationCount = 0
        var combinedWct: WindowContainerTransaction? = null
        val finishCb = TransitionFinishCallback { wct ->
            finishedSubAnimationCount++
            combinedWct = combinedWct.merge(wct)
            if (
                totalSubAnimationCount >= 0 && finishedSubAnimationCount >= totalSubAnimationCount
            ) {
                finishCallback.onTransitionFinished(combinedWct)
            }
        }

        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "Animating mixed launch transition task#%d, " +
                "closingTopTransparentTask#%d immersiveExitTask#%d changingTopTransparentTask#%s",
            launchChange?.taskInfo?.taskId ?: INVALID_TASK_ID,
            closeTopTransparentFullscreenTaskChange?.taskInfo?.taskId ?: INVALID_TASK_ID,
            immersiveExitChange?.taskInfo?.taskId ?: INVALID_TASK_ID,
            pending.changingTopTransparentTask?.toString() ?: INVALID_TASK_ID,
        )
        if (pending.dragEvent != null) {
            return desktopModeDragAndDropTransitionHandler.startAnimation(
                info,
                pending.dragEvent,
                startTransaction,
                finishCallback,
            )
        }
        if (!changingTopTransparentTaskChanges.isNullOrEmpty()) {
            systemModalsTransitionHandler.ifPresent { handler ->
                val taskId = pending.changingTopTransparentTask
                val taskLeash = findTaskChange(info, taskId)?.leash
                val targetBounds = launchChange?.endAbsBounds ?: launchActivityChange?.endAbsBounds
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "Animating changing top transparent task: taskId=%d",
                    taskId,
                )
                topTransparentAnimationCount = 1
                for (c in changingTopTransparentTaskChanges) {
                    info.changes.remove(c)
                }
                handler.animateChangingTopTransparentTask(
                    taskId,
                    taskLeash,
                    targetBounds,
                    startTransaction,
                    finishTransaction,
                    finishCb,
                )
            }
        } else if (closeTopTransparentFullscreenTaskChange != null) {
            systemModalsTransitionHandler.ifPresent { handler ->
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "Animating system modal close: taskId=%d",
                    closeTopTransparentFullscreenTaskChange.taskInfo?.taskId ?: INVALID_TASK_ID,
                )
                topTransparentAnimationCount = 1
                // Animate the modal closure separately.
                info.changes.remove(closeTopTransparentFullscreenTaskChange)
                handler.animateSystemModal(
                    closeTopTransparentFullscreenTaskChange.leash,
                    startTransaction,
                    finishTransaction,
                    finishCb,
                    /* toShow= */ false,
                )
            }
        }
        if (
            immersiveExitChange != null &&
                !Flags.disableDesktopWindowingFullImmersive() &&
                desktopImmersiveController.isPresent
        ) {
            totalSubAnimationCount = 2 + topTransparentAnimationCount
            // Animate the immersive exit change separately.
            info.changes.remove(immersiveExitChange)
            desktopImmersiveController
                .get()
                .animateResizeChange(
                    immersiveExitChange,
                    startTransaction,
                    finishTransaction,
                    finishCb,
                )
            // Let the leftover/default handler animate the remaining changes.
            return dispatchToLeftoverHandler(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCb,
            )
        }

        // Try slide in animation if needed
        totalSubAnimationCount = 1 + topTransparentAnimationCount
        if (
            animateLaunchWithSlideInToDeskIfNeeded(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCb,
            )
        ) {
            return true
        }

        // A desktop task may have been converted into another windowing mode, e.g. fullscreen,
        // so let's try to delegate animation if possible.
        totalSubAnimationCount = 1 + topTransparentAnimationCount
        if (
            Flags.enableTaskbarDeskToFullscreenSwitch() &&
                launchChange?.taskInfo?.isDesktopTask() == false
        ) {
            val launchTaskInfo = launchChange.taskInfo ?: return false
            return animateLaunchWithSlideInToFullscreenIfNeeded(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
                launchTaskInfo,
            )
        }

        // There's nothing to animate separately, so let the leftover handler animate
        // the entire transition.
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "Dispatching launch transition to leftover handler")
        totalSubAnimationCount = 1 + topTransparentAnimationCount
        return dispatchToLeftoverHandler(
            transition,
            info,
            startTransaction,
            finishTransaction,
            finishCb,
        )
    }

    private fun animateClientEnterFullscreenFromDesktopTransition(
        pending: PendingMixedTransition.ClientEnterFullscreenFromDesktop,
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
    ): Boolean {
        val fromDesktopChange = findTaskChange(info, pending.fromDesktopTask)
        if (fromDesktopChange == null) {
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "No from-desktop change, returning")
            return false
        }

        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "Animating mixed client enter fullscreen transition task#%d",
            fromDesktopChange.taskInfo!!.taskId,
        )

        val syncedFinishCallback = createFinishCallback(animCount = 1, finishCallback)
        desktopFullscreenRequestHandler.startEnterFullscreenFromDesktopAnimation(
            taskId = pending.fromDesktopTask,
            transition = transition,
            info = info,
            startTransaction = startTransaction,
            finishTransaction = finishTransaction,
            finishCallback = syncedFinishCallback,
        )
        return true
    }

    private fun animateClientExitFullscreenToDesktopTransition(
        pending: PendingMixedTransition.ClientExitFullscreenToDesktop,
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
    ): Boolean {
        val closeTopTransparentFullscreenTaskChange =
            pending.closingTopTransparentTask?.let { closingTopTransparentTask ->
                findTaskChange(info, closingTopTransparentTask)
            }
        val toDesktopChange = findTaskChange(info, pending.toDesktopTask)
        if (toDesktopChange == null) {
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "No to-desktop change, returning")
            return false
        }

        val hasSystemModal =
            closeTopTransparentFullscreenTaskChange != null &&
                systemModalsTransitionHandler.isPresent
        val syncedFinishCallback =
            createFinishCallback(animCount = 1 + (if (hasSystemModal) 1 else 0), finishCallback)

        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "Animating mixed client exit fullscreen transition task#%d, " +
                "closingTopTransparentTask#%d",
            toDesktopChange.taskInfo!!.taskId,
            closeTopTransparentFullscreenTaskChange?.taskInfo?.taskId ?: INVALID_TASK_ID,
        )
        if (closeTopTransparentFullscreenTaskChange != null) {
            systemModalsTransitionHandler.ifPresent { handler ->
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "Animating system modal close: taskId=%d",
                    closeTopTransparentFullscreenTaskChange.taskInfo?.taskId ?: INVALID_TASK_ID,
                )
                // Animate the modal closure separately.
                info.changes.remove(closeTopTransparentFullscreenTaskChange)
                handler.animateSystemModal(
                    closeTopTransparentFullscreenTaskChange.leash,
                    startTransaction,
                    finishTransaction,
                    syncedFinishCallback,
                    /* toShow= */ false,
                )
            }
        }

        desktopFullscreenRequestHandler.startExitFullscreenToDesktopAnimation(
            taskId = pending.toDesktopTask,
            transition = transition,
            info = info,
            startTransaction = startTransaction,
            finishTransaction = finishTransaction,
            finishCallback = syncedFinishCallback,
        )
        return true
    }

    private fun animateMinimizeTransition(
        pending: PendingMixedTransition.Minimize,
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
    ): Boolean {

        val animatingTasks =
            pending.minimizingTasks.filter { taskId -> findTaskChange(info, taskId) != null }

        if (animatingTasks.isEmpty()) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "No minimizing desktop tasks found to animate")
            return false
        }
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "Animating mixed minimize transition tasks: %s",
            animatingTasks,
        )

        val shouldDispatchAnimation =
            if (Flags.desktopMinimizeLastTaskBugfix()) {
                // We never exit Desktop mode by minimizing a task
                false
            } else {
                pending.isLastTask
            }
        if (shouldDispatchAnimation) {
            return dispatchToLeftoverHandler(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )
        }

        // This is a workaround to an issue where launching Overview fails after tasks are minimized
        // when home behind desktop is enabled. See b/529376109 for more details.
        // TODO(b/549859591): Remove this workaround.
        if (Flags.notifyRecentsMinimize() && recentTasksController != null) {
            for (taskId in animatingTasks) {
                recentTasksController.notifyTaskMinimized(
                    requireNotNull(findTaskChange(info, taskId)).taskInfo
                )
            }
        }

        // Animate minimizing desktop task transition with [DesktopMinimizationTransitionHandler].
        return desktopMinimizationTransitionHandler.startAnimation(
            transition,
            info,
            startTransaction,
            finishTransaction,
            finishCallback,
        )
    }

    private fun animateSwitchDeskTransitionIfNeeded(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
        isPeeking: Boolean = false,
    ): Boolean {
        val deskToDesk =
            desksTransitionObserver.findDeskToDeskTransition(transition) ?: return false

        with(deskToDesk) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Animating mixed desk switch transition from desk=%d to desk%d",
                fromDeskId,
                toDeskId,
            )
            deskSwitchTransitionHandler.addPendingTransition(
                transition,
                userId,
                displayId,
                fromDeskId,
                toDeskId,
            )
        }

        if (!isPeeking) {
            return deskSwitchTransitionHandler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )
        }

        val startedUnpeek =
            animateUnpeekAndDeskSwitch(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
                deskToDesk,
            )

        return if (startedUnpeek) {
            true
        } else {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "Failed to start unpeek animation for desk switch")
            deskSwitchTransitionHandler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )
        }
    }

    private fun animateUnpeekAndDeskSwitch(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
        deskToDesk: DesksTransitionObserver.DeskToDeskTransition,
    ): Boolean {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "Desk switch initiating while peeking. Running unpeek first.",
        )
        desktopHomeScreenPeekTransitionHandler.markTransition(
            transition,
            isPeek = false,
            displayIds = setOf(deskToDesk.displayId),
            deskId = deskToDesk.fromDeskId,
        )

        val syncedFinishCallback = createFinishCallback(animCount = 2, finishCallback)

        val unpeekFinishCallback = TransitionFinishCallback { wct ->
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Unpeek finished, starting desk switch slide animation.",
            )
            val success =
                deskSwitchTransitionHandler.startAnimation(
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    syncedFinishCallback,
                )

            if (success) {
                syncedFinishCallback.onTransitionFinished(wct)
            } else {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "Failed to start desk switch animation after unpeek",
                )
                finishCallback.onTransitionFinished(wct)
            }
        }

        return desktopHomeScreenPeekTransitionHandler.startPeekAnimation(
            transition,
            info,
            startTransaction = SurfaceControl.Transaction(),
            finishTransaction,
            unpeekFinishCallback,
            dispatchRemaining = false,
        )
    }

    private fun animateUnpeekAndSlideToFullscreen(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
        displayId: Int,
        deskId: Int,
    ): Boolean {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "Fullscreen launch initiating while peeking. Running unpeek first.",
        )
        desktopHomeScreenPeekTransitionHandler.markTransition(
            transition,
            isPeek = false,
            displayIds = setOf(displayId),
            deskId = deskId,
        )

        val syncedFinishCallback = createFinishCallback(animCount = 2, finishCallback)

        val unpeekFinishCallback = TransitionFinishCallback { wct ->
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Unpeek finished, starting slide-to-fullscreen animation.",
            )
            val success =
                slideInFromDeskToFullscreenHandler.startAnimation(
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    syncedFinishCallback,
                )

            if (success) {
                syncedFinishCallback.onTransitionFinished(wct)
            } else {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "Failed to start slide-to-fullscreen animation after unpeek",
                )
                finishCallback.onTransitionFinished(wct)
            }
        }

        return desktopHomeScreenPeekTransitionHandler.startPeekAnimation(
            transition,
            info,
            startTransaction = SurfaceControl.Transaction(),
            finishTransaction,
            unpeekFinishCallback,
            dispatchRemaining = false,
        )
    }

    private fun handleRemoteUnpeekTransition(
        pending: PendingMixedTransition.RemoteUnpeekTransition,
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
    ): Boolean {
        val unpeekChanges = desktopHomeScreenPeekTransitionHandler.getHandledChanges(info)
        if (unpeekChanges.isEmpty()) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "No unpeek changes found for RemoteUnpeekTransition")
            return pending.remoteHandler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )
        }

        val syncedFinishCallback = createFinishCallback(animCount = 2, finishCallback)
        val displayIds = unpeekChanges.mapNotNull { it.taskInfo?.displayId }.toSet()
        desktopHomeScreenPeekTransitionHandler.markTransition(
            transition,
            isPeek = false,
            displayIds,
        )
        // Unpeek-related changes are removed from info in peek transition handler startAnimation.
        val remoteFinishCallback =
            if (
                desktopHomeScreenPeekTransitionHandler.startPeekAnimation(
                    transition,
                    info,
                    startTransaction,
                    finishTransaction,
                    syncedFinishCallback,
                    dispatchRemaining = false,
                )
            ) {
                syncedFinishCallback
            } else {
                ProtoLog.w(WM_SHELL_DESKTOP_MODE, "Peek handler wasn't able to start the animation")
                // If peek handler did not run, remote handler should not use the synced callback.
                finishCallback
            }
        return pending.remoteHandler.startAnimation(
            transition,
            info,
            startTransaction,
            finishTransaction,
            remoteFinishCallback,
        )
    }

    /**
     * Creates a synchronized finish callback that aggregates multiple sub-animations. The parent
     * finish callback is only invoked once all expected sub-animations have finished executing,
     * merging their window container transactions together.
     */
    private fun createFinishCallback(
        animCount: Int,
        finishCallback: TransitionFinishCallback,
    ): TransitionFinishCallback {
        var subAnimationCount = animCount
        var combinedWct: WindowContainerTransaction? = null
        return TransitionFinishCallback { wct ->
            --subAnimationCount
            combinedWct = combinedWct.merge(wct)
            if (subAnimationCount == 0) {
                finishCallback.onTransitionFinished(combinedWct)
            }
        }
    }

    private fun animateLaunchWithSlideInToDeskIfNeeded(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCb: TransitionFinishCallback,
    ): Boolean {
        if (!Flags.enableFullscreenToDeskSlideOnLaunch()) {
            return false
        }
        val hasClosingFullscreen =
            info.changes.any {
                it.taskInfo?.windowingMode == WINDOWING_MODE_FULLSCREEN &&
                    it.taskInfo?.activityType == ACTIVITY_TYPE_STANDARD &&
                    TransitionUtil.isClosingType(it.mode)
            }
        if (!hasClosingFullscreen) {
            return false
        }
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "Launch transition has closing fullscreen task, trying slide animation",
        )
        return slideToDeskFromFullscreenTransitionHandler.startAnimation(
            transition = transition,
            info = info,
            startTransaction = startTransaction,
            finishTransaction = finishTransaction,
            finishCallback = finishCb,
        )
    }

    private fun animateLaunchWithSlideInToFullscreenIfNeeded(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCb: TransitionFinishCallback,
        launchingTask: ActivityManager.RunningTaskInfo? = null,
    ): Boolean {
        if (!Flags.enableTaskbarDeskToFullscreenSwitch()) {
            return false
        }

        if (launchingTask == null || !launchingTask.isFullscreen) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "No fullscreen launch change found, not using a slide-in animation.",
            )
            return false
        }

        // Verify we are switching from a desk (either active or desktop-first empty desk)
        val isHomeClosing =
            info.changes.any {
                it.taskInfo?.activityType == ACTIVITY_TYPE_HOME &&
                    TransitionUtil.isClosingType(it.mode)
            }
        val hasClosingActiveDesk =
            info.changes.any { change ->
                desksOrganizer.isDeskChange(change) && TransitionUtil.isClosingType(change.mode)
            }
        val hasClosingEmptyDesk =
            isHomeClosing &&
                rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(launchingTask.displayId)
        val isDesktopShown = hasClosingActiveDesk || hasClosingEmptyDesk
        if (!isDesktopShown) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Desktop not shown hasClosingDesk=%b, isHomeClosing=%b, " +
                    "isDisplayDesktopFirst=%b, not using a slide-in",
                hasClosingActiveDesk,
                isHomeClosing,
                rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(launchingTask.displayId),
            )
            return false
        }

        return slideInFromDeskToFullscreenHandler
            .startAnimation(
                transition = transition,
                info = info,
                startTransaction = startTransaction,
                finishTransaction = finishTransaction,
                finishCallback = finishCb,
            )
            .also {
                if (it) {
                    ProtoLog.v(
                        WM_SHELL_DESKTOP_MODE,
                        "Animating mixed launch transition#%s as a desk-to-fullscreen slide-in " +
                            "animation.",
                        transition,
                    )
                }
            }
    }

    override fun onTransitionConsumed(
        transition: IBinder,
        aborted: Boolean,
        finishTransaction: SurfaceControl.Transaction?,
    ) {
        if (Flags.desktopHideAndRemove()) {
            val pending = pendingMixedTransitions.find { pending ->
                pending.transition == transition
            }
            if (pending is PendingMixedTransition.Close && pending.isHideAndRemove) {
                removeTaskAfterHidingTransition(pending.taskId, pending.taskToken)
            }
        }
        pendingMixedTransitions.removeAll { pending -> pending.transition == transition }
        super.onTransitionConsumed(transition, aborted, finishTransaction)
    }

    /**
     * Dispatch close desktop task animation to the default transition handlers. Allows delegating
     * it to Launcher to animate in sync with show Home transition.
     */
    private fun dispatchCloseLastDesktopTaskAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
    ): Boolean {
        // Dispatch the last desktop task closing animation.
        return dispatchToLeftoverHandler(
            transition = transition,
            info = info,
            startTransaction = startTransaction,
            finishTransaction = finishTransaction,
            finishCallback = finishCallback,
        )
    }

    private fun dispatchToLeftoverHandler(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: TransitionFinishCallback,
        doOnFinishCallback: (() -> Unit)? = null,
    ): Boolean {
        return transitions.dispatchTransition(
            transition,
            info,
            startTransaction,
            finishTransaction,
            { wct ->
                doOnFinishCallback?.invoke()
                finishCallback.onTransitionFinished(wct)
            },
            /* skip= */ this,
        ) != null
    }

    private fun isWallpaperActivityClosing(info: TransitionInfo) =
        info.changes.any { change ->
            TransitionUtil.isClosingMode(change.mode) &&
                change.taskInfo != null &&
                DesktopWallpaperActivity.isWallpaperTask(change.taskInfo!!)
        }

    private fun findCloseDesktopTaskChange(info: TransitionInfo): TransitionInfo.Change? {
        if (info.type != WindowManager.TRANSIT_CLOSE) return null
        return info.changes.firstOrNull { change ->
            change.mode == WindowManager.TRANSIT_CLOSE &&
                !change.hasFlags(TransitionInfo.FLAG_IS_WALLPAPER) &&
                change.taskInfo?.taskId != INVALID_TASK_ID &&
                change.taskInfo?.windowingMode == WINDOWING_MODE_FREEFORM
        }
    }

    private fun findHideAndRemoveDesktopTaskChange(
        info: TransitionInfo,
        pending: PendingMixedTransition.Close,
    ): TransitionInfo.Change? {
        if (!Flags.desktopHideAndRemove() || !pending.isHideAndRemove) return null
        val change =
            info.changes.firstOrNull { change ->
                change.mode == WindowManager.TRANSIT_TO_BACK &&
                    !change.hasAnyFlag(TransitionInfo.FLAG_IS_WALLPAPER) &&
                    change.taskInfo?.taskId == pending.taskId &&
                    change.taskInfo?.windowingMode == WINDOWING_MODE_FREEFORM
            }
        if (change == null) return null
        if (change.taskInfo?.token != pending.taskToken)
            error("Task#${pending.taskId}'s tokens mismatch")
        return change
    }

    private fun removeTaskAfterHidingTransition(taskId: Int, taskToken: WindowContainerToken) {
        transitions.runOnIdle {
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "Actually remove task#%d after hiding.", taskId)
            val removalWct = WindowContainerTransaction().removeTask(taskToken)
            // Actually remove the task here. The task should be invisible already so we don't
            // care who plays the transition.
            transitions.startTransition(
                WindowManager.TRANSIT_CLOSE,
                removalWct,
                /* handler= */ null,
            )
        }
    }

    private fun findTaskChange(info: TransitionInfo, taskId: Int): TransitionInfo.Change? =
        info.changes.firstOrNull { change -> change.taskInfo?.taskId == taskId }

    private fun findLaunchChange(info: TransitionInfo): TransitionInfo.Change? =
        info.changes.firstOrNull { change ->
            change.mode == TRANSIT_OPEN && change.taskInfo != null && change.taskInfo!!.isFreeform
        }

    private fun findDesktopTaskLaunchChange(
        info: TransitionInfo,
        launchTaskId: Int?,
    ): TransitionInfo.Change? {
        return if (launchTaskId != null) {
            // Launching a known task (probably from background or moving to front), so
            // specifically look for it.
            findTaskChange(info, launchTaskId) ?: findLaunchChange(info)
        } else {
            // Launching a new task, so the first opening freeform task.
            findLaunchChange(info)
        }
    }

    private fun findFullscreenTaskLaunchChange(
        info: TransitionInfo,
        launchTaskId: Int?,
    ): TransitionInfo.Change? =
        launchTaskId
            ?.let { findTaskChange(info, launchTaskId) }
            ?.takeIf { it.taskInfo?.isFullscreen == true }
            ?: info.changes.firstOrNull {
                TransitionUtil.isOpeningMode(it.mode) && it.taskInfo?.isFullscreen == true
            }

    private fun findActivityLaunchChange(
        info: TransitionInfo,
        launchTaskId: Int?,
    ): TransitionInfo.Change? =
        launchTaskId?.let { taskId ->
            info.changes.firstOrNull { change ->
                TransitionUtil.isOpeningMode(change.mode) &&
                    change.activityTransitionInfo?.taskId == taskId
            }
        }
            ?: info.changes.firstOrNull { change ->
                TransitionUtil.isOpeningMode(change.mode) && change.activityTransitionInfo != null
            }

    private fun ActivityManager.RunningTaskInfo.isDesktopTask(): Boolean =
        desktopUserRepositories.getProfile(userId).isActiveTask(taskId)

    private fun WindowContainerTransaction?.merge(
        wct: WindowContainerTransaction?
    ): WindowContainerTransaction? {
        if (wct == null) return this
        if (this == null) return wct
        return this.merge(wct)
    }

    /** A scheduled transition that will potentially be animated by more than one handler */
    sealed class PendingMixedTransition {
        abstract val transition: IBinder

        /** A task is closing. */
        data class Close(
            override val transition: IBinder,
            val taskId: Int,
            val taskToken: WindowContainerToken,
            val isHideAndRemove: Boolean,
        ) : PendingMixedTransition()

        /** A task is opening or moving to front. */
        data class Launch(
            override val transition: IBinder,
            val launchingTask: Int?,
            val closingTopTransparentTask: Int?,
            val exitingImmersiveTask: Int?,
            val dragEvent: DragEvent? = null,
            val changingTopTransparentTask: Int? = null,
        ) : PendingMixedTransition()

        /**
         * A list of tasks is minimizing. This should be used for task going to back and some
         * closing cases with back navigation.
         */
        data class Minimize(
            override val transition: IBinder,
            val minimizingTasks: List<Int>,
            val isLastTask: Boolean,
        ) : PendingMixedTransition()

        /**
         * A transition to switch between two desks in the same display.
         *
         * @property isPeeking whether the active desk was in a peeking state when the desk switch
         *   was initiated. If true, the mixed handler will chain an unpeek animation before the
         *   switch animation plays.
         */
        data class SwitchDesk(override val transition: IBinder, val isPeeking: Boolean = false) :
            PendingMixedTransition()

        /** Moving from a fullscreen task to a desk. */
        data class SlideToDeskFromFullscreen(
            override val transition: IBinder,
            val toDesktopTask: Int?,
        ) : PendingMixedTransition()

        /** A client requested enter fullscreen from desktop. */
        data class ClientEnterFullscreenFromDesktop(
            override val transition: IBinder,
            val fromDesktopTask: Int,
        ) : PendingMixedTransition()

        /** A client requested exit fullscreen to desktop. */
        data class ClientExitFullscreenToDesktop(
            override val transition: IBinder,
            val toDesktopTask: Int,
            val closingTopTransparentTask: Int?,
        ) : PendingMixedTransition()

        /**
         * A transition to slide in a fullscreen task onto the desk place.
         *
         * @property isPeeking whether the active desk was in a peeking state when the transition
         *   was initiated. If true, the mixed handler will chain an unpeek animation before
         *   delegating to the slide-to-fullscreen handler.
         * @property displayId the ID of the display where the transition is occurring.
         * @property deskId the ID of the active desk that is being transitioned from, if any.
         */
        data class SlideFromDeskToFullscreen(
            override val transition: IBinder,
            val isPeeking: Boolean = false,
            val displayId: Int = android.view.Display.INVALID_DISPLAY,
            val deskId: Int? = null,
        ) : PendingMixedTransition()

        /** A remote transition with unpeeking the desktop. */
        data class RemoteUnpeekTransition(
            override val transition: IBinder,
            val remoteHandler: OneShotRemoteHandler,
        ) : PendingMixedTransition()
    }

    companion object {
        private const val TAG = "DesktopMixedTransitionHandler"
    }
}

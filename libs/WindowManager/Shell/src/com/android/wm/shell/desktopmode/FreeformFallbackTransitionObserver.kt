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

import android.app.ActivityManager
import android.app.TaskInfo
import android.graphics.Rect
import android.os.IBinder
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_CLOSE
import android.view.WindowManager.TRANSIT_TO_BACK
import android.window.TransitionInfo
import android.window.WindowContainerTransaction
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.EnterReason
import com.android.wm.shell.desktopmode.multidesks.DesksController
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController
import com.android.wm.shell.protolog.ShellProtoLogGroup
import com.android.wm.shell.shared.annotations.ShellMainThreadImmediate
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.transition.Transitions
import java.util.Optional
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Transition observer for recovering freeform tasks launching outside a desk. Tracks pending
 * freeform transitions and moves the associated task to a desk if required.
 */
class FreeformFallbackTransitionObserver(
    private val transitions: Transitions,
    @ShellMainThreadImmediate private val mainScopeImmediate: CoroutineScope,
    private val pinnedLayerController: Optional<PinnedLayerController>,
    private val desktopTasksControllerLazy: dagger.Lazy<Optional<DesktopTasksController>>,
    private val desktopUserRepositories: DesktopUserRepositories,
    private val desksOrganizer: DesksOrganizer,
    private val desksController: DesksController,
    private val desktopConfig: DesktopConfig,
    private val freeformFallbackTransitionHandler: Optional<FreeformFallbackTransitionHandler>,
    private val displayController: DisplayController,
    private val desktopMixedTransitionHandler: Optional<DesktopMixedTransitionHandler>,
    private val shellTaskOrganizer: ShellTaskOrganizer,
) {
    private val invisibleTaskCandidatesInPendingTransitions = mutableMapOf<IBinder, List<Int>>()

    private val nonTransitionInvisibleTaskRescuedListeners =
        mutableListOf<(ActivityManager.RunningTaskInfo) -> Unit>()

    /**
     * Adds a listener to be notified when a task invisible to the shell transition system is
     * successfully rescued and moved to a desk.
     */
    fun addOnNonTransitionInvisibleTaskRescuedListener(
        listener: (ActivityManager.RunningTaskInfo) -> Unit
    ) {
        nonTransitionInvisibleTaskRescuedListeners.add(listener)
    }

    /**
     * Called when any transition is ready, which may include transitions not tracked by this
     * observer.
     */
    fun onTransitionReady(transition: IBinder, info: TransitionInfo) {
        invisibleTaskCandidatesInPendingTransitions[transition]?.let { pendingTaskIds ->
            // Filter out tasks that have visible changes in the transition.
            val invisibleTasks = pendingTaskIds.filter { taskId ->
                info.changes.none { it.taskInfo?.taskId == taskId }
            }
            if (invisibleTasks.isEmpty()) {
                invisibleTaskCandidatesInPendingTransitions.remove(transition)
            } else {
                invisibleTaskCandidatesInPendingTransitions[transition] = invisibleTasks
            }
        }

        if (
            desktopMixedTransitionHandler.orElse(null)?.hasHideAndRemoveTransition(transition)
                ?: false
        ) {
            // We explicitly put the to be removed task in freeform mode with the original bounds
            // out of a desk behind home in this particular type of transition so that the desk can
            // be properly removed in the same transition. The task is going to be removed after
            // this transition, so we shouldn't rescue it.
            return
        }
        val deskTasksController = desktopTasksControllerLazy.get().orElse(null) ?: return
        val potentialOrphanFreeformChanges = info.potentialOrphanFreeformTasks()

        if (potentialOrphanFreeformChanges.isEmpty()) return

        val pendingMoveToDeskTasks: MutableList<TransitionInfo.Change> = mutableListOf()
        for (change in potentialOrphanFreeformChanges) {
            val taskInfo = change.taskInfo ?: continue
            val repository = desktopUserRepositories.getProfile(taskInfo.userId)
            // Ignore change if task is pinned or associated with a desk already.
            if (
                repository.isActiveTask(taskInfo.taskId) ||
                    pinnedLayerController.orElse(null)?.isPinned(taskInfo.taskId) ?: false
            ) {
                continue
            }
            pendingMoveToDeskTasks.add(change)
        }

        if (pendingMoveToDeskTasks.isEmpty()) return

        ProtoLog.wtf(
            ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE,
            "FreeformFallbackTransitionObserver: A freeform task(s)=%s appeared outside a desk " +
                "and is not pinned, forcing them into desktop.",
            pendingMoveToDeskTasks.map {
                val taskInfo = it.requireTaskInfo()
                val actionMessage = if (shouldRescueAsMinimized(it)) "minimized" else "expanded"
                Pair(taskInfo.taskId, actionMessage)
            },
        )

        transitions.runOnIdle {
            mainScopeImmediate.launch {
                val wct = WindowContainerTransaction()
                val runAllOnTransitStart: MutableSet<RunOnTransitStart> = mutableSetOf()
                val pendingDeskActivations: MutableSet<Int> = mutableSetOf()
                // Task changes are  sorted top-to-bottom in Z-order. So, process in reverse order
                // (bottom-to-top) to maintain relative Z-order when moving each task to front.
                for (change in pendingMoveToDeskTasks.reversed()) {
                    val task = change.requireTaskInfo()
                    val repository = desktopUserRepositories.getProfile(task.userId)
                    // Create desk if one does not exit for display.
                    val targetDisplayId = change.endDisplayId
                    val targetDeskId: Int? =
                        repository.getDefaultDeskId(targetDisplayId)
                            ?: desksController.createDeskSuspending(
                                displayId = targetDisplayId,
                                userId = task.userId,
                                enforceDeskLimit = false,
                                enterReason = EnterReason.TASK_LAUNCH,
                            )
                    if (targetDeskId == null) {
                        ProtoLog.e(
                            ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE,
                            "FreeformFallbackTransitionObserver: No desk available, " +
                                "freeform task=%d not recovered.",
                            task.taskId,
                        )
                        continue
                    }

                    // Activate desk if not already active or pending activation.
                    val shouldActivateDesk =
                        // Unless the task will be minimized.
                        !shouldRescueAsMinimized(change) &&
                            !repository.isDeskActive(targetDeskId) &&
                            !pendingDeskActivations.contains(targetDeskId)
                    if (shouldActivateDesk) {
                        deskTasksController
                            .addDeskActivationChanges(
                                deskId = targetDeskId,
                                wct = wct,
                                newTask = task,
                                displayId = targetDisplayId,
                                userId = task.userId,
                                enterReason = EnterReason.TASK_LAUNCH,
                            )
                            .let { result ->
                                pendingDeskActivations.add(targetDeskId)
                                runAllOnTransitStart.add(result)
                            }
                    }

                    desksOrganizer.moveTaskToDesk(
                        wct = wct,
                        deskId = targetDeskId,
                        task = task,
                        minimized = shouldRescueAsMinimized(change),
                    )

                    val displayLayout = displayController.getDisplayLayout(targetDisplayId)
                    if (displayLayout != null && areTaskBoundsInvalid(displayLayout, task)) {
                        wct.setBounds(
                            task.token,
                            deskTasksController.getInitialBounds(displayLayout, task, targetDeskId),
                        )
                    }

                    if (!shouldRescueAsMinimized(change)) {
                        // Ensure task gains global focus.
                        wct.reorder(task.token, /* onTop= */ true, /* includingParents= */ true)
                    }

                    if (desktopConfig.useDesktopOverrideDensity) {
                        wct.setDensityDpi(task.token, desktopConfig.desktopDensityOverride)
                    }
                }
                if (wct.isEmpty) return@launch
                val transition =
                    transitions.startTransition(
                        TRANSIT_CHANGE,
                        wct,
                        freeformFallbackTransitionHandler.orElse(null),
                    )
                // Track all rescued tasks (including "visible" changes) here. We will filter out
                // the transition-eligible tasks for this `transition` later in `onTransitionReady`.
                invisibleTaskCandidatesInPendingTransitions[transition] =
                    pendingMoveToDeskTasks.map {
                        it.requireTaskInfo().taskId
                    }
                runAllOnTransitStart.forEach { onTransitStart -> onTransitStart.invoke(transition) }
            }
        }
    }

    /**
     * Called when a transition has finished animating, or immediately if the transition was
     * aborted.
     */
    fun onTransitionFinished(transition: IBinder, aborted: Boolean) {
        // We intentionally do not early-return in an aborted case. If the transition contains
        // only invisible changes (i.e., it ends up being an "empty" transition), `aborted` will be
        // `true`. In this empty transition case, we still want to fire the callback.
        // If the transition is genuinely aborted for any other reason, running the following logic
        // acts safely as a no-op because the desk ID will not have been set.

        val taskIds = invisibleTaskCandidatesInPendingTransitions.remove(transition) ?: return
        for (taskId in taskIds) {
            val taskInfo = shellTaskOrganizer.getRunningTaskInfo(taskId) ?: continue
            val deskId = desksOrganizer.getDeskIdFromTaskInfo(taskInfo)
            if (deskId != null) {
                // A rescued task which was not in the transition got a desk ID assigned. We fire
                // the callbacks for it here.
                nonTransitionInvisibleTaskRescuedListeners.forEach { it.invoke(taskInfo) }
            }
        }
    }

    /** Checks if a tasks bounds are greater than the displays stable bounds in either dimension. */
    private fun areTaskBoundsInvalid(displayLayout: DisplayLayout, taskInfo: TaskInfo): Boolean {
        val stableBounds = Rect()
        displayLayout.getStableBounds(stableBounds)
        val taskBounds = taskInfo.configuration.windowConfiguration.bounds
        return taskBounds.width() > stableBounds.width() ||
            taskBounds.height() > stableBounds.height()
    }

    /**
     * Whether the rescued task should be brought into the desk in the minimized state. Otherwise,
     * it will be brought back in expanded state.
     */
    private fun shouldRescueAsMinimized(change: TransitionInfo.Change): Boolean {
        return change.mode == TRANSIT_TO_BACK
    }

    private fun TransitionInfo.potentialOrphanFreeformTasks(): List<TransitionInfo.Change> =
        changes.filter { c ->
            c.taskInfo?.takeIf { it.isFreeform } != null &&
                !desksOrganizer.isDeskChange(c) &&
                // No need to rescue tasks what are about to close.
                c.mode != TRANSIT_CLOSE
        }

    private fun TransitionInfo.Change.requireTaskInfo(): TaskInfo =
        taskInfo ?: error("Expected change to have TaskInfo.")
}

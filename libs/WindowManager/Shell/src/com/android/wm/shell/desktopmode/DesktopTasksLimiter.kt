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
import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.content.Context
import android.os.IBinder
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_TO_BACK
import android.window.TransitionInfo
import android.window.WindowContainerTransaction
import androidx.annotation.VisibleForTesting
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.MinimizeReason
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.UnminimizeReason
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.sysui.UserChangeListener
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.transition.Transitions.TransitionObserver
import com.android.wm.shell.windowdecor.tiling.SnapEventHandler

/**
 * Keeps track of minimized tasks and limits the number of tasks shown in Desktop Mode.
 *
 * [maxTasksLimit] must be strictly greater than 0 if it's given.
 *
 * TODO(b/400634379): Separate two responsibilities of this class into two classes.
 */
class DesktopTasksLimiter(
    private val transitions: Transitions,
    private val desktopUserRepositories: DesktopUserRepositories,
    private val shellTaskOrganizer: ShellTaskOrganizer,
    private val desksOrganizer: DesksOrganizer,
    private val desktopMixedTransitionHandler: DesktopMixedTransitionHandler,
    private val snapEventHandler: SnapEventHandler,
    private val maxTasksLimit: Int?,
) {
    private val minimizeTransitionObserver = MinimizeTransitionObserver()
    @VisibleForTesting val leftoverMinimizedTasksRemover = LeftoverMinimizedTasksRemover()

    private var userId: Int

    init {
        maxTasksLimit?.let {
            require(it > 0) {
                "DesktopTasksLimiter: maxTasksLimit should be greater than 0. Current value: $it."
            }
        }
        transitions.registerObserver(minimizeTransitionObserver)
        userId = ActivityManager.getCurrentUser()
        desktopUserRepositories.current.addActiveTaskListener(leftoverMinimizedTasksRemover)
        if (maxTasksLimit != null) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Starting limiter with a maximum of %d tasks",
                maxTasksLimit,
            )
        } else {
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "Starting limiter without the task limit")
        }
    }

    /** Describes a task launch that might trigger a task limit minimize transition. */
    data class LaunchDetails(val deskId: Int, val taskId: Int?)

    data class TaskDetails(
        val displayId: Int,
        val taskIds: List<Int>,
        var transitionInfo: TransitionInfo? = null,
        val minimizeReason: MinimizeReason? = null,
        val unminimizeReason: UnminimizeReason? = null,
    )

    /**
     * Returns the task being minimized in the given transition if that transition is a pending or
     * active minimize transition.
     */
    fun getMinimizingTask(transition: IBinder): TaskDetails? {
        return minimizeTransitionObserver.getMinimizingTask(transition)
    }

    /**
     * Returns the task being unminimized in the given transition if that transition is a pending or
     * active unminimize transition.
     */
    fun getUnminimizingTask(transition: IBinder): TaskDetails? {
        return minimizeTransitionObserver.getUnminimizingTask(transition)
    }

    // TODO(b/333018485): replace this observer when implementing the minimize-animation
    private inner class MinimizeTransitionObserver : TransitionObserver {
        private val pendingTaskLimitTransitionTokens = mutableMapOf<IBinder, LaunchDetails>()
        private val pendingTransitionTokensAndTasks = mutableMapOf<IBinder, TaskDetails>()
        private val activeTransitionTokensAndTasks = mutableMapOf<IBinder, TaskDetails>()
        private val pendingUnminimizeTransitionTokensAndTasks = mutableMapOf<IBinder, TaskDetails>()
        private val activeUnminimizeTransitionTokensAndTasks = mutableMapOf<IBinder, TaskDetails>()

        fun addPendingTransitionToken(transition: IBinder, taskDetails: TaskDetails) {
            pendingTransitionTokensAndTasks[transition] = taskDetails
        }

        fun addPendingTaskLimitTransitionToken(transition: IBinder, details: LaunchDetails) {
            pendingTaskLimitTransitionTokens[transition] = details
        }

        fun addPendingUnminimizeTransitionToken(transition: IBinder, taskDetails: TaskDetails) {
            pendingUnminimizeTransitionTokensAndTasks[transition] = taskDetails
        }

        fun getMinimizingTask(transition: IBinder): TaskDetails? {
            return pendingTransitionTokensAndTasks[transition]
                ?: activeTransitionTokensAndTasks[transition]
        }

        fun hasTaskLimitTransition(transition: IBinder): Boolean =
            pendingTaskLimitTransitionTokens.contains(transition)

        fun getUnminimizingTask(transition: IBinder): TaskDetails? {
            return pendingUnminimizeTransitionTokensAndTasks[transition]
                ?: activeUnminimizeTransitionTokensAndTasks[transition]
        }

        override fun onTransitionReady(
            transition: IBinder,
            info: TransitionInfo,
            startTransaction: SurfaceControl.Transaction,
            finishTransaction: SurfaceControl.Transaction,
        ) {
            val taskRepository = desktopUserRepositories.current
            handleTaskLimitTransitionReady(taskRepository, transition, info)
            handleMinimizeTransitionReady(taskRepository, transition, info)
            handleUnminimizeTransitionReady(transition)
        }

        /**
         * Handles [#onTransitionReady()] for transitions that might trigger task limit minimize.
         */
        private fun handleTaskLimitTransitionReady(
            taskRepository: DesktopRepository,
            transition: IBinder,
            info: TransitionInfo,
        ) {
            val launchDetails = pendingTaskLimitTransitionTokens.remove(transition) ?: return
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "handleTaskLimitTransitionReady, transition=%s, info=%s",
                transition,
                info,
            )
            transitions.runOnIdle {
                val expandedTaskIds =
                    taskRepository.getExpandedTasksIdsInDeskOrdered(launchDetails.deskId).filter {
                        !taskRepository.isClosingTask(it)
                    }
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "runOnIdle, expandedTasks=%s, after transition=%s",
                    expandedTaskIds,
                    transition,
                )
                triggerMinimizeTransition(launchDetails.deskId, expandedTaskIds)
            }
        }

        private fun triggerMinimizeTransition(deskId: Int, expandedTaskIds: List<Int>) {
            val tasks = getRunningTasksToMinimize(expandedTaskIds)
            if (tasks.isEmpty()) return

            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "triggerMinimizeTransition, found tasks to minimize -> start transition, %s",
                tasks,
            )
            val wct = WindowContainerTransaction()
            for (task in tasks) {
                addMinimizeChange(deskId, task, wct)
                snapEventHandler.removeTaskIfTiled(task.displayId, task.taskId)
            }

            val transition =
                desktopMixedTransitionHandler.startTaskLimitMinimizeTransition(
                    wct,
                    taskIds = tasks.map { it.taskId },
                )

            val displayIds = tasks.map { it.displayId }.distinct()
            if (displayIds.size > 1) {
                ProtoLog.w(WM_SHELL_DESKTOP_MODE, "multiple displayIds found: %s", displayIds)
            }
            val displayId = displayIds.first()
            addPendingMinimizeChange(
                transition,
                displayId,
                tasks.map { it.taskId },
                MinimizeReason.TASK_LIMIT,
            )
        }

        private fun getRunningTasksToMinimize(expandedTaskIds: List<Int>): List<RunningTaskInfo> {
            var taskIds = expandedTaskIds
            val tasksToMinimize = mutableListOf<RunningTaskInfo>()

            for (i in 1..expandedTaskIds.size) {
                val taskIdToMinimize =
                    getTaskIdToMinimize(taskIds, /* launchingNewIntent= */ false)
                        ?: return tasksToMinimize
                val task = shellTaskOrganizer.getRunningTaskInfo(taskIdToMinimize)
                if (task != null) {
                    if (!Flags.desktopMinimizeMultipleTasksBugfix()) {
                        return listOf(task)
                    }
                    tasksToMinimize.add(task)
                } else {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "Tried to minimize non-running task#%d, Try next task instead.",
                        taskIdToMinimize,
                    )
                }
                // Remove the task as it's now either non-existent or stored for minimize
                taskIds = taskIds.minus(taskIdToMinimize)
            }
            return tasksToMinimize
        }

        private fun handleMinimizeTransitionReady(
            taskRepository: DesktopRepository,
            transition: IBinder,
            info: TransitionInfo,
        ) {
            val tasksToMinimize = pendingTransitionTokensAndTasks.remove(transition) ?: return

            // Filter taskIds to include only those that are active and ready for minimization.
            var readyTaskIds =
                tasksToMinimize.taskIds.filter { taskId ->
                    val isActive = taskRepository.isActiveTask(taskId)
                    val isReady = if (isActive) isTaskReadyForMinimize(info, taskId) else false

                    if (!isActive) {
                        ProtoLog.v(
                            WM_SHELL_DESKTOP_MODE,
                            "task %d is not active, skipping minimization.",
                            taskId,
                        )
                    } else if (!isReady) {
                        ProtoLog.v(
                            WM_SHELL_DESKTOP_MODE,
                            "task %d is active but is not reordered to back nor invis.",
                            taskId,
                        )
                    }

                    isActive && isReady
                }

            // If no tasks are ready for minimization, exit.
            if (readyTaskIds.isEmpty()) {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "No tasks in transition %s were ready for minimization.",
                    transition,
                )
                return
            }

            // Associate the transition info with the tasksToMinimize object.
            tasksToMinimize.transitionInfo = info
            activeTransitionTokensAndTasks[transition] = tasksToMinimize

            readyTaskIds =
                readyTaskIds.take(
                    if (Flags.desktopMinimizeMultipleTasksBugfix()) readyTaskIds.size else 1
                )
            for (taskId in readyTaskIds) {
                val boundsBeforeMinimize =
                    info.changes
                        .find { change -> change.taskInfo?.taskId == taskId }
                        ?.startAbsBounds
                taskRepository.saveBoundsBeforeMinimize(taskId, boundsBeforeMinimize)

                this@DesktopTasksLimiter.minimizeTask(tasksToMinimize.displayId, taskId)
            }
        }

        private fun handleUnminimizeTransitionReady(transition: IBinder) {
            val taskToUnminimize =
                pendingUnminimizeTransitionTokensAndTasks.remove(transition) ?: return
            activeUnminimizeTransitionTokensAndTasks[transition] = taskToUnminimize
        }

        /**
         * Returns whether the Task [taskId] is being reordered to the back in the transition
         * [info], or is already invisible.
         *
         * This check confirms a task should be minimized before minimizing it.
         */
        private fun isTaskReadyForMinimize(info: TransitionInfo, taskId: Int): Boolean {
            val taskChange = info.changes.find { change -> change.taskInfo?.taskId == taskId }
            val taskRepository = desktopUserRepositories.current
            if (taskChange == null) {
                if (!taskRepository.isVisibleTask(taskId)) {
                    return true
                }
                // if the task is expanded on the desk but not wm visible, we can still mark it as
                // minimized.
                if (taskRepository.isActiveTask(taskId)) {
                    val taskInfo = shellTaskOrganizer.getRunningTaskInfo(taskId)
                    return taskInfo?.isVisible == false
                }
                return false
            }
            return taskChange.mode == TRANSIT_TO_BACK
        }

        private fun getMinimizeChange(info: TransitionInfo, taskId: Int): TransitionInfo.Change? =
            info.changes.find { change ->
                change.taskInfo?.taskId == taskId && change.mode == TRANSIT_TO_BACK
            }

        override fun onTransitionMerged(merged: IBinder, playing: IBinder) {
            activeTransitionTokensAndTasks.remove(merged)
            pendingTransitionTokensAndTasks.remove(merged)?.let { taskToTransfer ->
                pendingTransitionTokensAndTasks[playing] = taskToTransfer
            }

            activeUnminimizeTransitionTokensAndTasks.remove(merged)
            pendingUnminimizeTransitionTokensAndTasks.remove(merged)?.let { taskToTransfer ->
                pendingUnminimizeTransitionTokensAndTasks[playing] = taskToTransfer
            }
        }

        override fun onTransitionFinished(transition: IBinder, aborted: Boolean) {
            activeTransitionTokensAndTasks.remove(transition)
            pendingTransitionTokensAndTasks.remove(transition)
            activeUnminimizeTransitionTokensAndTasks.remove(transition)
            pendingUnminimizeTransitionTokensAndTasks.remove(transition)
            pendingTaskLimitTransitionTokens.remove(transition)
        }
    }

    @VisibleForTesting
    inner class LeftoverMinimizedTasksRemover :
        DesktopRepository.ActiveTasksListener, UserChangeListener {
        override fun onActiveTasksChanged(displayId: Int) {}

        fun removeLeftoverMinimizedTasks(displayId: Int, wct: WindowContainerTransaction) {
            val taskRepository = desktopUserRepositories.current
            if (taskRepository.getExpandedTasksOrdered(displayId).isNotEmpty()) return
            val remainingMinimizedTasks = taskRepository.getMinimizedTasks(displayId)
            if (remainingMinimizedTasks.isEmpty()) return

            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Removing leftover minimized tasks: %s",
                remainingMinimizedTasks,
            )
            remainingMinimizedTasks.forEach { taskIdToRemove ->
                val taskToRemove = shellTaskOrganizer.getRunningTaskInfo(taskIdToRemove)
                if (taskToRemove != null) {
                    wct.removeTask(taskToRemove.token)
                }
            }
        }

        override fun onUserChanged(newUserId: Int, userContext: Context) {
            // Removes active task listener for the previous repository
            desktopUserRepositories.getProfile(userId).removeActiveTasksListener(this)

            // Sets active listener for the current repository.
            userId = newUserId
            desktopUserRepositories.getProfile(newUserId).addActiveTaskListener(this)
        }
    }

    /**
     * Mark task with [taskId] on [displayId] as minimized.
     *
     * This should be after the corresponding transition has finished so we don't minimize the task
     * if the transition fails.
     */
    private fun minimizeTask(displayId: Int, taskId: Int) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "Minimize taskId=%d, displayId=%d", taskId, displayId)
        val taskRepository = desktopUserRepositories.current
        taskRepository.minimizeTask(displayId, taskId)
    }

    /**
     * Adds a minimize-transition to [wct] if adding [newFrontTaskInfo] crosses task limit,
     * returning the task to minimize.
     */
    fun addAndGetMinimizeTaskChanges(
        deskId: Int,
        wct: WindowContainerTransaction,
        newFrontTaskId: Int?,
        launchingNewIntent: Boolean = false,
    ): Int? {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "addAndGetMinimizeTaskChanges, newFrontTask=%d",
            newFrontTaskId ?: INVALID_TASK_ID,
        )
        val taskRepository = desktopUserRepositories.current
        val taskIdToMinimize =
            getTaskIdToMinimize(
                taskRepository.getExpandedTasksIdsInDeskOrdered(deskId),
                newFrontTaskId,
                launchingNewIntent,
            )
        taskIdToMinimize
            ?.let { shellTaskOrganizer.getRunningTaskInfo(it) }
            ?.let { task -> addMinimizeChange(deskId, task, wct) }
        return taskIdToMinimize
    }

    private fun addMinimizeChange(
        deskId: Int,
        task: ActivityManager.RunningTaskInfo,
        wct: WindowContainerTransaction,
    ) = desksOrganizer.minimizeTask(wct, deskId, task)

    /**
     * Add a pending transition to trigger a new minimize transition in case the pending transition
     * takes us over the task limit.
     */
    fun addPendingTaskLimitTransition(transition: IBinder, deskId: Int, taskId: Int?) =
        minimizeTransitionObserver.addPendingTaskLimitTransitionToken(
            transition,
            LaunchDetails(deskId, taskId),
        )

    /** For testing only: returns whether there are any pending task limit transitions. */
    @VisibleForTesting
    fun hasTaskLimitTransitionForTesting(transition: IBinder) =
        minimizeTransitionObserver.hasTaskLimitTransition(transition)

    /**
     * Add a pending minimize transition change to update the list of minimized apps once the
     * transition goes through.
     */
    fun addPendingMinimizeChange(
        transition: IBinder,
        displayId: Int,
        taskIds: List<Int>,
        minimizeReason: MinimizeReason,
    ) {
        minimizeTransitionObserver.addPendingTransitionToken(
            transition,
            TaskDetails(displayId, taskIds, transitionInfo = null, minimizeReason = minimizeReason),
        )
    }

    /**
     * Add a pending unminimize transition change to allow tracking unminimizing transitions /
     * tasks.
     */
    fun addPendingUnminimizeChange(
        transition: IBinder,
        displayId: Int,
        taskId: Int,
        unminimizeReason: UnminimizeReason,
    ) =
        minimizeTransitionObserver.addPendingUnminimizeTransitionToken(
            transition,
            TaskDetails(displayId, listOf(taskId), unminimizeReason = unminimizeReason),
        )

    /**
     * Returns the minimized task from the list of visible tasks ordered from front to back with the
     * new task placed in front of other tasks.
     */
    fun getTaskIdToMinimize(
        visibleOrderedTasks: List<Int>,
        newTaskIdInFront: Int? = null,
        launchingNewIntent: Boolean = false,
    ): Int? {
        return getTaskIdToMinimize(
            createOrderedTaskListWithGivenTaskInFront(visibleOrderedTasks, newTaskIdInFront),
            launchingNewIntent,
        )
    }

    /** Returns the Task to minimize given a list of visible tasks ordered from front to back. */
    private fun getTaskIdToMinimize(
        visibleOrderedTasks: List<Int>,
        launchingNewIntent: Boolean,
    ): Int? {
        val newTasksOpening = if (launchingNewIntent) 1 else 0
        val taskLimit = (maxTasksLimit ?: Int.MAX_VALUE)
        if (visibleOrderedTasks.size + newTasksOpening <= taskLimit) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "No need to minimize; tasks below limit, " +
                    " visible tasks: %s, new task: %b, task limit: %d",
                visibleOrderedTasks,
                launchingNewIntent,
                taskLimit,
            )
            // No need to minimize anything
            return null
        }
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "Tasks above limit, " +
                " visible tasks: %s, new task: %b, task limit: %d, task to minimize: %d",
            visibleOrderedTasks,
            launchingNewIntent,
            taskLimit,
            visibleOrderedTasks.lastOrNull() ?: INVALID_TASK_ID,
        )
        return visibleOrderedTasks.last()
    }

    private fun createOrderedTaskListWithGivenTaskInFront(
        existingTaskIdsOrderedFrontToBack: List<Int>,
        newTaskId: Int?,
    ): List<Int> {
        return if (newTaskId == null) existingTaskIdsOrderedFrontToBack
        else
            listOf(newTaskId) +
                existingTaskIdsOrderedFrontToBack.filter { taskId -> taskId != newTaskId }
    }

    @VisibleForTesting fun getTransitionObserver(): TransitionObserver = minimizeTransitionObserver

    private companion object {
        const val TAG = "DesktopTasksLimiter"
    }
}

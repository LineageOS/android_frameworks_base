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

package com.android.wm.shell.desktopmode.trampolines

import android.app.ActivityManager.RunningTaskInfo
import android.content.Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
import android.view.WindowManager.TRANSIT_CLOSE
import android.window.TransitionInfo
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.suppliers.WindowContainerTransactionSupplier
import com.android.wm.shell.dagger.DynamicOverride
import com.android.wm.shell.desktopmode.CloseDesktopTaskTransitionHandler
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.TransitionUtil.isOpeningMode
import com.android.wm.shell.shared.TransitionUtil.isOpeningType
import com.android.wm.shell.transition.Transitions
import javax.inject.Inject

/**
 * Listens for, and cleans up, Desktop trampoline tasks.
 *
 * Trampoline tasks are tasks that open a separate new task on launch. Trampoline tasks should only
 * be shown temporarily - after opening the new task they should finish themselves. Some apps don't
 * finish their trampoline tasks, meaning those tasks are still shown on screen. This
 * TransitionObserver listens for task launches, and removes lingering trampoline tasks - i.e. tasks
 * that are marked as excludeFromRecents, and are from the same package as the launched task.
 */
class TrampolineLaunchTransitionObserver
@Inject
constructor(
    private val transitions: Transitions,
    private val shellTaskOrganizer: ShellTaskOrganizer,
    @DynamicOverride private val desktopUserRepositories: DesktopUserRepositories,
    private val closeDesktopTaskTransitionHandler: CloseDesktopTaskTransitionHandler,
    private val wctSupplier: WindowContainerTransactionSupplier,
) {

    /** Called when any transition is ready, including those this observer shouldn't act on. */
    fun onTransitionReady(info: TransitionInfo) {
        val openingFreeformTaskIds = getOpeningFreeformTasks(info)
        if (openingFreeformTaskIds.isEmpty()) return

        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "%s: onTransitionReady, openingTasks=%s",
            TAG,
            openingFreeformTaskIds,
        )

        transitions.runOnIdle {
            val tasksToRemove = getTasksToRemove(openingFreeformTaskIds)
            if (tasksToRemove.isEmpty()) return@runOnIdle

            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "%s: onTransitionReady - runOnIdle, tasksToRemove=%s",
                TAG,
                tasksToRemove.map { it.taskId },
            )

            val wct = wctSupplier.get()
            tasksToRemove.forEach { wct.removeTask(it.token) }
            transitions.startTransition(TRANSIT_CLOSE, wct, closeDesktopTaskTransitionHandler)
        }
    }

    private fun getOpeningFreeformTasks(info: TransitionInfo): List<Int> {
        if (!isOpeningType(info.type)) {
            return emptyList()
        }
        return info.changes
            .filter { change ->
                val taskInfo = change.taskInfo ?: return@filter false
                taskInfo.isFreeform && isOpeningMode(change.mode)
            }
            .mapNotNull { it.taskInfo?.taskId }
    }

    private fun getTasksToRemove(openingTaskIds: List<Int>): List<RunningTaskInfo> {
        val runningTasks = shellTaskOrganizer.getRunningTasks()
        val tasksToRemove = mutableListOf<RunningTaskInfo>()
        openingTaskIds.forEach { taskId ->
            val taskInfo = runningTasks.firstOrNull { taskId == it.taskId } ?: return@forEach
            tasksToRemove.addAll(getExcludedTasksWithSamePackageAndDesk(taskInfo, runningTasks))
        }
        return tasksToRemove
    }

    private fun getExcludedTasksWithSamePackageAndDesk(
        taskInfo: RunningTaskInfo,
        runningTasks: List<RunningTaskInfo>,
    ): List<RunningTaskInfo> {
        val tasksInSameDesk = getOtherTasksInSameDesk(taskInfo)

        return tasksInSameDesk.mapNotNull { otherTaskId ->
            val otherTaskInfo =
                runningTasks.firstOrNull { it.taskId == otherTaskId } ?: return@mapNotNull null
            if (
                isExcludedFromRecents(otherTaskInfo) &&
                    otherTaskInfo.getPackageName() == taskInfo.getPackageName()
            ) {
                otherTaskInfo
            } else {
                null
            }
        }
    }

    private fun RunningTaskInfo.getPackageName() =
        this.baseIntent.`package` ?: this.baseIntent.component?.packageName

    private fun getOtherTasksInSameDesk(taskInfo: RunningTaskInfo): List<Int> {
        val desktopRepo = desktopUserRepositories.getProfile(taskInfo.userId)
        val deskId = desktopRepo.getDeskIdForTask(taskInfo.taskId) ?: return emptyList()
        return desktopRepo.getExpandedTasksIdsInDeskOrdered(deskId).filter { it != taskInfo.taskId }
    }

    private fun isExcludedFromRecents(taskInfo: RunningTaskInfo) =
        (taskInfo.baseIntent.flags and FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS) != 0

    companion object {
        private const val TAG = "TrampolineLaunchTransitionObserver"
    }
}

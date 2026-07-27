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

package com.android.wm.shell.fullscreen

import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.window.WindowContainerTransaction
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.desktopmode.DesktopWallpaperActivity
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_TASK_ORG
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.windowdecor.extension.isFullscreen
import java.util.Optional

/** Transition handler that handles reparenting fullscreen tasks on display disconnect. */
class FullscreenDisconnectHandler(
    private val shellTaskOrganizer: ShellTaskOrganizer,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val fullscreenReconnectHandler: FullscreenReconnectHandler,
    private val splitScreenController: Optional<SplitScreenController>,
) {

    /**
     * Constructs a wct to reparent all fullscreen tasks on the disconnected display to the
     * reparentDisplay. Excludes non-standard activity types and DesktopWallpaperActivity tasks.
     */
    fun onDisplayDisconnect(
        disconnectedDisplayId: Int,
        reparentDisplay: Int,
        focusedTaskId: Int,
    ): WindowContainerTransaction {
        val wct = WindowContainerTransaction()
        val taskDisplayArea =
            rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(reparentDisplay) ?: return wct
        for (task in shellTaskOrganizer.getRunningTasks(disconnectedDisplayId)) {
            if (!task.isFullscreen) {
                ProtoLog.w(WM_SHELL_TASK_ORG, "%s: Task %d is not fullscreen", TAG, task.taskId)
                continue
            }
            if (task.activityType != ACTIVITY_TYPE_STANDARD) {
                ProtoLog.w(
                    WM_SHELL_TASK_ORG,
                    "%s: Task %d is not a standard activity type",
                    TAG,
                    task.taskId
                )
                continue
            }
            if (DesktopWallpaperActivity.isWallpaperTask(task)) {
                ProtoLog.w(WM_SHELL_TASK_ORG, "%s: Task %d is desktop wallpaper", TAG, task.taskId)
                continue
            }
            if (
                splitScreenController.isPresent &&
                    splitScreenController.get().isTaskRootOrStageRoot(task.taskId)
            ) {
                ProtoLog.w(
                    WM_SHELL_TASK_ORG,
                    "%s: Task %d is a split screen root",
                    TAG,
                    task.taskId
                )
                continue
            }
            // TODO (b/434035592): Preserve display state for all users, not just current.
            fullscreenReconnectHandler.preserveTask(
                task.taskId,
                disconnectedDisplayId,
                task.userId,
                task.isVisible,
            )
            wct.reparent(
                task.token,
                taskDisplayArea.token,
                /* onTop= */ task.taskId == focusedTaskId,
            )
        }
        return wct
    }

    companion object {
        private const val TAG = "FullscreenDisconnectHandler"
    }
}

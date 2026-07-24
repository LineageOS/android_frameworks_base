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

package com.android.wm.shell.desktopmode.compatui

import android.app.ActivityManager.RunningTaskInfo
import com.android.internal.policy.DesktopModeCompatPolicy
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.shared.desktopmode.DesktopModeTransitionSource
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.sysui.ShellInit
import dagger.Lazy
import java.util.Optional

/** Handles task windowing mode change when the exemption state of a task is altered. */
class DesktopTaskExemptionChangeHandler(
    shellInit: ShellInit,
    private val desksOrganizer: DesksOrganizer,
    private val desktopTasksController: Lazy<Optional<DesktopTasksController>>,
    private val desktopUserRepositories: DesktopUserRepositories,
    private val desktopModeCompatPolicy: DesktopModeCompatPolicy,
    desktopState: DesktopState,
) {

    init {
        if (desktopState.canEnterDesktopMode) {
            shellInit.addInitCallback({ onInit() }, this)
        }
    }

    private fun onInit() {
        desksOrganizer.addOnDesktopTaskInfoChangedListener { taskInfo ->
            if (
                taskInfo.isFreeform &&
                    desktopModeCompatPolicy.isTopActivityExemptFromDesktopWindowing(taskInfo)
            ) {
                handleExemptionChange(taskInfo)
            }
        }
    }

    /** Triggered when a freeform task changes and becomes exempt. */
    fun handleExemptionChange(taskInfo: RunningTaskInfo) {
        // Only act if desktop mode is active
        if (!desktopUserRepositories.current.isAnyDeskActive(taskInfo.displayId)) {
            return
        }

        if (desktopModeCompatPolicy.isTransparentTask(taskInfo)) {
            // Transparent task will stay in desktop so set the top transparent task with the
            // active desk repository.
            val deskId = desktopUserRepositories.current.getActiveDeskId(taskInfo.displayId)
            deskId?.let {
                desktopUserRepositories.current.setTopTransparentFullscreenTaskData(it, taskInfo)
            }
        }

        // Move the exempt task back to fullscreen
        desktopTasksController.get().ifPresent {
            it.moveToFullscreen(taskInfo.taskId, DesktopModeTransitionSource.FULLSCREEN_EXEMPTION)
        }
    }
}

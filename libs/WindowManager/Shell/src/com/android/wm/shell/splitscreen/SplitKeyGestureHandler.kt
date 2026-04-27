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

package com.android.wm.shell.splitscreen

import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.hardware.input.InputManager
import android.hardware.input.InputManager.KeyGestureEventHandler
import android.hardware.input.KeyGestureEvent
import android.os.IBinder
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.multidesks.DesksController
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN
import com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT
import com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_TOP_OR_LEFT
import com.android.wm.shell.transition.FocusTransitionObserver
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

/** Handles key gesture events (keyboard shortcuts) for Split Screen. */
class SplitKeyGestureHandler(
    private val stageCoordinator: StageCoordinator,
    private val desktopTasksController: Optional<DesktopTasksController>,
    private val desksController: Optional<DesksController>,
    inputManager: InputManager,
    private val focusTransitionObserver: FocusTransitionObserver,
    private val taskOrganizer: ShellTaskOrganizer,
) : KeyGestureEventHandler {

    companion object {
        private const val TAG = "SplitKeyGestureHandler"
    }

    init {
        val supportedGestures =
            listOf(
                KeyGestureEvent.KEY_GESTURE_TYPE_SPLIT_SCREEN_NAVIGATION_LEFT,
                KeyGestureEvent.KEY_GESTURE_TYPE_SPLIT_SCREEN_NAVIGATION_RIGHT,
            )
        if (Flags.consolidateSplitKeyboardShortcutControllers()) {
            inputManager.registerKeyGestureEventHandler(supportedGestures, this)
        }
    }

    override fun handleKeyGestureEvent(event: KeyGestureEvent, focusedToken: IBinder?) {
        when (event.keyGestureType) {
            KeyGestureEvent.KEY_GESTURE_TYPE_SPLIT_SCREEN_NAVIGATION_LEFT -> {
                handleShortcutInternal(SPLIT_POSITION_TOP_OR_LEFT, event.displayId)
            }
            KeyGestureEvent.KEY_GESTURE_TYPE_SPLIT_SCREEN_NAVIGATION_RIGHT -> {
                handleShortcutInternal(SPLIT_POSITION_BOTTOM_OR_RIGHT, event.displayId)
            }
        }
    }

    private fun handleShortcutInternal(position: Int, displayId: Int) {
        val focusedTaskId = focusTransitionObserver.globallyFocusedTaskId
        // We explicitly pass in the userId below because it helps make testing
        // easier by avoiding needing to make full working mocks for DesktopTaskController.
        // Technically we could avoid and let it use ShellController.currentUserId
        val runningTaskInfo = taskOrganizer.getRunningTaskInfo(focusedTaskId)
        if (runningTaskInfo == null) {
            ProtoLog.w(
                WM_SHELL_SPLIT_SCREEN,
                "No running task for split keyboard " + "shortcut. Focused task: %d",
                focusedTaskId,
            )
            return
        }

        if (
            desksController.getOrNull()?.isAnyDeskActive(displayId, runningTaskInfo.userId) == true
        ) {
            desktopTasksController.ifPresent {
                it.enterSplit(
                    displayId,
                    runningTaskInfo.userId,
                    position == SPLIT_POSITION_TOP_OR_LEFT,
                )
            }
        } else {
            // Handle entering stage split from fullscreen
            if (stageCoordinator.isSplitScreenVisible) {
                ProtoLog.w(
                    WM_SHELL_SPLIT_SCREEN,
                    "Split screen is already visible, " + "ignoring split keyboard shortcut.",
                )
                return
            }
            if (runningTaskInfo.windowingMode != WINDOWING_MODE_FULLSCREEN) {
                ProtoLog.w(
                    WM_SHELL_SPLIT_SCREEN,
                    "Focused task is not fullscreen, " + "ignoring split keyboard shortcut.",
                )
                return
            }

            val taskBounds = runningTaskInfo.configuration.windowConfiguration.bounds
            stageCoordinator.requestEnterSplitSelect(
                runningTaskInfo,
                position,
                taskBounds,
                true /*startRecents*/,
                null, /*withRecentsWct*/
            )
        }
    }
}

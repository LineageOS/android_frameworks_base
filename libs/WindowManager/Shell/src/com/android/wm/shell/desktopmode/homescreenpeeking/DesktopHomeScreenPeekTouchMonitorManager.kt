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

package com.android.wm.shell.desktopmode.homescreenpeeking

import android.content.Context
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags.enableHomeScreenPeeking
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.ShellDesktopState
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.sysui.UserChangeListener
import java.util.concurrent.Executor

/**
 * Manages the lifecycle and placement of [DesktopHomeScreenPeekTouchMonitor] instances.
 *
 * This manager listens to display changes and desk state changes across all users to ensure that
 * touch interception is available on any display where desktop mode is active. It optimizes
 * resource usage by maintaining a single monitor per display and reparenting it between desks as
 * they are activated, rather than recreating the monitor's windowless window on every switch.
 */
class DesktopHomeScreenPeekTouchMonitorManager(
    private val displayController: DisplayController,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val touchMonitorFactory: DesktopHomeScreenPeekTouchMonitor.PeekTouchMonitorFactory,
    private val desktopUserRepositories: DesktopUserRepositories,
    private val mainExecutor: Executor,
    private val desktopState: ShellDesktopState,
    shellInit: ShellInit,
    private val shellController: ShellController,
) :
    DesktopRepository.DeskChangeListener,
    DisplayController.OnDisplaysChangedListener,
    UserChangeListener {
    private val mMonitorsByDisplay = mutableMapOf<Int, DesktopHomeScreenPeekTouchMonitor>()
    private var currentUserId: Int = INVALID_USER_ID

    init {
        if (enableHomeScreenPeeking() && desktopState.canEnterDesktopMode) {
            shellInit.addInitCallback(
                {
                    displayController.addDisplayWindowListener(this)
                    shellController.addUserChangeListener(this)
                    currentUserId = shellController.currentUserId
                    updateDeskRepositoryListeners(INVALID_USER_ID, currentUserId)
                },
                this,
            )
        }
    }

    override fun onDisplayAdded(displayId: Int) {
        if (!desktopState.isDesktopModeSupportedOnDisplay(displayId)) return
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "%s: onDisplayAdded for display ID: %d", TAG, displayId)
        if (mMonitorsByDisplay.containsKey(displayId)) return
        val parentLeash = rootTaskDisplayAreaOrganizer.getDisplayAreaLeash(displayId)
        if (parentLeash == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: No display area leash for display ID: %d",
                TAG,
                displayId,
            )
            return
        }
        val monitor = touchMonitorFactory.create(displayId)
        monitor.onInitialized(parentLeash)
        mMonitorsByDisplay[displayId] = monitor
    }

    override fun onDisplayRemoved(displayId: Int) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "%s: onDisplayRemoved for display ID: %d", TAG, displayId)
        mMonitorsByDisplay.remove(displayId)?.release()
    }

    override fun onActiveDeskChanged(displayId: Int, newActiveDeskId: Int, oldActiveDeskId: Int) {
        if (!desktopState.isDesktopModeSupportedOnDisplay(displayId)) return
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "%s: onActiveDeskChanged displayId=%d newDeskId=%d",
            TAG,
            displayId,
            newActiveDeskId,
        )
        val monitor = mMonitorsByDisplay[displayId]
        if (monitor == null) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "%s: No monitor for display ID: %d", TAG, displayId)
            return
        }
        if (newActiveDeskId == DesktopRepository.INVALID_DESK_ID) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: Invalid desk activated on display ID: %d",
                TAG,
                displayId,
            )
            return
        }
        monitor.setParentDesk(newActiveDeskId)
    }

    override fun onDeskAdded(displayId: Int, deskId: Int) {}

    override fun onDeskRemoved(displayId: Int, deskId: Int) {}

    override fun onCanCreateDesksChanged(canCreateDesks: Boolean) {}

    override fun onTaskAppearingInDesk(taskId: Int, displayId: Int, deskId: Int) {}

    override fun onUserChanged(newUserId: Int, userContext: Context) {
        val previousUserId = currentUserId
        currentUserId = newUserId
        updateDeskRepositoryListeners(previousUserId, newUserId)
    }

    /**
     * Updates the listeners for the previous and current user repositories.
     *
     * @param previousUserId The user id of the previous user, or -1 if this is the start-up user.
     * @param newUserId The user id of the current user.
     */
    private fun updateDeskRepositoryListeners(previousUserId: Int, newUserId: Int) {
        if (previousUserId == newUserId) return
        val currentUserRepository: DesktopRepository = desktopUserRepositories.getProfile(newUserId)
        if (previousUserId != INVALID_USER_ID) {
            desktopUserRepositories.getProfile(previousUserId).removeDeskChangeListener(this)
        }
        currentUserRepository.addDeskChangeListener(this, mainExecutor)
    }

    companion object {
        private const val TAG = "DesktopHomeScreenPeekTouchMonitorManager"
        private const val INVALID_USER_ID: Int = -1
    }
}

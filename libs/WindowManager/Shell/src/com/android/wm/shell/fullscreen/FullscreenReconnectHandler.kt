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

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.content.Context
import android.graphics.Rect
import android.os.IBinder
import android.util.ArrayMap
import android.view.Display.DEFAULT_DISPLAY
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.DisplayAreaInfo
import android.window.WindowContainerTransaction
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayController.OnDisplaysChangedListener
import com.android.wm.shell.desktopmode.desktopfirst.DesktopDisplayModeController
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.recents.RecentTasksController
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.sysui.KeyguardChangeListener
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.sysui.UserChangeListener
import com.android.wm.shell.transition.Transitions
import java.util.concurrent.CopyOnWriteArrayList
import java.util.Optional

/**
 * Handles restoring fullscreen tasks to external displays on reconnect for the current user by
 * storing all tasks on the display on disconnect, then referring against those tasks when the same
 * uniqueDisplayId display is connected. Events that can trigger a reconnect include adding a
 * display, changing a user, and unlocking the keyguard.
 */
class FullscreenReconnectHandler(
    private val keyguardManager: KeyguardManager,
    private val displayController: DisplayController,
    private val transitions: Transitions,
    private val shellTaskOrganizer: ShellTaskOrganizer,
    private val recentTasksController: RecentTasksController?,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val desktopState: DesktopState,
    private val splitScreenController: Optional<SplitScreenController>,
    private val shellController: ShellController,
    private val desktopDisplayModeController: Optional<DesktopDisplayModeController>,
    shellInit: ShellInit,
) :
    KeyguardChangeListener,
    UserChangeListener,
    OnDisplaysChangedListener,
    Transitions.TransitionObserver {
    // Mapping of display uniqueIds to displayId. Used to match a disconnected
    // displayId to its uniqueId since we will not be able to fetch it after disconnect.
    private val uniqueIdByDisplayId = mutableMapOf<Int, String>()

    private val preservedDisplaysByUser = ArrayMap<Int, PreservedDisplayRepository>()

    // Pending reconnect transitions mapped display being reconnected for that
    // particular transition. Used to inform listeners of when reconnect transitions are complete.
    @VisibleForTesting val pendingTransitionsToDisplayId = mutableMapOf<IBinder, Int>()

    private val rootTaskDisplayAreaListener =
        object : RootTaskDisplayAreaOrganizer.RootTaskDisplayAreaListener {
            override fun onDisplayAreaAppeared(displayAreaInfo: DisplayAreaInfo) {
                handlePotentialReconnect(
                    displayAreaInfo.displayId,
                    shellController.currentUserId,
                    "display area changed",
                )
            }
        }

    /** Listener interface for display reconnect events. */
    interface OnDisplayReconnectListener {
        /** Called when a display reconnect transition is requested to start. */
        fun onDisplayReconnectRequested(displayId: Int, wct: WindowContainerTransaction)

        /** Called when the above requested transition is executed. */
        fun onDisplayReconnectApplied(transition: IBinder, displayId: Int)

        /** Called when the above requested transition is aborted. */
        fun onDisplayReconnectAborted(displayId: Int)
    }

    private val onDisplayReconnectListeners = CopyOnWriteArrayList<OnDisplayReconnectListener>()

    /** Registers a listener that is interested in display reconnect events. */
    fun addOnDisplayReconnectListener(listener: OnDisplayReconnectListener) {
        onDisplayReconnectListeners.add(listener)
    }

    /** Remove a listener that was registered above. */
    fun removeOnDisplayReconnectListener(listener: OnDisplayReconnectListener) {
        onDisplayReconnectListeners.remove(listener)
    }

    init {
        shellInit.addInitCallback({ onInit() }, this)
    }

    private fun onInit() {
        displayController.addDisplayWindowListener(this)
        shellController.addKeyguardChangeListener(this)
        shellController.addUserChangeListener(this)
        transitions.registerObserver(this)
    }

    /**
     * Store a fullscreen task for a specific display and user on display disconnect; will be used
     * to restore a fullscreen task to a reconnected display with the same uniqueId.
     */
    fun preserveTask(taskId: Int, displayId: Int, userId: Int, isVisible: Boolean) {
        val uniqueDisplayId = uniqueIdByDisplayId[displayId] ?: return
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "preserveTask: taskId=%d, uniqueDisplayId=%s, userId=%d",
            taskId,
            uniqueDisplayId,
            userId,
        )
        val preservedDisplayRepository =
            preservedDisplaysByUser.getOrPut(userId) { PreservedDisplayRepository() }
        val preservedDisplay =
            preservedDisplayRepository.preservedDisplaysByUniqueId.getOrPut(uniqueDisplayId) {
                PreservedDisplay(uniqueDisplayId = uniqueDisplayId, tasks = mutableListOf())
            }
        preservedDisplay.tasks.add(taskId)
        if (isVisible) preservedDisplay.visibleTaskId = taskId
    }

    private fun handlePotentialReconnect(displayId: Int, userId: Int, reason: String) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "handlePotentialReconnect: displayId=%d, userId=%d, reason=%s",
            displayId,
            userId,
            reason,
        )
        // Reconnect is handled on keyguard unlock, so don't proceed if locked.
        if (keyguardManager.isKeyguardLocked) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "handlePotentialReconnect: Keyguard is locked; aborting.",
            )
            return
        }

       if (displayId == DEFAULT_DISPLAY) {
           ProtoLog.v(
               WM_SHELL_DESKTOP_MODE,
               "Reconnect on DEFAULT_DISPLAY not supported.",
           )
           return
       }
        val display = displayController.getDisplay(displayId) ?: return
        if (!display.canHostTasks()) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "handlePotentialReconnect: displayId=%d cannot host tasks; aborting.",
                displayId,
            )
            return
        }
        val uniqueDisplayId = display.uniqueId ?: return
        // To ensure one-time restoration, remove the preserved display data.
        val preservedDisplay =
            preservedDisplaysByUser[userId]?.preservedDisplaysByUniqueId?.remove(uniqueDisplayId)
        if (preservedDisplay == null) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "handlePotentialReconnect: No preserved display found for " +
                    "uniqueDisplayId=%s; aborting.",
                uniqueDisplayId,
            )
            return
        }

        // Check for the feature flag after confirming there's a display to restore.
        if (!Flags.enableDisplayDisconnectFullscreen()) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "handlePotentialReconnect: Reconnect not supported; aborting.",
            )
            return
        }

        val tasksToExclude = getRestoreIneligibleTasks().map { it.taskId }.toSet()
        preservedDisplay.tasks.removeIf { taskId -> taskId in tasksToExclude }
        if (preservedDisplay.tasks.isEmpty()) {
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "handlePotentialReconnect: No tasks to restore.")
            return
        }

        restoreDisplay(displayId = displayId, preservedDisplay = preservedDisplay)
    }

    private fun getRestoreIneligibleTasks(): List<ActivityManager.RunningTaskInfo> {
        // All tasks are eligible on extended display devices.
        if (desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)) {
            return listOf()
        }

        return shellTaskOrganizer.getRunningTasks(DEFAULT_DISPLAY).filter { taskInfo ->
            val isFocusedTask = taskInfo.isFocused
            val isVisibleTask = taskInfo.isVisible
            val isInSplitScreen =
                splitScreenController.isPresent &&
                    splitScreenController.get().isTaskInSplitScreen(taskInfo.taskId)
            // Exclude tasks that are currently active on the default display.
            isFocusedTask || (isVisibleTask && isInSplitScreen)
        }
    }

    private fun restoreDisplay(displayId: Int, preservedDisplay: PreservedDisplay) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "restoreDisplay: displayId=%d, preservedDisplay=%s",
            displayId,
            preservedDisplay,
        )
        val displayAreaInfo = rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(displayId) ?: return
        val wct = WindowContainerTransaction()
        onDisplayReconnectListeners.forEach { it.onDisplayReconnectRequested(displayId, wct) }
        val isReparentDisplayDesktopFirst =
            desktopDisplayModeController.orElse(null)?.isDisplayDesktopFirstOrPending(displayId)
                ?: false
        for (taskId in preservedDisplay.tasks) {
            val task =
                shellTaskOrganizer.getRunningTaskInfo(taskId)
                    ?: recentTasksController?.findTaskInBackground(taskId)
                    ?: continue
            val targetWindowingMode =
                if (isReparentDisplayDesktopFirst) {
                    WINDOWING_MODE_FULLSCREEN
                } else {
                    WINDOWING_MODE_UNDEFINED
                }
            wct.setWindowingMode(task.token, targetWindowingMode)
            wct.setBounds(task.token, Rect())
            wct.reparent(
                task.token,
                displayAreaInfo.token,
                /* onTop= */ preservedDisplay.visibleTaskId == taskId,
            )
        }
        val transition = transitions.startTransition(TRANSIT_CHANGE, wct, null)
        pendingTransitionsToDisplayId[transition] = displayId
    }

    override fun onTransitionFinished(transition: IBinder, aborted: Boolean) {
        val displayId = pendingTransitionsToDisplayId.remove(transition) ?: return
        onDisplayReconnectListeners.forEach {
            if (aborted) {
                it.onDisplayReconnectAborted(displayId)
            } else {
                it.onDisplayReconnectApplied(transition, displayId)
            }
        }
    }

    override fun onTransitionMerged(merged: IBinder, playing: IBinder) {
        val displayId = pendingTransitionsToDisplayId.remove(merged) ?: return
        onDisplayReconnectListeners.forEach { it.onDisplayReconnectApplied(merged, displayId) }
    }

    override fun onKeyguardVisibilityChanged(
        visible: Boolean,
        occluded: Boolean,
        animatingDismiss: Boolean,
    ) {
        if (visible) return
        val displaysByUniqueId = displayController.allDisplaysByUniqueId ?: return
        for (displayIdByUniqueId in displaysByUniqueId) {
            handlePotentialReconnect(
                displayIdByUniqueId.value,
                shellController.currentUserId,
                "keyguard unlocked.",
            )
        }
    }

    override fun onUserChanged(newUserId: Int, userContext: Context) {
        val displayIds = displayController.allDisplaysByUniqueId?.values ?: return
        for (displayId in displayIds) {
            handlePotentialReconnect(displayId, newUserId, "user changed")
        }
    }

    override fun onDisplayAdded(displayId: Int) {
        rootTaskDisplayAreaOrganizer.registerListener(displayId, rootTaskDisplayAreaListener)
        displayController.getDisplay(displayId)?.uniqueId?.let { uniqueId ->
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "onDisplayAdded: displayId=%d, uniqueId=%s",
                displayId,
                uniqueId,
            )
            uniqueIdByDisplayId[displayId] = uniqueId
        }
    }

    override fun onDisplayRemoved(displayId: Int) {
        val uniqueId = uniqueIdByDisplayId.remove(displayId)
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "onDisplayRemoved: displayId=%d, uniqueId=%s",
            displayId,
            uniqueId,
        )
    }

    private data class PreservedDisplay(
        val uniqueDisplayId: String,
        val tasks: MutableList<Int>,
        var visibleTaskId: Int? = null,
    )

    private data class PreservedDisplayRepository(
        val preservedDisplaysByUniqueId: MutableMap<String, PreservedDisplay> = mutableMapOf()
    )

    private companion object {
        private const val TAG = "FullscreenReconnectHandler"
    }
}

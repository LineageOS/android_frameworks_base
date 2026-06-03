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

package com.android.wm.shell.desktopmode.multidesks

import android.view.Display.DEFAULT_DISPLAY
import android.window.DesktopExperienceFlags.ENABLE_PER_DISPLAY_DESKTOP_WALLPAPER_ACTIVITY
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.desktopfirst.isDisplayDesktopFirst
import com.android.wm.shell.protolog.ShellProtoLogGroup
import com.android.wm.shell.shared.desktopmode.DesktopState

/**
 * Represents the possible actions to take on an active desk when there is a trigger event that
 * may cause the desk to be exited (e.g. a task is closed, a desk is removed, etc).
 */
enum class DeskExitAction {
    /** Do not exit; keep the desk active and empty. */
    KEEP_ACTIVE_AND_EMPTY,
    /** Deactivate the desk, but keep it in the background. */
    DEACTIVATE,
    /** Deactivate and remove the desk completely. */
    DEACTIVATE_AND_REMOVE,
}

/** Returns [true] if the [DeskExitAction] is a deactivation action. */
fun DeskExitAction.isDeactivationAction(): Boolean {
    return when (this) {
        DeskExitAction.KEEP_ACTIVE_AND_EMPTY -> false
        DeskExitAction.DEACTIVATE,
        DeskExitAction.DEACTIVATE_AND_REMOVE -> true
    }
}

/**
 * Encapsulates the decision-making policy for exiting/cleaning up a desk when there is a trigger
 * event that may cause the desk to be exited (e.g. a task is closed, a desk is removed, etc).
 */
class DeskExitPolicy(
    private val desktopState: DesktopState,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val userRepositories: DesktopUserRepositories,
) {
    /**
     * Calculates the exit action for the given desk, assuming the desk is currently active.
     *
     * This is used for the specific case of the Recents finishing and without the intent to return
     * to the active desk, which should always result in the desk being deactivated, but not
     * removed.
     */
    fun getDeskExitActionForRecentsFinish(deskId: Int): DeskExitAction {
        val action = DeskExitAction.DEACTIVATE
        ProtoLog.d(
            ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE,
            "%s: trigger=RecentsFinish, deskId=%d, action=%s",
            TAG,
            deskId,
            action,
        )
        return action
    }

    /**
     * Calculates the exit action for the given desk, assuming the desk is currently active.
     *
     * This is used for the specific case of a split display move, where a split task is moved from
     * one display to another where [deskId] is currently active.
     */
    fun getDeskExitActionForSplitDisplayMove(deskId: Int): DeskExitAction {
        val action = DeskExitAction.DEACTIVATE
        ProtoLog.d(
            ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE,
            "%s: trigger=SplitDisplayMove, action=%s",
            TAG,
            action,
        )
        return action
    }

    /**
     * Calculates the exit action for the given desk, assuming the desk is currently active.
     *
     * This is used for the specific case of launching the home app in the same display as the
     * active desk, which should always result in the desk being deactivated, but not removed.
     */
    fun getDeskExitActionForHomeLaunch(deskId: Int): DeskExitAction {
        // TODO: b/393978539 - desktop-first displays may need to keep the desk active.
        val action = DeskExitAction.DEACTIVATE
        ProtoLog.d(
            ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE,
            "%s: trigger=HomeLaunch, action=%s",
            TAG,
            action,
        )
        return action
    }

     /**
     * Calculates the exit action for the [triggerTaskId]'s desk, assuming the task is being
     * removed from its desk for any reason (e.g. closed, moved to fullscreen, etc) and assuming
     * the desk is currently active.
     *
     * The calculation takes into account several factors, but the main driver is whether the task
     * was the last task in its desk, which is usually the starting point for whether the desk
     * should be exited (if it is becoming empty) or not (if it has other tasks in it).
     *
     * When [forceExitDesktop] is [true], the desk will always be exited without regardless of
     * "last task in desk" status. This is used for case such as changing a desk's task mode to
     * fullscreen, which should always result in a desk exit regardless of the number of tasks in
     * the desk.
     *
     * When [forceRemoveDesk] is [true], the desk will always be exited and removed. This is used
     * for cases such as when the user explicitly removes a desk from the Overview UI.
     */
    fun getDeskExitAction(
        triggerTaskId: Int?,
        deskId: Int?,
        displayId: Int,
        userId: Int,
        triggerSite: String,
        forceExitDesktop: Boolean = false,
        forceRemoveDesk: Boolean = false,
        forceKeepDesk: Boolean = false,
    ): DeskExitAction {
        if (forceRemoveDesk) {
            ProtoLog.d(
                ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE,
                "%s: trigger=%s, action=%s, force-remove-desk",
                TAG,
                triggerSite,
                DeskExitAction.DEACTIVATE_AND_REMOVE,
            )
            return DeskExitAction.DEACTIVATE_AND_REMOVE
        }
        if (forceKeepDesk) {
            ProtoLog.d(
                ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE,
                "%s: trigger=%s, action=%s, force-keep-desk",
                TAG,
                triggerSite,
                DeskExitAction.KEEP_ACTIVE_AND_EMPTY,
            )
            return DeskExitAction.KEEP_ACTIVE_AND_EMPTY
        }

        val isLastTask =
            triggerTaskId?.let { isOnlyVisibleNonClosingTask(it, deskId, displayId, userId) }
            ?: false

        // Check whether the desk should be exited at all vs kept active.
        val shouldExit = when {
            forceExitDesktop -> true
            // If the task is not the last task in its desk, we should not exit the desk.
            // This is true for both primary and secondary displays.
            !isLastTask -> false
            // Keep empty desk active in desktop first displays when showing home behind desktop.
            Flags.keepEmptyDeskActiveInDesktopFirstShowingHome() &&
                    rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(displayId) &&
                    desktopState.shouldShowHomeBehindDesktop(displayId) -> false
            // If the task is the last task in its desk, we should exit the desk on the primary
            // display, but not on secondary displays. It is preferable to stay in an empty desk
            // than in the secondary home launcher that has no workspace and looks like an empty
            // desk but won't behave like one. See b/448829063.
            else -> displayId == DEFAULT_DISPLAY
        }

        if (!shouldExit) {
            // Don't want to exit the desk, so keep it active and empty.
            ProtoLog.d(
                ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE,
                "%s: trigger=%s, action=%s, forceExitDesktop=%b isLastTask=%b displayId=%d",
                TAG,
                triggerSite,
                DeskExitAction.KEEP_ACTIVE_AND_EMPTY,
                forceExitDesktop,
                isLastTask,
                displayId,
            )
            return DeskExitAction.KEEP_ACTIVE_AND_EMPTY
        }

        // Now that exiting is decided, determine whether to just deactivate or deactivate and
        // remove the desk.
        val action = if (shouldRemoveDesk(forceRemoveDesk, triggerTaskId, deskId, displayId, userId)) {
                DeskExitAction.DEACTIVATE_AND_REMOVE
            } else {
                DeskExitAction.DEACTIVATE
            }
        ProtoLog.d(
            ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE,
            "%s: trigger=%s, action=%s",
            TAG,
            triggerSite,
            action,
        )
        return action
    }

    /**
     * Determines whether a desk that is being exited should be removed (as opposed to just
     * deactivated).
     *
     * When [forceRemoveDesk] is [true], the desk will always be removed. This is used for cases
     * such as when the user explicitly removes a desk from the Overview UI.
     */
    private fun shouldRemoveDesk(
        forceRemoveDesk: Boolean,
        triggerTaskId: Int?,
        deskId: Int?,
        displayId: Int,
        userId: Int,
    ): Boolean {
        if (forceRemoveDesk) {
            return true
        }
        val isLastTaskInDesk =
            if (triggerTaskId != null && deskId != null) {
                userRepositories.getProfile(userId).isOnlyTaskInDesk(triggerTaskId, deskId)
            } else {
                false
            }
        // There is no force-removal, so the heuristic is just to remove the desk if it is in a
        // touch-first display. See b/409122620.
        // Note: the check for |isLastTaskInDesk| is not redundant despite the similar check in
        // [getDeskExitAction] for two cases:
        //   1) When [getDeskExitAction] is called with [forceExitDesktop=true], the desk should be
        // exited regardless of whether the task is the last task in its desk, but whether it
        // should be removed depends on this last task check. For example, going to fullscreen from
        // a desk with multiple tasks should deactivate but not remove the desk.
        //   2) When [getDeskExitAction] is bypassed and [shouldRemoveDesk] is called directly,
        // which for now should only be temporary until all exit cases are migrated to use
        // [getDeskExitAction].
        return isLastTaskInDesk && !rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(displayId)
    }

    private fun isOnlyVisibleNonClosingTask(
        taskId: Int,
        deskId: Int?,
        displayId: Int,
        userId: Int,
    ): Boolean {
        // TODO: can this be migrated to [DesktopTaskRepository.isOnlyTaskInDesk] instead? Does
        // visibility and non-closing state matter for this?
        val repository = userRepositories.getProfile(userId)
        return if (ENABLE_PER_DISPLAY_DESKTOP_WALLPAPER_ACTIVITY.isTrue) {
            if (deskId == null) {
                repository.isOnlyVisibleNonClosingTask(taskId, displayId)
            } else {
                repository.isOnlyVisibleNonClosingTaskInDesk(taskId, deskId, displayId)
            }
        } else {
            repository.isOnlyVisibleNonClosingTask(taskId)
        }
    }

    companion object {
        private val TAG = "DeskExitPolicy"
    }
}

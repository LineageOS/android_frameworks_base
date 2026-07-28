/*
 * Copyright (C) 2022 The Android Open Source Project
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

@file:OptIn(InternalNoteTaskApi::class)

package com.android.systemui.notetask

import android.app.ActivityManager
import android.app.ActivityManager.MOVE_TASK_NO_USER_ACTION
import android.app.ActivityTaskManager
import android.app.KeyguardManager
import android.app.TaskInfo
import android.app.admin.DevicePolicyManager
import android.app.role.OnRoleHoldersChangedListener
import android.app.role.RoleManager
import android.app.role.RoleManager.ROLE_NOTES
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import com.android.app.tracing.TraceUtils.trace
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.systemui.Flags
import com.android.systemui.Flags.launchDefaultNotesAppInActivity
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.devicepolicy.areKeyguardShortcutsDisabled
import com.android.systemui.log.DebugLogger.debugLog
import com.android.systemui.notetask.NoteTaskEntryPoint.KEYBOARD_SHORTCUT
import com.android.systemui.notetask.NoteTaskEntryPoint.TAIL_BUTTON
import com.android.systemui.notetask.NoteTaskRoleManagerExt.createNoteShortcutInfoAsUser
import com.android.systemui.notetask.NoteTaskRoleManagerExt.getDefaultRoleHolderAsUser
import com.android.systemui.notetask.shortcut.CreateNoteTaskShortcutActivity
import com.android.systemui.res.R
import com.android.systemui.settings.UserTracker
import com.android.systemui.shared.system.ActivityManagerKt.isInForeground
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.Bubbles.BubbleExpandListener
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext

/**
 * Entry point for creating and managing note.
 *
 * The controller decides how a note is launched based in the device state: locked or unlocked.
 *
 * Currently, we only support a single task per time.
 */
@SysUISingleton
class NoteTaskController
@Inject
constructor(
    private val context: Context,
    private val roleManager: RoleManager,
    private val shortcutManager: ShortcutManager,
    private val noteTaskInfoResolver: NoteTaskInfoResolver,
    private val eventLogger: NoteTaskEventLogger,
    private val noteTaskBubblesController: NoteTaskBubblesController,
    private val userManager: UserManager,
    private val keyguardManager: KeyguardManager,
    private val activityManager: ActivityManager,
    @NoteTaskEnabledKey private val isEnabled: Boolean,
    private val devicePolicyManager: DevicePolicyManager,
    private val userTracker: UserTracker,
    private val lockscreenNoteTakingAvailability: LockscreenNoteTakingAvailability,
    private val userResolver: NoteTaskUserResolver,
    @Application private val applicationScope: CoroutineScope,
    @Background private val bgCoroutineContext: CoroutineContext,
    private val activityTaskManager: ActivityTaskManager,
) {

    @VisibleForTesting val infoReference = AtomicReference<NoteTaskInfo?>()

    /** @see BubbleExpandListener */
    fun onBubbleExpandChanged(isExpanding: Boolean, key: String?) {
        trace("$TAG#onBubbleExpandChanged") {
            if (!isEnabled) return@trace

            val info = infoReference.getAndSet(null) ?: return@trace

            if (key != Bubble.getNoteBubbleKeyForApp(info.packageName, info.user)) return@trace

            // Safe guard mechanism, this callback should only be called for app bubbles.
            if (info.launchMode !is NoteTaskLaunchMode.AppBubble) return@trace

            if (isExpanding) {
                debugLog { "onBubbleExpandChanged - expanding: $info" }
                eventLogger.logNoteTaskOpened(info)
            } else {
                debugLog { "onBubbleExpandChanged - collapsing: $info" }
                eventLogger.logNoteTaskClosed(info)
            }
        }
    }

    /** Starts the notes role setting. */
    fun startNotesRoleSetting(activityContext: Context, entryPoint: NoteTaskEntryPoint?) {
        applicationScope.launch("$TAG#startNotesRoleSetting") {
            val user =
                if (entryPoint == null) {
                    userTracker.userHandle
                } else {
                    userResolver.getUserForHandlingNoteTaking(entryPoint)
                }
            activityContext.startActivityAsUser(createNotesRoleHolderSettingsIntent(), user)
        }
    }

    /**
     * Shows a note task. How the task is shown will depend on when the method is invoked.
     *
     * If the keyguard is locked, notes will open as a full screen experience. A locked device has
     * no contextual information which let us use the whole screen space available.
     *
     * If the keyguard is unlocked, notes will open as a bubble OR it will be collapsed if the notes
     * bubble is already opened.
     *
     * That will let users open other apps in full screen, and take contextual notes.
     */
    fun showNoteTask(entryPoint: NoteTaskEntryPoint) {
        if (!isEnabled) return

        applicationScope.launch("$TAG#showNoteTask") {
            val user = userResolver.getUserForHandlingNoteTaking(entryPoint)
            awaitShowNoteTaskAsUser(entryPoint, user)
        }
    }

    /** A variant of [showNoteTask] which launches note task in the given [user]. */
    fun showNoteTaskAsUser(entryPoint: NoteTaskEntryPoint, user: UserHandle) {
        if (!isEnabled) return

        applicationScope.launch("$TAG#showNoteTaskAsUser") {
            awaitShowNoteTaskAsUser(entryPoint, user)
        }
    }

    private suspend fun awaitShowNoteTaskAsUser(entryPoint: NoteTaskEntryPoint, user: UserHandle) {
        if (!isEnabled) return

        if (!noteTaskBubblesController.areBubblesAvailable()) {
            debugLog { "Bubbles not available in the system user SysUI instance" }
            return
        }

        // TODO(b/249954038): We should handle direct boot (isUserUnlocked). For now, we do nothing.
        if (!userManager.isUserUnlocked) return

        val isKeyguardLocked = keyguardManager.isKeyguardLocked
        if (isKeyguardLocked) {
            val isLockscreenNoteTakingDisabled =
                !lockscreenNoteTakingAvailability.isLockscreenNoteTakingEnabled()
            // KeyguardQuickAffordanceInteractor blocks the quick affordance from showing in the
            // keyguard if it is not allowed by the admin policy. Here we block any other way to
            // show note task when the screen is locked.
            val areKeyguardShortcutsDisabled =
                devicePolicyManager.areKeyguardShortcutsDisabled(userId = user.identifier)
            if (isLockscreenNoteTakingDisabled || areKeyguardShortcutsDisabled) {
                debugLog { "Note taking is disabled on lock screen." }
                return
            }
        }
        val info = noteTaskInfoResolver.resolveInfo(entryPoint, isKeyguardLocked, user)
        if (info == null) {
            debugLog { "Default notes app isn't set" }
            showNoDefaultNotesAppToast()
            return
        }

        infoReference.set(info)

        try {
            // TODO(b/266686199): We should handle when app not available. For now, we log.
            debugLog { "onShowNoteTask - start: $info on user#${user.identifier}" }
            val useStylusMode =
                when {
                    info.entryPoint == TAIL_BUTTON -> true
                    info.entryPoint == KEYBOARD_SHORTCUT -> false
                    else ->
                        context.resources.getInteger(R.integer.config_preferredNotesMode) ==
                            PREFERRED_NOTES_MODE_STYLUS
                }
            when (info.launchMode) {
                is NoteTaskLaunchMode.AppBubble -> {
                    val intent = createNoteTaskIntent(info, useStylusMode)
                    val icon =
                        Icon.createWithResource(context, R.drawable.ic_note_task_shortcut_widget)
                    noteTaskBubblesController.showOrHideNoteBubble(
                        intent,
                        user,
                        icon,
                        info.launchMode.bubbleExpandBehavior,
                    )

                    // App bubble logging happens on `onBubbleExpandChanged`.
                    debugLog { "onShowNoteTask - opened as app bubble: $info" }
                }

                is NoteTaskLaunchMode.Activity -> {
                    if (launchDefaultNotesAppInActivity()) {
                        startNoteTaskActivity(user, info, useStylusMode)
                    } else {
                        if (
                            info.isKeyguardLocked &&
                                activityManager.isInForeground(info.packageName)
                        ) {
                            // Force note task into background by calling home.
                            val intent = createHomeIntent()
                            context.startActivityAsUser(intent, user)
                            eventLogger.logNoteTaskClosed(info)
                            debugLog { "onShowNoteTask - closed as activity: $info" }
                        } else {
                            val intent = createNoteTaskIntent(info, useStylusMode)
                            context.startActivityAsUser(intent, user)
                            eventLogger.logNoteTaskOpened(info)
                            debugLog { "onShowNoteTask - opened as activity: $info" }
                        }
                    }
                }
            }
            debugLog { "onShowNoteTask - success: $info" }
        } catch (e: ActivityNotFoundException) {
            debugLog { "onShowNoteTask - failed: $info" }
        }
        debugLog { "onShowNoteTask - completed: $info" }
    }

    /**
     * Starts the note-taking activity.
     *
     * If the keyguard is locked, this will either launch a new task or close the existing notes
     * activity if it's already in the foreground by removing the task.
     *
     * If the keyguard is unlocked, this will reorder the existing note-taking task to the
     * foreground if one is already running, rather than starting a new instance.
     *
     * @param user The user handle in which the activity should be launched.
     * @param info The note task info resolving context.
     * @param useStylusMode Whether the stylus-specific mode should be enabled.
     */
    private fun startNoteTaskActivity(
        user: UserHandle,
        info: NoteTaskInfo,
        useStylusMode: Boolean,
    ) {
        fun startNoteTaskInNewTask() {
            val intent = createNoteTaskIntent(info, useStylusMode)
            context.startActivityAsUser(intent, user)
            eventLogger.logNoteTaskOpened(info)
            debugLog { "onShowNoteTask - opened as activity: $info" }
        }
        if (info.isKeyguardLocked) {
            if (isNoteTaskInForeground(info.packageName)) {
                val existingTask = getFirstRunningNoteTask(info.packageName)
                if (existingTask != null) {
                    // Dismiss/close only the note-taking task
                    activityTaskManager.removeTask(existingTask.taskId)
                    eventLogger.logNoteTaskClosed(info)
                    debugLog { "onShowNoteTask - closed as activity: $info" }
                }
            } else {
                startNoteTaskInNewTask()
            }
        } else {
            val existingTask = getFirstRunningNoteTask(info.packageName)
            if (existingTask != null) {
                activityManager.moveTaskToFront(existingTask.taskId, MOVE_TASK_NO_USER_ACTION)
                debugLog { "onShowNoteTask - reorder activity: $info" }
            } else {
                startNoteTaskInNewTask()
            }
        }
    }

    @VisibleForTesting
    fun showNoDefaultNotesAppToast() {
        Toast.makeText(context, R.string.set_default_notes_app_toast_content, Toast.LENGTH_SHORT)
            .show()
    }

    /**
     * Set `android:enabled` property in the `AndroidManifest` associated with the Shortcut
     * component to [value].
     *
     * If the shortcut entry `android:enabled` is set to `true`, the shortcut will be visible in the
     * Widget Picker to all users.
     */
    fun setNoteTaskShortcutEnabled(value: Boolean, user: UserHandle) {
        trace("$TAG#setNoteTaskShortcutEnabled") {
            if (!userManager.isUserUnlocked(user)) {
                debugLog { "setNoteTaskShortcutEnabled call but user locked: user=$user" }
                return@trace
            }

            val componentName = ComponentName(context, CreateNoteTaskShortcutActivity::class.java)

            val enabledState =
                if (value) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }

            val userContext = context.createContextAsUser(user, /* flags= */ 0)

            userContext.packageManager.setComponentEnabledSetting(
                componentName,
                enabledState,
                PackageManager.DONT_KILL_APP,
            )

            debugLog { "setNoteTaskShortcutEnabled for user $user- completed: $enabledState" }
        }
    }

    /**
     * Set `android:enabled` property in the `AndroidManifest` associated with
     * [NoteTaskSetConsentActivity] component to [value].
     */
    suspend fun setNoteTaskSetConsentActivityEnabled(
        user: UserHandle,
        hasNotesRoleHolder: Boolean,
    ) {
        if (!userManager.isUserUnlocked(user)) {
            debugLog { "setNoteTaskSetConsentActivityEnabled call but user locked: user=$user" }
            return
        }

        val componentName = ComponentName(context, NoteTaskSetConsentActivity::class.java)

        val enabledState =
            if (Flags.enabledNotesLockscreenConsentFlow() && hasNotesRoleHolder) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }

        val userContext = context.createContextAsUser(user, /* flags= */ 0)

        userContext.packageManager.setComponentEnabledSetting(
            componentName,
            enabledState,
            PackageManager.DONT_KILL_APP,
        )

        debugLog { "setNoteTaskSetConsentActivityEnabled for user $user- completed: $enabledState" }
    }

    /**
     * Like [updateNoteTaskAsUser] but automatically apply to the current user and all its work
     * profiles.
     *
     * @see updateNoteTaskAsUser
     * @see UserTracker.userHandle
     * @see UserTracker.userProfiles
     */
    fun updateNoteTaskForCurrentUserAndManagedProfiles() {
        trace("$TAG#updateNoteTaskForCurrentUserAndManagedProfiles") {
            updateNoteTaskAsUser(userTracker.userHandle)
            for (profile in userTracker.userProfiles) {
                if (userManager.isManagedProfile(profile.id)) {
                    updateNoteTaskAsUser(profile.userHandle)
                }
            }
        }
    }

    /**
     * Updates all [NoteTaskController] related information, including but not exclusively the
     * widget shortcut created by the [user] - by default it will use the current user.
     *
     * If the user is not current user, the update will be dispatched to run in that user's process.
     *
     * Keep in mind the shortcut API has a
     * [rate limiting](https://developer.android.com/develop/ui/views/launch/shortcuts/managing-shortcuts#rate-limiting)
     * and may not be updated in real-time. To reduce the chance of stale shortcuts, we run the
     * function during System UI initialization.
     */
    fun updateNoteTaskAsUser(user: UserHandle) {
        trace("$TAG#updateNoteTaskAsUser") {
            if (!userManager.isUserUnlocked(user)) {
                debugLog { "updateNoteTaskAsUser call but user locked: user=$user" }
                return@trace
            }

            // When switched to a secondary user, the sysUI is still running in the main user, we
            // will need to update the shortcut in the secondary user.
            if (user == getCurrentRunningUser()) {
                launchUpdateNoteTaskAsUser(user)
            } else {
                applicationScope.launch("$TAG#updateNoteTaskAsUser", bgCoroutineContext) {
                    // TODO(b/278729185): Replace fire and forget service with a bounded service.
                    val intent = NoteTaskControllerUpdateService.createIntent(context)
                    try {
                        // If the user is stopped or locked before 'startServiceAsUser' kicks in, or
                        // if background start restrictions apply during user transitions, catch
                        // exceptions to prevent unhandled coroutine exceptions from crashing
                        // SystemUI.
                        context.startServiceAsUser(intent, user)
                    } catch (e: Exception) {
                        debugLog(error = e) { "Unable to start 'NoteTaskControllerUpdateService'." }
                    }
                }
            }
        }
    }

    @InternalNoteTaskApi
    suspend fun updateNoteTaskAsUserInternal(user: UserHandle): Unit =
        withContext(bgCoroutineContext) {
            try {
                if (!userManager.isUserUnlocked(user)) {
                    debugLog { "updateNoteTaskAsUserInternal call but user locked: user=$user" }
                    return@withContext
                }

                val packageName = roleManager.getDefaultRoleHolderAsUser(ROLE_NOTES, user)
                val hasNotesRoleHolder = isEnabled && !packageName.isNullOrEmpty()

                setNoteTaskShortcutEnabled(hasNotesRoleHolder, user)
                setNoteTaskSetConsentActivityEnabled(user, hasNotesRoleHolder)

                if (hasNotesRoleHolder) {
                    shortcutManager.enableShortcuts(listOf(SHORTCUT_ID))
                    val updatedShortcut = roleManager.createNoteShortcutInfoAsUser(context, user)
                    shortcutManager.updateShortcuts(listOf(updatedShortcut))
                } else {
                    shortcutManager.disableShortcuts(listOf(SHORTCUT_ID))
                }
            } catch (e: Exception) {
                // Catch Exception so transient race conditions during user transitions (e.g.
                // IllegalStateException if the user becomes locked or stopped after the unlock
                // check) do not crash the coroutine and process.
                debugLog(error = e) { "Failed to update note task shortcuts for user $user" }
            }
        }

    @InternalNoteTaskApi
    fun launchUpdateNoteTaskAsUser(user: UserHandle): Job =
        applicationScope.launch("$TAG#launchUpdateNoteTaskAsUser", bgCoroutineContext) {
            updateNoteTaskAsUserInternal(user)
        }

    /** @see OnRoleHoldersChangedListener */
    fun onRoleHoldersChanged(roleName: String, user: UserHandle) {
        if (roleName != ROLE_NOTES) return

        updateNoteTaskAsUser(user)
    }

    /**
     * Checks whether the note-taking activity for the given [packageName] is currently in the
     * foreground and visible.
     *
     * @param packageName The target package name of the note-taking app.
     * @return `true` if a valid note-taking activity is visible in the foreground; `false`
     *   otherwise.
     */
    private fun isNoteTaskInForeground(packageName: String): Boolean {
        val tasks: List<ActivityManager.RunningTaskInfo> = activityManager.getRunningTasks(1)

        if (tasks.isEmpty()) {
            return false
        }

        return packageName == tasks[0].topActivity?.packageName && tasks[0].isVisible
    }

    /**
     * Resolves the first currently running task containing a note-taking activity belonging to the
     * given [packageName].
     *
     * @param packageName The target package name of the note-taking app.
     * @return The [TaskInfo] of the running note-taking task if one exists; `null` otherwise.
     */
    private fun getFirstRunningNoteTask(packageName: String): TaskInfo? {
        val runningTasks = activityManager.getRunningTasks(Integer.MAX_VALUE)
        return runningTasks.firstOrNull { task -> task?.topActivity?.packageName == packageName }
    }

    // Returns the [UserHandle] that this class is running on.
    @VisibleForTesting internal fun getCurrentRunningUser(): UserHandle = Process.myUserHandle()

    companion object {
        val TAG = NoteTaskController::class.simpleName.orEmpty()

        const val SHORTCUT_ID = "note_task_shortcut_id"

        /**
         * Shortcut extra which can point to a package name and can be used to indicate an alternate
         * badge info. Launcher only reads this if the shortcut comes from a system app.
         *
         * Duplicated from [com.android.launcher3.icons.IconCache].
         *
         * @see com.android.launcher3.icons.IconCache.EXTRA_SHORTCUT_BADGE_OVERRIDE_PACKAGE
         */
        const val EXTRA_SHORTCUT_BADGE_OVERRIDE_PACKAGE = "extra_shortcut_badge_override_package"

        const val PREFERRED_NOTES_MODE_STYLUS = 1

        /** Returns notes role holder settings intent. */
        fun createNotesRoleHolderSettingsIntent() =
            Intent(Intent.ACTION_MANAGE_DEFAULT_APP).putExtra(Intent.EXTRA_ROLE_NAME, ROLE_NOTES)
    }
}

/** Creates an [Intent] for [ROLE_NOTES]. */
private fun createNoteTaskIntent(info: NoteTaskInfo, useStylusMode: Boolean): Intent =
    Intent(Intent.ACTION_CREATE_NOTE).apply {
        setPackage(info.packageName)

        // EXTRA_USE_STYLUS_MODE does not mean a stylus is in-use, but a stylus entrypoint
        // was used to start the note task.
        putExtra(Intent.EXTRA_USE_STYLUS_MODE, useStylusMode)

        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // We should ensure the note experience can be opened both as a full screen (lockscreen)
        // and inside the app bubble (contextual). These additional flags will do that.
        if (info.launchMode == NoteTaskLaunchMode.Activity) {
            addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        }
    }

/** Creates an [Intent] which forces the current app to background by calling home. */
private fun createHomeIntent(): Intent =
    Intent(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_HOME)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }

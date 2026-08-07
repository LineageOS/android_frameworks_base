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

import android.app.ActivityManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.IBinder
import android.view.Display.DEFAULT_DISPLAY
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import android.window.WindowContainerTransaction
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.TaskStackListenerCallback
import com.android.wm.shell.common.TaskStackListenerImpl
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.ShellDesktopState
import com.android.wm.shell.desktopmode.desktopwallpaperactivity.DesktopWallpaperActivityTokenProvider
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.R as sharedR
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit

/**
 * Controls peeking of task windows to show the home screen in Desktop Mode.
 *
 * Home Screen Peeking allows users to temporarily shift all visible desktop tasks to the edges of
 * the screen, revealing the underlying Home Screen (Launcher). This class manages the lifecycle of
 * a peek operation, including peek state (e.g., isPeeking), calculating the destination bounds for
 * tasks, and coordinating with the [DesktopHomeScreenPeekTransitionHandler] to perform the
 * animations.
 *
 * When a peek is triggered, tasks are shifted either to the left or right edge of the screen
 * depending on whether their center point is left or right of the screen's center point. A small
 * portion of the task remains visible on screen to indicate the tasks are still active and can be
 * restored (unpeeked).
 */
class DesktopHomeScreenPeekController(
    private val context: Context,
    private val desktopHomeScreenPeekState: DesktopHomeScreenPeekState,
    private val peekTransitionHandler: DesktopHomeScreenPeekTransitionHandler,
    private val displayController: DisplayController,
    private val shellController: ShellController,
    private val userRepositories: DesktopUserRepositories,
    private val shellTaskOrganizer: ShellTaskOrganizer,
    private val desktopState: ShellDesktopState,
    private val desktopWallpaperActivityTokenProvider: DesktopWallpaperActivityTokenProvider,
    private val taskStackListener: TaskStackListenerImpl,
    private val desksOrganizer: DesksOrganizer,
    shellInit: ShellInit,
) {
    private val peekAmount =
        context.resources.getDimensionPixelSize(
            sharedR.dimen.desktop_home_screen_peeking_visible_peek_amount
        )

    private val accessibilityManager =
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager

    private val multiDisplayEnabled =
        context.resources.getBoolean(R.bool.config_desktopHomeScreenPeekMultiDisplay)

    init {
        if (desktopState.canEnterDesktopMode) {
            shellInit.addInitCallback({ onInit() }, this)
        }
    }

    private fun onInit() {
        // Listen for activity restart attempts while peeking. When the peeked app is the top app,
        // and it attempts to relaunch, no transition is requested, so we must listen for task
        // stack changes to determine if we should unpeek instead.
        taskStackListener.addListener(
            object : TaskStackListenerCallback {
                override fun onActivityRestartAttempt(
                    task: ActivityManager.RunningTaskInfo,
                    homeTaskVisible: Boolean,
                    clearedTask: Boolean,
                    wasVisible: Boolean,
                ) {
                    val deskId =
                        desksOrganizer.getDeskIdFromTaskInfo(task)
                            ?: getActiveDeskId(task.displayId)
                            ?: return
                    if (desktopHomeScreenPeekState.isTaskPeeked(deskId, task.taskId)) {
                        ProtoLog.d(
                            WM_SHELL_DESKTOP_MODE,
                            "%s: onActivityRestartAttempt for taskId %d, unpeeking.",
                            TAG,
                            task.taskId,
                        )
                        unpeek(task.displayId)
                    }
                }
            }
        )
        displayController.addDisplayWindowListener(
            object : DisplayController.OnDisplaysChangedListener {
                override fun onDisplayConfigurationChanged(
                    displayId: Int,
                    newConfig: Configuration,
                ) {
                    if (isPeeking(displayId)) {
                        ProtoLog.d(
                            WM_SHELL_DESKTOP_MODE,
                            "%s: onDisplayConfigurationChanged for displayId %d, unpeeking.",
                            TAG,
                            displayId,
                        )
                        unpeek(displayId)
                    }
                }
            }
        )
        desktopHomeScreenPeekState.addListener(
            object : DesktopHomeScreenPeekState.OnPeekStateChangeListener {
                override fun onPeekFinished(deskId: Int) {
                    announceStateChangeForAccessibility(R.string.desktop_mode_talkback_state_peeked)
                }

                override fun onUnpeekFinished(deskId: Int) {
                    announceStateChangeForAccessibility(
                        R.string.desktop_mode_talkback_state_unpeeked
                    )
                }
            }
        )
    }

    /** Returns whether currently peeking the active desk on the provided display. */
    fun isPeeking(displayId: Int): Boolean {
        if (!multiDisplayEnabled && displayId != DEFAULT_DISPLAY) {
            return false
        }
        return getActiveDeskId(displayId)?.let { activeDeskId ->
            desktopHomeScreenPeekState.isPeeking(activeDeskId)
        } ?: false
    }

    /** Returns whether a peek or unpeek is in progress on the provided display. */
    private fun isPeekTransitionInProgress(displayId: Int): Boolean {
        if (!multiDisplayEnabled && displayId != DEFAULT_DISPLAY) {
            return false
        }
        return getActiveDeskId(displayId)?.let { activeDeskId ->
            val state = desktopHomeScreenPeekState.getPeekState(activeDeskId)
            state == DesktopHomeScreenPeekState.PeekState.PEEK_REQUESTED ||
                state == DesktopHomeScreenPeekState.PeekState.UNPEEK_REQUESTED
        } ?: false
    }

    /**
     * Initiates the "Home Screen Peek" transition.
     *
     * This method calculates the peek destination for all currently visible desktop tasks and
     * starts a [TRANSIT_CHANGE] transition to move them. If the feature flag is disabled or a peek
     * is already in progress, this method does nothing.
     */
    fun peek(displayId: Int? = null) {
        if (!Flags.enableHomeScreenPeeking()) {
            ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: Unable to peek. Flag not enabled", TAG)
            return
        }
        val wct = WindowContainerTransaction()
        val peekedDisplayIds = mutableSetOf<Int>()
        val targetDisplays = getTargetDisplayIds(displayId)
        targetDisplays.forEach { targetDisplayId ->
            val desktopTasks = canPeek(targetDisplayId) ?: return@forEach
            val activeDeskId = getActiveDeskId(targetDisplayId) ?: return@forEach
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "%s: peek requested on display %d desk %d",
                TAG,
                targetDisplayId,
                activeDeskId,
            )
            desktopHomeScreenPeekState.setPeekState(
                activeDeskId,
                DesktopHomeScreenPeekState.PeekState.PEEK_REQUESTED,
            )
            val duringPeekBounds = mutableMapOf<Int, Rect>()
            desktopTasks.forEach desktopTasksForEach@{ task ->
                val taskBounds =
                    calculatePeekBounds(task, targetDisplayId) ?: return@desktopTasksForEach
                val originalBounds = Rect(task.configuration.windowConfiguration.bounds)
                wct.setBounds(task.token, taskBounds)
                if (Flags.enableHomeFocusWhilePeeking()) {
                    wct.setFocusable(task.token, false)
                }
                duringPeekBounds[task.taskId] = taskBounds
                val desktopRepository = userRepositories.getProfile(task.userId)
                desktopRepository.saveBoundsBeforePeek(task.taskId, originalBounds)
            }
            desktopHomeScreenPeekState.updateTaskBoundsDuringPeek(activeDeskId, duringPeekBounds)
            hideDesktopWallpaperActivityIfExists(wct, targetDisplayId)
            peekedDisplayIds.add(targetDisplayId)
        }
        if (peekedDisplayIds.isNotEmpty()) {
            peekTransitionHandler.startTransition(isPeek = true, wct, peekedDisplayIds)
        }
    }

    /**
     * Evaluates whether a peek transition can be initiated for the specified [displayId], and if
     * so, returns a list of visible desktop tasks to peek.
     */
    private fun canPeek(displayId: Int): List<ActivityManager.RunningTaskInfo>? {
        if (isPeeking(displayId)) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: Unable to peek display %d. Already peeking.",
                TAG,
                displayId,
            )
            return null
        }
        if (isPeekTransitionInProgress(displayId)) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "%s: peek ignored on display %d, transition in progress.",
                TAG,
                displayId,
            )
            return null
        }
        if (shellController.isOverviewVisible(displayId)) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "%s: not peeking display %d. Overview is visible",
                TAG,
                displayId,
            )
            return null
        }
        val desktopTasks = getVisibleDesktopTasks(displayId)
        if (desktopTasks.isEmpty()) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "%s: not peeking display %d. No visible desktop tasks",
                TAG,
                displayId,
            )
            return null
        }
        return desktopTasks
    }

    /**
     * Initiates a transition to restore peeked tasks to their original positions.
     *
     * This method restores the bounds of all desktop tasks to their state before the peek was
     * initiated. If the display is not currently in a peeked state, this method does nothing.
     */
    fun unpeek(displayId: Int? = null) {
        val wct = WindowContainerTransaction()
        val unpeekedDisplayIds = mutableSetOf<Int>()
        val targetDisplays = getTargetDisplayIds(displayId)
        targetDisplays.forEach { targetDisplayId ->
            val desktopTasks = canUnpeek(targetDisplayId) ?: return@forEach
            ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: unpeeking on display %d", TAG, targetDisplayId)
            val activeDeskId = getActiveDeskId(targetDisplayId) ?: return@forEach
            desktopHomeScreenPeekState.setPeekState(
                activeDeskId,
                DesktopHomeScreenPeekState.PeekState.UNPEEK_REQUESTED,
            )
            addUnpeekToWctForDisplay(wct, desktopTasks, displayId = targetDisplayId)
            removeBoundsBeforePeek(desktopTasks)
            unpeekedDisplayIds.add(targetDisplayId)
        }
        if (unpeekedDisplayIds.isNotEmpty()) {
            peekTransitionHandler.startTransition(isPeek = false, wct, unpeekedDisplayIds)
        }
    }

    /**
     * Adds window container changes for an unpeek operation to the provided transaction.
     *
     * This includes restoring task bounds and ensuring proper Z-ordering of the desktop tasks.
     */
    fun addUnpeekToWct(
        wct: WindowContainerTransaction,
        launchingTask: ActivityManager.RunningTaskInfo? = null,
        existingTransition: IBinder? = null,
        displayId: Int = DEFAULT_DISPLAY,
    ): Set<Int> {
        val unpeekedDisplayIds = mutableSetOf<Int>()
        val targetDisplays = getTargetDisplayIds(displayId)
        targetDisplays.forEach { targetDisplayId ->
            if (!isPeeking(targetDisplayId)) return@forEach
            val activeDeskId = getActiveDeskId(targetDisplayId) ?: return@forEach
            val desktopTasks = getVisibleDesktopTasks(targetDisplayId)
            desktopHomeScreenPeekState.setPeekState(
                activeDeskId,
                DesktopHomeScreenPeekState.PeekState.UNPEEK_REQUESTED,
            )
            addUnpeekToWctForDisplay(wct, desktopTasks, displayId = targetDisplayId)
            removeBoundsBeforePeek(desktopTasks)
            unpeekedDisplayIds.add(targetDisplayId)
        }
        if (unpeekedDisplayIds.isNotEmpty()) {
            launchingTask?.let {
                wct.reorder(it.token, /* onTop= */ true, /* includingParents= */ true)
            }
            existingTransition?.let {
                peekTransitionHandler.markTransition(it, isPeek = false, unpeekedDisplayIds)
            }
        }
        return unpeekedDisplayIds
    }

    private fun addUnpeekToWctForDisplay(
        wct: WindowContainerTransaction,
        desktopTasks: List<ActivityManager.RunningTaskInfo>,
        displayId: Int = DEFAULT_DISPLAY,
    ) {
        restoreDesktopWallpaperActivityIfExists(wct, displayId)
        desktopTasks.forEach { task ->
            val desktopRepository = userRepositories.getProfile(task.userId)
            val restoreBounds =
                desktopRepository.getBoundsBeforePeek(task.taskId)
                    ?: task.lastNonFullscreenBounds.also {
                        ProtoLog.w(
                            WM_SHELL_DESKTOP_MODE,
                            "%s: appBoundsBeforePeek for task ID %d are null." +
                                "Falling back to lastNonFullscreenBounds",
                            TAG,
                            task.taskId,
                        )
                    }
            if (restoreBounds == null || restoreBounds.isEmpty) {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "%s: restoreBounds=%s for taskId %d on display %d, not setting bounds.",
                    TAG,
                    restoreBounds,
                    task.taskId,
                    displayId,
                )
            } else {
                wct.setBounds(task.token, restoreBounds)
                if (Flags.enableHomeFocusWhilePeeking()) {
                    wct.setFocusable(task.token, true)
                }
            }
        }
    }

    /** Removes bounds of the tasks before peeking from the repository. */
    private fun removeBoundsBeforePeek(tasks: List<ActivityManager.RunningTaskInfo>) {
        tasks.forEach { task ->
            val desktopRepository = userRepositories.getProfile(task.userId)
            desktopRepository.removeBoundsBeforePeek(task.taskId)
        }
    }

    /**
     * Evaluates whether an unpeek transition can be initiated for the specified [displayId], and if
     * so, returns a list of visible desktop tasks to unpeek.
     */
    private fun canUnpeek(displayId: Int): List<ActivityManager.RunningTaskInfo>? {
        if (!isPeeking(displayId)) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: Unable to unpeek display %d. Not currently peeking.",
                TAG,
                displayId,
            )
            return null
        }
        if (isPeekTransitionInProgress(displayId)) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "%s: unpeek ignored on display %d, transition in progress.",
                TAG,
                displayId,
            )
            return null
        }
        val desktopTasks = getVisibleDesktopTasks(displayId)
        if (desktopTasks.isEmpty()) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "%s: not unpeeking display %d. No visible desktop tasks",
                TAG,
                displayId,
            )
            return null
        }
        return desktopTasks
    }

    /** Records the intent of a transition to identify it during animation. */
    fun markTransition(
        transition: IBinder,
        isPeek: Boolean,
        displayIds: Set<Int> = setOf(DEFAULT_DISPLAY),
        deskId: Int? = null,
    ) = peekTransitionHandler.markTransition(transition, isPeek, displayIds, deskId)

    /**
     * Calculates the destination peek bounds for a task.
     *
     * The task is shifted off the screen based on its current position: if the task's center is
     * left of the screen's center, it shifts off the left edge. Otherwise, it shifts off the right
     * edge. A small, fixed size margin of the window remains visible in both cases.
     */
    private fun calculatePeekBounds(task: ActivityManager.RunningTaskInfo, displayId: Int): Rect? {
        val taskBounds = task.configuration.windowConfiguration.bounds
        val displayLayout =
            displayController.getDisplayLayout(displayId)
                ?: return null.also {
                    ProtoLog.e(
                        WM_SHELL_DESKTOP_MODE,
                        "%s: DisplayLayout for DisplayId %d is null.",
                        TAG,
                        displayId,
                    )
                }
        val screenWidth = displayLayout.width()
        val screenCenterX = screenWidth / 2
        val taskCenterX = taskBounds.centerX()
        val targetX =
            if (taskCenterX < screenCenterX) -taskBounds.width() + peekAmount
            else screenWidth - peekAmount
        return Rect(taskBounds).apply { offsetTo(targetX, taskBounds.top) }
    }

    /**
     * Returns the collection of target display IDs for peeking.
     *
     * @param displayId the display where the peek or unpeek action was requested. Defaults to
     *   DEFAULT_DISPLAY if not provided.
     */
    private fun getTargetDisplayIds(displayId: Int? = null): Collection<Int> {
        val target = displayId ?: DEFAULT_DISPLAY
        return when {
            multiDisplayEnabled ->
                displayController.getAllDisplaysByUniqueId()?.values ?: listOf(target)
            target == DEFAULT_DISPLAY -> listOf(target)
            else -> emptyList()
        }
    }

    /** Returns a list of the currently visible desktop tasks. */
    private fun getVisibleDesktopTasks(displayId: Int): List<ActivityManager.RunningTaskInfo> =
        userRepositories.getProfile(shellController.currentUserId).let { desktopRepository ->
            desktopRepository
                .getActiveDeskId(displayId)
                ?.let { activeDeskId ->
                    desktopRepository.getExpandedTasksIdsInDeskOrdered(activeDeskId).mapNotNull {
                        taskId ->
                        shellTaskOrganizer.getRunningTaskInfo(taskId)
                    }
                }
                .orEmpty()
        }

    /** Hides the DesktopWallpaperActivity, revealing home. */
    private fun hideDesktopWallpaperActivityIfExists(
        wct: WindowContainerTransaction,
        displayId: Int,
    ) {
        if (!desktopState.shouldShowHomeBehindDesktop(displayId)) {
            val wallpaperActivityToken = desktopWallpaperActivityTokenProvider.getToken(displayId)
            if (wallpaperActivityToken != null) {
                wct.setHidden(wallpaperActivityToken, true)
            }
        }
    }

    /** Restores the DesktopWallpaperActivity, hiding the home screen. */
    private fun restoreDesktopWallpaperActivityIfExists(
        wct: WindowContainerTransaction,
        displayId: Int,
    ) {
        if (!desktopState.shouldShowHomeBehindDesktop(displayId)) {
            val wallpaperActivityToken = desktopWallpaperActivityTokenProvider.getToken(displayId)
            if (wallpaperActivityToken != null) {
                wct.setHidden(wallpaperActivityToken, false)
                wct.reorder(wallpaperActivityToken, true)
            }
        }
    }

    private fun getActiveDeskId(displayId: Int) =
        userRepositories.getProfile(shellController.currentUserId).getActiveDeskId(displayId)

    private fun announceStateChangeForAccessibility(stringRes: Int) {
        if (!accessibilityManager.isEnabled) {
            return
        }
        // Note this is not displaying a Toast, but simply passing the message to Accessibility
        // service so it announces the state change. TYPE_ANNOUNCE is deprecated, and we have no
        // views to update, so this is the way we can notify the user of the state changing.
        val event =
            AccessibilityEvent(AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED).apply {
                packageName = context.packageName
                text.add(context.getString(stringRes))
                className = Toast::class.java.name
            }
        accessibilityManager.sendAccessibilityEvent(event)
    }

    companion object {
        private const val TAG = "DesktopHomeScreenPeekController"
    }
}

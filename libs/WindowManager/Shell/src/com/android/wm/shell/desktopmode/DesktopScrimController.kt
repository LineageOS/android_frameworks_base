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
package com.android.wm.shell.desktopmode

import android.app.ActivityManager.RunningTaskInfo
import android.app.IWallpaperManager
import android.app.KeyguardManager
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.content.Context
import android.graphics.Rect
import android.os.IBinder
import android.os.ServiceManager
import android.os.SystemProperties
import android.util.ArrayMap
import android.view.SurfaceControl
import android.window.TransitionInfo
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.ExitReason
import com.android.wm.shell.desktopmode.DesktopTasksController.SnapPosition
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekState
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.desktopmode.DesktopScrimListener
import com.android.wm.shell.sysui.OverviewVisibilityChangeListener
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import java.util.concurrent.Executor

/** Handle enabling and disabling the desktop scrim effect. */
class DesktopScrimController(
    private val desktopRemoteListener: DesktopRemoteListener,
    private val shellController: ShellController,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val keyguardManager: KeyguardManager,
    private val displayController: DisplayController,
    private val userRepositories: DesktopUserRepositories,
    private val shellTaskOrganizer: ShellTaskOrganizer,
    @ShellMainThread private val mainExecutor: ShellExecutor,
    private val shellInit: ShellInit,
    private val desktopHomeScreenPeekState: DesktopHomeScreenPeekState,
    private val transitions: Transitions,
) :
    KeyguardManager.KeyguardLockedStateListener,
    OverviewVisibilityChangeListener,
    DesktopHomeScreenPeekState.OnPeekStateChangeListener,
    DisplayController.OnDisplaysChangedListener,
    Transitions.TransitionObserver {
    private val mDesktopScrimListeners = ArrayMap<DesktopScrimListener, Executor>()

    private val wallpaperService: IWallpaperManager =
        IWallpaperManager.Stub.asInterface(ServiceManager.getService(Context.WALLPAPER_SERVICE))

    private val wallpaperDimAmount: Float =
        SystemProperties.getInt("persist.wm.debug.wallpaper_dim_amount", 70).toFloat() / 100

    private val lastAppliedScrimState =
        mutableMapOf<Int, Boolean>() // displayId to applyLightOutEffect

    private val tilingDividerBarVisible = mutableMapOf<Int, Boolean>() // displayId to isVisible

    /** Set of task IDs currently undergoing an animation to maximize. */
    private val maximizingTasks = mutableSetOf<Int>()

    private val trackedTransitions = mutableSetOf<IBinder>()
    private val trackedTransitionsIgnoreAborted = mutableSetOf<IBinder>()

    fun onInit() {
        if (Flags.updateDesktopScrimWhenLockedBugfix()) {
            keyguardManager.addKeyguardLockedStateListener(mainExecutor, this)
        }
        if (Flags.handleOverviewDesktopScrimBugfix()) {
            shellController.addOverviewVisibilityChangeListener(this)
        }
        if (Flags.enableHomeScreenPeeking()) {
            shellInit.addInitCallback({ desktopHomeScreenPeekState.addListener(this) }, this)
        }
        if (Flags.desktopScrimStableBoundsListenerBugfix()) {
            displayController.addDisplayWindowListener(this)
        }
        if (Flags.desktopScrimTransitionObserverBugfix()) {
            transitions.registerObserver(this)
        }
    }

    override fun onStableInsetsChanging(displayId: Int, oldLayout: DisplayLayout) {
        // Skip the update if scrim is already applied to avoid flickering (brief scrim removal)
        // caused by a mismatch between new stable bounds and yet-to-be updated bounds of
        // existing maximized tasks.
        // Do not skip if scrim is not applied to allow applying the scrim in case an existing
        // non-maximized task's bounds match the new stable bounds.
        if (
            Flags.desktopScrimStableInsetsChangingFlickerBugfix() &&
                lastAppliedScrimState[displayId] == true
        ) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "onStableInsetsChanging: Skipping scrim update to avoid flicker on displayId=%d",
                displayId,
            )
            return
        }
        updateDesktopScrimIfNeeded(displayId, shellController.currentUserId)
    }

    /**
     * Adds a listener to the desktop scrim effect changes.
     *
     * @param listener the listener to add.
     * @param callbackExecutor the executor to call the listener on.
     */
    fun addDesktopScrimListener(listener: DesktopScrimListener, callbackExecutor: Executor) {
        mDesktopScrimListeners[listener] = callbackExecutor
    }

    /**
     * Remove a listener to status bar changes.
     *
     * @param listener the listener to remove.
     */
    fun removeDesktopScrimListener(listener: DesktopScrimListener) {
        mDesktopScrimListeners.remove(listener)
    }

    /**
     * Notify that the tiling divider bar visibility has changed.
     *
     * @param displayId the display ID.
     * @param isVisible whether the divider bar is visible.
     */
    fun onTilingDividerBarStateChanged(displayId: Int, isVisible: Boolean) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "onTilingDividerBarStateChanged: displayId=%d, isVisible=%b",
            displayId,
            isVisible,
        )
        if (tilingDividerBarVisible[displayId] == isVisible) {
            return
        }
        tilingDividerBarVisible[displayId] = isVisible
        updateDesktopScrimIfNeeded(displayId, shellController.currentUserId)
    }

    /**
     * Check the current desktop condition and if should apply, apply the scrim effect.
     *
     * @param displayId the display ID.
     * @param userId the user ID.
     * @param excludeTaskId the task ID to exclude from consideration. May be null.
     * @param targetDeskId the desk ID for which the condition is checked. If null, the active desk
     *   of [displayId] will be used.
     * @param pendingTaskBounds the bounds of a task which might not be visible in the desk but
     *   needs to be considered, e.g., a newly launching task. May be null.
     */
    fun updateDesktopScrimIfNeeded(
        displayId: Int,
        userId: Int,
        excludeTaskId: Int? = null,
        targetDeskId: Int? = null,
        pendingTaskBounds: Rect? = null,
        ignoreVisibility: Boolean = false,
    ) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "updateDesktopScrimIfNeeded: displayId=%d, userId=%d, excludeTaskId=%s, " +
                "targetDeskId=%s, pendingTaskBounds=%s, ignoreVisibility=%b",
            displayId,
            userId,
            excludeTaskId.toString(),
            targetDeskId.toString(),
            pendingTaskBounds,
            ignoreVisibility,
        )
        val deskId = targetDeskId ?: userRepositories.getProfile(userId).getActiveDeskId(displayId)
        val applyLightOutEffect =
            when {
                Flags.enableHomeScreenPeeking() &&
                    deskId != null &&
                    desktopHomeScreenPeekState.isPeeking(deskId) -> false

                Flags.desktopScrimUseDividerBarSignal() ->
                    (tilingDividerBarVisible[displayId] ?: false) ||
                        isAnyTaskMaximized(
                            displayId,
                            userId,
                            excludeTaskId,
                            targetDeskId,
                            pendingTaskBounds,
                            ignoreVisibility,
                        )

                Flags.fixWallpaperDimIssues26q2() ->
                    isAnyTaskMaximizedOrDoubleTiled(
                        displayId,
                        userId,
                        excludeTaskId,
                        targetDeskId,
                        pendingTaskBounds,
                        ignoreVisibility,
                    )

                else -> isAnyTaskMaximizedOrTiled(displayId, userId, excludeTaskId)
            }
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "updateDesktopScrimIfNeeded: applyLightOutEffect=%b, isPeeking=%b, " +
                "dividerBarVisible=%s",
            applyLightOutEffect,
            desktopHomeScreenPeekState.isPeeking(displayId),
            tilingDividerBarVisible[displayId].toString(),
        )
        updateDesktopScrim(displayId, applyLightOutEffect)
    }

    /**
     * Update the appearance when scrim effect is in place. When the opaque_status_bar flag is
     * enabled, the status bar will have an opaque background when the effect is enabled. Otherwise,
     * the task bar will have a rounded corner coverage and the wallpaper will dim.
     */
    @VisibleForTesting
    fun updateDesktopScrim(displayId: Int, applyLightOutEffect: Boolean) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "updateDesktopScrim: displayId=%d, applyLightOutEffect=%b",
            displayId,
            applyLightOutEffect,
        )
        if (lastAppliedScrimState[displayId] == applyLightOutEffect) {
            return
        }
        lastAppliedScrimState[displayId] = applyLightOutEffect
        if (com.android.systemui.Flags.opaqueStatusBar()) {
            mDesktopScrimListeners.forEach { (listener, executor) ->
                executor.execute {
                    listener.onDesktopScrimEffectChanged(displayId, applyLightOutEffect)
                }
            }
            return
        }
        desktopRemoteListener.onTaskbarCornerRoundingUpdate(applyLightOutEffect, displayId)
        wallpaperService.setWallpaperDimAmount(
            if (applyLightOutEffect) wallpaperDimAmount else 0f,
            displayId,
            true, /* temporary */
        )
    }

    override fun onKeyguardLockedStateChanged(isKeyguardLocked: Boolean) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "onKeyguardLockedStateChanged: isKeyguardLocked=%b",
            isKeyguardLocked,
        )
        rootTaskDisplayAreaOrganizer.displayIds.forEach { displayId ->
            if (isKeyguardLocked) {
                updateDesktopScrim(displayId, false)
            } else {
                if (
                    !Flags.ignoreVisWhenUnsecuredAwakeBugfix() || keyguardManager.isKeyguardSecure
                ) {
                    updateDesktopScrimIfNeeded(displayId, shellController.currentUserId)
                } else {
                    // When the device without secured lock is awake, the lock state change can
                    // happen before display restored. Ignore the visibility to avoid
                    // synchronization issues.
                    updateDesktopScrimIfNeeded(
                        displayId,
                        shellController.currentUserId,
                        ignoreVisibility = true,
                    )
                }
            }
        }
    }

    override fun onOverviewHidden(displayId: Int) {
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "onOverviewHidden: displayId=%d", displayId)
        updateDesktopScrimIfNeeded(displayId, shellController.currentUserId)
    }

    override fun onOverviewShown(displayId: Int) {
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "onOverviewShown: displayId=%d", displayId)
        updateDesktopScrim(displayId, false)
    }

    override fun onPeekStarted(deskId: Int) {
        val displayId =
            userRepositories.getProfile(shellController.currentUserId).getDisplayForDesk(deskId)
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "onPeekStarted: displayId=%d", displayId)
        updateDesktopScrimIfNeeded(displayId, shellController.currentUserId, targetDeskId = deskId)
    }

    override fun onUnpeekFinished(deskId: Int) {
        val displayId =
            userRepositories.getProfile(shellController.currentUserId).getDisplayForDesk(deskId)
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "onUnpeekFinished: displayId=%d", displayId)
        updateDesktopScrimIfNeeded(displayId, shellController.currentUserId, targetDeskId = deskId)
    }

    /** Response to a task size toggle event, to update the scrim effect when needed. */
    fun handleToggleTaskSize(
        willMaximize: Boolean,
        taskInfo: RunningTaskInfo,
        shouldRestoreToSnap: Boolean,
        destinationBounds: Rect,
    ) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "handleToggleTaskSize: taskId=%d, willMaximize=%b, shouldRestoreToSnap=%b",
            taskInfo.taskId,
            willMaximize,
            shouldRestoreToSnap,
        )
        val coversAllSpace = taskCoversAllSpace(taskInfo, willMaximize, destinationBounds)

        if (Flags.desktopScrimAnimationDrivenMaximize() && coversAllSpace) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "handleToggleTaskSize: adding taskId=%d to maximizingTasks",
                taskInfo.taskId,
            )
            maximizingTasks.add(taskInfo.taskId)
            return
        }

        val applyLightOutEffect =
            if (Flags.fixWallpaperDimIssues26q2()) {
                // The maximized / restored task will not be tiled. So just check if it will be
                // maximized, or any other task is already maximized or double-tiled.
                coversAllSpace ||
                    isAnyTaskMaximizedOrDoubleTiled(
                        taskInfo.displayId,
                        taskInfo.userId,
                        excludeTaskId = taskInfo.taskId,
                    )
            } else {
                coversAllSpace ||
                    shouldRestoreToSnap ||
                    isAnyTaskMaximizedOrTiled(
                        displayId = taskInfo.displayId,
                        userId = taskInfo.userId,
                        excludeTaskId = taskInfo.taskId,
                    )
            }

        updateDesktopScrim(taskInfo.displayId, applyLightOutEffect)
    }

    /**
     * Notify that a task animation bounds have changed.
     *
     * @param taskId the ID of the animating task.
     * @param bounds the current animating bounds.
     */
    fun onTaskAnimationBoundsChanged(taskId: Int, bounds: Rect) {
        if (!Flags.desktopScrimAnimationDrivenMaximize()) return

        if (maximizingTasks.contains(taskId)) {
            val taskInfo = shellTaskOrganizer.getRunningTaskInfo(taskId) ?: return
            val displayLayout = displayController.getDisplayLayout(taskInfo.displayId) ?: return
            val stableBounds = Rect().also { displayLayout.getStableBounds(it) }

            if (bounds.top - stableBounds.top <= SCRIM_ANIMATION_THRESHOLD_PX) {
                ProtoLog.d(
                    WM_SHELL_DESKTOP_MODE,
                    "onTaskAnimationBoundsChanged: maximizing task threshold crossed, taskId=%d",
                    taskId,
                )
                updateDesktopScrim(taskInfo.displayId, applyLightOutEffect = true)
                maximizingTasks.remove(taskId)
            }
        }
    }

    /**
     * Notify that a task animation has finished.
     *
     * @param taskId the ID of the task that finished animating.
     */
    fun onTaskAnimationFinished(taskId: Int) {
        val isTrackedMaximizingTask = maximizingTasks.contains(taskId)
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "onTaskAnimationFinished: taskId=%d, isTrackedMaximizingTask=%b",
            taskId,
            isTrackedMaximizingTask,
        )
        if (!Flags.desktopScrimAnimationDrivenMaximize()) return
        if (isTrackedMaximizingTask) {
            val taskInfo = shellTaskOrganizer.getRunningTaskInfo(taskId)
            if (taskInfo != null) {
                updateDesktopScrim(taskInfo.displayId, applyLightOutEffect = true)
            }
            maximizingTasks.remove(taskId)
        }
    }

    /**
     * Update the scrim state on the given display, based on the task with ID [taskId] having bounds
     * [newBounds].
     */
    fun updateDesktopScrimOnResize(displayId: Int, taskId: Int, newBounds: Rect) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "updateDesktopScrimOnResize: displayId=%d, taskId=%d, newBounds=%s",
            displayId,
            taskId,
            newBounds,
        )
        val applyLightOutEffect =
            if (Flags.fixWallpaperDimIssues26q2()) {
                displayController.getDisplayLayout(displayId)?.let { displayLayout ->
                    // The resized task will not be tiled. So just check if it will be maximized, or
                    // any other task is already maximized or double-tiled.
                    isMaximizedToStableBoundsEdges(displayLayout, newBounds) ||
                        isAnyTaskMaximizedOrDoubleTiled(
                            displayId,
                            shellController.currentUserId,
                            excludeTaskId = taskId,
                        )
                } ?: false
            } else {
                val otherTasksRequireScrim =
                    isAnyTaskMaximizedOrTiled(
                        displayId,
                        shellController.currentUserId,
                        excludeTaskId = taskId,
                    )
                val resizedTaskRequiresScrim =
                    displayController.getDisplayLayout(displayId)?.let { displayLayout ->
                        isTaskMaximizedOrSnapped(displayLayout, newBounds)
                    } ?: false
                otherTasksRequireScrim || resizedTaskRequiresScrim
            }
        updateDesktopScrim(displayId, applyLightOutEffect)
    }

    fun handleOnSnapped(isTiled: Boolean, taskInfo: RunningTaskInfo, position: SnapPosition) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "handleOnSnapped: taskId=%d, isTiled=%b, position=%s",
            taskInfo.taskId,
            isTiled,
            position,
        )
        if (!Flags.fixWallpaperDimIssues26q2()) {
            if (isTiled) {
                updateDesktopScrim(taskInfo.displayId, true)
            }
            return
        }
        // snapController.snapToHalfScreen() returns false when the task's bounds are not
        // updated, even if the task is newly tiled. On the other hand, tiled tasks have
        // already been updated at this point. So, instead of checking the return value,
        // directly check if any task is tiled on `position` to see if the task has been
        // newly tiled and thus the wallpaper dimming effect might need to be updated.
        if (!isAnyTaskTiled(taskInfo.displayId, taskInfo.userId, position)) {
            return
        }
        val oppositePosition =
            when (position) {
                SnapPosition.LEFT -> SnapPosition.RIGHT
                SnapPosition.RIGHT -> SnapPosition.LEFT
            }
        val isDoubleTiled =
            isAnyTaskTiled(
                taskInfo.displayId,
                taskInfo.userId,
                oppositePosition,
                excludeTaskId = taskInfo.taskId,
            )
        if (isDoubleTiled) {
            updateDesktopScrim(taskInfo.displayId, true)
        } else {
            // We might need to update the effects when either:
            // 1. The task has been snapped from the maximized state.
            // 2. The task has been snapped from the opposite position.
            updateDesktopScrimIfNeeded(
                taskInfo.displayId,
                taskInfo.userId,
                excludeTaskId = taskInfo.taskId,
            )
        }
    }

    fun handleExitCleanUp(displayId: Int, shouldEndUpAtHome: Boolean, exitReason: ExitReason) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "handleExitCleanUp: displayId=%d, shouldEndUpAtHome=%b, exitReason=%s",
            displayId,
            shouldEndUpAtHome,
            exitReason,
        )
        if (shouldEndUpAtHome && exitReason == ExitReason.RETURN_HOME_OR_OVERVIEW) {
            // We are going back to home, remove any effects for the maximized/snapped tasks.
            updateDesktopScrim(displayId, applyLightOutEffect = false)
        }
        if (exitReason == ExitReason.FULLSCREEN_LAUNCH) {
            // Exiting desktop mode because there is a fullscreen activity launched and taking the
            // entire display.
            updateDesktopScrim(displayId, applyLightOutEffect = false)
        }
    }

    @VisibleForTesting
    fun doesTaskMaximizedOrSnapped(displayId: Int, taskBounds: Rect): Boolean {
        val displayLayout = displayController.getDisplayLayout(displayId) ?: return false
        val isSnappedToHalfScreen = isTaskTiledToHalfScreen(displayLayout, taskBounds)
        val isMaximizedToBothEdges = isMaximizedToStableBoundsEdges(displayLayout, taskBounds)
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "isTaskSnappedToHalfScreen(taskInfo) = %b",
            isSnappedToHalfScreen,
        )
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "isMaximizedToStableBoundsEdges(taskInfo, stableBounds) = %b",
            isMaximizedToBothEdges,
        )
        return isSnappedToHalfScreen || isMaximizedToBothEdges
    }

    @VisibleForTesting
    fun isAnyTaskMaximizedOrTiled(
        displayId: Int,
        userId: Int,
        excludeTaskId: Int? = null,
    ): Boolean {
        val doesAnyTaskRequireScrim =
            userRepositories
                .getProfile(userId)
                .getExpandedTasksOrdered(displayId)
                // exclude current task since maximize/restore transition has not taken place yet.
                .filterNot { taskId -> taskId == excludeTaskId }
                .any { taskId ->
                    val taskInfo = shellTaskOrganizer.getRunningTaskInfo(taskId) ?: return@any false
                    ProtoLog.d(WM_SHELL_DESKTOP_MODE, "taskInfo = %s", taskInfo)
                    val taskBounds = taskInfo.configuration.windowConfiguration.bounds
                    doesTaskMaximizedOrSnapped(displayId, taskBounds)
                }
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "doesAnyTaskMaximizedOrSnapped = %b",
            doesAnyTaskRequireScrim,
        )
        return doesAnyTaskRequireScrim
    }

    private fun isAnyTaskMaximized(
        displayId: Int,
        userId: Int,
        excludeTaskId: Int? = null,
        targetDeskId: Int? = null,
        pendingTaskBounds: Rect? = null,
        ignoreVisibility: Boolean = false,
    ): Boolean {
        val displayLayout = displayController.getDisplayLayout(displayId) ?: return false
        if (
            pendingTaskBounds != null &&
                isMaximizedToStableBoundsEdges(displayLayout, pendingTaskBounds)
        ) {
            return true
        }
        val repository = userRepositories.getProfile(userId)
        val deskId =
            if (targetDeskId != null) {
                if (!repository.getDeskIds(displayId).contains(targetDeskId)) {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "isAnyTaskMaximized: target desk %d does not belong to display %d",
                        targetDeskId,
                        displayId,
                    )
                    return false
                }
                targetDeskId
            } else {
                repository.getActiveDeskId(displayId) ?: return false
            }
        return repository
            .getExpandedTasksIdsInDeskOrdered(deskId)
            .filter { taskId ->
                // Minimized tasks are already filtered by getExpandedTasksIdsInDeskOrdered().
                taskId != excludeTaskId &&
                    (ignoreVisibility || repository.isVisibleTaskInDesk(taskId, deskId)) &&
                    !repository.isClosingTaskInDesk(taskId, deskId)
            }
            .any { taskId ->
                val taskInfo = shellTaskOrganizer.getRunningTaskInfo(taskId) ?: return@any false
                val taskBounds = taskInfo.configuration.windowConfiguration.bounds
                isMaximizedToStableBoundsEdges(displayLayout, taskBounds)
            }
    }

    @VisibleForTesting
    fun isAnyTaskTiled(
        displayId: Int,
        userId: Int,
        position: SnapPosition,
        excludeTaskId: Int? = null,
        targetDeskId: Int? = null,
        ignoreVisibility: Boolean = false,
    ): Boolean {
        val repository = userRepositories.getProfile(userId)
        val deskId =
            if (targetDeskId != null) {
                if (!repository.getDeskIds(displayId).contains(targetDeskId)) {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "isAnyTaskTiled: target desk %d does not belong to display %d",
                        targetDeskId,
                        displayId,
                    )
                    return false
                }
                targetDeskId
            } else {
                repository.getActiveDeskId(displayId) ?: return false
            }
        val taskId =
            when (position) {
                SnapPosition.LEFT -> repository.getLeftTiledTask(deskId)
                SnapPosition.RIGHT -> repository.getRightTiledTask(deskId)
            } ?: return false
        return taskId != excludeTaskId &&
            (ignoreVisibility || repository.isVisibleTaskInDesk(taskId, deskId)) &&
            !repository.isClosingTaskInDesk(taskId, deskId) &&
            !repository.isMinimizedTaskInDesk(taskId, deskId)
    }

    @VisibleForTesting
    fun isAnyTaskMaximizedOrDoubleTiled(
        displayId: Int,
        userId: Int,
        excludeTaskId: Int? = null,
        targetDeskId: Int? = null,
        pendingTaskBounds: Rect? = null,
        ignoreVisibility: Boolean = false,
    ): Boolean {
        val isDoubleTiled =
            isAnyTaskTiled(
                displayId,
                userId,
                SnapPosition.LEFT,
                excludeTaskId,
                targetDeskId,
                ignoreVisibility,
            ) &&
                isAnyTaskTiled(
                    displayId,
                    userId,
                    SnapPosition.RIGHT,
                    excludeTaskId,
                    targetDeskId,
                    ignoreVisibility,
                )
        return isDoubleTiled ||
            isAnyTaskMaximized(
                displayId,
                userId,
                excludeTaskId,
                targetDeskId,
                pendingTaskBounds,
                ignoreVisibility,
            )
    }

    private fun taskCoversAllSpace(
        taskInfo: RunningTaskInfo,
        willMaximize: Boolean,
        destinationBounds: Rect,
    ): Boolean {
        if (!willMaximize) return false
        if (!Flags.desktopScrimNonResizableMaximizeBugfix()) return true

        val displayLayout = displayController.getDisplayLayout(taskInfo.displayId) ?: return true
        val coversAllSpace = isMaximizedToStableBoundsEdges(displayLayout, destinationBounds)
        if (!coversAllSpace) {
            val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "taskCoversAllSpace: willMaximize is true but the task will not cover all space: " +
                    "taskId=%d, destinationBounds=%s, stableBounds=%s",
                taskInfo.taskId,
                destinationBounds,
                stableBounds,
            )
        }
        return coversAllSpace
    }

    override fun onTransitionReady(
        transition: IBinder,
        info: TransitionInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
    ) {
        val isPipModeRestore =
            info.type == Transitions.TRANSIT_EXIT_PIP &&
                info.changes.any { change ->
                    change.taskInfo?.windowingMode == WINDOWING_MODE_FREEFORM
                }
        if (isPipModeRestore) {
            trackTransitionToUpdateScrim(transition)
        }
    }

    fun trackTransitionToUpdateScrim(transition: IBinder, ignoreAborted: Boolean = false) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "trackTransitionToUpdateScrim: %s, ignoreAborted=%b",
            transition,
            ignoreAborted,
        )
        if (ignoreAborted) {
            trackedTransitionsIgnoreAborted.add(transition)
        } else {
            trackedTransitions.add(transition)
        }
    }

    override fun onTransitionMerged(merged: IBinder, playing: IBinder) {
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "onTransitionMerged: %s, into %s", merged, playing)
        if (trackedTransitions.contains(merged)) {
            trackedTransitions.add(playing)
            trackedTransitions.remove(merged)
        }
        if (trackedTransitionsIgnoreAborted.contains(merged)) {
            trackedTransitionsIgnoreAborted.add(playing)
            trackedTransitionsIgnoreAborted.remove(merged)
        }
    }

    override fun onTransitionFinished(transition: IBinder, aborted: Boolean) {
        val isTrackedIgnoreAborted = trackedTransitionsIgnoreAborted.remove(transition)
        val isTracked = trackedTransitions.remove(transition)

        if (isTrackedIgnoreAborted || isTracked) {
            val shouldAbort = !isTrackedIgnoreAborted && aborted
            if (!shouldAbort) {
                ProtoLog.d(
                    WM_SHELL_DESKTOP_MODE,
                    "onTransitionFinished - Tracked Transition %s",
                    transition,
                )
                for (displayId in rootTaskDisplayAreaOrganizer.displayIds) {
                    updateDesktopScrimIfNeeded(displayId, shellController.currentUserId)
                }
            }
        }
    }

    companion object {
        private const val SCRIM_ANIMATION_THRESHOLD_PX = 40
    }
}

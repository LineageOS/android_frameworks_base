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

import android.app.ActivityManager
import android.app.KeyguardManager
import android.graphics.Rect
import android.os.Binder
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_OPEN
import android.window.IWindowContainerToken
import android.window.TransitionInfo.Change
import android.window.WindowContainerToken
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.TransitionInfoBuilder
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.ExitReason
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekState
import com.android.wm.shell.shared.desktopmode.DesktopScrimListener
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import junit.framework.Assert.assertFalse
import junit.framework.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Test class for {@link DesktopScrimController}
 *
 * Usage: atest WMShellUnitTests:DesktopScrimControllerTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class DesktopScrimControllerTest : ShellTestCase() {
    private val DEFAULT_USER_ID = ActivityManager.getCurrentUser()
    private val desktopRemoteListener = mock<DesktopRemoteListener>()
    private val desktopScrimListener = mock<DesktopScrimListener>()
    private val displayController = mock<DisplayController>()
    private val desktopUserRepositories = mock<DesktopUserRepositories>()
    private val shellTaskOrganizer = mock<ShellTaskOrganizer>()
    private val shellController = mock<ShellController>()
    private val rootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
    private val keyguardManager = mock<KeyguardManager>()
    private val displayIds = intArrayOf(DEFAULT_DISPLAY)

    private val shellExecutor = TestShellExecutor()
    private val shellInit = mock<ShellInit>()
    private val desktopHomeScreenPeekState = mock<DesktopHomeScreenPeekState>()
    private val transitions = mock<Transitions>()
    private val expandedTasks = mutableListOf<Int>()
    private val deskIds = mutableListOf(DEFAULT_DISPLAY)
    private val desktopRepository = mock<DesktopRepository>()
    private val displayLayout = mock<com.android.wm.shell.common.DisplayLayout>()

    private fun setUpFreeformTask(
        displayId: Int = DEFAULT_DISPLAY,
        bounds: Rect = Rect(0, 0, 100, 100),
        deskId: Int = DEFAULT_DISPLAY,
        taskId: Int = 1,
        isVisible: Boolean = true,
        isLeftTiled: Boolean = false,
        isRightTiled: Boolean = false,
    ): ActivityManager.RunningTaskInfo {
        val taskInfo =
            DesktopTestHelpers.createFreeformTask(displayId, bounds, DEFAULT_USER_ID, taskId)
        whenever(shellTaskOrganizer.getRunningTaskInfo(taskId)).thenReturn(taskInfo)

        if (!expandedTasks.contains(taskId)) {
            expandedTasks.add(taskId)
        }
        whenever(desktopRepository.isVisibleTaskInDesk(taskId, deskId)).thenReturn(isVisible)
        if (isLeftTiled) {
            whenever(desktopRepository.getLeftTiledTask(deskId)).thenReturn(taskId)
        }
        if (isRightTiled) {
            whenever(desktopRepository.getRightTiledTask(deskId)).thenReturn(taskId)
        }
        return taskInfo
    }

    private lateinit var controller: DesktopScrimController

    @Before
    fun setUp() {
        whenever(shellController.currentUserId).thenReturn(DEFAULT_USER_ID)
        whenever(rootTaskDisplayAreaOrganizer.displayIds).thenReturn(displayIds)

        whenever(desktopUserRepositories.getProfile(DEFAULT_USER_ID)).thenReturn(desktopRepository)
        whenever(desktopRepository.getActiveDeskId(DEFAULT_DISPLAY)).thenReturn(DEFAULT_DISPLAY)
        whenever(desktopRepository.getExpandedTasksIdsInDeskOrdered(any()))
            .thenReturn(expandedTasks)
        whenever(desktopRepository.getExpandedTasksOrdered(any())).thenReturn(expandedTasks)
        whenever(desktopRepository.getDeskIds(any())).thenAnswer { deskIds.toSet() }
        whenever(displayController.getDisplayLayout(DEFAULT_DISPLAY)).thenReturn(displayLayout)
        val stableBounds = Rect(0, 0, 1000, 1000)
        whenever(displayLayout.getStableBounds(any())).thenAnswer {
            (it.arguments[0] as Rect).set(stableBounds)
            return@thenAnswer Unit
        }
        whenever(displayLayout.width()).thenReturn(1000)
        whenever(displayLayout.height()).thenReturn(1000)

        controller =
            DesktopScrimController(
                desktopRemoteListener,
                shellController,
                rootTaskDisplayAreaOrganizer,
                keyguardManager,
                displayController,
                desktopUserRepositories,
                shellTaskOrganizer,
                shellExecutor,
                shellInit,
                desktopHomeScreenPeekState,
                transitions,
            )
        controller.addDesktopScrimListener(desktopScrimListener, shellExecutor)
    }

    @Test
    @EnableFlags(com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR)
    fun disableScrimEffectWhenTopFullscreenLaunched() {
        controller.handleExitCleanUp(
            DEFAULT_DISPLAY,
            shouldEndUpAtHome = false,
            ExitReason.FULLSCREEN_LAUNCH,
        )
        shellExecutor.flushAll()
        // Callback is called to handle exiting desk to fullscreen launch
        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, false)
    }

    @Test
    @EnableFlags(com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR)
    fun doNotDisableScrimEffectWhenNotBackToHomeAndNotLaunchingFullscreen() {
        controller.handleExitCleanUp(
            DEFAULT_DISPLAY,
            shouldEndUpAtHome = false,
            ExitReason.SCREEN_OFF,
        )
        shellExecutor.flushAll()
        // No callback call when the desk is not going back home and the reason is not
        // FULLSCREEN_LAUNCH
        verify(desktopScrimListener, never()).onDesktopScrimEffectChanged(any(), any())
    }

    @Test
    @EnableFlags(com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR)
    fun updateImmersiveAppearance_notifyDesktopScrimListener() {
        controller.updateDesktopScrim(DEFAULT_DISPLAY, true /* applyLightOutEffect */)
        shellExecutor.flushAll()
        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)

        clearInvocations(desktopScrimListener)
        controller.removeDesktopScrimListener(desktopScrimListener)
        controller.updateDesktopScrim(DEFAULT_DISPLAY, false /* applyLightOutEffect */)
        shellExecutor.flushAll()
        verify(desktopScrimListener, never()).onDesktopScrimEffectChanged(any(), any())
    }

    @Test
    @EnableFlags(com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR)
    fun updateDesktopScrim_cacheRedundantUpdates() {
        controller.updateDesktopScrim(DEFAULT_DISPLAY, true /* applyLightOutEffect */)
        shellExecutor.flushAll()
        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)

        clearInvocations(desktopScrimListener)
        // Redundant update, should be cached
        controller.updateDesktopScrim(DEFAULT_DISPLAY, true /* applyLightOutEffect */)
        shellExecutor.flushAll()
        verify(desktopScrimListener, never()).onDesktopScrimEffectChanged(any(), any())

        // Different display ID, should not be cached
        val secondDisplayId = DEFAULT_DISPLAY + 1
        controller.updateDesktopScrim(secondDisplayId, true /* applyLightOutEffect */)
        shellExecutor.flushAll()
        verify(desktopScrimListener).onDesktopScrimEffectChanged(secondDisplayId, true)

        // Different value, should not be cached
        controller.updateDesktopScrim(DEFAULT_DISPLAY, false /* applyLightOutEffect */)
        shellExecutor.flushAll()
        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, false)
    }

    @Test
    @EnableFlags(
        com.android.window.flags.Flags.FLAG_UPDATE_DESKTOP_SCRIM_WHEN_LOCKED_BUGFIX,
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
    )
    fun disableScrimEffectWhenKeyguardStateChanged_bugFixEnabled() {
        controller.onInit()
        // Set the keyguard to be locked
        whenever(keyguardManager.isKeyguardLocked).thenReturn(true)
        whenever(keyguardManager.isKeyguardSecure).thenReturn(true)
        controller.onKeyguardLockedStateChanged(true /* isKeyguardLocked */)
        shellExecutor.flushAll()
        // The effect should be gone
        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, false)
    }

    @Test
    @EnableFlags(
        com.android.window.flags.Flags.FLAG_IGNORE_VIS_WHEN_UNSECURED_AWAKE_BUGFIX,
        com.android.window.flags.Flags.FLAG_FIX_WALLPAPER_DIM_ISSUES_26Q2,
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
    )
    fun updateScrimEffectWhenKeyguardUnlocked_unsecureLockFixEnabled_isSecureFalse() {
        controller.onInit()

        whenever(keyguardManager.isKeyguardSecure).thenReturn(false)
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        setUpFreeformTask(bounds = stableBounds, isVisible = false)
        shellExecutor.flushAll()
        controller.onKeyguardLockedStateChanged(false /* isKeyguardLocked */)
        shellExecutor.flushAll()
        // The effect should be back
        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)
    }

    @Test
    @EnableFlags(
        com.android.window.flags.Flags.FLAG_IGNORE_VIS_WHEN_UNSECURED_AWAKE_BUGFIX,
        com.android.window.flags.Flags.FLAG_FIX_WALLPAPER_DIM_ISSUES_26Q2,
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
    )
    fun updateScrimEffectWhenKeyguardUnlocked_unsecureLockFixEnabled_isSecureTrue() {
        controller.onInit()

        whenever(keyguardManager.isKeyguardSecure).thenReturn(true)
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        setUpFreeformTask(bounds = stableBounds, isVisible = false)
        shellExecutor.flushAll()
        controller.onKeyguardLockedStateChanged(false /* isKeyguardLocked */)
        shellExecutor.flushAll()
        // The effect should be gone for non visible windows
        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, false)
    }

    @Test
    @EnableFlags(
        com.android.window.flags.Flags.FLAG_HANDLE_OVERVIEW_DESKTOP_SCRIM_BUGFIX,
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
    )
    fun disableScrimEffectWhenOverviewShown_bugFixEnabled() {
        controller.onInit()
        // Send the overview shown callback
        controller.onOverviewShown(DEFAULT_DISPLAY)
        shellExecutor.flushAll()
        // The effect should be gone
        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, false)
    }

    @Test
    @EnableFlags(
        com.android.window.flags.Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING,
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
    )
    fun onPeekStarted_hideDesktopScrim() {
        controller.onInit()
        val deskId = 0
        whenever(desktopHomeScreenPeekState.isPeeking(deskId)).thenReturn(true)
        whenever(desktopRepository.getDisplayForDesk(deskId)).thenReturn(DEFAULT_DISPLAY)

        controller.onPeekStarted(deskId)
        shellExecutor.flushAll()

        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, false)
    }

    @Test
    @EnableFlags(
        com.android.window.flags.Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING,
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_FIX_WALLPAPER_DIM_ISSUES_26Q2,
    )
    fun onUnpeekFinished_showDesktopScrim() {
        controller.onInit()
        val deskId = 0
        whenever(desktopHomeScreenPeekState.isPeeking(deskId)).thenReturn(false)
        whenever(desktopRepository.getDisplayForDesk(deskId)).thenReturn(DEFAULT_DISPLAY)
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        setUpFreeformTask(bounds = stableBounds)
        clearInvocations(desktopScrimListener)

        controller.onUnpeekFinished(deskId)
        shellExecutor.flushAll()

        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)
    }

    @Test
    fun isAnyTaskMaximizedOrDoubleTiled_maximized_returnTrue() {
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        setUpFreeformTask(bounds = stableBounds)
        assertTrue(
            controller.isAnyTaskMaximizedOrDoubleTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrDoubleTiled_maximizedButExcluded_returnFalse() {
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        val task = setUpFreeformTask(bounds = stableBounds)
        assertFalse(
            controller.isAnyTaskMaximizedOrDoubleTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
                excludeTaskId = task.taskId,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrDoubleTiled_maximizedButInvisible_returnFalse() {
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        setUpFreeformTask(bounds = stableBounds, isVisible = false)
        assertFalse(
            controller.isAnyTaskMaximizedOrDoubleTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrDoubleTiled_singleTiled_returnFalse() {
        setUpFreeformTask(taskId = 1, isLeftTiled = true)
        setUpFreeformTask(taskId = 2)
        assertFalse(
            controller.isAnyTaskMaximizedOrDoubleTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrDoubleTiled_doubleTiled_returnTrue() {
        setUpFreeformTask(taskId = 1, isLeftTiled = true)
        setUpFreeformTask(taskId = 2, isRightTiled = true)
        assertTrue(
            controller.isAnyTaskMaximizedOrDoubleTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrDoubleTiled_doubleTiledButExcluded_returnFalse() {
        val task1 = setUpFreeformTask(taskId = 1, isLeftTiled = true)
        setUpFreeformTask(taskId = 2, isRightTiled = true)
        assertFalse(
            controller.isAnyTaskMaximizedOrDoubleTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
                excludeTaskId = task1.taskId,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrDoubleTiled_doubleTiledButInvisible_returnFalse() {
        setUpFreeformTask(taskId = 1, isLeftTiled = true)
        setUpFreeformTask(taskId = 2, isRightTiled = true, isVisible = false)
        assertFalse(
            controller.isAnyTaskMaximizedOrDoubleTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrDoubleTiled_targetDeskSatisfiesCondition_returnTrue() {
        val activeDeskId = DEFAULT_DISPLAY
        setUpFreeformTask(deskId = activeDeskId, taskId = 1)
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        val targetDeskId = activeDeskId + 1
        deskIds.add(targetDeskId)
        setUpFreeformTask(bounds = stableBounds, deskId = targetDeskId, taskId = 2)

        assertTrue(
            controller.isAnyTaskMaximizedOrDoubleTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
                targetDeskId = targetDeskId,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrDoubleTiled_targetDeskDoesNotSatisfyCondition_returnFalse() {
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        val activeDeskId = DEFAULT_DISPLAY
        setUpFreeformTask(bounds = stableBounds, deskId = activeDeskId, taskId = 1)
        val targetDeskId = activeDeskId + 1
        deskIds.add(targetDeskId)
        setUpFreeformTask(deskId = targetDeskId, taskId = 2)

        assertFalse(
            controller.isAnyTaskMaximizedOrDoubleTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
                targetDeskId = targetDeskId,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrDoubleTiled_pendingMaximizedTaskBounds_returnTrue() {
        setUpFreeformTask()
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        assertTrue(
            controller.isAnyTaskMaximizedOrDoubleTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
                pendingTaskBounds = stableBounds,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrSnapped_onlyFreeFormTaskIsRunning_returnFalse() {
        setUpFreeformTask()
        assertFalse(
            controller.isAnyTaskMaximizedOrTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrSnapped_fullScreenTaskIsRunning_returnTrue() {
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        setUpFreeformTask(bounds = stableBounds, isVisible = true)
        assertTrue(
            controller.isAnyTaskMaximizedOrTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrSnapped_splitScreenTaskIsRunning_returnTrue() {
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        setUpFreeformTask(
            bounds =
                Rect(
                    stableBounds.left,
                    stableBounds.top,
                    stableBounds.left + 500,
                    stableBounds.bottom,
                )
        )
        assertTrue(
            controller.isAnyTaskMaximizedOrTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrDoubleTiled_maximizedButInvisible_ignoreVisibilityTrue_returnTrue() {
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        setUpFreeformTask(bounds = stableBounds, isVisible = false)
        assertTrue(
            controller.isAnyTaskMaximizedOrDoubleTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
                ignoreVisibility = true,
            )
        )
    }

    @Test
    fun isAnyTaskMaximizedOrDoubleTiled_doubleTiledButInvisible_ignoreVisibilityTrue_returnTrue() {
        setUpFreeformTask(taskId = 1, isLeftTiled = true, isVisible = false)
        setUpFreeformTask(taskId = 2, isRightTiled = true, isVisible = false)
        assertTrue(
            controller.isAnyTaskMaximizedOrDoubleTiled(
                displayId = DEFAULT_DISPLAY,
                userId = DEFAULT_USER_ID,
                ignoreVisibility = true,
            )
        )
    }

    @Test
    @DisableFlags(com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_ANIMATION_DRIVEN_MAXIMIZE)
    @EnableFlags(
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_NON_RESIZABLE_MAXIMIZE_BUGFIX,
    )
    fun handleToggleTaskSize_animationDrivenMaximizeDisabled_notCoveringAllSpace_noScrim() {
        controller.addDesktopScrimListener(desktopScrimListener, shellExecutor)
        val taskInfo = setUpFreeformTask(displayId = DEFAULT_DISPLAY)
        val destinationBounds = Rect(0, 250, 800, 650)

        controller.handleToggleTaskSize(
            willMaximize = true,
            taskInfo = taskInfo,
            shouldRestoreToSnap = false,
            destinationBounds = destinationBounds,
        )
        shellExecutor.flushAll()

        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, false)
    }

    @Test
    @EnableFlags(
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_ANIMATION_DRIVEN_MAXIMIZE,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_NON_RESIZABLE_MAXIMIZE_BUGFIX,
    )
    fun handleToggleTaskSize_animationDrivenMaximizeEnabled_notCoveringAllSpace_noScrim() {
        controller.addDesktopScrimListener(desktopScrimListener, shellExecutor)
        val taskInfo = setUpFreeformTask(displayId = DEFAULT_DISPLAY)
        val destinationBounds = Rect(0, 250, 800, 650)

        controller.handleToggleTaskSize(
            willMaximize = true,
            taskInfo = taskInfo,
            shouldRestoreToSnap = false,
            destinationBounds = destinationBounds,
        )
        controller.onTaskAnimationFinished(taskInfo.taskId)
        shellExecutor.flushAll()

        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, false)
    }

    @Test
    @EnableFlags(
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_ANIMATION_DRIVEN_MAXIMIZE,
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_NON_RESIZABLE_MAXIMIZE_BUGFIX,
    )
    fun handleToggleTaskSize_willMaximize_scrimNotAppliedImmediately() {
        val task = setUpFreeformTask()

        controller.handleToggleTaskSize(
            willMaximize = true,
            taskInfo = task,
            shouldRestoreToSnap = false,
            destinationBounds = Rect(0, 0, 1000, 1000),
        )
        shellExecutor.flushAll()

        verify(desktopScrimListener, never()).onDesktopScrimEffectChanged(anyInt(), anyBoolean())
    }

    @Test
    @DisableFlags(com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_ANIMATION_DRIVEN_MAXIMIZE)
    @EnableFlags(
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_NON_RESIZABLE_MAXIMIZE_BUGFIX,
    )
    fun handleToggleTaskSize_willMaximize_coversAllSpace_showScrim() {
        controller.addDesktopScrimListener(desktopScrimListener, shellExecutor)
        val taskInfo = setUpFreeformTask(displayId = DEFAULT_DISPLAY)
        val destinationBounds = Rect(0, 0, 1000, 1000)

        controller.handleToggleTaskSize(
            willMaximize = true,
            taskInfo = taskInfo,
            shouldRestoreToSnap = false,
            destinationBounds = destinationBounds,
        )
        shellExecutor.flushAll()
        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)
    }

    @Test
    @EnableFlags(
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_ANIMATION_DRIVEN_MAXIMIZE,
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
    )
    fun onTaskAnimationBoundsChanged_crossesThreshold_appliesScrim() {
        val task = setUpFreeformTask()
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        controller.handleToggleTaskSize(
            willMaximize = true,
            taskInfo = task,
            shouldRestoreToSnap = false,
            destinationBounds = stableBounds,
        )

        // Bounds far from top
        controller.onTaskAnimationBoundsChanged(task.taskId, Rect(0, 100, 100, 200))
        shellExecutor.flushAll()
        verify(desktopScrimListener, never()).onDesktopScrimEffectChanged(anyInt(), anyBoolean())

        // Bounds cross 40px threshold
        controller.onTaskAnimationBoundsChanged(
            task.taskId,
            Rect(stableBounds.left, stableBounds.top + 30, stableBounds.right, stableBounds.bottom),
        )
        shellExecutor.flushAll()
        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)
    }

    @Test
    @DisableFlags(
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_ANIMATION_DRIVEN_MAXIMIZE,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_NON_RESIZABLE_MAXIMIZE_BUGFIX,
    )
    @EnableFlags(com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR)
    fun handleToggleTaskSize_flagDisabled_willMaximize_showScrim() {
        controller.addDesktopScrimListener(desktopScrimListener, shellExecutor)
        val taskInfo = setUpFreeformTask(displayId = DEFAULT_DISPLAY)
        val destinationBounds = Rect(0, 250, 800, 650)

        controller.handleToggleTaskSize(
            willMaximize = true,
            taskInfo = taskInfo,
            shouldRestoreToSnap = false,
            destinationBounds = destinationBounds,
        )
        shellExecutor.flushAll()

        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)
    }

    @Test
    @EnableFlags(
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_ANIMATION_DRIVEN_MAXIMIZE,
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
    )
    fun onTaskAnimationFinished_appliesScrimAndCleansUpState() {
        val task = setUpFreeformTask()
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        controller.handleToggleTaskSize(
            willMaximize = true,
            taskInfo = task,
            shouldRestoreToSnap = false,
            destinationBounds = stableBounds,
        )

        controller.onTaskAnimationFinished(task.taskId)
        shellExecutor.flushAll()

        // Scrim is applied as a fallback
        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)
        clearInvocations(desktopScrimListener)

        // Bounds cross threshold after cleanup - should NOT apply scrim again
        controller.onTaskAnimationBoundsChanged(
            task.taskId,
            Rect(stableBounds.left, stableBounds.top + 30, stableBounds.right, stableBounds.bottom),
        )
        shellExecutor.flushAll()
        verify(desktopScrimListener, never()).onDesktopScrimEffectChanged(anyInt(), anyBoolean())
    }

    @Test
    @DisableFlags(com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_ANIMATION_DRIVEN_MAXIMIZE)
    @EnableFlags(com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR)
    fun handleToggleTaskSize_flagDisabled_appliesScrimImmediately() {
        val task = setUpFreeformTask()

        controller.handleToggleTaskSize(
            willMaximize = true,
            taskInfo = task,
            shouldRestoreToSnap = false,
            destinationBounds = Rect(0, 0, 1000, 1000),
        )
        shellExecutor.flushAll()

        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)
    }

    @Test
    @EnableFlags(
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_ANIMATION_DRIVEN_MAXIMIZE,
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
    )
    fun handleToggleTaskSize_willRestore_scrimRemovedImmediately() {
        val task = setUpFreeformTask()
        controller.updateDesktopScrim(DEFAULT_DISPLAY, true)
        shellExecutor.flushAll()
        clearInvocations(desktopScrimListener)

        controller.handleToggleTaskSize(
            willMaximize = false,
            taskInfo = task,
            shouldRestoreToSnap = false,
            destinationBounds = Rect(),
        )
        shellExecutor.flushAll()

        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, false)
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_STABLE_BOUNDS_LISTENER_BUGFIX)
    fun onInit_addsDisplayWindowListener() {
        controller.onInit()
        verify(displayController).addDisplayWindowListener(controller)
    }

    @Test
    @EnableFlags(
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_FIX_WALLPAPER_DIM_ISSUES_26Q2,
    )
    fun onStableInsetsChanging_updateDesktopScrim() {
        controller.onInit()
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        setUpFreeformTask(bounds = stableBounds)
        clearInvocations(desktopScrimListener)

        controller.onStableInsetsChanging(DEFAULT_DISPLAY, displayLayout)
        shellExecutor.flushAll()

        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)
    }

    @Test
    @EnableFlags(
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_FIX_WALLPAPER_DIM_ISSUES_26Q2,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_STABLE_INSETS_CHANGING_FLICKER_BUGFIX,
    )
    fun onStableInsetsChanging_scrimApplied_skipsUpdate() {
        controller.onInit()
        // Apply the scrim effect initially.
        controller.updateDesktopScrim(DEFAULT_DISPLAY, true /* applyLightOutEffect */)
        shellExecutor.flushAll()
        clearInvocations(desktopScrimListener)

        // Trigger onStableInsetsChanging().
        controller.onStableInsetsChanging(DEFAULT_DISPLAY, displayLayout)
        shellExecutor.flushAll()

        // Since the scrim was already applied, the update should be skipped.
        verify(desktopScrimListener, never()).onDesktopScrimEffectChanged(any(), anyBoolean())
    }

    @Test
    @EnableFlags(
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_FIX_WALLPAPER_DIM_ISSUES_26Q2,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_STABLE_INSETS_CHANGING_FLICKER_BUGFIX,
    )
    fun onStableInsetsChanging_scrimNotApplied_doesNotSkipUpdate() {
        controller.onInit()
        // Ensure scrim is not applied initially.
        controller.updateDesktopScrim(DEFAULT_DISPLAY, false /* applyLightOutEffect */)
        shellExecutor.flushAll()

        // Set up a maximized task so that stable insets changing triggers scrim enable.
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        setUpFreeformTask(bounds = stableBounds)
        clearInvocations(desktopScrimListener)

        // Trigger onStableInsetsChanging().
        controller.onStableInsetsChanging(DEFAULT_DISPLAY, displayLayout)
        shellExecutor.flushAll()

        // Since the scrim was not applied, the update should not be skipped and scrim should be
        // enabled.
        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_TRANSITION_OBSERVER_BUGFIX)
    fun onInit_registersTransitionObserver() {
        controller.onInit()
        verify(transitions).registerObserver(controller)
    }

    @Test
    @EnableFlags(
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_FIX_WALLPAPER_DIM_ISSUES_26Q2,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_TRANSITION_OBSERVER_BUGFIX,
    )
    fun onTransitionFinished_pipRestore_updatesScrim() {
        controller.onInit()
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        val taskInfo = setUpFreeformTask(bounds = stableBounds)
        clearInvocations(desktopScrimListener)

        val transition = Binder()
        val change =
            Change(WindowContainerToken(mock<IWindowContainerToken>()), mock<SurfaceControl>())
        change.taskInfo = taskInfo
        val info = TransitionInfoBuilder(Transitions.TRANSIT_EXIT_PIP, 0).addChange(change).build()

        controller.onTransitionReady(transition, info, mock(), mock())
        controller.onTransitionFinished(transition, aborted = false)
        shellExecutor.flushAll()

        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)
    }

    @Test
    @EnableFlags(
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_FIX_WALLPAPER_DIM_ISSUES_26Q2,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_TRANSITION_OBSERVER_BUGFIX,
    )
    fun onTransitionFinished_nonPipRestore_doesNotUpdateScrim() {
        controller.onInit()
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        val taskInfo = setUpFreeformTask(bounds = stableBounds)
        clearInvocations(desktopScrimListener)

        val transition = Binder()
        val change =
            Change(WindowContainerToken(mock<IWindowContainerToken>()), mock<SurfaceControl>())
        change.taskInfo = taskInfo
        // Use a different transition type
        val info = TransitionInfoBuilder(TRANSIT_OPEN, 0).addChange(change).build()

        controller.onTransitionReady(transition, info, mock(), mock())
        controller.onTransitionFinished(transition, aborted = false)
        shellExecutor.flushAll()

        verify(desktopScrimListener, never()).onDesktopScrimEffectChanged(anyInt(), anyBoolean())
    }

    @Test
    @EnableFlags(
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_FIX_WALLPAPER_DIM_ISSUES_26Q2,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_TRANSITION_OBSERVER_BUGFIX,
    )
    fun onTransitionFinished_pipRestoreAborted_doesNotUpdateScrim() {
        controller.onInit()
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        val taskInfo = setUpFreeformTask(bounds = stableBounds)
        clearInvocations(desktopScrimListener)

        val transition = Binder()
        val change =
            Change(WindowContainerToken(mock<IWindowContainerToken>()), mock<SurfaceControl>())
        change.taskInfo = taskInfo
        val info = TransitionInfoBuilder(Transitions.TRANSIT_EXIT_PIP, 0).addChange(change).build()

        controller.onTransitionReady(transition, info, mock(), mock())
        controller.onTransitionFinished(transition, aborted = true)
        shellExecutor.flushAll()

        verify(desktopScrimListener, never()).onDesktopScrimEffectChanged(anyInt(), anyBoolean())
    }

    @Test
    @EnableFlags(
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_FIX_WALLPAPER_DIM_ISSUES_26Q2,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_TRANSITION_OBSERVER_BUGFIX,
    )
    fun onTransitionFinished_pipRestoreMerged_updatesScrim() {
        controller.onInit()
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        val taskInfo = setUpFreeformTask(bounds = stableBounds)
        clearInvocations(desktopScrimListener)

        val pipTransition = Binder()
        val change =
            Change(WindowContainerToken(mock<IWindowContainerToken>()), mock<SurfaceControl>())
        change.taskInfo = taskInfo
        val info = TransitionInfoBuilder(Transitions.TRANSIT_EXIT_PIP, 0).addChange(change).build()

        controller.onTransitionReady(pipTransition, info, mock(), mock())

        val playingTransition = Binder()
        controller.onTransitionMerged(pipTransition, playingTransition)

        controller.onTransitionFinished(playingTransition, aborted = false)
        shellExecutor.flushAll()

        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)
    }

    @Test
    @EnableFlags(
        com.android.systemui.Flags.FLAG_OPAQUE_STATUS_BAR,
        com.android.window.flags.Flags.FLAG_FIX_WALLPAPER_DIM_ISSUES_26Q2,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_TRANSITION_OBSERVER_BUGFIX,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_DISPLAY_LAYOUT_CHANGE_TRANSITION_BUGFIX,
    )
    fun onTransitionFinished_trackedTransitionAborted_flagEnabled_updatesScrim() {
        controller.onInit()
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        setUpFreeformTask(bounds = stableBounds)
        clearInvocations(desktopScrimListener)

        val transition = Binder()
        controller.trackTransitionToUpdateScrim(transition, ignoreAborted = true)

        controller.onTransitionFinished(transition, aborted = true)
        shellExecutor.flushAll()

        verify(desktopScrimListener).onDesktopScrimEffectChanged(DEFAULT_DISPLAY, true)
    }
}

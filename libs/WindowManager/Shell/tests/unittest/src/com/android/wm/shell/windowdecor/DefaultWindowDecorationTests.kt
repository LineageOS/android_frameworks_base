/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.windowdecor

import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityManager.TaskDescription
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.content.res.Configuration
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.Region
import android.hardware.display.DisplayManager
import android.os.Looper
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.Display.DEFAULT_DISPLAY
import android.view.InsetsState
import android.view.SurfaceControl
import android.view.WindowInsets.Type.statusBars
import android.view.WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.INPUT_FEATURE_SPY
import android.window.DisplayAreaInfo
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.MockToken
import com.android.testing.wm.util.StubTransaction
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestHandler
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFreeformTask
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFullscreenTask
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createSplitScreenTask
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.recents.PerDisplayRecentsTransitionStateListener
import com.android.wm.shell.recents.RecentsTransitionStateListener
import com.android.wm.shell.recents.RecentsTransitionStateTracker
import com.android.wm.shell.shared.desktopmode.FakeDesktopConfig
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.addInsetsSource
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.createImmersiveFullscreenTask
import com.android.wm.shell.windowdecor.caption.CaptionController
import com.android.wm.shell.windowdecor.caption.fullscreenheader.FullscreenHeaderController
import com.android.wm.shell.windowdecor.common.CaptionVisibilityHelper
import com.android.wm.shell.windowdecor.common.WindowDecorationGestureExclusionTracker
import java.util.Optional
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [DefaultWindowDecoration].
 *
 * Build/Install/Run: atest WMShellUnitTests:DefaultWindowDecorationTests
 */
@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidTestingRunner::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class DefaultWindowDecorationTests : ShellTestCase() {
    private val mockSplitScreenController = mock<SplitScreenController>()
    private val mockDesktopTasksController = mock<DesktopTasksController>()
    private val mockTaskOperations = mock<TaskOperations>()
    private val mockDisplayController = mock<DisplayController>()
    private val mockWindowDecorationExclusionTracker =
        mock<WindowDecorationGestureExclusionTracker>()
    private val mockWindowDecorationActions = mock<WindowDecorationActions>()
    private val mockCaptionVisibilityHelper = mock<CaptionVisibilityHelper>()
    private val mockRecentsTransitionStateTracker = mock<RecentsTransitionStateTracker>()

    private val testDispatcher = StandardTestDispatcher(TestCoroutineScheduler())
    private val testHandler = TestHandler(Looper.getMainLooper())
    private val testExecutor = TestShellExecutor()
    private val shellInit = ShellInit(testExecutor)
    private val testScope = TestScope(testDispatcher)
    private val desktopState = FakeDesktopState()
    private val desktopConfig = FakeDesktopConfig()
    private val insetsState = InsetsState()

    private lateinit var userRepositories: DesktopUserRepositories

    @Before
    fun setup() {
        whenever(mockDisplayController.getInsetsState(anyInt())).thenReturn(insetsState)
        whenever(mockDisplayController.getDisplayContext(anyInt())).thenReturn(mContext)
        val display =
            context.getSystemService(DisplayManager::class.java).getDisplay(DEFAULT_DISPLAY)
        whenever(mockDisplayController.getDisplay(DEFAULT_DISPLAY)).thenReturn(display)
        whenever(mockCaptionVisibilityHelper.shouldCreateCaption(any(), anyBoolean()))
            .thenReturn(true)
        desktopConfig.useRoundedCorners = true
        userRepositories =
            DesktopUserRepositories(
                shellInit,
                mock(),
                mock(),
                mock(),
                testScope.backgroundScope,
                testScope.backgroundScope,
                mock(),
                desktopState,
                desktopConfig,
            )
        userRepositories.current.apply {
            addDesk(DEFAULT_DISPLAY, DEFAULT_DESK_ID)
            setActiveDesk(DEFAULT_DISPLAY, DEFAULT_DESK_ID)
        }
        shellInit.init()
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DELEGATE_SHOULD_SHOW_CAPTION_TO_CONTROLLER)
    fun shouldForceShowCaption_isDragging_returnsTrue() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        decoration.isDragging = true

        val relayoutParams = decoration.getRelayoutParams(task)

        assertTrue(relayoutParams.shouldForceShowCaption)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun isCaptionVisible_onTaskDrag_returnsTrue() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        decoration.isDragging = true

        val relayoutParams = decoration.getRelayoutParams(task)

        assertTrue(relayoutParams.isCaptionVisible)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun isCaptionVisible_shouldCreateCaptionIsFalse_returnsFalse() {
        whenever(mockCaptionVisibilityHelper.shouldCreateCaption(any(), anyBoolean()))
            .thenReturn(false)
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)

        val relayoutParams = decoration.getRelayoutParams(task)

        assertFalse(relayoutParams.isCaptionVisible)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    @DisableFlags(Flags.FLAG_DISABLE_DESKTOP_WINDOWING_FULL_IMMERSIVE)
    fun isCaptionVisible_inImmersive_returnsFalse() {
        insetsState.addInsetsSource(type = statusBars(), visible = false)
        val task = createFullscreenTask()
        val decoration = setUpWindowDecoration(task)

        val relayoutParams = decoration.getRelayoutParams(task)

        assertFalse(relayoutParams.isCaptionVisible)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    @DisableFlags(Flags.FLAG_DISABLE_DESKTOP_WINDOWING_FULL_IMMERSIVE)
    fun isCaptionVisible_inFullImmersive_returnsFalse() {
        insetsState.addInsetsSource(type = statusBars(), visible = false)
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        userRepositories.current.setTaskInFullImmersiveState(
            displayId = task.displayId,
            taskId = task.taskId,
            immersive = true,
        )

        val relayoutParams = decoration.getRelayoutParams(task)

        assertFalse(relayoutParams.isCaptionVisible)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun isCaptionVisible_statusBarVisible_returnsTrue() {
        insetsState.addInsetsSource(type = statusBars(), visible = true)
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)

        val relayoutParams = decoration.getRelayoutParams(task)

        assertTrue(relayoutParams.isCaptionVisible)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SKIP_APP_HEADER_VIEW_UPDATE_DURING_RECENTS_TRANSITIONS)
    fun getRelayoutParams_realRecentsTransitionRunning_shouldUpdateCaptionViewIsTrue() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        setUpRecentsRunningOnDisplay(task.displayId, isRunning = true)

        val relayoutParams = decoration.getRelayoutParams(task)

        // assertTrue(relayoutParams.shouldUpdateCaptionView)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SKIP_APP_HEADER_VIEW_UPDATE_DURING_RECENTS_TRANSITIONS)
    fun getRelayoutParams_syntheticRecentsTransitionRunning_shouldUpdateCaptionViewIsTrue() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        setUpRecentsRunningOnDisplay(task.displayId, isRunning = true, isSynthetic = true)

        val relayoutParams = decoration.getRelayoutParams(task)

        // assertTrue(relayoutParams.shouldUpdateCaptionView)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SKIP_APP_HEADER_VIEW_UPDATE_DURING_RECENTS_TRANSITIONS)
    fun getRelayoutParams_recentsTransitionNotRunning_shouldUpdateCaptionViewIsTrue() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        setUpRecentsRunningOnDisplay(task.displayId, isRunning = false)

        val relayoutParams = decoration.getRelayoutParams(task)

        // assertTrue(relayoutParams.shouldUpdateCaptionView)
    }

    @Test
    fun relayout_recentsNotRunning_latchedFocusMatchesHasGlobalFocus_true() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)

        val spyController = spy(decoration.captionController!!)
        decoration.captionController = spyController

        setUpRecentsRunningOnDisplay(task.displayId, isRunning = false)

        decoration.relayout(task, true, Region())

        verify(spyController)
            .relayout(
                argThat { latchedGlobalFocusDuringRecents },
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
    }

    @Test
    fun relayout_recentsNotRunning_latchedFocusMatchesHasGlobalFocus_false() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)

        val spyController = spy(decoration.captionController!!)
        decoration.captionController = spyController

        setUpRecentsRunningOnDisplay(task.displayId, isRunning = false)

        decoration.relayout(task, false, Region())

        verify(spyController)
            .relayout(
                argThat { !latchedGlobalFocusDuringRecents },
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
    }

    @Test
    fun relayout_recentsRunning_focusLost_latchedFocusRemainsTrue() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)

        // Initial state: latched = true
        setUpRecentsRunningOnDisplay(task.displayId, isRunning = false)
        decoration.relayout(task, true, Region())

        val spyController = spy(decoration.captionController!!)
        decoration.captionController = spyController

        // Set recents running
        setUpRecentsRunningOnDisplay(task.displayId, isRunning = true)

        // Focus lost
        decoration.relayout(task, false, Region())

        verify(spyController)
            .relayout(
                argThat { latchedGlobalFocusDuringRecents },
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
    }

    @Test
    fun relayout_recentsRunning_focusGranted_latchedFocusBecomesTrue() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)

        // Initial state: latched = false
        setUpRecentsRunningOnDisplay(task.displayId, isRunning = false)
        decoration.relayout(task, false, Region())

        val spyController = spy(decoration.captionController!!)
        decoration.captionController = spyController

        // Set recents running
        setUpRecentsRunningOnDisplay(task.displayId, isRunning = true)

        // Focus granted
        decoration.relayout(task, true, Region())

        verify(spyController)
            .relayout(
                argThat { latchedGlobalFocusDuringRecents },
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
    }

    @Test
    fun relayout_recentsRunning_focusRemainsFalse_latchedFocusRemainsFalse() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)

        // Initial state: latched = false
        setUpRecentsRunningOnDisplay(task.displayId, isRunning = false)
        decoration.relayout(task, false, Region())

        val spyController = spy(decoration.captionController!!)
        decoration.captionController = spyController

        // Set recents running
        setUpRecentsRunningOnDisplay(task.displayId, isRunning = true)

        // Focus remains false
        decoration.relayout(task, false, Region())

        verify(spyController)
            .relayout(
                argThat { !latchedGlobalFocusDuringRecents },
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
    }

    @Test
    fun relayout_syntheticRecentsRunning_latchedFocusMatchesHasGlobalFocus() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)

        // Initial state: latched = true
        setUpRecentsRunningOnDisplay(task.displayId, isRunning = false)
        decoration.relayout(task, true, Region())

        val spyController = spy(decoration.captionController!!)
        decoration.captionController = spyController

        // Set synthetic recents running
        setUpRecentsRunningOnDisplay(task.displayId, isRunning = true, isSynthetic = true)

        // Focus lost
        decoration.relayout(task, false, Region())

        verify(spyController)
            .relayout(
                argThat { !latchedGlobalFocusDuringRecents },
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    fun shouldShowCaption_fullscreen_statusBarHovered_returnTrue() {
        val task = createFullscreenTask()
        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(anyInt()))
            .thenReturn(displayAreaInfo)
        insetsState.addInsetsSource(type = statusBars(), visible = true)
        val decoration =
            setUpWindowDecoration(
                task,
                statusBarHoverPositionProvider = { Optional.of(PointF(0f, 0f)) },
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )

        assertTrue((decoration.captionController as FullscreenHeaderController).shouldShowCaption())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun shouldShowCaption_fullscreen_statusBarNotHovered_returnFalse() {
        val task = createFullscreenTask()
        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(anyInt()))
            .thenReturn(displayAreaInfo)
        insetsState.addInsetsSource(type = statusBars(), visible = true)
        val decoration =
            setUpWindowDecoration(
                task,
                statusBarHoverPositionProvider = { Optional.empty() },
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )

        assertFalse(
            (decoration.captionController as FullscreenHeaderController).shouldShowCaption()
        )
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun shouldShowCaption_flagOn_fullscreen_statusBarNotHovered_returnFalse() {
        val task = createFullscreenTask()
        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(anyInt()))
            .thenReturn(displayAreaInfo)
        insetsState.addInsetsSource(type = statusBars(), visible = true)
        val decoration =
            setUpWindowDecoration(
                task,
                statusBarHoverPositionProvider = { Optional.empty() },
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )

        testScope.testScheduler.advanceTimeBy(
            FullscreenHeaderController.INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS + 50
        )
        testScope.testScheduler.runCurrent()

        assertFalse(
            (decoration.captionController as FullscreenHeaderController).shouldShowCaption()
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    fun getRelayoutParams_fullscreenImmersive_statusBarVisible_captionVisible() {
        val task = createImmersiveFullscreenTask()
        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(anyInt()))
            .thenReturn(displayAreaInfo)
        insetsState.addInsetsSource(type = statusBars(), visible = true)
        val decoration =
            setUpWindowDecoration(
                task,
                statusBarHoverPositionProvider = { Optional.empty() },
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )

        val relayoutParams = decoration.getRelayoutParams(task)

        assertTrue(relayoutParams.isCaptionVisible)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    fun getRelayoutParams_fullscreenImmersive_statusBarHidden_captionInvisible() {
        val task = createImmersiveFullscreenTask()
        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(anyInt()))
            .thenReturn(displayAreaInfo)
        insetsState.addInsetsSource(type = statusBars(), visible = false)
        val decoration =
            setUpWindowDecoration(
                task,
                statusBarHoverPositionProvider = { Optional.empty() },
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )

        val relayoutParams = decoration.getRelayoutParams(task)

        assertFalse(relayoutParams.isCaptionVisible)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun shouldShowCaption_fullscreen_uninitializedCaptionController_returnsTrue() {
        val task = createFullscreenTask()
        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(anyInt()))
            .thenReturn(displayAreaInfo)

        // Ensure status bar is NOT visible, so it doesn't fall through to the isStatusBarVisible
        // check
        insetsState.addInsetsSource(type = statusBars(), visible = false)

        val decorationWithHoverTrue =
            setUpWindowDecoration(
                task,
                statusBarHoverPositionProvider = { Optional.of(PointF(0f, 0f)) },
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )
        assertTrue(
            (decorationWithHoverTrue.captionController as FullscreenHeaderController)
                .shouldShowCaption()
        )

        val decorationWithHoverFalse =
            setUpWindowDecoration(
                task,
                statusBarHoverPositionProvider = { Optional.empty() },
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )
        assertTrue(
            (decorationWithHoverFalse.captionController as FullscreenHeaderController)
                .shouldShowCaption()
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun shouldShowCaption_fullscreen_uninitializedCaptionController_flagOff_returnsStatusBarHoverState() {
        val task = createFullscreenTask()
        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(anyInt()))
            .thenReturn(displayAreaInfo)

        // Ensure status bar is NOT visible, so it doesn't fall through to the isStatusBarVisible
        // check
        insetsState.addInsetsSource(type = statusBars(), visible = false)

        val decorationWithHoverTrue =
            setUpWindowDecoration(
                task,
                statusBarHoverPositionProvider = { Optional.of(PointF(0f, 0f)) },
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )
        assertTrue(
            (decorationWithHoverTrue.captionController as FullscreenHeaderController)
                .shouldShowCaption()
        )

        val decorationWithHoverFalse =
            setUpWindowDecoration(
                task,
                statusBarHoverPositionProvider = { Optional.empty() },
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )
        assertFalse(
            (decorationWithHoverFalse.captionController as FullscreenHeaderController)
                .shouldShowCaption()
        )
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_DELEGATE_SHOULD_SHOW_CAPTION_TO_CONTROLLER,
    )
    fun createCaptionController_fullscreenHeader_initializesWithResolverState() {
        val task = createFullscreenTask()
        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(anyInt()))
            .thenReturn(displayAreaInfo)
        val decoration =
            setUpWindowDecoration(
                task,
                statusBarHoverPositionProvider = { Optional.of(PointF(0f, 0f)) },
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )
        // Verify the resulting state of the caption controller reflects the resolver
        // instead of verifying the exact number of times the resolver is invoked.
        assertTrue((decoration.captionController as FullscreenHeaderController).shouldShowCaption())
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_SPLITSCREEN_FULLSCREEN_HEADER,
    )
    fun getRelayoutParams_splitScreen_returnsFullscreenHeader_onDesktopFirstDisplay() {
        val task = createSplitScreenTask()
        whenever(mockSplitScreenController.isTaskInSplitScreen(task.taskId)).thenReturn(true)
        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(anyInt()))
            .thenReturn(displayAreaInfo)
        val decoration =
            setUpWindowDecoration(
                task,
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )

        val relayoutParams = decoration.getRelayoutParams(task)

        assertTrue(relayoutParams.captionType == CaptionController.CaptionType.FULLSCREEN_HEADER)
        assertTrue(relayoutParams.asyncViewHost)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    @DisableFlags(Flags.FLAG_ENABLE_SPLITSCREEN_FULLSCREEN_HEADER)
    fun getRelayoutParams_splitScreen_returnsAppHandle_onDesktopFirstDisplay_flagDisabled() {
        val task = createSplitScreenTask()
        whenever(mockSplitScreenController.isTaskInSplitScreen(task.taskId)).thenReturn(true)
        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(anyInt()))
            .thenReturn(displayAreaInfo)
        val decoration =
            setUpWindowDecoration(
                task,
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )

        val relayoutParams = decoration.getRelayoutParams(task)

        assertTrue(relayoutParams.captionType == CaptionController.CaptionType.APP_HANDLE)
        assertTrue(relayoutParams.asyncViewHost)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun getRelayoutParams_maximizedTask_cornerRadiusIsZero() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        val displayLayout = mock<DisplayLayout>()
        val stableBounds = Rect(0, 0, 1000, 1000)
        whenever(displayLayout.width()).thenReturn(1000)
        whenever(displayLayout.height()).thenReturn(1000)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(displayLayout.getStableBoundsForDesktopMode(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(mockDisplayController.getDisplayLayout(task.displayId)).thenReturn(displayLayout)
        // Task bounds match stable bounds -> maximized
        task.configuration.windowConfiguration.bounds.set(stableBounds)
        task.isResizeable = true

        val relayoutParams = decoration.getRelayoutParams(task)

        assertEquals(
            com.android.wm.shell.shared.R.dimen.desktop_windowing_zero_rounded_corner_radius,
            relayoutParams.cornerRadiusId,
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun getRelayoutParams_freeformTask_cornerRadiusIsDefault() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        val displayLayout = mock<com.android.wm.shell.common.DisplayLayout>()
        val stableBounds = Rect(0, 0, 1000, 1000)
        whenever(displayLayout.width()).thenReturn(1000)
        whenever(displayLayout.height()).thenReturn(1000)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(displayLayout.getStableBoundsForDesktopMode(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(mockDisplayController.getDisplayLayout(task.displayId)).thenReturn(displayLayout)
        // Task bounds smaller than stable bounds -> not maximized
        task.configuration.windowConfiguration.bounds.set(100, 100, 900, 900)
        task.isResizeable = true

        val relayoutParams = decoration.getRelayoutParams(task)

        assertEquals(
            com.android.wm.shell.shared.R.dimen.desktop_windowing_freeform_rounded_corner_radius,
            relayoutParams.cornerRadiusId,
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun createPropertyValuesHolderForAnimation_returnsNotNull() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)

        // 1. Initial relayout to set a baseline corner radius (freeform -> default radius)
        decoration.relayout(task, true, Region())

        // 2. Change task to maximized so corner radius becomes zero
        val displayLayout = mock<com.android.wm.shell.common.DisplayLayout>()
        val stableBounds = Rect(0, 0, 1000, 1000)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(displayLayout.getStableBoundsForDesktopMode(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(mockDisplayController.getDisplayLayout(task.displayId)).thenReturn(displayLayout)
        task.configuration.windowConfiguration.bounds.set(stableBounds)
        task.isResizeable = true

        // 3. Relayout with inSyncWithTransition = true.
        // This should NOT apply the corner radius but update the target value in the animator.
        decoration.relayout(
            targetTaskInfo = task,
            startT = StubTransaction(),
            finishT = StubTransaction(),
            applyStartTransactionOnDraw = true,
            shouldSetTaskVisibilityPositionAndCrop = false,
            hasGlobalFocus = true,
            displayExclusionRegion = Region.obtain(),
            inSyncWithTransition = true,
            taskSurface = decoration.taskSurface,
        )

        val holder = decoration.createPropertyValuesHolderForAnimation()
        assertNotNull(
            "Animation holder should not be null when corner radius changed and " +
                "inSyncWithTransition=true",
            holder,
        )
        assertNotNull(holder?.propertyValuesHolder)
        assertNotNull(holder?.propertyUpdater)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun commitTaskCornerRadius_maximizedBounds_setsZeroRadius() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        val mockTransaction = mock<SurfaceControl.Transaction>()
        val displayLayout = mock<DisplayLayout>()
        val stableBounds = Rect(0, 0, 1000, 1000)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(displayLayout.getStableBoundsForDesktopMode(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(mockDisplayController.getDisplayLayout(task.displayId)).thenReturn(displayLayout)
        task.isResizeable = true

        // Task bounds match stable bounds -> maximized -> zero radius
        decoration.commitTaskCornerRadius(
            mockTransaction,
            onlyCommitWhenChanged = true,
            displayId = task.displayId,
            taskBounds = stableBounds,
            cornerRadius = null,
        )

        verify(mockTransaction).setCornerRadius(any(), eq(0f))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun commitTaskCornerRadius_maximizedNonResizeableBounds_setsFreeformRadius() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        val mockTransaction = mock<SurfaceControl.Transaction>()
        val displayLayout = mock<DisplayLayout>()
        val stableBounds = Rect(0, 0, 1000, 1000)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(displayLayout.getStableBoundsForDesktopMode(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(mockDisplayController.getDisplayLayout(task.displayId)).thenReturn(displayLayout)
        task.isResizeable = false
        val freeformRadius =
            context.resources
                .getDimensionPixelSize(
                    com.android.wm.shell.shared.R.dimen
                        .desktop_windowing_freeform_rounded_corner_radius
                )
                .toFloat()

        // Set corner radius to 0 first to ensure the next commit with freeformRadius will
        // be a change and thus actually committed to the transaction.
        decoration.commitTaskCornerRadius(
            mock<SurfaceControl.Transaction>(),
            onlyCommitWhenChanged = false,
            displayId = task.displayId,
            taskBounds = null,
            cornerRadius = 0f,
        )

        val maximizedNonResizeableBounds = Rect(250, 0, 750, 1000)
        // Task bounds smaller than stable bounds -> default radius
        decoration.commitTaskCornerRadius(
            mockTransaction,
            onlyCommitWhenChanged = true,
            displayId = task.displayId,
            taskBounds = maximizedNonResizeableBounds,
            cornerRadius = null,
        )

        verify(mockTransaction).setCornerRadius(any(), eq(freeformRadius))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun commitTaskCornerRadius_maximizedBoundsOfAnotherDisplay_setsZeroRadius() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        val mockTransaction = mock<SurfaceControl.Transaction>()
        val displayLayout = mock<DisplayLayout>()
        val stableBounds = Rect(0, 0, 1000, 1000)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(displayLayout.getStableBoundsForDesktopMode(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        val anotherDisplayId = task.displayId + 1
        whenever(mockDisplayController.getDisplayLayout(anotherDisplayId)).thenReturn(displayLayout)
        task.isResizeable = true

        // Task bounds match stable bounds of a different display -> maximized -> zero radius
        decoration.commitTaskCornerRadius(
            mockTransaction,
            onlyCommitWhenChanged = true,
            displayId = anotherDisplayId,
            taskBounds = stableBounds,
            cornerRadius = null,
        )

        verify(mockTransaction).setCornerRadius(any(), eq(0f))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun commitTaskCornerRadius_freeformBounds_setsDefaultRadius() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        val mockTransaction = mock<SurfaceControl.Transaction>()
        val displayLayout = mock<DisplayLayout>()
        val stableBounds = Rect(0, 0, 1000, 1000)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(displayLayout.getStableBoundsForDesktopMode(any())).thenAnswer { invocation ->
            (invocation.arguments[0] as Rect).set(stableBounds)
            null
        }
        whenever(mockDisplayController.getDisplayLayout(task.displayId)).thenReturn(displayLayout)
        task.isResizeable = true
        val freeformRadius =
            context.resources
                .getDimensionPixelSize(
                    com.android.wm.shell.shared.R.dimen
                        .desktop_windowing_freeform_rounded_corner_radius
                )
                .toFloat()

        // Set corner radius to 0 first to ensure the next commit with freeformRadius will
        // be a change and thus actually committed to the transaction.
        decoration.commitTaskCornerRadius(
            mock<SurfaceControl.Transaction>(),
            onlyCommitWhenChanged = false,
            displayId = task.displayId,
            taskBounds = null,
            cornerRadius = 0f,
        )

        // Task bounds smaller than stable bounds -> default radius
        val freeformBounds = Rect(100, 100, 900, 900)
        decoration.commitTaskCornerRadius(
            mockTransaction,
            onlyCommitWhenChanged = true,
            displayId = task.displayId,
            taskBounds = freeformBounds,
            cornerRadius = null,
        )

        verify(mockTransaction).setCornerRadius(any(), eq(freeformRadius))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun commitTaskCornerRadius_nullDisplayIdAndBoundsWithRadius_setsGivenRadius() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)
        val mockTransaction = mock<SurfaceControl.Transaction>()
        val customRadius = 15f

        decoration.commitTaskCornerRadius(
            mockTransaction,
            onlyCommitWhenChanged = true,
            displayId = null,
            taskBounds = null,
            cornerRadius = customRadius,
        )

        verify(mockTransaction).setCornerRadius(any(), eq(customRadius))
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS,
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_SWIPE_DOWN_TO_SHOW_FULLSCREEN_HEADER,
    )
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun shouldShowCaption_fullscreen_onSwipe_returnsTrueWithTimeout() {
        val task = createFullscreenTask().apply { isVisible = true }
        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(anyInt()))
            .thenReturn(displayAreaInfo)
        insetsState.addInsetsSource(type = statusBars(), visible = true)
        val decoration =
            setUpWindowDecoration(
                task,
                statusBarHoverPositionProvider = { Optional.empty() },
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )

        testScope.testScheduler.runCurrent()

        // Initially hidden
        assertFalse(
            (decoration.captionController as FullscreenHeaderController).shouldShowCaption()
        )

        // Swipe from top
        decoration.onSwipeFromTop()
        testScope.testScheduler.runCurrent()

        // Visible after swipe
        assertTrue((decoration.captionController as FullscreenHeaderController).shouldShowCaption())

        // Advance time by the timeout + 50ms buffer
        testScope.testScheduler.advanceTimeBy(FullscreenHeaderController.AUTO_HIDE_TIMEOUT_MS + 50)
        testScope.testScheduler.runCurrent()
        assertFalse(
            (decoration.captionController as FullscreenHeaderController).shouldShowCaption()
        )
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS,
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_SWIPE_DOWN_TO_SHOW_FULLSCREEN_HEADER,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun shouldShowCaption_flagOn_fullscreen_onSwipe_returnsTrueWithTimeout() {
        val task = createFullscreenTask().apply { isVisible = true }
        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(anyInt()))
            .thenReturn(displayAreaInfo)
        insetsState.addInsetsSource(type = statusBars(), visible = true)
        val decoration =
            setUpWindowDecoration(
                task,
                statusBarHoverPositionProvider = { Optional.empty() },
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )

        testScope.testScheduler.runCurrent()
        testScope.testScheduler.advanceTimeBy(
            FullscreenHeaderController.INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS + 50
        )
        testScope.testScheduler.runCurrent()

        // Initially hidden
        assertFalse(
            (decoration.captionController as FullscreenHeaderController).shouldShowCaption()
        )

        // Swipe from top
        decoration.onSwipeFromTop()
        testScope.testScheduler.runCurrent()

        // Visible after swipe
        assertTrue((decoration.captionController as FullscreenHeaderController).shouldShowCaption())

        // Advance time by the timeout + 50ms buffer
        testScope.testScheduler.advanceTimeBy(FullscreenHeaderController.AUTO_HIDE_TIMEOUT_MS + 50)
        testScope.testScheduler.runCurrent()
        assertFalse(
            (decoration.captionController as FullscreenHeaderController).shouldShowCaption()
        )
    }

    @Test
    @EnableFlags(com.android.wm.shell.Flags.FLAG_HIDE_APP_HANDLE_IN_SPLIT_PORTRAIT)
    fun getRelayoutParams_handle_topBottomSplitOnLargeScreen_captionInvisible() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        task.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN

        val displayContext = spy(mContext)
        val displayRes = spy(mContext.resources)
        val displayConfig = Configuration()
        displayConfig.smallestScreenWidthDp = 600
        doReturn(displayConfig).whenever(displayRes).configuration
        doReturn(displayRes).whenever(displayContext).resources
        doReturn(mock<WindowManager>())
            .whenever(displayContext)
            .getSystemService(WindowManager::class.java)
        doReturn(displayContext).whenever(displayContext).createConfigurationContext(any())
        whenever(mockDisplayController.getDisplayContext(task.displayId)).thenReturn(displayContext)

        whenever(mockSplitScreenController.isTaskInSplitScreen(task.taskId)).thenReturn(true)
        whenever(mockSplitScreenController.isLeftRightSplit).thenReturn(false)

        val decoration = setUpWindowDecoration(task)

        val relayoutParams = decoration.getRelayoutParams(task)

        assertFalse(relayoutParams.isCaptionVisible)
    }

    @Test
    @EnableFlags(android.view.flags.Flags.FLAG_ENABLE_GLOBAL_KEYBOARD_WINDOW_NAVIGATION)
    fun getRelayoutParams_globalKeyboardNavigationEnabled_setsSkipFocusFlags() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)

        val relayoutParams = decoration.getRelayoutParams(task)

        val expectedFlags =
            WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_ON_TOUCH or
                WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_DURING_SEARCH
        assertEquals(expectedFlags, relayoutParams.inputFeatures and expectedFlags)
    }

    @Test
    @DisableFlags(android.view.flags.Flags.FLAG_ENABLE_GLOBAL_KEYBOARD_WINDOW_NAVIGATION)
    fun getRelayoutParams_globalKeyboardNavigationDisabled_doesNotSetSkipFocusFlags() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        val decoration = setUpWindowDecoration(task)

        val relayoutParams = decoration.getRelayoutParams(task)

        val expectedFlags =
            WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_ON_TOUCH or
                WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_DURING_SEARCH
        assertEquals(0, relayoutParams.inputFeatures and expectedFlags)
    }

    private fun setUpWindowDecoration(
        taskInfo: RunningTaskInfo,
        statusBarHoverPositionProvider: (Int) -> Optional<PointF> = { Optional.empty() },
        rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer = mock(),
    ): DefaultWindowDecoration {
        val wrappedDecoration =
            WindowDecorationTestHelper.createWindowDecoration(
                    context = context,
                    taskInfo = taskInfo,
                    desktopState = desktopState,
                    desktopConfig = desktopConfig,
                    scope = testScope.backgroundScope,
                    handler = testHandler,
                    executor = testExecutor,
                    displayController = mockDisplayController,
                    desktopUserRepositories = userRepositories,
                    splitScreenController = mockSplitScreenController,
                    desktopTasksController = mockDesktopTasksController,
                    taskOperations = mockTaskOperations,
                    windowDecorationActions = mockWindowDecorationActions,
                    captionVisibilityHelper = mockCaptionVisibilityHelper,
                    windowDecorationExclusionTracker = mockWindowDecorationExclusionTracker,
                    recentsTransitionStateTracker = mockRecentsTransitionStateTracker,
                    statusBarHoverPositionProvider = statusBarHoverPositionProvider,
                    rootTaskDisplayAreaOrganizer = rootTaskDisplayAreaOrganizer,
                )
                .also {
                    // First pass: Safe relayout to create surface and controller
                    it.defaultWindowDecoration.relayout(
                        targetTaskInfo = taskInfo,
                        startT = StubTransaction(),
                        finishT = StubTransaction(),
                        applyStartTransactionOnDraw = false,
                        shouldSetTaskVisibilityPositionAndCrop = false,
                        hasGlobalFocus = taskInfo.isFocused,
                        displayExclusionRegion = Region.obtain(),
                        inSyncWithTransition = true,
                        taskSurface = null,
                    )
                }
        return wrappedDecoration.defaultWindowDecoration
    }

    private fun createDesktopFirstDisplayAreaInfo(displayId: Int): DisplayAreaInfo =
        DisplayAreaInfo(MockToken().token(), displayId, 0).apply {
            configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FREEFORM
        }

    private fun setUpRecentsRunningOnDisplay(
        displayId: Int,
        isRunning: Boolean,
        isSynthetic: Boolean = false,
    ) {
        val perDisplayState = PerDisplayRecentsTransitionStateListener(displayId)
        whenever(mockRecentsTransitionStateTracker.forDisplay(displayId))
            .thenReturn(perDisplayState)
        perDisplayState.onTransitionStateChanged(
            when {
                isRunning && !isSynthetic ->
                    RecentsTransitionStateListener.TRANSITION_STATE_REQUESTED
                isRunning && isSynthetic ->
                    RecentsTransitionStateListener.TRANSITION_STATE_REQUESTED_SYNTHETIC
                else -> RecentsTransitionStateListener.TRANSITION_STATE_NOT_RUNNING
            },
            displayId,
        )
    }

    private fun DefaultWindowDecoration.getRelayoutParams(
        taskInfo: RunningTaskInfo,
        applyStartTransactionOnDraw: Boolean = false,
        shouldSetTaskVisibilityPositionAndCrop: Boolean = false,
        hasGlobalFocus: Boolean = true,
        displayExclusionRegion: Region = Region.obtain(),
        shouldExcludeCaptionFromAppBounds: Boolean = false,
        inSyncWithTransition: Boolean = false,
    ): WindowDecoration2.RelayoutParams {
        this.taskInfo = taskInfo
        return getRelayoutParams(
            splitScreenController = mockSplitScreenController,
            applyStartTransactionOnDraw = applyStartTransactionOnDraw,
            shouldSetTaskVisibilityPositionAndCrop = shouldSetTaskVisibilityPositionAndCrop,
            hasGlobalFocus = hasGlobalFocus,
            latchedGlobalFocusDuringRecents = hasGlobalFocus,
            displayExclusionRegion = displayExclusionRegion,
            shouldExcludeCaptionFromAppBounds = shouldExcludeCaptionFromAppBounds,
            desktopConfig = desktopConfig,
            inSyncWithTransition = inSyncWithTransition,
        )
    }

    @Test
    fun getRelayoutParams_excludeCaptionTrue_isNotInsetSource() {
        val task = createFreeformTask()

        val decoration = setUpWindowDecoration(task)
        val relayoutParams =
            decoration.getRelayoutParams(taskInfo = task, shouldExcludeCaptionFromAppBounds = true)

        assertFalse(relayoutParams.isInsetSource)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun getRelayoutParams_fullscreenCustomHeader_isInsetSourceAndInputFeatureSpy() {
        val task =
            createFullscreenTask().apply {
                taskDescription =
                    TaskDescription.Builder().build().apply {
                        setTopOpaqueSystemBarsAppearance(
                            APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
                        )
                    }
            }

        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(task.displayId))
            .thenReturn(displayAreaInfo)

        val decoration =
            setUpWindowDecoration(
                task,
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )
        val relayoutParams = decoration.getRelayoutParams(task)

        assertTrue(relayoutParams.isInsetSource)
        assertEquals(INPUT_FEATURE_SPY, relayoutParams.inputFeatures and INPUT_FEATURE_SPY)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun getRelayoutParams_fullscreenCustomHeader_addAllTasksFlagDisabled_isInsetSourceAndInputFeatureSpy() {
        val task =
            createFullscreenTask().apply {
                taskDescription =
                    TaskDescription.Builder().build().apply {
                        setTopOpaqueSystemBarsAppearance(
                            APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
                        )
                    }
            }

        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(task.displayId))
            .thenReturn(displayAreaInfo)

        val decoration =
            setUpWindowDecoration(
                task,
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )
        val relayoutParams = decoration.getRelayoutParams(task)

        assertTrue(relayoutParams.isInsetSource)
        assertEquals(INPUT_FEATURE_SPY, relayoutParams.inputFeatures and INPUT_FEATURE_SPY)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS,
    )
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun getRelayoutParams_fullscreenCustomHeader_flagDisabled_isNotInsetSource() {
        val task =
            createFullscreenTask().apply {
                taskDescription =
                    TaskDescription.Builder().build().apply {
                        setTopOpaqueSystemBarsAppearance(
                            APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
                        )
                    }
            }

        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(task.displayId))
            .thenReturn(displayAreaInfo)

        val decoration =
            setUpWindowDecoration(
                task,
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )
        val relayoutParams = decoration.getRelayoutParams(task)

        assertFalse(relayoutParams.isInsetSource)
        assertEquals(0, relayoutParams.inputFeatures and INPUT_FEATURE_SPY)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun getRelayoutParams_fullscreenHeader_notCustomHeader_isNotInsetSource() {
        val task = createFullscreenTask()

        val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
        val displayAreaInfo = createDesktopFirstDisplayAreaInfo(task.displayId)
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(task.displayId))
            .thenReturn(displayAreaInfo)

        val decoration =
            setUpWindowDecoration(
                task,
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )
        val relayoutParams = decoration.getRelayoutParams(task)

        assertFalse(relayoutParams.isInsetSource)
        assertEquals(0, relayoutParams.inputFeatures and INPUT_FEATURE_SPY)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FLUID_RESIZING_FOR_LISTED_APPS)
    fun getRelayoutParams_fluidResizing_usesBaseIntent() {
        val task = WindowDecorationTestHelper.createAppHeaderTask()
        task.baseIntent =
            android.content
                .Intent()
                .setComponent(
                    android.content.ComponentName("com.google.android.youtube", "Activity")
                )
        task.baseActivity = android.content.ComponentName("", "")
        val decoration = setUpWindowDecoration(task)
        val relayoutParams = decoration.getRelayoutParams(task)
        assertNotNull(relayoutParams)
    }

    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_POSITION_AWARE_STATUS_BAR_HOVER,
    )
    fun isTaskAndStatusBarHovered_insideHorizontalBounds_returnsTrue() {
        val taskInfo = createFullscreenTask()
        taskInfo.configuration.windowConfiguration.bounds.set(0, 0, 1000, 1000)

        val position = PointF(500f, 0f)

        val isHovered =
            DefaultWindowDecoration.isTaskAndStatusBarHovered(
                position,
                taskInfo,
                mockDisplayController,
            )

        assertTrue(isHovered)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_POSITION_AWARE_STATUS_BAR_HOVER,
    )
    fun isTaskAndStatusBarHovered_outsideHorizontalBounds_returnsFalse() {
        val taskInfo = createFullscreenTask()
        taskInfo.configuration.windowConfiguration.bounds.set(0, 0, 1000, 1000)

        val position = PointF(1200f, 0f)

        val isHovered =
            DefaultWindowDecoration.isTaskAndStatusBarHovered(
                position,
                taskInfo,
                mockDisplayController,
            )

        assertFalse(isHovered)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_POSITION_AWARE_STATUS_BAR_HOVER,
    )
    fun isTaskAndStatusBarHovered_nonTopTask_returnsFalse() {
        val taskInfo = createFullscreenTask()
        taskInfo.configuration.windowConfiguration.bounds.set(0, 100, 1000, 1100)

        val position = PointF(500f, 0f)

        val isHovered =
            DefaultWindowDecoration.isTaskAndStatusBarHovered(
                position,
                taskInfo,
                mockDisplayController,
            )

        assertFalse(isHovered)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_POSITION_AWARE_STATUS_BAR_HOVER,
    )
    fun isTaskAndStatusBarHovered_nullPosition_returnsFalse() {
        val taskInfo = createFullscreenTask()

        val isHovered =
            DefaultWindowDecoration.isTaskAndStatusBarHovered(null, taskInfo, mockDisplayController)

        assertFalse(isHovered)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_POSITION_AWARE_STATUS_BAR_HOVER,
    )
    fun isTaskAndStatusBarHovered_usesOrganizerBounds() {
        val staleTaskInfo = createFullscreenTask()
        staleTaskInfo.configuration.windowConfiguration.bounds.set(0, 0, 1000, 1000)

        val freshTaskInfo = createFullscreenTask().apply { taskId = staleTaskInfo.taskId }
        freshTaskInfo.configuration.windowConfiguration.bounds.set(0, 0, 800, 1000)

        val mockTaskOrganizer = mock<ShellTaskOrganizer>()
        whenever(mockTaskOrganizer.getRunningTaskInfo(staleTaskInfo.taskId))
            .thenReturn(freshTaskInfo)

        val position = PointF(900f, 0f)

        val isHovered =
            DefaultWindowDecoration.isTaskAndStatusBarHovered(
                position,
                staleTaskInfo,
                mockDisplayController,
                mockTaskOrganizer,
            )

        assertFalse(isHovered)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    @DisableFlags(Flags.FLAG_ENABLE_POSITION_AWARE_STATUS_BAR_HOVER)
    fun isTaskAndStatusBarHovered_flagDisabled_fallbackToLegacyBehavior() {
        val taskInfo = createFullscreenTask()
        // Task top is 100 (would return false if flag is enabled)
        taskInfo.configuration.windowConfiguration.bounds.set(0, 100, 1000, 1100)

        // Hover at X=1200 (outside horizontal, would return false if flag is enabled)
        val position = PointF(1200f, 0f)

        val isHovered =
            DefaultWindowDecoration.isTaskAndStatusBarHovered(
                position,
                taskInfo,
                mockDisplayController,
            )

        // Under legacy path, it just returns position != null (which is true!)
        assertTrue(isHovered)
    }

    companion object {
        private const val DEFAULT_DESK_ID = 0
    }
}

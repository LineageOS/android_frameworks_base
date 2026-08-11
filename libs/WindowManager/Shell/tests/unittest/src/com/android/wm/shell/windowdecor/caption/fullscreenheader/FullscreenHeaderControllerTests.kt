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

package com.android.wm.shell.windowdecor.caption.fullscreenheader

import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityManager.TaskDescription
import android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW
import android.app.assist.AssistContent
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Insets
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.os.Binder
import android.os.Looper
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.Display
import android.view.InsetsState
import android.view.SurfaceControl
import android.view.WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
import com.android.testing.wm.util.StubTransaction
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestHandler
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.apptoweb.AppToWebRepositoryImpl
import com.android.wm.shell.apptoweb.AssistContentRequester
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.MultiInstanceHelper
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFreeformTask
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFullscreenTask
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.WindowDecorCaptionRepository
import com.android.wm.shell.shared.desktopmode.FakeDesktopConfig
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.DefaultWindowDecoration
import com.android.wm.shell.windowdecor.HandleMenu
import com.android.wm.shell.windowdecor.LayoutMenu
import com.android.wm.shell.windowdecor.LayoutMenuFactory
import com.android.wm.shell.windowdecor.WindowDecoration2.RelayoutParams
import com.android.wm.shell.windowdecor.WindowDecorationActions
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.TestWindowDecorTaskResourceLoader
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.createImmersiveFullscreenTask
import com.android.wm.shell.windowdecor.WindowManagerWrapper
import com.android.wm.shell.windowdecor.caption.CaptionController.CaptionRelayoutResult
import com.android.wm.shell.windowdecor.caption.CaptionController.CaptionType
import com.android.wm.shell.windowdecor.caption.fullscreenheader.FullscreenHeaderController.Companion.HEADER_GESTURE_DELAY_MS
import com.android.wm.shell.windowdecor.caption.verifyHandleMenuCreated
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier
import java.util.Optional
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.never
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [FullscreenHeaderController].
 *
 * Build/Install/Run: atest WMShellUnitTests:FullscreenHeaderControllerTests
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidTestingRunner::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class FullscreenHeaderControllerTests : ShellTestCase() {
    private val mockSplitScreenController = mock<SplitScreenController>()
    private val mockDisplayController = mock<DisplayController>()
    private val mockWindowDecorationActions = mock<WindowDecorationActions>()
    private val mockTransitions = mock<Transitions>()
    private val mockTaskOrganizer = mock<ShellTaskOrganizer>()
    private val mockWindowManagerWrapper = mock<WindowManagerWrapper>()
    private val mockMultiInstanceHelper = mock<MultiInstanceHelper>()
    private val mockHandleMenuFactory = spy(HandleMenu.HandleMenuFactory)
    private val mockLayoutMenuFactory = mock<LayoutMenuFactory>()
    private val mockDisplay = mock<Display>()
    private val mockViewHost = mock<WindowDecorViewHost>()
    private val mockViewHostSupplier = mock<WindowDecorViewHostSupplier<WindowDecorViewHost>>()
    private val mockAssistContentRequester = mock<AssistContentRequester>()
    private val mockAssistContent = mock<AssistContent>()
    private val mockInsetsState = mock<InsetsState>()
    private val mockDisplayLayout = mock<DisplayLayout>()

    private val testDispatcher = StandardTestDispatcher(TestCoroutineScheduler())
    private val testHandler = TestHandler(Looper.getMainLooper())
    private val testExecutor = TestShellExecutor()
    private val testScope = TestScope(testDispatcher)
    private val desktopState = FakeDesktopState()
    private val desktopConfig = FakeDesktopConfig()
    private val testTaskResourceLoader = TestWindowDecorTaskResourceLoader()
    private val shellInit = ShellInit(testExecutor)
    private val taskSurface = SurfaceControl()
    private val decorationSurface = SurfaceControl()

    private lateinit var userRepositories: DesktopUserRepositories
    private lateinit var appToWebRepository: AppToWebRepositoryImpl
    private lateinit var fullscreenHeaderController: FullscreenHeaderController

    private val mockViewHolder = mock<FullscreenHeaderViewHolder>()
    private val mockViewHolderFactory = mock<FullscreenHeaderViewHolder.Factory>()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        whenever(
                mockViewHolderFactory.create(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            )
            .thenReturn(mockViewHolder)
        whenever(mockViewHolder.rootView).thenReturn(mock())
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
            addDesk(Display.DEFAULT_DISPLAY, 0)
            setActiveDesk(Display.DEFAULT_DISPLAY, 0)
        }
        appToWebRepository =
            AppToWebRepositoryImpl(
                context = context,
                assistContentRequester = mockAssistContentRequester,
                genericLinksParser = mock(),
                appToWebDatastoreRepository = mock(),
                mainCoroutineScope = testScope,
                bgCoroutineScope = testScope.backgroundScope,
                shellTaskOrganizer = mockTaskOrganizer,
                launcherApps = mock(),
                shellInit = shellInit,
                shellController = mock(),
                shellCommandHandler = mock(),
            )
        whenever(mockAssistContentRequester.requestAssistContent(anyInt(), any())).thenAnswer {
            invocation ->
            val callback = invocation.arguments[1] as AssistContentRequester.Callback
            callback.onAssistContentAvailable(mockAssistContent)
        }
        whenever(mockDisplayController.getDisplay(anyInt())).thenReturn(mockDisplay)
        whenever(mockDisplayController.getDisplayLayout(anyInt())).thenReturn(mockDisplayLayout)
        whenever(mockDisplayLayout.width()).thenReturn(1000)
        whenever(mockDisplayLayout.height()).thenReturn(800)
        whenever(mockDisplayController.getInsetsState(anyInt())).thenReturn(mockInsetsState)
        whenever(mockInsetsState.calculateInsets(any<Rect>(), any<Rect>(), anyInt(), anyBoolean()))
            .thenReturn(Insets.NONE)
        whenever(mockTaskOrganizer.getRunningTaskInfo(anyInt())).thenAnswer { invocation ->
            createFullscreenTask().apply { taskId = invocation.arguments[0] as Int }
        }
        whenever(mockViewHostSupplier.acquire(any(), any())).thenReturn(mockViewHost)
        shellInit.init()

        val taskInfo = createFullscreenTask()
        fullscreenHeaderController =
            createFullscreenHeaderController(taskInfo).apply { relayout(taskInfo) }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        testScope.cancel()
        testExecutor.flushAll()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_WINDOW_DECORATION_REFACTOR)
    fun createHandleMenu_notCreatedWhenHandleMenuJobCreationActive() = runTest {
        fullscreenHeaderController.createHandleMenu(minimumInstancesFound = true)
        fullscreenHeaderController.createHandleMenu(minimumInstancesFound = true)
        testScope.advanceUntilIdle()

        // Verify menu was only created once
        mockHandleMenuFactory.verifyHandleMenuCreated()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_WINDOW_DECORATION_REFACTOR)
    fun createLayoutMenu_showsWithoutMaximizeAndResize() = runTest {
        val mockLayoutMenu = mock<LayoutMenu>()
        whenever(
                mockLayoutMenuFactory.create(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            )
            .thenReturn(mockLayoutMenu)

        fullscreenHeaderController.createLayoutMenu()

        verify(mockLayoutMenu)
            .show(
                isTaskInImmersiveMode = eq(false),
                showImmersiveOption = eq(false),
                showSnapOptions = eq(false),
                showSizeToggleOption = eq(false),
                onHoverListener = any(),
                onOutsideTouchListener = any(),
                onLayoutMenuClickedListener = any(),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun shouldShowCaption_reflectsStatusBarHover() = runTest {
        val taskInfo = createFullscreenTask()
        var statusBarHovered = false
        var onCaptionVisibilityChangedCalled = false
        val controller =
            createFullscreenHeaderController(
                taskInfo,
                statusBarHoverPositionProvider = {
                    if (statusBarHovered) Optional.of(PointF(0f, 0f)) else Optional.empty()
                },
                onCaptionVisibilityChangedListener = { onCaptionVisibilityChangedCalled = true },
            )

        assertFalse(controller.shouldShowCaption())

        assertFalse(onCaptionVisibilityChangedCalled)

        // Test that caption becomes visible when status bar is hovered
        statusBarHovered = true
        controller.onStatusBarHoverChanged(true, 0f, 0f)
        // Immediately after, caption is not yet visible
        assertFalse(controller.shouldShowCaption())
        assertFalse(onCaptionVisibilityChangedCalled)

        testScheduler.advanceTimeBy(FullscreenHeaderController.HEADER_GESTURE_DELAY_MS + 50)
        // After delay, caption is visible
        assertTrue(controller.shouldShowCaption())
        assertTrue(onCaptionVisibilityChangedCalled)

        onCaptionVisibilityChangedCalled = false

        // Test that caption becomes hidden when status bar is not hovered
        statusBarHovered = false
        controller.onStatusBarHoverChanged(false, 0f, 0f)

        // Immediately after, caption is still visible
        assertTrue(controller.shouldShowCaption())
        assertFalse(onCaptionVisibilityChangedCalled)

        testScheduler.advanceTimeBy(FullscreenHeaderController.HEADER_GESTURE_DELAY_MS + 50)
        // After delay, caption is hidden
        assertFalse(controller.shouldShowCaption())
        assertTrue(onCaptionVisibilityChangedCalled)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun shouldShowCaption_flagOn_reflectsStatusBarHover() = runTest {
        val taskInfo = createFullscreenTask()
        var statusBarHovered = false
        var onCaptionVisibilityChangedCalled = false
        val controller =
            createFullscreenHeaderController(
                taskInfo,
                statusBarHoverPositionProvider = {
                    if (statusBarHovered) Optional.of(PointF(0f, 0f)) else Optional.empty()
                },
                onCaptionVisibilityChangedListener = { onCaptionVisibilityChangedCalled = true },
            )

        // Advance past initial visibility delay
        testScheduler.advanceTimeBy(
            FullscreenHeaderController.INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS + 50
        )
        onCaptionVisibilityChangedCalled = false

        assertFalse(controller.shouldShowCaption())

        assertFalse(onCaptionVisibilityChangedCalled)

        // Test that caption becomes visible when status bar is hovered
        statusBarHovered = true
        controller.onStatusBarHoverChanged(true, 0f, 0f)
        // Immediately after, caption is not yet visible
        assertFalse(controller.shouldShowCaption())
        assertFalse(onCaptionVisibilityChangedCalled)

        testScheduler.advanceTimeBy(getHeaderGestureDelay() + 50)
        // After delay, caption is visible
        assertTrue(controller.shouldShowCaption())
        assertTrue(onCaptionVisibilityChangedCalled)

        onCaptionVisibilityChangedCalled = false

        // Test that caption becomes hidden when status bar is not hovered
        statusBarHovered = false
        controller.onStatusBarHoverChanged(false, 0f, 0f)

        // Immediately after, caption is still visible
        assertTrue(controller.shouldShowCaption())
        assertFalse(onCaptionVisibilityChangedCalled)

        testScheduler.advanceTimeBy(getHeaderGestureDelay() + 50)
        // After delay, caption is hidden
        assertFalse(controller.shouldShowCaption())
        assertTrue(onCaptionVisibilityChangedCalled)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
        Flags.FLAG_REDUCE_HEADER_AND_TASKBAR_REVEAL_DELAY,
    )
    fun shouldShowCaption_flagOn_reflectsStatusBarHover_withReduceDelay() = runTest {
        val taskInfo = createFullscreenTask()
        var statusBarHovered = false
        var onCaptionVisibilityChangedCalled = false
        val controller =
            createFullscreenHeaderController(
                taskInfo,
                statusBarHoverPositionProvider = {
                    if (statusBarHovered) Optional.of(PointF(0f, 0f)) else Optional.empty()
                },
                onCaptionVisibilityChangedListener = { onCaptionVisibilityChangedCalled = true },
            )

        // Advance past initial visibility delay
        testScheduler.advanceTimeBy(
            FullscreenHeaderController.INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS + 50
        )
        onCaptionVisibilityChangedCalled = false

        assertFalse(controller.shouldShowCaption())
        assertFalse(onCaptionVisibilityChangedCalled)

        // Test that caption becomes visible when status bar is hovered
        statusBarHovered = true
        controller.onStatusBarHoverChanged(true, 0f, 0f)
        // Immediately after, caption is not yet visible
        assertFalse(controller.shouldShowCaption())
        assertFalse(onCaptionVisibilityChangedCalled)

        testScheduler.advanceTimeBy(getHeaderGestureDelay() + 50)
        // After delay, caption is visible
        assertTrue(controller.shouldShowCaption())
        assertTrue(onCaptionVisibilityChangedCalled)

        onCaptionVisibilityChangedCalled = false

        // Test that caption becomes hidden when status bar is not hovered
        statusBarHovered = false
        controller.onStatusBarHoverChanged(false, 0f, 0f)
        runCurrent()

        // Immediately after, caption is hidden (0ms delay)
        assertFalse(controller.shouldShowCaption())
        assertTrue(onCaptionVisibilityChangedCalled)
    }

    @Test
    fun createCaptionView_usesMainScopeImmediate() = runTest {
        val immediateDispatcher = UnconfinedTestDispatcher(testScheduler)
        val immediateScope = TestScope(immediateDispatcher)

        val taskInfo = createFullscreenTask()
        val mockLoader = mock<WindowDecorTaskResourceLoader>()
        whenever(mockLoader.getNameAndHeaderIcon(any())).thenReturn(Pair("App", mock<Bitmap>()))

        val controller =
            createFullscreenHeaderController(
                taskInfo,
                taskResourceLoader = mockLoader,
                mainScopeImmediate = immediateScope,
            )

        // Trigger relayout which launches a coroutine to fetch the name and icon
        controller.relayout(taskInfo)

        verify(mockLoader, atLeastOnce()).getNameAndHeaderIcon(taskInfo)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_WINDOW_DECORATION_REFACTOR)
    fun createHandleMenu_usesMainScopeImmediate() = runTest {
        val immediateDispatcher = UnconfinedTestDispatcher(testScheduler)
        val immediateScope = TestScope(immediateDispatcher)
        val taskInfo = createFullscreenTask()

        desktopState.overrideDesktopModeSupportPerDisplay[taskInfo.displayId] = false

        val controller =
            createFullscreenHeaderController(taskInfo, mainScopeImmediate = immediateScope)
        controller.relayout(taskInfo)

        controller.createHandleMenu(minimumInstancesFound = true)

        // Because we use UnconfinedTestDispatcher for mainScopeImmediate, the coroutine
        // should start immediately and create the handle menu without waiting for the
        // main test scheduler to advance.
        mockHandleMenuFactory.verifyHandleMenuCreated(
            appToWebData = { it != null && it.openInAppOrBrowserIntent == null }
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun instantiation_doesNotTriggerCaptionVisibilityListener() = runTest {
        val taskInfo = createFullscreenTask()
        val mockOnCaptionVisibilityChangedListener = mock<() -> Unit>()
        createFullscreenHeaderController(
            taskInfo,
            onCaptionVisibilityChangedListener = mockOnCaptionVisibilityChangedListener,
        )

        testScheduler.advanceUntilIdle()
        verify(mockOnCaptionVisibilityChangedListener, never()).invoke()
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun instantiation_flagOn_doesNotTriggerCaptionVisibilityListenerImmediately() = runTest {
        val taskInfo = createFullscreenTask()
        val mockOnCaptionVisibilityChangedListener = mock<() -> Unit>()
        createFullscreenHeaderController(
            taskInfo,
            onCaptionVisibilityChangedListener = mockOnCaptionVisibilityChangedListener,
        )

        testScheduler.runCurrent()
        verify(mockOnCaptionVisibilityChangedListener, never()).invoke()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun shouldShowCaption_reflectsCaptionHover() = runTest {
        val taskInfo = createFullscreenTask()
        val mockOnCaptionVisibilityChangedListener = mock<() -> Unit>()
        val controller =
            spy(
                createFullscreenHeaderController(
                    taskInfo,
                    onCaptionVisibilityChangedListener = mockOnCaptionVisibilityChangedListener,
                )
            )

        assertFalse(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, never()).invoke()

        // Test that caption becomes visible when caption is hovered
        whenever(controller.isHovered()).thenReturn(true)
        controller.onCaptionHoverChanged()
        // Immediately after, caption is not yet visible
        assertFalse(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, never()).invoke()

        testScheduler.advanceTimeBy(getHeaderGestureDelay() + 50)
        // After delay, caption is visible
        assertTrue(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, atLeastOnce()).invoke()

        clearInvocations(mockOnCaptionVisibilityChangedListener)

        // Test that caption becomes hidden when caption is not hovered
        whenever(controller.isHovered()).thenReturn(false)
        controller.onCaptionHoverChanged()

        // Immediately after, caption is still visible
        assertTrue(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, never()).invoke()

        testScheduler.advanceTimeBy(getHeaderGestureDelay() + 50)
        // After delay, caption is hidden
        assertFalse(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, atLeastOnce()).invoke()
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun shouldShowCaption_flagOn_reflectsCaptionHover() = runTest {
        val taskInfo = createFullscreenTask()
        val mockOnCaptionVisibilityChangedListener = mock<() -> Unit>()
        val controller =
            spy(
                createFullscreenHeaderController(
                    taskInfo,
                    onCaptionVisibilityChangedListener = mockOnCaptionVisibilityChangedListener,
                )
            )

        // Advance past initial visibility delay
        testScheduler.advanceTimeBy(
            FullscreenHeaderController.INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS + 50
        )
        clearInvocations(mockOnCaptionVisibilityChangedListener)

        assertFalse(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, never()).invoke()

        // Test that caption becomes visible when caption is hovered
        whenever(controller.isHovered()).thenReturn(true)
        controller.onCaptionHoverChanged()
        // Immediately after, caption is not yet visible
        assertFalse(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, never()).invoke()

        testScheduler.advanceTimeBy(FullscreenHeaderController.HEADER_GESTURE_DELAY_MS + 50)
        // After delay, caption is visible
        assertTrue(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, atLeastOnce()).invoke()

        clearInvocations(mockOnCaptionVisibilityChangedListener)

        // Test that caption becomes hidden when caption is not hovered
        whenever(controller.isHovered()).thenReturn(false)
        controller.onCaptionHoverChanged()

        // Immediately after, caption is still visible
        assertTrue(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, never()).invoke()

        testScheduler.advanceTimeBy(FullscreenHeaderController.HEADER_GESTURE_DELAY_MS + 50)
        // After delay, caption is hidden
        assertFalse(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, atLeastOnce()).invoke()
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
        Flags.FLAG_REDUCE_HEADER_AND_TASKBAR_REVEAL_DELAY,
    )
    fun shouldShowCaption_flagOn_reflectsCaptionHover_withReduceDelay() = runTest {
        val taskInfo = createFullscreenTask()
        val mockOnCaptionVisibilityChangedListener = mock<() -> Unit>()
        val controller =
            spy(
                createFullscreenHeaderController(
                    taskInfo,
                    onCaptionVisibilityChangedListener = mockOnCaptionVisibilityChangedListener,
                )
            )

        // Advance past initial visibility delay
        testScheduler.advanceTimeBy(
            FullscreenHeaderController.INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS + 50
        )
        clearInvocations(mockOnCaptionVisibilityChangedListener)

        assertFalse(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, never()).invoke()

        // Test that caption becomes visible when caption is hovered
        whenever(controller.isHovered()).thenReturn(true)
        controller.onCaptionHoverChanged()
        // Immediately after, caption is not yet visible
        assertFalse(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, never()).invoke()

        testScheduler.advanceTimeBy(getHeaderGestureDelay() + 50)
        // After delay, caption is visible
        assertTrue(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, atLeastOnce()).invoke()

        clearInvocations(mockOnCaptionVisibilityChangedListener)

        // Test that caption becomes hidden when caption is not hovered
        whenever(controller.isHovered()).thenReturn(false)
        controller.onCaptionHoverChanged()
        runCurrent()

        // Immediately after, caption is hidden (0ms delay)
        assertFalse(controller.shouldShowCaption())
        verify(mockOnCaptionVisibilityChangedListener, atLeastOnce()).invoke()
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS,
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_SWIPE_DOWN_TO_SHOW_FULLSCREEN_HEADER,
    )
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun shouldShowCaption_onSwipeDown_returnsTrueWithTimeout() = runTest {
        val taskInfo = createFullscreenTask()
        val controller =
            createFullscreenHeaderController(
                taskInfo,
                statusBarHoverPositionProvider = { Optional.empty() },
            )

        // Ensure flow collectors are started before emitting events
        testScope.testScheduler.runCurrent()

        // Initially hidden
        assertFalse(controller.shouldShowCaption())

        // Swipe from top
        controller.onSwipeFromTop()
        testScope.testScheduler.advanceTimeBy(FullscreenHeaderController.AUTO_HIDE_TIMEOUT_MS - 50)
        testScope.testScheduler.runCurrent()

        // Visible after swipe
        assertTrue(controller.shouldShowCaption())

        // Advance time by the timeout + 50ms buffer
        testScope.testScheduler.advanceTimeBy(100)
        testScope.testScheduler.runCurrent()
        assertFalse(controller.shouldShowCaption())
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS,
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_SWIPE_DOWN_TO_SHOW_FULLSCREEN_HEADER,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun shouldShowCaption_flagOn_onSwipeDown_returnsTrueWithTimeout() = runTest {
        val taskInfo = createFullscreenTask()
        val controller =
            createFullscreenHeaderController(
                taskInfo,
                statusBarHoverPositionProvider = { Optional.empty() },
            )

        // Ensure flow collectors are started before emitting events
        testScope.testScheduler.runCurrent()

        // Advance past initial visibility delay
        testScope.testScheduler.advanceTimeBy(
            FullscreenHeaderController.INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS + 50
        )

        // Initially hidden
        assertFalse(controller.shouldShowCaption())

        // Swipe from top
        controller.onSwipeFromTop()
        testScope.testScheduler.advanceTimeBy(FullscreenHeaderController.AUTO_HIDE_TIMEOUT_MS - 50)
        testScope.testScheduler.runCurrent()

        // Visible after swipe
        assertTrue(controller.shouldShowCaption())

        // Advance time by the timeout + 50ms buffer
        testScope.testScheduler.advanceTimeBy(100)
        testScope.testScheduler.runCurrent()
        assertFalse(controller.shouldShowCaption())
    }

    @Test
    fun createLayoutMenu_verifyPositionSupplier() = runTest {
        val taskBounds = Rect(100, 200, 500, 600)
        val taskInfo =
            createFullscreenTask().apply {
                configuration.windowConfiguration.bounds.set(taskBounds)
                positionInParent.set(
                    0,
                    0,
                ) // Simulate actual split-screen where positionInParent is (0,0)
            }
        val controller = createFullscreenHeaderController(taskInfo)
        controller.relayout(taskInfo)

        val mockLayoutMenu = mock<LayoutMenu>()
        var positionSupplier: ((Int, Int) -> Point)? = null
        whenever(
                mockLayoutMenuFactory.create(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    /* positionSupplier = */ any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            )
            .thenAnswer { invocation ->
                @Suppress("UNCHECKED_CAST")
                positionSupplier = invocation.getArgument(6)
                mockLayoutMenu
            }

        // Mock button position within the caption window
        val buttonX = 50
        val buttonY = 10
        val buttonWidth = 40
        whenever(mockViewHolder.getExitFullscreenButtonPosition())
            .thenReturn(intArrayOf(buttonX, buttonY))
        whenever(mockViewHolder.exitFullscreenButtonWidth).thenReturn(buttonWidth)

        controller.createLayoutMenu()

        val menuWidth = 200
        val menuHeight = 150
        val position = positionSupplier!!.invoke(menuWidth, menuHeight)

        // Expected X = taskBounds.left + captionX (0) + buttonX - (menuWidth - buttonWidth) / 2
        // Expected X = 100 + 0 + 50 - (200 - 40) / 2 = 150 - 80 = 70
        // Expected Y = taskBounds.top + captionY (0) + captionHeight
        val expectedX = taskBounds.left + buttonX - (menuWidth - buttonWidth) / 2
        val expectedY = taskBounds.top + controller.getCaptionHeight()

        // Before the fix, it will be expectedX - 100 and expectedY - 200
        assertEquals("Menu X", expectedX, position.x)
        assertEquals("Menu Y", expectedY, position.y)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    @DisableFlags(Flags.FLAG_REDUCE_HEADER_AND_TASKBAR_REVEAL_DELAY)
    fun shouldShowCaption_staysVisibleWhileMenuOpen() = runTest {
        val taskInfo = createFullscreenTask()
        var statusBarHovered = false
        var onCaptionVisibilityChangedCalled = false
        val controller =
            createFullscreenHeaderController(
                taskInfo,
                statusBarHoverPositionProvider = {
                    if (statusBarHovered) Optional.of(PointF(0f, 0f)) else Optional.empty()
                },
                onCaptionVisibilityChangedListener = { onCaptionVisibilityChangedCalled = true },
            )
        controller.relayout(taskInfo)

        // Advance past initial visibility delay
        testScheduler.advanceTimeBy(
            FullscreenHeaderController.INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS + 50
        )
        onCaptionVisibilityChangedCalled = false

        // 1. Hover to make it visible
        statusBarHovered = true
        controller.onStatusBarHoverChanged(true, 0f, 0f)
        testScheduler.advanceTimeBy(getHeaderGestureDelay() + 50)
        assertTrue(controller.shouldShowCaption())
        assertTrue(onCaptionVisibilityChangedCalled)

        onCaptionVisibilityChangedCalled = false

        // 2. Open menu
        val mockLayoutMenu = mock<LayoutMenu>()
        whenever(
                mockLayoutMenuFactory.create(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            )
            .thenReturn(mockLayoutMenu)
        controller.createLayoutMenu()
        testScope.advanceUntilIdle()

        // 3. Stop hovering (simulate mouse moving to menu)
        statusBarHovered = false
        controller.onStatusBarHoverChanged(false, 0f, 0f)

        // Advance time by more than debounce delay
        testScheduler.advanceTimeBy(getHeaderGestureDelay() + 50)

        // Verify it STAYS visible because menu is open
        assertTrue(controller.shouldShowCaption())
        assertFalse(onCaptionVisibilityChangedCalled) // Visibility didn't change

        // 4. Close menu
        controller.closeLayoutMenu()
        testScope.testScheduler.runCurrent()

        // Immediately after close, still visible (due to debounce)
        assertTrue(controller.shouldShowCaption())

        testScheduler.advanceTimeBy(getHeaderGestureDelay() + 50)
        // After delay, caption is finally hidden
        assertFalse(controller.shouldShowCaption())
        assertTrue(onCaptionVisibilityChangedCalled)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DELEGATE_SHOULD_SHOW_CAPTION_TO_CONTROLLER)
    fun relayout_withImmediateDispatcher_flagEnabled_doesNotCrashOnCacheHit() = runTest {
        runRelayoutWithImmediateDispatcherTest()
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_DELEGATE_SHOULD_SHOW_CAPTION_TO_CONTROLLER)
    fun relayout_withImmediateDispatcher_flagDisabled_doesNotCrashOnCacheHit() = runTest {
        runRelayoutWithImmediateDispatcherTest()
    }

    private suspend fun TestScope.runRelayoutWithImmediateDispatcherTest() {
        val unconfinedDispatcher = UnconfinedTestDispatcher(testScheduler)
        val unconfinedScope = TestScope(unconfinedDispatcher)
        val mockLoader = mock<WindowDecorTaskResourceLoader>()
        whenever(mockLoader.getNameAndHeaderIcon(any())).thenReturn(Pair("Test", mock()))

        val taskInfo = createFullscreenTask()
        val controller =
            createFullscreenHeaderController(
                taskInfo = taskInfo,
                mainScope = unconfinedScope,
                taskResourceLoader = mockLoader,
            )

        // This should not crash (viewHolder should be initialized before coroutine runs)
        controller.relayout(taskInfo)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun shouldShowCaption_initialValue_flagOn_hidesAfterDelay() = runTest {
        val taskInfo = createFullscreenTask()
        var onCaptionVisibilityChangedCalled = false
        val controller =
            createFullscreenHeaderController(
                taskInfo,
                onCaptionVisibilityChangedListener = { onCaptionVisibilityChangedCalled = true },
            )

        // Initially it should be visible because of the persistence timer
        assertTrue(controller.shouldShowCaption())

        // Advance time just before the delay expires
        testScheduler.advanceTimeBy(
            FullscreenHeaderController.INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS - 100
        )
        assertTrue(controller.shouldShowCaption())

        // Advance time to pass the delay
        testScheduler.advanceTimeBy(150)
        assertFalse(controller.shouldShowCaption())
        assertTrue(onCaptionVisibilityChangedCalled)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_DELEGATE_SHOULD_SHOW_CAPTION_TO_CONTROLLER,
    )
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun shouldShowCaption_immersiveMode_statusBarVisible_returnsTrue() = runTest {
        val taskInfo = createImmersiveFullscreenTask()
        val controller = createFullscreenHeaderController(taskInfo, isStatusBarVisible = { true })

        assertTrue(controller.shouldShowCaption())
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_DELEGATE_SHOULD_SHOW_CAPTION_TO_CONTROLLER,
    )
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun shouldShowCaption_immersiveMode_statusBarHidden_returnsFalse() = runTest {
        val taskInfo = createImmersiveFullscreenTask()
        val controller = createFullscreenHeaderController(taskInfo, isStatusBarVisible = { false })

        assertFalse(controller.shouldShowCaption())
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_DELEGATE_SHOULD_SHOW_CAPTION_TO_CONTROLLER,
    )
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun shouldShowCaption_immersiveMode_statusBarHidden_hovered_returnsFalse() = runTest {
        val taskInfo = createImmersiveFullscreenTask()
        val controller = createFullscreenHeaderController(taskInfo, isStatusBarVisible = { false })

        assertFalse(controller.shouldShowCaption())

        controller.onCaptionHoverChanged()

        assertFalse(controller.shouldShowCaption())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun shouldShowCaption_customHeaderAndFlagEnabled_returnsTrue() = runTest {
        val taskInfo =
            createFullscreenTask().apply {
                taskDescription =
                    TaskDescription.Builder().build().apply {
                        topOpaqueSystemBarsAppearance =
                            APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
                    }
            }

        val controller = createFullscreenHeaderController(taskInfo)
        testScope.testScheduler.runCurrent()

        assertTrue(controller.shouldShowCaption())
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun shouldShowCaption_customHeaderAndFlagDisabled_returnsFalse() = runTest {
        val taskInfo =
            createFullscreenTask().apply {
                taskDescription =
                    TaskDescription.Builder().build().apply {
                        topOpaqueSystemBarsAppearance =
                            APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
                    }
            }

        val controller = createFullscreenHeaderController(taskInfo)
        testScope.testScheduler.runCurrent()

        assertFalse(controller.shouldShowCaption())
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun shouldShowCaption_initialValue_flagOn_hovered_staysTrueAfterDelay() = runTest {
        val taskInfo = createFullscreenTask()
        var onCaptionVisibilityChangedCalled = false
        val controller =
            createFullscreenHeaderController(
                taskInfo,
                statusBarHoverPositionProvider = { Optional.of(PointF(0f, 0f)) },
                onCaptionVisibilityChangedListener = { onCaptionVisibilityChangedCalled = true },
            )

        // Initially it should be visible
        assertTrue(controller.shouldShowCaption())

        // Advance time to pass the initial delay
        testScheduler.advanceTimeBy(
            FullscreenHeaderController.INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS + 50
        )
        // It should still be visible because it is hovered
        assertTrue(controller.shouldShowCaption())
        // Listener should NOT be called because visibility didn't change (stayed true)
        assertFalse(onCaptionVisibilityChangedCalled)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS)
    fun relayout_invokesNotifyCaptionStateChanged() = runTest {
        val mockRepository = mock<WindowDecorCaptionRepository>()
        val taskInfo = createFullscreenTask()
        val controller =
            createFullscreenHeaderController(
                taskInfo,
                windowDecorCaptionRepository = mockRepository,
            )

        controller.relayout(taskInfo)
        testScope.advanceUntilIdle()

        // Note: During initial relayout, createCaptionView() runs inside an initialization
        // coroutine. Because caption notifications are skipped while initialization is pending,
        // confirming notifyCaptionChanged() here upon scope completion (advanceUntilIdle)
        // verifies that the final end-of-relayout block guarantees at least one notification call.
        verify(mockRepository, atLeastOnce()).notifyCaptionChanged(any())
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
        Flags.FLAG_ENABLE_DELEGATE_SHOULD_SHOW_CAPTION_TO_CONTROLLER,
    )
    fun relayout_customHeaderChanges_updatesVisibilityImmediately() = runTest {
        val unconfinedDispatcher = UnconfinedTestDispatcher(testScheduler)
        val unconfinedScope = TestScope(unconfinedDispatcher)

        // Start with a non-custom header task
        val taskInfo = createFullscreenTask()
        val controller =
            createFullscreenHeaderController(taskInfo = taskInfo, mainScope = unconfinedScope)

        // Initial relayout to establish state
        controller.relayout(taskInfo)

        // Advance past initial visibility delay so persistence expires
        testScope.testScheduler.advanceTimeBy(
            FullscreenHeaderController.INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS + 50
        )
        testScope.testScheduler.runCurrent()

        // Assert initially it shouldn't show caption (non-custom, not hovered, not swiped)
        assertFalse(controller.shouldShowCaption())

        // Transition to a custom header task
        val newTaskInfo =
            createFullscreenTask().apply {
                taskDescription =
                    TaskDescription.Builder().build().apply {
                        topOpaqueSystemBarsAppearance =
                            APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
                    }
            }

        // Relayout with new taskInfo and capture the result
        val result = controller.relayoutWithResult(newTaskInfo)

        // Assert that the FIRST relayout pass immediately returns isCaptionVisible = true
        assertTrue(result.isCaptionVisible)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_POSITION_AWARE_STATUS_BAR_HOVER,
    )
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun onStatusBarHoverChanged_outsideBounds_staysInvisible() = runTest {
        val taskInfo = createFullscreenTask()
        taskInfo.configuration.windowConfiguration.bounds.set(0, 0, 1000, 1000)
        var onCaptionVisibilityChangedCalled = false
        val controller =
            createFullscreenHeaderController(
                taskInfo,
                onCaptionVisibilityChangedListener = { onCaptionVisibilityChangedCalled = true },
            )

        // Let the initial flow emission run and settle
        testScheduler.runCurrent()
        assertFalse(
            onCaptionVisibilityChangedCalled
        ) // Initial callback not triggered for the default false state
        assertFalse(controller.shouldShowCaption())

        // Reset the tracker for the actual hover target check
        onCaptionVisibilityChangedCalled = false

        // Hover outside bounds (X=1200)
        controller.onStatusBarHoverChanged(true, 1200f, 0f)

        testScheduler.advanceTimeBy(HEADER_GESTURE_DELAY_MS + 50)
        assertFalse(controller.shouldShowCaption())
        // No new callback should be triggered since the state did not change
        assertFalse(onCaptionVisibilityChangedCalled)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_POSITION_AWARE_STATUS_BAR_HOVER,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun onStatusBarHoverChanged_outsideBounds_flagOn_staysInvisible() = runTest {
        val taskInfo = createFullscreenTask()
        taskInfo.configuration.windowConfiguration.bounds.set(0, 0, 1000, 1000)
        var onCaptionVisibilityChangedCalled = false
        val controller =
            createFullscreenHeaderController(
                taskInfo,
                onCaptionVisibilityChangedListener = { onCaptionVisibilityChangedCalled = true },
            )

        // Let the initial flow emission run and settle
        testScheduler.runCurrent()

        // With flag enabled, it should be initially visible due to initial persistence
        assertTrue(controller.shouldShowCaption())

        // Advance past initial visibility delay so persistence expires
        testScheduler.advanceTimeBy(
            FullscreenHeaderController.INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS + 50
        )
        testScheduler.runCurrent()

        // Now it should be hidden
        assertFalse(controller.shouldShowCaption())
        assertTrue(onCaptionVisibilityChangedCalled)

        // Reset the tracker for the actual hover target check
        onCaptionVisibilityChangedCalled = false

        // Hover outside bounds (X=1200)
        controller.onStatusBarHoverChanged(true, 1200f, 0f)

        testScheduler.advanceTimeBy(getHeaderGestureDelay() + 50)
        assertFalse(controller.shouldShowCaption())
        // No new callback should be triggered since the state did not change
        assertFalse(onCaptionVisibilityChangedCalled)
    }

    @Test
    fun getCaptionTopPadding_fullscreen_returnsStatusBarInsetTop() {
        val taskInfo = createFullscreenTask()
        val controller = createFullscreenHeaderController(taskInfo)
        whenever(mockInsetsState.calculateInsets(any<Rect>(), any<Rect>(), anyInt(), anyBoolean()))
            .thenReturn(Insets.of(0, 59, 0, 0))

        val result = controller.relayoutWithResult(taskInfo)
        assertEquals(59, result.captionTopPadding)
    }

    @Test
    fun getCaptionTopPadding_splitScreen_returnsStatusBarInsetTop() {
        val taskInfo = createMultiWindowTask()
        val controller = createFullscreenHeaderController(taskInfo)
        whenever(mockInsetsState.calculateInsets(any<Rect>(), any<Rect>(), anyInt(), anyBoolean()))
            .thenReturn(Insets.of(0, 59, 0, 0))

        val result = controller.relayoutWithResult(taskInfo)
        assertEquals(59, result.captionTopPadding)
    }

    private fun createMultiWindowTask(): RunningTaskInfo {
        return createFreeformTask().apply {
            configuration.windowConfiguration.windowingMode = WINDOWING_MODE_MULTI_WINDOW
        }
    }

    private fun FullscreenHeaderController.relayoutWithResult(
        taskInfo: RunningTaskInfo
    ): CaptionRelayoutResult {
        return relayout(
            params = RelayoutParams(taskInfo, CaptionType.FULLSCREEN_HEADER),
            parentContainer = decorationSurface,
            display = mock(),
            decorWindowContext = context,
            startT = StubTransaction(),
            finishT = StubTransaction(),
            insetsOwner = Binder(),
        )
    }

    private fun getHeaderGestureDelay(): Long {
        return if (Flags.reduceHeaderAndTaskbarRevealDelay()) {
            FullscreenHeaderController.NEW_HEADER_GESTURE_DELAY_MS
        } else {
            FullscreenHeaderController.HEADER_GESTURE_DELAY_MS
        }
    }

    private fun createFullscreenHeaderController(
        taskInfo: RunningTaskInfo,
        statusBarHoverPositionProvider: (Int) -> Optional<PointF> = { Optional.empty() },
        isStatusBarVisible: () -> Boolean = { false },
        onCaptionVisibilityChangedListener: () -> Unit = {},
        mainScope: CoroutineScope = testScope,
        mainScopeImmediate: CoroutineScope = testScope,
        taskResourceLoader: WindowDecorTaskResourceLoader = testTaskResourceLoader,
        initialShowCaption: Boolean =
            DefaultWindowDecoration.isTaskAndStatusBarHovered(
                statusBarHoverPositionProvider(taskInfo.displayId).orElse(null),
                taskInfo,
                mockDisplayController,
                mockTaskOrganizer,
            ),
        windowDecorCaptionRepository: WindowDecorCaptionRepository = mock(),
        desktopUserRepositories: DesktopUserRepositories = userRepositories,
    ): FullscreenHeaderController {
        whenever(mockTaskOrganizer.getRunningTaskInfo(eq(taskInfo.taskId))).thenReturn(taskInfo)
        return FullscreenHeaderController(
            taskInfo = taskInfo,
            windowDecorViewHostSupplier = mockViewHostSupplier,
            userContext = context,
            transitions = mockTransitions,
            displayController = mockDisplayController,
            taskResourceLoader = taskResourceLoader,
            splitScreenController = mockSplitScreenController,
            desktopUserRepositories = desktopUserRepositories,
            taskOrganizer = mockTaskOrganizer,
            taskSurface = taskSurface,
            decorationSurface = decorationSurface,
            mainHandler = testHandler,
            mainDispatcher = mock(),
            mainScope = mainScope,
            mainScopeImmediate = mainScopeImmediate,
            bgScope = testScope,
            windowManagerWrapper = mockWindowManagerWrapper,
            multiInstanceHelper = mockMultiInstanceHelper,
            desktopModeUiEventLogger = mock(),
            desktopState = desktopState,
            windowDecorationActions = mockWindowDecorationActions,
            decorWindowContext = context,
            gestureInterceptor = mock(),
            appToWebRepository = appToWebRepository,
            focusTransitionObserver = mock(),
            statusBarHoverPositionProvider = statusBarHoverPositionProvider,
            isStatusBarVisible = isStatusBarVisible,
            onCaptionVisibilityChangedListener = onCaptionVisibilityChangedListener,
            initialShowCaption = initialShowCaption,
            layoutMenuFactory = mockLayoutMenuFactory,
            handleMenuFactory = mockHandleMenuFactory,
            decorThemeUtilFactory = DecorThemeUtil.Factory(),
            fullscreenHeaderViewHolderFactory = mockViewHolderFactory,
            rootTaskDisplayAreaOrganizer = mock(),
            windowDecorCaptionRepository = windowDecorCaptionRepository,
            onLongClickListener = mock(),
            onCaptionGenericMotionListener = mock(),
            syncQueue = mock(),
            bubbleFeatureConfig = mock(),
        )
    }

    private fun FullscreenHeaderController.relayout(taskInfo: RunningTaskInfo) {
        relayout(
            params = RelayoutParams(taskInfo, CaptionType.APP_HEADER),
            parentContainer = decorationSurface,
            display = mock(),
            decorWindowContext = context,
            startT = StubTransaction(),
            finishT = StubTransaction(),
            insetsOwner = Binder(),
        )
    }

    @Test
    fun openHandleMenu_isBrowserApp() = runTest {
        val packageName = "com.android.test_browser"
        val mockPackageManager = mock<PackageManager>()

        val resolveInfo = ResolveInfo()
        resolveInfo.activityInfo = mock()
        resolveInfo.handleAllWebDataURI = true

        mContext.setMockPackageManager(mockPackageManager)
        whenever(
                mockPackageManager.queryIntentActivitiesAsUser(
                    argThat { getPackage() == packageName },
                    any<Int>(),
                    any<Int>(),
                )
            )
            .thenReturn(listOf(resolveInfo))

        val taskInfo = createFullscreenTask()
        taskInfo.baseIntent = Intent()
        taskInfo.baseIntent.component = ComponentName.createRelative(packageName, ".MainActivity")

        val controller = createFullscreenHeaderController(taskInfo)
        controller.relayout(taskInfo)

        controller.createHandleMenu(minimumInstancesFound = true)
        testScope.advanceUntilIdle()

        mockHandleMenuFactory.verifyHandleMenuCreated(appToWebData = { it?.isBrowserApp ?: false })
    }

    @Test
    fun openHandleMenu_isNotBrowserApp() = runTest {
        val packageName = "com.android.test_app"
        val mockPackageManager = mock<PackageManager>()

        val resolveInfo = ResolveInfo()
        resolveInfo.activityInfo = mock()
        resolveInfo.handleAllWebDataURI = false

        mContext.setMockPackageManager(mockPackageManager)
        whenever(
                mockPackageManager.queryIntentActivitiesAsUser(
                    argThat { getPackage() == packageName },
                    any<Int>(),
                    any<Int>(),
                )
            )
            .thenReturn(listOf(resolveInfo))

        val taskInfo = createFullscreenTask()
        taskInfo.baseIntent = Intent()
        taskInfo.baseIntent.component = ComponentName.createRelative(packageName, ".MainActivity")

        val controller = createFullscreenHeaderController(taskInfo)
        controller.relayout(taskInfo)

        controller.createHandleMenu(minimumInstancesFound = true)
        testScope.advanceUntilIdle()

        mockHandleMenuFactory.verifyHandleMenuCreated(
            appToWebData = { !(it?.isBrowserApp ?: true) }
        )
    }

    @Test
    fun relayout_taskLosesFocus_closesMenus() = runTest {
        val taskInfo = createFullscreenTask()
        val controller = createFullscreenHeaderController(taskInfo)

        // Start focused
        val paramsFocused =
            RelayoutParams(
                runningTaskInfo = taskInfo,
                captionType = CaptionType.FULLSCREEN_HEADER,
                hasGlobalFocus = true,
                isCaptionVisible = true,
            )
        controller.relayout(
            paramsFocused,
            decorationSurface,
            mockDisplay,
            context,
            StubTransaction(),
            StubTransaction(),
            Binder(),
        )

        // Open layout menu
        val mockLayoutMenu = mock<LayoutMenu>()
        whenever(
                mockLayoutMenuFactory.create(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            )
            .thenReturn(mockLayoutMenu)
        controller.createLayoutMenu()
        assertTrue(controller.isLayoutMenuActive)

        // Lose focus
        val paramsUnfocused =
            RelayoutParams(
                runningTaskInfo = taskInfo,
                captionType = CaptionType.FULLSCREEN_HEADER,
                hasGlobalFocus = false,
                isCaptionVisible = true,
            )
        controller.relayout(
            paramsUnfocused,
            decorationSurface,
            mockDisplay,
            context,
            StubTransaction(),
            StubTransaction(),
            Binder(),
        )

        // Verify menu is closed
        assertFalse(controller.isLayoutMenuActive)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_IMMERSIVE_SUPPORT)
    fun onAnimatingTaskRepositioningOrResize_flagEnabled_updatesViewHolder() = runTest {
        val taskInfo = createFullscreenTask()
        val controller = createFullscreenHeaderController(taskInfo)
        controller.relayout(taskInfo)
        clearInvocations(mockViewHolder)

        controller.onAnimatingTaskRepositioningOrResize(true)

        verify(mockViewHolder).bindData(argThat { !enableMaximizeLongClick })
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_FULLSCREEN_IMMERSIVE_SUPPORT)
    fun onAnimatingTaskRepositioningOrResize_flagDisabled_doesNotUpdateViewHolder() = runTest {
        val taskInfo = createFullscreenTask()
        val controller = createFullscreenHeaderController(taskInfo)
        controller.relayout(taskInfo)
        clearInvocations(mockViewHolder)

        controller.onAnimatingTaskRepositioningOrResize(true)

        verify(mockViewHolder, never()).bindData(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_IMMERSIVE_SUPPORT)
    @DisableFlags(Flags.FLAG_DISABLE_DESKTOP_WINDOWING_FULL_IMMERSIVE)
    fun bindData_flagEnabled_inImmersiveAndRequesting_disablesMaximizeLongClick() = runTest {
        val taskInfo = createImmersiveFullscreenTask()
        val repository = userRepositories.getProfile(taskInfo.userId)
        if (repository.getActiveDeskId(taskInfo.displayId) == null) {
            repository.addDesk(taskInfo.displayId, 0)
            repository.setActiveDesk(taskInfo.displayId, 0)
        }
        repository.setTaskInFullImmersiveState(
            taskInfo.displayId,
            taskInfo.taskId,
            immersive = true,
        )

        val controller = createFullscreenHeaderController(taskInfo)
        clearInvocations(mockViewHolder)

        controller.relayout(taskInfo)

        verify(mockViewHolder, atLeastOnce())
            .bindData(argThat { inFullImmersiveState && !enableMaximizeLongClick })
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_FULLSCREEN_IMMERSIVE_SUPPORT,
        Flags.FLAG_DISABLE_DESKTOP_WINDOWING_FULL_IMMERSIVE,
    )
    fun bindData_flagEnabled_disableDesktopWindowingFullImmersive_enablesMaximizeLongClick() =
        runTest {
            val taskInfo = createImmersiveFullscreenTask()
            val repository = userRepositories.getProfile(taskInfo.userId)
            if (repository.getActiveDeskId(taskInfo.displayId) == null) {
                repository.addDesk(taskInfo.displayId, 0)
                repository.setActiveDesk(taskInfo.displayId, 0)
            }

            val controller = createFullscreenHeaderController(taskInfo)
            clearInvocations(mockViewHolder)

            controller.relayout(taskInfo)

            verify(mockViewHolder, atLeastOnce())
                .bindData(argThat { !inFullImmersiveState && enableMaximizeLongClick })
        }

    @Test
    fun updateViewHolder_delegatesToResourceLoaderLoadIfInvalid() = runTest {
        val mockLoader = mock<WindowDecorTaskResourceLoader>()
        whenever(mockLoader.getNameAndHeaderIcon(any())).thenReturn(Pair("App", mock<Bitmap>()))
        val task = createFullscreenTask()
        val controller = createFullscreenHeaderController(task, taskResourceLoader = mockLoader)

        // Initial relayout creates caption view and loads initial name/icon
        controller.relayout(task)
        advanceUntilIdle()
        verify(mockLoader, atLeastOnce()).getNameAndHeaderIcon(task)

        // Subsequent relayout calls loadIfInvalid on the resource loader
        clearInvocations(mockLoader)
        controller.relayout(task)
        advanceUntilIdle()
        verify(mockLoader).loadIfInvalid(eq(task), any())
    }

    companion object {
        private const val APP_NAME = "App"
        private const val UPDATED_LABEL = "Updated Label"
        private const val HACKED_LABEL = "Hacked Label"
    }
}

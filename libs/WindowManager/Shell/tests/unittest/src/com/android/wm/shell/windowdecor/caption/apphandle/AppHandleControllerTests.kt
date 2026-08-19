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

package com.android.wm.shell.windowdecor.caption.apphandle

import android.app.ActivityManager.RunningTaskInfo
import android.app.assist.AssistContent
import android.os.Binder
import android.os.Looper
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.Display
import android.view.SurfaceControl
import android.window.WindowContainerTransaction
import com.android.testing.wm.util.StubTransaction
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestHandler
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.apptoweb.AppToWebRepositoryImpl
import com.android.wm.shell.apptoweb.AssistContentRequester
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.LockTaskChangeListener
import com.android.wm.shell.common.MultiInstanceHelper
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFullscreenTask
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.WindowDecorCaptionRepository
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController
import com.android.wm.shell.recents.RecentsTransitionStateTracker
import com.android.wm.shell.shared.desktopmode.FakeDesktopConfig
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.FocusTransitionObserver
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.HandleMenu
import com.android.wm.shell.windowdecor.WindowDecoration2.RelayoutParams
import com.android.wm.shell.windowdecor.WindowDecorationActions
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.TestWindowDecorTaskResourceLoader
import com.android.wm.shell.windowdecor.WindowManagerWrapper
import com.android.wm.shell.windowdecor.caption.CaptionController
import com.android.wm.shell.windowdecor.caption.CaptionController.CaptionType
import com.android.wm.shell.windowdecor.caption.verifyHandleMenuCreated
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier
import kotlin.test.assertFalse
import kotlin.test.assertTrue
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
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [AppHandleController].
 *
 * Build/Install/Run: atest WMShellUnitTests:AppHandleControllerTests
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidTestingRunner::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class AppHandleControllerTests : ShellTestCase() {
    private val mockSplitScreenController = mock<SplitScreenController>()
    private val mockDisplayController = mock<DisplayController>()
    private val mockWindowDecorationActions = mock<WindowDecorationActions>()
    private val mockTransitions = mock<Transitions>()
    private val mockTaskOrganizer = mock<ShellTaskOrganizer>()
    private val mockWindowManagerWrapper = mock<WindowManagerWrapper>()
    private val mockMultiInstanceHelper = mock<MultiInstanceHelper>()
    private val mockHandleMenuFactory = spy(HandleMenu.HandleMenuFactory)
    private val mockDisplay = mock<Display>()
    private val mockViewHost = mock<WindowDecorViewHost>()
    private val mockViewHostSupplier = mock<WindowDecorViewHostSupplier<WindowDecorViewHost>>()
    private val mockAssistContentRequester = mock<AssistContentRequester>()
    private val mockAssistContent = mock<AssistContent>()
    private val mockFocusTransitionObserver = mock<FocusTransitionObserver>()
    private val mockPinnedLayerController = mock<PinnedLayerController>()
    private val mockDesktopTasksController = mock<DesktopTasksController>()
    private val mockLockTaskChangeListener = mock<LockTaskChangeListener>()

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
    private val recentsTransitionStateTracker =
        RecentsTransitionStateTracker(
            shellInit = shellInit,
            recentsTransitionHandler = mock(),
            displayController = mockDisplayController,
        )
    private val decorThemeUtilFactory = DecorThemeUtil.Factory()
    private var isStatusBarVisible = true
    private var isKeyguardVisibleAndOccluded = false

    private lateinit var userRepositories: DesktopUserRepositories
    private lateinit var appToWebRepository: AppToWebRepositoryImpl
    private lateinit var appHandleController: AppHandleController
    private lateinit var taskInfo: RunningTaskInfo

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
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
        whenever(mockDisplay.cutout).thenReturn(null)
        whenever(mockViewHostSupplier.acquire(any(), any())).thenReturn(mockViewHost)
        whenever(mockLockTaskChangeListener.isTaskLocked).thenReturn(false)
        shellInit.init()

        taskInfo = createFullscreenTask()
        isStatusBarVisible = true
        isKeyguardVisibleAndOccluded = false
        appHandleController = createAppHandleController(taskInfo).apply { relayout(taskInfo) }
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
        appHandleController.createHandleMenu(minimumInstancesFound = true)
        appHandleController.createHandleMenu(minimumInstancesFound = true)
        testScope.advanceUntilIdle()

        // Verify menu was only created once
        mockHandleMenuFactory.verifyHandleMenuCreated()
    }

    @Test
    fun createHandleMenu_AppToWebDisabled_appToWebDataNull() {
        desktopState.overrideDesktopModeSupportPerDisplay[taskInfo.displayId] = false

        appHandleController.createHandleMenu(minimumInstancesFound = true)
        testScope.advanceUntilIdle()

        // Assert that handle menu was created with null App-to-Web data since app to web is
        // disabled
        mockHandleMenuFactory.verifyHandleMenuCreated(appToWebData = { it == null })
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_WINDOW_DECORATION_REFACTOR)
    fun createHandleMenu_usesMainScopeImmediate() = runTest {
        val immediateDispatcher = UnconfinedTestDispatcher(testScheduler)
        val immediateScope = TestScope(immediateDispatcher)

        desktopState.overrideDesktopModeSupportPerDisplay[taskInfo.displayId] = false

        val controller = createAppHandleController(taskInfo, mainScopeImmediate = immediateScope)
        controller.relayout(taskInfo)

        controller.createHandleMenu(minimumInstancesFound = true)

        // Because we use UnconfinedTestDispatcher for mainScopeImmediate, the coroutine
        // should start immediately and create the handle menu without waiting for the
        // main test scheduler to advance.
        mockHandleMenuFactory.verifyHandleMenuCreated(appToWebData = { it == null })
    }

    @Test
    fun createHandleMenu_multiInstanceSupported_desktopSupported_showsNewWindowButton() {
        whenever(mockMultiInstanceHelper.supportsMultiInstanceSplit(anyOrNull(), anyInt()))
            .thenReturn(true)
        desktopState.overrideDesktopModeSupportPerDisplay[taskInfo.displayId] = true

        appHandleController.createHandleMenu(minimumInstancesFound = true)
        testScope.advanceUntilIdle()

        mockHandleMenuFactory.verifyHandleMenuCreated(
            shouldShowNewWindowButton = true,
            shouldShowManageWindowsButton = true,
        )
    }

    @Test
    fun createHandleMenu_multiInstanceSupported_desktopNotSupported_hidesNewWindowButton() {
        whenever(mockMultiInstanceHelper.supportsMultiInstanceSplit(anyOrNull(), anyInt()))
            .thenReturn(true)
        desktopState.overrideDesktopModeSupportPerDisplay[taskInfo.displayId] = false

        appHandleController.createHandleMenu(minimumInstancesFound = true)
        testScope.advanceUntilIdle()

        mockHandleMenuFactory.verifyHandleMenuCreated(
            shouldShowNewWindowButton = false,
            shouldShowManageWindowsButton = false,
        )
    }

    @Test
    fun createHandleMenu_multiInstanceNotSupported_desktopSupported_hidesNewWindowButton() {
        whenever(mockMultiInstanceHelper.supportsMultiInstanceSplit(anyOrNull(), anyInt()))
            .thenReturn(false)
        desktopState.overrideDesktopModeSupportPerDisplay[taskInfo.displayId] = true

        appHandleController.createHandleMenu(minimumInstancesFound = true)
        testScope.advanceUntilIdle()

        mockHandleMenuFactory.verifyHandleMenuCreated(
            shouldShowNewWindowButton = false,
            shouldShowManageWindowsButton = false,
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DELEGATE_SHOULD_SHOW_CAPTION_TO_CONTROLLER)
    fun shouldShowCaption_forceShow_returnsTrue() {
        isStatusBarVisible = false
        val params =
            RelayoutParams(
                runningTaskInfo = taskInfo,
                captionType = CaptionType.APP_HANDLE,
                shouldForceShowCaption = true,
            )
        val result = appHandleController.relayout(params)
        assertTrue(result.isCaptionVisible)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DELEGATE_SHOULD_SHOW_CAPTION_TO_CONTROLLER)
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun shouldShowCaption_taskLocked_returnsFalse() {
        whenever(mockLockTaskChangeListener.isTaskLocked).thenReturn(true)
        val params =
            RelayoutParams(
                runningTaskInfo = taskInfo,
                captionType = CaptionType.APP_HANDLE,
                shouldForceShowCaption = false,
            )
        val result = appHandleController.relayout(params)
        assertFalse(result.isCaptionVisible)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DELEGATE_SHOULD_SHOW_CAPTION_TO_CONTROLLER)
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun shouldShowCaption_keyguardVisibleAndOccluded_returnsFalse() {
        isKeyguardVisibleAndOccluded = true
        val params =
            RelayoutParams(
                runningTaskInfo = taskInfo,
                captionType = CaptionType.APP_HANDLE,
                shouldForceShowCaption = false,
            )
        val result = appHandleController.relayout(params)
        assertFalse(result.isCaptionVisible)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DELEGATE_SHOULD_SHOW_CAPTION_TO_CONTROLLER)
    fun shouldShowCaption_statusBarNotVisible_returnsFalse() {
        isStatusBarVisible = false
        val params =
            RelayoutParams(
                runningTaskInfo = taskInfo,
                captionType = CaptionType.APP_HANDLE,
                shouldForceShowCaption = false,
            )
        val result = appHandleController.relayout(params)
        assertFalse(result.isCaptionVisible)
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
        val taskInfo = createFullscreenTask()
        val controller =
            createAppHandleController(
                taskInfo = taskInfo,
                mainScope = unconfinedScope,
                mainScopeImmediate = unconfinedScope,
                bgScope = unconfinedScope,
            )
        // This should not crash
        controller.relayout(taskInfo)
    }

    @Test
    fun relayout_invokesNotifyCaptionStateChanged() = runTest {
        val mockRepository = mock<WindowDecorCaptionRepository>()
        val controller =
            createAppHandleController(taskInfo, windowDecorHandleRepository = mockRepository)

        val params = RelayoutParams(taskInfo, CaptionType.APP_HANDLE)
        controller.relayout(params)
        testScope.advanceUntilIdle()

        // Note: During initial relayout, createCaptionView() runs inside an initialization
        // coroutine. Because caption notifications are skipped while initialization is pending,
        // confirming notifyCaptionChanged() here upon scope completion (advanceUntilIdle)
        // verifies that the final end-of-relayout block guarantees at least one notification call.
        verify(mockRepository, atLeastOnce()).notifyCaptionChanged(any())
    }

    private fun createAppHandleController(
        taskInfo: RunningTaskInfo,
        mainScope: CoroutineScope = testScope,
        mainScopeImmediate: CoroutineScope = testScope,
        bgScope: CoroutineScope = testScope,
        windowDecorHandleRepository: WindowDecorCaptionRepository = mock(),
    ) =
        AppHandleController(
            taskInfo = taskInfo,
            windowDecorViewHostSupplier = mockViewHostSupplier,
            userContext = context,
            transitions = mockTransitions,
            displayController = mockDisplayController,
            taskResourceLoader = testTaskResourceLoader,
            splitScreenController = mockSplitScreenController,
            taskOrganizer = mockTaskOrganizer,
            taskSurface = taskSurface,
            decorationSurface = decorationSurface,
            mainHandler = testHandler,
            mainDispatcher = mock(),
            mainScope = mainScope,
            mainScopeImmediate = mainScopeImmediate,
            bgScope = bgScope,
            windowManagerWrapper = mockWindowManagerWrapper,
            multiInstanceHelper = mockMultiInstanceHelper,
            windowDecorHandleRepository = windowDecorHandleRepository,
            desktopModeUiEventLogger = mock(),
            desktopState = desktopState,
            windowDecorationActions = mockWindowDecorationActions,
            decorWindowContext = context,
            onCaptionTouchListener = mock(),
            appToWebRepository = appToWebRepository,
            handleMenuFactory = mockHandleMenuFactory,
            recentsTransitionStateTracker = recentsTransitionStateTracker,
            focusTransitionObserver = mockFocusTransitionObserver,
            pinnedLayerController = mockPinnedLayerController,
            desktopTasksController = mockDesktopTasksController,
            decorThemeUtilFactory = decorThemeUtilFactory,
            bubbleFeatureConfig = mock(),
            statusBarVisibilityFunction = { isStatusBarVisible },
            lockTaskChangeListener = mockLockTaskChangeListener,
            keyguardVisibleAndOccludedFunction = { isKeyguardVisibleAndOccluded },
        )

    private fun AppHandleController.relayout(taskInfo: RunningTaskInfo) {
        relayout(
            params = RelayoutParams(taskInfo, CaptionType.APP_HANDLE),
            parentContainer = decorationSurface,
            display = mock(),
            decorWindowContext = context,
            startT = StubTransaction(),
            finishT = StubTransaction(),
            insetsOwner = Binder(),
        )
    }

    private fun AppHandleController.relayout(
        params: RelayoutParams
    ): CaptionController.CaptionRelayoutResult {
        return relayout(
            params = params,
            parentContainer = decorationSurface,
            display = mock(),
            decorWindowContext = context,
            startT = StubTransaction(),
            finishT = StubTransaction(),
            insetsOwner = Binder(),
        )
    }
}

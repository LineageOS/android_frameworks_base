/*
 * Copyright (C) 2024 The Android Open Source Project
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
import android.app.ActivityTaskManager
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW
import android.app.WindowConfiguration.WindowingMode
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.Region
import android.hardware.input.InputManager
import android.os.Handler
import android.os.UserHandle
import android.testing.TestableContext
import android.util.SparseArray
import android.view.Choreographer
import android.view.Display
import android.view.Display.DEFAULT_DISPLAY
import android.view.IWindowManager
import android.view.InputChannel
import android.view.InputMonitor
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.WindowInsets.Type.statusBars
import android.window.DesktopExperienceFlags
import com.android.dx.mockito.inline.extended.StaticMockitoSession
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.policy.DesktopModeCompatPolicy
import com.android.testing.wm.util.StubTransaction
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.apptoweb.AppToWebGenericLinksParser
import com.android.wm.shell.apptoweb.AppToWebRepositoryImpl
import com.android.wm.shell.apptoweb.AssistContentRequester
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.common.DisplayChangeController
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayInsetsController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.LockTaskChangeListener
import com.android.wm.shell.common.MultiDisplayDragMoveIndicatorController
import com.android.wm.shell.common.MultiInstanceHelper
import com.android.wm.shell.common.SyncTransactionQueue
import com.android.wm.shell.common.UserProfileContexts
import com.android.wm.shell.compatui.api.CompatUIHandler
import com.android.wm.shell.desktopmode.DesktopActivityOrientationChangeHandler
import com.android.wm.shell.desktopmode.DesktopImmersiveController
import com.android.wm.shell.desktopmode.DesktopModeEventLogger
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopTasksLimiter
import com.android.wm.shell.desktopmode.DesktopTransitionPlanner
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.FakeShellDesktopState
import com.android.wm.shell.desktopmode.SnapController
import com.android.wm.shell.desktopmode.WindowDecorCaptionRepository
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.education.AppHandleEducationController
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.freeform.FreeformTaskTransitionStarter
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerUiState
import com.android.wm.shell.recents.LayerPropertyTargetHelper
import com.android.wm.shell.recents.RecentTasksController
import com.android.wm.shell.recents.RecentsTransitionStateTracker
import com.android.wm.shell.shared.desktopmode.FakeDesktopConfig
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.FocusTransitionObserver
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.DesktopModeWindowDecorViewModel.DesktopModeKeyguardChangeListener
import com.android.wm.shell.windowdecor.DesktopModeWindowDecorViewModel.DesktopModeOnInsetsChangedListener
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandleNotifier
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandleViewHolder
import com.android.wm.shell.windowdecor.caption.appheader.AppHeaderViewHolder
import com.android.wm.shell.windowdecor.common.CaptionVisibilityHelper
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier
import com.android.wm.shell.windowdecor.dragresize.FluidTaskResizer
import com.android.wm.shell.windowdecor.dragresize.MultiDisplayTaskMover
import com.android.wm.shell.windowdecor.dragresize.TaskPositioner
import com.android.wm.shell.windowdecor.dragresize.VeiledTaskResizer
import com.android.wm.shell.windowdecor.tiling.DesktopTilingDecorViewModel
import java.util.Optional
import java.util.function.Supplier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainCoroutineDispatcher
import org.junit.After
import org.junit.Before
import org.mockito.Mockito
import org.mockito.Mockito.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doNothing
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Utility class for tests of [DesktopModeWindowDecorViewModel] */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
open class DesktopModeWindowDecorViewModelTestsBase : ShellTestCase() {
    private val mockWindowDecorFactory = mock<WindowDecorationWrapper.Factory>()
    protected val mockMainHandler = mock<Handler>()
    protected val mockMainChoreographer = mock<Choreographer>()
    protected val mockTaskOrganizer = mock<ShellTaskOrganizer>()
    protected val mockDisplayController = mock<DisplayController>()
    protected val mockSplitScreenController = mock<SplitScreenController>()
    protected val mockDesktopUserRepositories = mock<DesktopUserRepositories>()
    protected val mockDisplayLayout = mock<DisplayLayout>()
    protected val displayInsetsController = mock<DisplayInsetsController>()
    protected val mockSyncQueue = mock<SyncTransactionQueue>()
    protected val mockDesktopTasksController = mock<DesktopTasksController>()
    protected val mockDesktopTransitionPlanner = mock<DesktopTransitionPlanner>()
    protected val mockDesktopImmersiveController = mock<DesktopImmersiveController>()
    protected val mockInputMonitor = mock<InputMonitor>()
    protected val mockTransitions = mock<Transitions>()
    internal val mockInputMonitorFactory =
        mock<DesktopModeWindowDecorViewModel.InputMonitorFactory>()
    protected val mockShellController = mock<ShellController>()
    protected val mockAppHandleNotifier = mock<AppHandleNotifier>()
    protected val testShellExecutor = TestShellExecutor()
    protected val mockAppHeaderViewHolderFactory = mock<AppHeaderViewHolder.Factory>()
    protected val mockAppHandleViewHolderFactory = mock<AppHandleViewHolder.Factory>()
    protected val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
    protected val mockShellCommandHandler = mock<ShellCommandHandler>()
    protected val mockWindowManager = mock<IWindowManager>()
    protected val mockInteractionJankMonitor = mock<InteractionJankMonitor>()
    protected val mockGenericLinksParser = mock<AppToWebGenericLinksParser>()
    protected val mockAppToWebRepository = mock<AppToWebRepositoryImpl>()
    protected val mockUserHandle = mock<UserHandle>()
    protected val mockAssistContentRequester = mock<AssistContentRequester>()
    protected val bgExecutor = TestShellExecutor()
    protected val mockMultiInstanceHelper = mock<MultiInstanceHelper>()
    private val mockWindowDecorViewHostSupplier =
        mock<WindowDecorViewHostSupplier<WindowDecorViewHost>>()
    protected val mockTasksLimiter = mock<DesktopTasksLimiter>()
    protected val mockFreeformTaskTransitionStarter = mock<FreeformTaskTransitionStarter>()
    protected val mockActivityOrientationChangeHandler =
        mock<DesktopActivityOrientationChangeHandler>()
    protected val mockMultiDisplayDragMoveIndicatorController =
        mock<MultiDisplayDragMoveIndicatorController>()
    protected val mockCompatUIHandler = mock<CompatUIHandler>()
    protected val mockDesksOrganizer = mock<DesksOrganizer>()
    protected val mockInputManager = mock<InputManager>()
    private val mockTaskPositionerFactory =
        mock<DesktopModeWindowDecorViewModel.TaskPositionerFactory>()
    protected val mockTaskPositioner = mock<TaskPositioner>()
    protected val mockAppHandleEducationController = mock<AppHandleEducationController>()
    protected val mockFocusTransitionObserver = mock<FocusTransitionObserver>()
    protected val mockCaptionHandleRepository = mock<WindowDecorCaptionRepository>()
    protected val mockDesktopRepository: DesktopRepository = mock<DesktopRepository>()
    protected val mockTilingWindowDecoration = mock<DesktopTilingDecorViewModel>()
    protected val mockWindowDecoration = mock<WindowDecorationWrapper>()
    protected val mockLockTaskChangeListener = mock<LockTaskChangeListener>()
    protected val motionEvent = mock<MotionEvent>()
    private val displayLayout = mock<DisplayLayout>()
    private val display = mock<Display>()
    private val packageManager = mock<PackageManager>()
    protected val bubbleHelper = mock<BubbleHelper>()
    protected val bubbleController =
        mock<BubbleController> { on { bubbleHelper } doReturn bubbleHelper }
    protected val homeComponentName = ComponentName(HOME_LAUNCHER_PACKAGE_NAME, /* class */ "")
    protected lateinit var spyContext: TestableContext
    private lateinit var desktopModeEventLogger: DesktopModeEventLogger
    protected lateinit var desktopState: FakeDesktopState
    protected lateinit var shellDesktopState: FakeShellDesktopState
    protected lateinit var desktopConfig: FakeDesktopConfig
    private val mockUserProfileContexts = mock<UserProfileContexts>()
    private val mockRecentTasksController = mock<RecentTasksController>()
    protected val mockLayerPropertyTargetHelper = mock<LayerPropertyTargetHelper>()
    private val mockRecentsTransitionStateTracker = mock<RecentsTransitionStateTracker>()

    protected val mockPinnedLayerController = mock<PinnedLayerController>()
    protected val mockPinnedLayerUiState = mock<PinnedLayerUiState>()
    protected val mockFluidTaskResizer = mock<FluidTaskResizer>()
    protected val mockVeiledTaskResizer = mock<VeiledTaskResizer>()
    protected val mockMultiDisplayTaskMover = mock<MultiDisplayTaskMover>()
    protected val mockActivityTaskManager = mock<ActivityTaskManager>()

    private val transactionFactory =
        Supplier<SurfaceControl.Transaction> { SurfaceControl.Transaction() }
    private val decorThemeUtilFactory = DecorThemeUtil.Factory()
    protected val windowDecorByTaskIdSpy = spy(SparseArray<WindowDecorationWrapper>())
    protected val createdTasks: MutableList<RunningTaskInfo> = mutableListOf()

    protected lateinit var mockitoSession: StaticMockitoSession
    protected lateinit var shellInit: ShellInit
    internal lateinit var desktopModeOnInsetsChangedListener: DesktopModeOnInsetsChangedListener
    protected lateinit var displayChangingListener:
        DisplayChangeController.OnDisplayChangingListener
    internal lateinit var desktopModeOnKeyguardChangedListener: DesktopModeKeyguardChangeListener
    protected lateinit var desktopModeWindowDecorViewModel: DesktopModeWindowDecorViewModel
    protected lateinit var desktopModeCompatPolicy: DesktopModeCompatPolicy
    protected lateinit var captionVisibilityHelper: CaptionVisibilityHelper
    protected lateinit var snapController: SnapController

    @Before
    fun earlySetUp() {
        desktopState = FakeDesktopState()
        shellDesktopState = FakeShellDesktopState(desktopState)
        desktopConfig = FakeDesktopConfig()
    }

    fun setUpCommon() {
        spyContext = spy(mContext)
        spyContext.setMockPackageManager(packageManager)
        snapController = SnapController()
        doNothing().`when`(spyContext).startActivity(any())
        shellInit = ShellInit(testShellExecutor)
        windowDecorByTaskIdSpy.clear()
        spyContext.addMockSystemService(InputManager::class.java, mockInputManager)
        spyContext.addMockSystemService(ActivityTaskManager::class.java, mockActivityTaskManager)
        desktopModeEventLogger = mock<DesktopModeEventLogger>()
        whenever(mockDesktopUserRepositories.current).thenReturn(mockDesktopRepository)
        whenever(mockDisplayController.getDisplayContext(any())).thenReturn(spyContext)
        whenever(mockDisplayController.getDisplay(any())).thenReturn(display)
        whenever(display.type).thenReturn(Display.TYPE_INTERNAL)
        whenever(mockDesktopUserRepositories.getProfile(anyInt())).thenReturn(mockDesktopRepository)
        whenever(mockUserProfileContexts[anyInt()]).thenReturn(spyContext)
        whenever(mockUserProfileContexts.getOrCreate(anyInt())).thenReturn(spyContext)
        whenever(mockLockTaskChangeListener.isTaskLocked).thenReturn(false)
        whenever(bubbleHelper.isBubbleTask(any())).thenReturn(false)
        whenever(bubbleController.bubbleHelper).thenReturn(bubbleHelper)
        desktopModeCompatPolicy = spy(DesktopModeCompatPolicy(spyContext))
        captionVisibilityHelper =
            CaptionVisibilityHelper(
                displayController = mockDisplayController,
                desktopModeCompatPolicy = desktopModeCompatPolicy,
                desktopState = desktopState,
                bubbleController = Optional.of(bubbleController),
                lockTaskChangeListener = mockLockTaskChangeListener,
            )
        whenever(mockRecentTasksController.deskLayerPropertyTargetHelper)
            .thenReturn(mockLayerPropertyTargetHelper)
        desktopModeWindowDecorViewModel =
            DesktopModeWindowDecorViewModel(
                spyContext,
                testShellExecutor,
                mockMainHandler,
                mockMainChoreographer,
                mock<MainCoroutineDispatcher>(),
                mock<CoroutineScope>(),
                mock<CoroutineScope>(),
                mock<CoroutineScope>(),
                bgExecutor,
                shellInit,
                mockShellCommandHandler,
                mockWindowManager,
                mockTaskOrganizer,
                mockDesktopUserRepositories,
                mockDisplayController,
                mockShellController,
                mockAppHandleNotifier,
                displayInsetsController,
                mockSyncQueue,
                mockTransitions,
                Optional.of(mockDesktopTasksController),
                mockDesktopTransitionPlanner,
                Optional.of(mockDesktopImmersiveController),
                mockGenericLinksParser,
                mockAppToWebRepository,
                mockAssistContentRequester,
                mockWindowDecorViewHostSupplier,
                mockMultiInstanceHelper,
                mockWindowDecorFactory,
                mockInputMonitorFactory,
                transactionFactory,
                mockAppHeaderViewHolderFactory,
                mockAppHandleViewHolderFactory,
                mockRootTaskDisplayAreaOrganizer,
                windowDecorByTaskIdSpy,
                mockInteractionJankMonitor,
                mockAppHandleEducationController,
                captionVisibilityHelper,
                mockCaptionHandleRepository,
                Optional.of(mockActivityOrientationChangeHandler),
                mockTaskPositionerFactory,
                mockFocusTransitionObserver,
                desktopModeEventLogger,
                mock<DesktopModeUiEventLogger>(),
                mock<WindowDecorTaskResourceLoader>(),
                Optional.of(mockRecentTasksController),
                mockRecentsTransitionStateTracker,
                desktopModeCompatPolicy,
                mockTilingWindowDecoration,
                mockMultiDisplayDragMoveIndicatorController,
                mockCompatUIHandler,
                mockDesksOrganizer,
                shellDesktopState,
                desktopConfig,
                mockUserProfileContexts,
                mockLockTaskChangeListener,
                mockPinnedLayerController,
                mockPinnedLayerUiState,
                mockFluidTaskResizer,
                mockVeiledTaskResizer,
                mockMultiDisplayTaskMover,
                snapController,
                decorThemeUtilFactory,
                Optional.of(bubbleController),
                mock(),
                mock(),
            )
        desktopModeWindowDecorViewModel.setSplitScreenController(mockSplitScreenController)
        desktopModeWindowDecorViewModel.setFreeformTaskTransitionStarter(
            mockFreeformTaskTransitionStarter
        )
        whenever(mockDisplayController.getDisplayLayout(any())).thenReturn(mockDisplayLayout)
        whenever(mockDisplayLayout.stableInsets()).thenReturn(STABLE_INSETS)
        whenever(mockInputMonitorFactory.create(any(), any())).thenReturn(mockInputMonitor)
        whenever(
                mockTaskPositionerFactory.create(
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
                    any(),
                    any(),
                    any(),
                )
            )
            .thenReturn(mockTaskPositioner)

        // InputChannel cannot be mocked because it passes to InputEventReceiver.
        whenever(mockInputMonitor.inputChannel).thenAnswer {
            val inputChannels = InputChannel.openInputChannelPair(TAG)
            inputChannels.first().dispose()
            inputChannels.last()
        }

        shellInit.init()

        val displayChangingListenerCaptor =
            argumentCaptor<DisplayChangeController.OnDisplayChangingListener>()
        verify(mockDisplayController)
            .addDisplayChangingController(displayChangingListenerCaptor.capture())
        displayChangingListener = displayChangingListenerCaptor.firstValue
        val insetsChangedCaptor =
            argumentCaptor<DesktopModeWindowDecorViewModel.DesktopModeOnInsetsChangedListener>()
        verify(displayInsetsController)
            .addGlobalInsetsChangedListener(insetsChangedCaptor.capture())
        desktopModeOnInsetsChangedListener = insetsChangedCaptor.firstValue
        val keyguardChangedCaptor = argumentCaptor<DesktopModeKeyguardChangeListener>()
        verify(mockShellController).addKeyguardChangeListener(keyguardChangedCaptor.capture())
        desktopModeOnKeyguardChangedListener = keyguardChangedCaptor.firstValue
        whenever(mockDisplayController.getDisplayLayout(anyInt())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(STABLE_BOUNDS)
        }
        whenever(displayLayout.getStableBoundsForDesktopMode(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(STABLE_BOUNDS)
        }
        doReturn(HOME_LAUNCHER_PACKAGE_NAME)
            .whenever(desktopModeCompatPolicy)
            .getDefaultHomePackage(any())
        whenever(mockDesktopTasksController.getTopTask(anyInt(), anyInt(), anyInt()))
            .thenReturn(testTaskId)
        whenever(windowDecorByTaskIdSpy.get(testTaskId)).thenReturn(mockWindowDecoration)
    }

    @After
    fun tearDown() {
        if (::desktopModeWindowDecorViewModel.isInitialized) {
            desktopModeWindowDecorViewModel.destroy()
        }
        createdTasks.forEach { task ->
            desktopModeWindowDecorViewModel.destroyWindowDecoration(task)
        }
        createdTasks.clear()
        mockitoSession.finishMocking()
    }

    protected fun createTask(
        displayId: Int = DEFAULT_DISPLAY,
        @WindowingMode windowingMode: Int,
        activityType: Int = ACTIVITY_TYPE_STANDARD,
        activityInfo: ActivityInfo = ActivityInfo(),
        requestingImmersive: Boolean = false,
    ): RunningTaskInfo {
        return TestRunningTaskInfoBuilder()
            .setDisplayId(displayId)
            .setWindowingMode(windowingMode)
            .setVisible(true)
            .setActivityType(activityType)
            .build()
            .apply {
                topActivityInfo = activityInfo.apply { applicationInfo = mock() }
                isResizeable = true
                requestedVisibleTypes =
                    if (requestingImmersive) {
                        statusBars().inv()
                    } else {
                        statusBars()
                    }
                userId = context.userId
                baseActivity = ComponentName(/* pkg= */ "", /* cls= */ "")
            }
            .also { createdTasks.add(it) }
    }

    protected fun setUpMockDecorationForTask(task: RunningTaskInfo): WindowDecorationWrapper {
        val validDragArea = Rect(0, 60, 2560, 1600)

        val spyWrapper =
            if (DesktopExperienceFlags.ENABLE_WINDOW_DECORATION_REFACTOR.isTrue) {
                val mockDefaultDecor = Mockito.mock(DefaultWindowDecoration::class.java)
                whenever(mockDefaultDecor.taskInfo).thenReturn(task)
                whenever(mockDefaultDecor.user).thenReturn(mockUserHandle)
                whenever(mockDefaultDecor.exclusionRegion).thenReturn(Region())
                whenever(mockDefaultDecor.getValidDragArea(anyInt())).thenReturn(validDragArea)
                whenever(mockDefaultDecor.isAppHeader).thenReturn(task.isFreeform)

                val spyW =
                    spy(WindowDecorationWrapper.Factory().fromDefaultDecoration(mockDefaultDecor))
                whenever(
                        mockWindowDecorFactory.fromDefaultDecoration(
                            argThat { decor ->
                                decor != null && decor.taskInfo.taskId == task.taskId
                            }
                        )
                    )
                    .thenReturn(spyW)
                spyW
            } else {
                val mockDesktopDecor = Mockito.mock(DesktopModeWindowDecoration::class.java)
                mockDesktopDecor.mTaskInfo = task
                whenever(mockDesktopDecor.user).thenReturn(mockUserHandle)
                whenever(mockDesktopDecor.getValidDragArea(anyInt())).thenReturn(validDragArea)

                val spyW =
                    spy(WindowDecorationWrapper.Factory().fromDesktopDecoration(mockDesktopDecor))
                whenever(
                        mockWindowDecorFactory.fromDesktopDecoration(
                            argThat { decor ->
                                decor != null &&
                                    decor.mTaskInfo != null &&
                                    decor.mTaskInfo.taskId == task.taskId
                            }
                        )
                    )
                    .thenReturn(spyW)
                spyW
            }

        doReturn(Region()).whenever(spyWrapper).exclusionRegion
        doNothing().whenever(spyWrapper).setCaptionListeners(any(), any(), any(), any())
        doNothing().whenever(spyWrapper).removeOnTargetCornerRadiusChangedListener(any())
        doNothing().whenever(spyWrapper).addOnTargetCornerRadiusChangedListener(any())
        doNothing().whenever(spyWrapper).close()

        if (task.windowingMode == WINDOWING_MODE_MULTI_WINDOW) {
            whenever(mockSplitScreenController.isTaskInSplitScreen(task.taskId)).thenReturn(true)
        }
        return spyWrapper
    }

    protected fun onTaskOpening(task: RunningTaskInfo, leash: SurfaceControl = SurfaceControl()) {
        desktopModeWindowDecorViewModel.onTaskOpening(
            task,
            leash,
            StubTransaction(),
            StubTransaction(),
        )
    }

    protected fun onTaskChanging(task: RunningTaskInfo, leash: SurfaceControl = SurfaceControl()) {
        desktopModeWindowDecorViewModel.onTaskChanging(
            task,
            leash,
            StubTransaction(),
            StubTransaction(),
        )
    }

    protected fun RunningTaskInfo.setWindowingMode(@WindowingMode mode: Int) {
        configuration.windowConfiguration.windowingMode = mode
    }

    protected fun RunningTaskInfo.setActivityType(type: Int) {
        configuration.windowConfiguration.activityType = type
    }

    companion object {
        const val TAG = "DesktopModeWindowDecorViewModelTestsBase"
        val STABLE_INSETS = Rect(0, 100, 0, 0)
        val INITIAL_BOUNDS = Rect(0, 0, 100, 100)
        val STABLE_BOUNDS = Rect(0, 0, 1000, 1000)
        val HOME_LAUNCHER_PACKAGE_NAME = "com.android.launcher"

        val testTaskId = -1234
    }
}

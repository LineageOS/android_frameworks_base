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

import android.app.ActivityManager
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.Region
import android.hardware.display.DisplayManager
import android.os.Looper
import android.os.SystemClock
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.Display.DEFAULT_DISPLAY
import android.view.InputDevice
import android.view.InsetsState
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.ViewConfiguration
import android.window.DisplayAreaInfo
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.MockToken
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestHandler
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.MultiDisplayTestUtil.TestDisplay.DISPLAY_0
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFullscreenTask
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController
import com.android.wm.shell.shared.desktopmode.FakeDesktopConfig
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.TestAppHeaderViewHolderFactory
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.TestHeaderDimensions
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.TestHeaderDimensions.Companion.APP_HEADER_HEIGHT
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.TestHeaderDimensions.Companion.CUSTOMIZABLE_REGION_MARGIN_START
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.TestInputPilferer
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.TestWindowDecoration
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.createAppHeaderTask
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper.createCustomAppHeaderTask
import com.android.wm.shell.windowdecor.common.CaptionVisibilityHelper
import com.android.wm.shell.windowdecor.common.WindowDecorationGestureExclusionTracker
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback
import com.android.wm.shell.windowdecor.dragresize.FixedAspectRatioTaskPositionerDecorator
import com.android.wm.shell.windowdecor.dragresize.ResizeTaskPositioner
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Tests for [DesktopModeTouchEventListener].
 *
 * Build/Install/Run: atest WMShellUnitTests:DesktopModeTouchEventListenerTest
 */
@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidTestingRunner::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class DesktopModeTouchEventListenerTest : ShellTestCase() {
    private val mockSplitScreenController = mock<SplitScreenController>()
    private val mockDesktopTasksController = mock<DesktopTasksController>()
    private val mockTaskOperations = mock<TaskOperations>()
    private val mockWindowDecorationActions = mock<WindowDecorationActions>()
    private val mockDisplayController = mock<DisplayController>()
    private val mockWindowDecorationExclusionTracker =
        mock<WindowDecorationGestureExclusionTracker>()
    private val mockCaptionVisibilityHelper = mock<CaptionVisibilityHelper>()
    private val mockPinnedLayerController = mock<PinnedLayerController>()
    private val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()

    private val testDispatcher = StandardTestDispatcher(TestCoroutineScheduler())
    private val testHandler = TestHandler(Looper.getMainLooper())
    private val testExecutor = TestShellExecutor()
    private val testScope = TestScope(testDispatcher)
    private val testInputPilferer = TestInputPilferer()

    private val shellInit = ShellInit(testExecutor)
    private val desktopState = FakeDesktopState()
    private val desktopConfig = FakeDesktopConfig()

    private val windowDecorations = mutableMapOf<Int, WindowDecorationWrapper>()
    private lateinit var userRepositories: DesktopUserRepositories
    private val defaultDisplayExclusionRegion = Region.obtain()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val display =
            context.getSystemService(DisplayManager::class.java).getDisplay(DEFAULT_DISPLAY)
        val displayLayout = DISPLAY_0.getSpyDisplayLayout(mContext.resources)
        whenever(mockDisplayController.getDisplay(DEFAULT_DISPLAY)).thenReturn(display)
        whenever(mockDisplayController.getDisplayLayout(DEFAULT_DISPLAY)).thenReturn(displayLayout)
        whenever(mockDisplayController.getDisplayContext(DEFAULT_DISPLAY)).thenReturn(context)
        whenever(mockDisplayController.getInsetsState(any())).thenReturn(InsetsState())
        whenever(mockWindowDecorationExclusionTracker.getExclusionRegion(DEFAULT_DISPLAY))
            .thenReturn(defaultDisplayExclusionRegion)
        whenever(mockCaptionVisibilityHelper.shouldCreateCaption(any(), eq(false))).thenReturn(true)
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
        desktopState.canEnterDesktopMode = true
        val tda = DisplayAreaInfo(MockToken().token(), DEFAULT_DISPLAY, 0)
        tda.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FREEFORM
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(any())).thenReturn(tda)
    }

    @After
    fun tearDown() {
        defaultDisplayExclusionRegion.setEmpty()
        testInputPilferer.reset()
        windowDecorations.forEach { (_, decor) -> decor.close() }
        windowDecorations.clear()
        testScope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_WINDOW_DECORATION_REFACTOR)
    fun testAppHeaderClick_withActionMoveButNoBoundsChange_invokesDragPositioningEndCallback() =
        testScope.runTest {
            val decor = setUpWindowDecoration(createAppHeaderTask(TASK_BOUNDS))
            val appHeader =
                assertNotNull(
                    decor.findViewById(com.android.wm.shell.R.id.desktop_mode_caption),
                    "Expected decoration to have an app header view",
                )
            val x = TASK_BOUNDS.left + 100f
            val y = TASK_BOUNDS.top + (APP_HEADER_HEIGHT / 2f)

            // Simulate a click on the app header that includes an ACTION_MOVE event with no bounds
            // change.
            val startTime = SystemClock.uptimeMillis()
            appHeader.dispatchTouchEvent(
                MotionEvent.obtain(
                    /* downTime = */ startTime,
                    /* eventTime = */ startTime,
                    /* action = */ MotionEvent.ACTION_DOWN,
                    /* x = */ x,
                    /* y = */ y,
                    /* metaState = */ 0,
                )
            )
            appHeader.dispatchTouchEvent(
                MotionEvent.obtain(
                    /* downTime = */ startTime,
                    /* eventTime = */ startTime + 10,
                    /* action = */ MotionEvent.ACTION_MOVE,
                    /* x = */ x,
                    /* y = */ y,
                    /* metaState = */ 0,
                )
            )
            val upEvent =
                MotionEvent.obtain(
                    /* downTime = */ startTime,
                    /* eventTime = */ startTime + 20,
                    /* action = */ MotionEvent.ACTION_UP,
                    /* x = */ x,
                    /* y = */ y,
                    /* metaState = */ 0,
                )
            appHeader.dispatchTouchEvent(upEvent)
            flushAll()

            // Verify that the drag positioning end callback was invoked even if not actually
            // drag-moved, to allow the controller to know about the gesture completing and to
            // clean up its state. See b/418225224.
            verify(mockDesktopTasksController)
                .onDragPositioningEnd(
                    taskInfo = eq(decor.defaultWindowDecoration.taskInfo),
                    taskSurface = any(),
                    inputCoordinate = any(),
                    currentDragBounds = any(),
                    validDragArea = any(),
                    dragStartBounds = eq(TASK_BOUNDS),
                    motionEvent = eq(upEvent),
                )
        }

    /** Verifies that an app header drag gesture invokes onDragPositioningEnd. */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_WINDOW_DECORATION_REFACTOR)
    fun testAppHeaderDrag_invokesDragPositioningEndCallback() = testScope.runTest {
        val taskInfo = createAppHeaderTask(TASK_BOUNDS)

        // Initially, the task is in full immersive mode, so drag is NOT allowed
        val mockDesktopRepository = mock<DesktopRepository>()
        val mockUserRepositories = mock<DesktopUserRepositories>()
        whenever(mockUserRepositories.getProfile(any())).thenReturn(mockDesktopRepository)
        whenever(mockUserRepositories.current).thenReturn(mockDesktopRepository)
        userRepositories = mockUserRepositories

        // Set to false initially to avoid NPE in relayout during setup
        whenever(mockDesktopRepository.isTaskInFullImmersiveState(taskInfo.taskId))
            .thenReturn(false)

        val decor = setUpWindowDecoration(taskInfo)

        val positioner =
            ResizeTaskPositioner(
                decor.wrapped,
                mockDisplayController,
                mock(),
                mock(),
                mock(),
                testHandler,
                mockDesktopTasksController,
                userRepositories,
                mock(),
            )
        val decoratedPositioner = FixedAspectRatioTaskPositionerDecorator(decor.wrapped, positioner)

        val touchEventListener =
            DesktopModeTouchEventListener(
                context,
                taskInfo,
                decoratedPositioner,
                { taskId: Int -> windowDecorations[taskId] },
                mockDesktopTasksController,
                mockTaskOperations,
                mock(),
                mockWindowDecorationActions,
                userRepositories,
                mockWindowDecorationExclusionTracker,
                testInputPilferer,
                mock(),
                mock(),
                mock(),
                { mock() },
                mock(),
                mock(),
                mockPinnedLayerController,
            )

        val appHeader =
            assertNotNull(
                decor.findViewById(R.id.desktop_mode_caption),
                "Expected decoration to have an app header view",
            )
        val x = TASK_BOUNDS.left + 50f
        val y = TASK_BOUNDS.top + (APP_HEADER_HEIGHT / 2f)

        // Send ACTION_DOWN.
        // Because dragAllowed is false (in immersive mode), onDragPositioningStart is NOT
        // called,
        // but the touch event returns true so the DragDetector tracks it.
        val startTime = SystemClock.uptimeMillis()
        val downEvent =
            MotionEvent.obtain(
                /* downTime = */ startTime,
                /* eventTime = */ startTime,
                /* action = */ MotionEvent.ACTION_DOWN,
                /* x = */ x,
                /* y = */ y,
                /* metaState = */ 0,
            )
        touchEventListener.onTouch(appHeader, downEvent)

        val moveEvent =
            MotionEvent.obtain(
                /* downTime = */ startTime,
                /* eventTime = */ startTime + 100,
                /* action = */ MotionEvent.ACTION_MOVE,
                /* x = */ x + 500f,
                /* y = */ y,
                /* metaState = */ 0,
            )
        touchEventListener.onTouch(appHeader, moveEvent)

        // Send ACTION_UP.
        // Because dragAllowed is now true (exited immersive mode), the code unconditionally
        // calls
        // onDragPositioningEnd, which checks the drag session and throws an
        // IllegalStateException
        // because onDragPositioningStart was never called!
        val upEvent =
            MotionEvent.obtain(
                /* downTime = */ startTime,
                /* eventTime = */ startTime + 200,
                /* action = */ MotionEvent.ACTION_UP,
                /* x = */ x + 500f,
                /* y = */ y,
                /* metaState = */ 0,
            )

        // This dispatch should not crash with IllegalStateException.
        val result = touchEventListener.onTouch(appHeader, upEvent)
        assertFalse(result)
        verify(mockDesktopTasksController)
            .onDragPositioningEnd(
                taskInfo = eq(taskInfo),
                taskSurface = any(),
                inputCoordinate = any(),
                currentDragBounds = any(),
                validDragArea = any(),
                dragStartBounds = eq(TASK_BOUNDS),
                motionEvent = eq(upEvent),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_WINDOW_DECORATION_REFACTOR)
    fun testCustomAppHeaderClick_inCustomizedRegion_doesNotPilfer() = testScope.runTest {
        val decor =
            setUpWindowDecoration(createCustomAppHeaderTask(TASK_BOUNDS)).apply {
                addCustomCaptionContent(
                    outRegion = defaultDisplayExclusionRegion,
                    contentWidth = 100,
                )
            }
        val appHeader =
            assertNotNull(
                decor.findViewById(com.android.wm.shell.R.id.desktop_mode_caption),
                "Expected decoration to have an app header view",
            )
        val x = TASK_BOUNDS.left + CUSTOMIZABLE_REGION_MARGIN_START + 50f
        val y = TASK_BOUNDS.top + (APP_HEADER_HEIGHT / 2f)
        val startTime = SystemClock.uptimeMillis()
        appHeader.dispatchTouchEvent(
            MotionEvent.obtain(
                /* downTime = */ startTime,
                /* eventTime = */ startTime,
                /* action = */ MotionEvent.ACTION_DOWN,
                /* x = */ x,
                /* y = */ y,
                /* metaState = */ 0,
            )
        )
        appHeader.dispatchTouchEvent(
            MotionEvent.obtain(
                /* downTime = */ startTime,
                /* eventTime = */ startTime + 20,
                /* action = */ MotionEvent.ACTION_UP,
                /* x = */ x,
                /* y = */ y,
                /* metaState = */ 0,
            )
        )
        flushAll()

        assertThat(testInputPilferer.pilferCallCount).isEqualTo(0)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_WINDOW_DECORATION_REFACTOR)
    fun testCustomAppHeaderClick_inSystemRegion_pilfers() = testScope.runTest {
        val decor =
            setUpWindowDecoration(createCustomAppHeaderTask(TASK_BOUNDS)).apply {
                addCustomCaptionContent(
                    outRegion = defaultDisplayExclusionRegion,
                    contentWidth = 100,
                )
            }
        val appHeader =
            assertNotNull(
                decor.findViewById(com.android.wm.shell.R.id.desktop_mode_caption),
                "Expected decoration to have an app header view",
            )
        val x = TASK_BOUNDS.left + (CUSTOMIZABLE_REGION_MARGIN_START / 2f)
        val y = TASK_BOUNDS.top + (APP_HEADER_HEIGHT / 2f)

        val startTime = SystemClock.uptimeMillis()
        appHeader.dispatchTouchEvent(
            MotionEvent.obtain(
                /* downTime = */ startTime,
                /* eventTime = */ startTime,
                /* action = */ MotionEvent.ACTION_DOWN,
                /* x = */ x,
                /* y = */ y,
                /* metaState = */ 0,
            )
        )
        appHeader.dispatchTouchEvent(
            MotionEvent.obtain(
                /* downTime = */ startTime,
                /* eventTime = */ startTime + 20,
                /* action = */ MotionEvent.ACTION_UP,
                /* x = */ x,
                /* y = */ y,
                /* metaState = */ 0,
            )
        )
        flushAll()

        assertThat(testInputPilferer.pilferCallCount).isEqualTo(1)
        assertThat(testInputPilferer.lastPilferedView).isEqualTo(appHeader)
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_NO_DROP_CURSOR_ON_FULLSCREEN_CAPTION_DRAG,
        Flags.FLAG_ENABLE_FULLSCREEN_WINDOW_CONTROLS,
        Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN,
    )
    fun testFullscreenCaptionHeaderDrag_setsNoDropCursorIcon_andResetsOnUp() = testScope.runTest {
        val taskInfo = createFullscreenTask()
        val windowDecor = setUpWindowDecoration(taskInfo)
        flushAll()
        // The fullscreen header launches a coroutine on backgroundScope to update the caption view.
        // Since backgroundScope is not executed by flushAll(), calling runCurrent() is necessary to
        // run the update before querying the view below.
        testScope.runCurrent()

        val captionView =
            assertNotNull(
                windowDecor.findViewById(R.id.desktop_mode_caption) as? WindowDecorLinearLayout,
                "Expected decoration to have a caption view",
            )

        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

        val downTime = 0L
        val downEvent =
            obtainMouseMotionEvent(downTime, downTime, MotionEvent.ACTION_DOWN, 100f, 100f, 0)
        captionView.dispatchTouchEvent(downEvent)
        assertThat(captionView.onResolvePointerIcon(downEvent, 0)?.type)
            .isNotEqualTo(PointerIcon.TYPE_NO_DROP)
        downEvent.recycle()

        val moveEvent =
            obtainMouseMotionEvent(
                downTime,
                downTime + 20,
                MotionEvent.ACTION_MOVE,
                100f + touchSlop + 50f,
                100f,
                0,
            )
        captionView.dispatchTouchEvent(moveEvent)
        assertThat(captionView.onResolvePointerIcon(moveEvent, 0)?.type)
            .isEqualTo(PointerIcon.TYPE_NO_DROP)
        moveEvent.recycle()

        val upEvent =
            obtainMouseMotionEvent(
                downTime,
                downTime + 40,
                MotionEvent.ACTION_UP,
                100f + touchSlop + 50f,
                100f,
                0,
            )
        captionView.dispatchTouchEvent(upEvent)
        assertThat(captionView.onResolvePointerIcon(upEvent, 0)?.type)
            .isNotEqualTo(PointerIcon.TYPE_NO_DROP)
        upEvent.recycle()
    }

    @Test
    fun testCancelDrag_cancelsDragPositioning() =
        runTest(StandardTestDispatcher(TestCoroutineScheduler())) {
            val task = createAppHeaderTask(bounds = TASK_BOUNDS)
            val decor = setUpWindowDecoration(task)
            val appHeader = assertNotNull(decor.findViewById(R.id.desktop_mode_caption))
            val mockPositioner = mock<DragPositioningCallback>()
            whenever(mockPositioner.onDragPositioningStart(any(), any(), any(), any(), any()))
                .thenReturn(TASK_BOUNDS)
            whenever(mockPositioner.onDragPositioningMove(any(), any(), any()))
                .thenReturn(DragPositioningCallback.OnDragPositioningResult(TASK_BOUNDS, false))
            val listener =
                DesktopModeTouchEventListener(
                    context,
                    task,
                    mockPositioner,
                    { taskId: Int -> windowDecorations[taskId] },
                    mockDesktopTasksController,
                    mockTaskOperations,
                    mock(),
                    mockWindowDecorationActions,
                    userRepositories,
                    mockWindowDecorationExclusionTracker,
                    testInputPilferer,
                    mock(),
                    mock(),
                    mock(),
                    { mock() },
                    mock(),
                    mock(),
                    mockPinnedLayerController,
                )

            val startTime = SystemClock.uptimeMillis()
            val downEvent =
                MotionEvent.obtain(
                    startTime,
                    startTime,
                    MotionEvent.ACTION_DOWN,
                    TASK_BOUNDS.left.toFloat() + 10f,
                    TASK_BOUNDS.top.toFloat() + 10f,
                    0,
                )
            listener.onTouch(appHeader, downEvent)

            val moveEvent =
                MotionEvent.obtain(
                    startTime,
                    startTime + 100,
                    MotionEvent.ACTION_MOVE,
                    TASK_BOUNDS.left.toFloat() + 50f,
                    TASK_BOUNDS.top.toFloat() + 50f,
                    0,
                )
            listener.onTouch(appHeader, moveEvent)

            listener.cancelDrag()

            verify(mockPositioner).onDragCancelled()
        }

    private fun setUpWindowDecoration(
        taskInfo: ActivityManager.RunningTaskInfo
    ): TestWindowDecoration =
        WindowDecorationTestHelper.createWindowDecoration(
                context = context,
                taskInfo = taskInfo,
                windowDecorationFinder = { taskId: Int -> windowDecorations[taskId] },
                desktopState = desktopState,
                desktopConfig = desktopConfig,
                scope = testScope.backgroundScope,
                handler = testHandler,
                executor = testExecutor,
                inputPilferer = testInputPilferer,
                displayController = mockDisplayController,
                desktopUserRepositories = userRepositories,
                splitScreenController = mockSplitScreenController,
                desktopTasksController = mockDesktopTasksController,
                taskOperations = mockTaskOperations,
                windowDecorationActions = mockWindowDecorationActions,
                captionVisibilityHelper = mockCaptionVisibilityHelper,
                appHeaderViewHolderFactory =
                    TestAppHeaderViewHolderFactory(TestHeaderDimensions(context.resources)),
                windowDecorationExclusionTracker = mockWindowDecorationExclusionTracker,
                pinnedLayerController = mockPinnedLayerController,
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
                statusBarHoverPositionProvider = { Optional.of(PointF(0f, 0f)) },
            )
            .also {
                assertThat(windowDecorations[taskInfo.taskId]).isNull()
                windowDecorations[taskInfo.taskId] = it.wrapped
                it.relayout(taskInfo)
            }

    private fun flushAll() {
        testScope.advanceUntilIdle()
        testExecutor.flushAll()
        TestableLooper.get(this).processAllMessages()
    }

    private fun obtainMouseMotionEvent(
        downTime: Long,
        eventTime: Long,
        action: Int,
        x: Float,
        y: Float,
        metaState: Int,
    ): MotionEvent =
        MotionEvent.obtain(downTime, eventTime, action, x, y, metaState).apply {
            setSource(InputDevice.SOURCE_MOUSE)
        }

    private companion object {
        private val TASK_BOUNDS = Rect(200, 200, 800, 600) // 600x400
    }
}

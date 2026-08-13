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
package com.android.wm.shell.windowdecor.dragresize

import android.app.ActivityManager
import android.graphics.Rect
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.view.Display
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import androidx.test.internal.runner.junit4.statement.UiThreadStatement.runOnUiThread
import com.android.internal.jank.Cuj
import com.android.internal.jank.InteractionJankMonitor
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.desktopmode.DesktopScrimController
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.WindowDecorationWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever

/**
 * Tests for [ResizeTaskPositioner].
 *
 * Build/Install/Run: atest WMShellUnitTests:ResizeTaskPositionerTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class ResizeTaskPositionerTest : ShellTestCase() {
    private val mockDisplay = mock<Display>()
    private val mockDisplayController = mock<DisplayController>()
    private val mockTaskMover = mock<TaskMover>()
    private val mockTaskResizer = mock<TaskResizer>()
    private val mockTransitions = mock<Transitions>()
    private val mockTransitionBinder = mock<IBinder>()
    private val mockWindowContainerTransaction = mock<WindowContainerTransaction>()
    private val mockWindowDecoration = mock<WindowDecorationWrapper>()
    private val mockDesktopTasksController = mock<DesktopTasksController>()
    private val mockDesktopUserRepositories = mock<DesktopUserRepositories>()
    private val mockDesktopRepository = mock<DesktopRepository>()
    private val mockDragEventListener = mock<DragPositioningCallbackUtility.DragEventListener>()
    private val mockInteractionJankMonitor = mock<InteractionJankMonitor>()
    private val mockDesktopScrimController = mock<DesktopScrimController>()

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var taskPositioner: ResizeTaskPositioner

    @Before
    fun setUp() {
        val displayLayout = DisplayLayout(mContext, mockDisplay)
        whenever(mockDisplayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(mockWindowDecoration.taskInfo)
            .thenReturn(
                ActivityManager.RunningTaskInfo().apply {
                    taskId = TASK_ID
                    configuration.windowConfiguration.setBounds(STARTING_BOUNDS)
                }
            )

        whenever(mockTaskResizer.onResizeEnd(any(), any(), any()))
            .thenReturn(mockWindowContainerTransaction)
        whenever(mockWindowDecoration.createJankConfigBuilder(any(), any(), any()))
            .doAnswer { invocation ->
                val cujType = invocation.getArgument<Int>(0)
                val timeoutMs = invocation.getArgument<Long>(1)
                val handler = invocation.getArgument<Handler>(2)
                InteractionJankMonitor.Configuration.Builder.withSurface(
                    cujType,
                    mContext,
                    mockWindowDecoration.taskSurface ?: mock<SurfaceControl>(),
                    handler,
                ).setTimeout(timeoutMs)
            }
        whenever(mockTransitions.startTransition(any(), any(), any()))
            .thenReturn(mockTransitionBinder)

        whenever(mockDesktopUserRepositories.getProfile(any())).thenReturn(mockDesktopRepository)
        whenever(mockDesktopRepository.hasBoundsBeforeSnapOrMaximize(any())).thenReturn(true)
        whenever(mockDesktopRepository.getBoundsBeforeSnapOrMaximize(TASK_ID))
            .thenReturn(mock<Rect>())
        whenever(mockDesktopTasksController.getDesktopScrimController())
            .thenReturn(mockDesktopScrimController)

        taskPositioner =
            ResizeTaskPositioner(
                mockWindowDecoration,
                mockDisplayController,
                mockTaskMover,
                mockTaskResizer,
                mockTransitions,
                mainHandler,
                mockDesktopTasksController,
                mockDesktopUserRepositories,
                mockInteractionJankMonitor,
            )
        taskPositioner.addDragEventListener(mockDragEventListener)
    }

    @Test
    @DisableFlags(Flags.FLAG_UPDATE_DESKTOP_SCRIM_ON_DRAG_RESIZE_END_BUGFIX)
    fun testResize_updateDesktopScrimOnDragResizeEndDisabled() = runOnUiThread {
        // Start.
        taskPositioner.onDragPositioningStart(
            ctrlType =
                DragPositioningCallback.CTRL_TYPE_RIGHT or DragPositioningCallback.CTRL_TYPE_BOTTOM,
            displayId = 0,
            x = STARTING_BOUNDS.right.toFloat(),
            y = STARTING_BOUNDS.bottom.toFloat(),
            inputMethodType = DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )
        verify(mockTaskResizer).onResizeStart(any())

        val firstMoveBounds = Rect(STARTING_BOUNDS)
        firstMoveBounds.right += 100
        firstMoveBounds.bottom += 100
        whenever(mockTaskResizer.onResizeUpdate(any(), any(), any())).doAnswer { invocation ->
            val session = invocation.getArgument<DragSession>(0)
            session.repositionTaskBounds.set(firstMoveBounds)
            false
        }

        taskPositioner.onDragPositioningMove(
            displayId = 0,
            x = firstMoveBounds.right.toFloat(),
            y = firstMoveBounds.bottom.toFloat(),
        )
        verify(mockTaskResizer)
            .onResizeUpdate(
                any(),
                x = eq(firstMoveBounds.right.toFloat()),
                y = eq(firstMoveBounds.bottom.toFloat()),
            )
        // Desktop scrim is updated on the first move.
        verify(mockDesktopScrimController)
            .updateDesktopScrimOnResize(
                displayId = 0,
                taskId = TASK_ID,
                newBounds = firstMoveBounds,
            )

        // Second move.
        val secondMoveBounds = Rect(firstMoveBounds)
        secondMoveBounds.right += 10
        secondMoveBounds.bottom += 10
        whenever(mockTaskResizer.onResizeUpdate(any(), any(), any())).doAnswer { invocation ->
            val session = invocation.getArgument<DragSession>(0)
            session.repositionTaskBounds.set(secondMoveBounds)
            false
        }

        clearInvocations(mockDesktopScrimController)
        taskPositioner.onDragPositioningMove(
            displayId = 0,
            x = secondMoveBounds.right.toFloat(),
            y = secondMoveBounds.bottom.toFloat(),
        )
        // Desktop scrim is not updated on the second move.
        verify(mockDesktopScrimController, never()).updateDesktopScrimOnResize(any(), any(), any())

        // End.
        val endBounds = Rect(secondMoveBounds)
        endBounds.right += 40
        endBounds.bottom += 40
        whenever(mockTaskResizer.onResizeEnd(any(), any(), any())).doAnswer { invocation ->
            val session = invocation.getArgument<DragSession>(0)
            session.repositionTaskBounds.set(endBounds)
            mockWindowContainerTransaction
        }

        clearInvocations(mockDesktopScrimController)
        taskPositioner.onDragPositioningEnd(
            displayId = 0,
            x = endBounds.right.toFloat(),
            y = endBounds.bottom.toFloat(),
        )
        // Desktop scrim is not updated at the end of drag-resize.
        verify(mockDesktopScrimController, never()).updateDesktopScrimOnResize(any(), any(), any())

        // Start animation.
        taskPositioner.startAnimation(
            mockTransitionBinder,
            info = mock<TransitionInfo>(),
            startTransaction = mock<SurfaceControl.Transaction>(),
            finishTransaction = mock<SurfaceControl.Transaction>(),
            finishCallback = mock<Transitions.TransitionFinishCallback>(),
        )
        verify(mockTaskResizer).cleanup(any())

        verifyNoInteractions(mockTaskMover)
    }

    @Test
    @EnableFlags(Flags.FLAG_UPDATE_DESKTOP_SCRIM_ON_DRAG_RESIZE_END_BUGFIX)
    fun testResize() = runOnUiThread {
        // Start.
        taskPositioner.onDragPositioningStart(
            ctrlType =
                DragPositioningCallback.CTRL_TYPE_RIGHT or DragPositioningCallback.CTRL_TYPE_BOTTOM,
            displayId = 0,
            x = STARTING_BOUNDS.right.toFloat(),
            y = STARTING_BOUNDS.bottom.toFloat(),
            inputMethodType = DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )
        verify(mockTaskResizer).onResizeStart(any())

        // First move, simulate a bounds change in the mock.
        val firstMoveBounds = Rect(STARTING_BOUNDS)
        firstMoveBounds.right += 100
        firstMoveBounds.bottom += 100
        whenever(mockTaskResizer.onResizeUpdate(any(), any(), any())).doAnswer { invocation ->
            val session = invocation.getArgument<DragSession>(0)
            session.repositionTaskBounds.set(firstMoveBounds)
            false
        }

        taskPositioner.onDragPositioningMove(
            displayId = 0,
            x = firstMoveBounds.right.toFloat(),
            y = firstMoveBounds.bottom.toFloat(),
        )
        verify(mockTaskResizer)
            .onResizeUpdate(
                any(),
                x = eq(firstMoveBounds.right.toFloat()),
                y = eq(firstMoveBounds.bottom.toFloat()),
            )
        // Desktop scrim is updated on the first move.
        verify(mockDesktopScrimController)
            .updateDesktopScrimOnResize(
                displayId = 0,
                taskId = TASK_ID,
                newBounds = firstMoveBounds,
            )

        // Second move.
        val secondMoveBounds = Rect(firstMoveBounds)
        secondMoveBounds.right += 10
        secondMoveBounds.bottom += 10
        whenever(mockTaskResizer.onResizeUpdate(any(), any(), any())).doAnswer { invocation ->
            val session = invocation.getArgument<DragSession>(0)
            session.repositionTaskBounds.set(secondMoveBounds)
            false
        }

        clearInvocations(mockDesktopScrimController)
        taskPositioner.onDragPositioningMove(
            displayId = 0,
            x = secondMoveBounds.right.toFloat(),
            y = secondMoveBounds.bottom.toFloat(),
        )
        // Desktop scrim is not updated on the second move.
        verify(mockDesktopScrimController, never()).updateDesktopScrimOnResize(any(), any(), any())

        // End.
        val endBounds = Rect(secondMoveBounds)
        endBounds.right += 40
        endBounds.bottom += 40
        whenever(mockTaskResizer.onResizeEnd(any(), any(), any())).doAnswer { invocation ->
            val session = invocation.getArgument<DragSession>(0)
            session.repositionTaskBounds.set(endBounds)
            mockWindowContainerTransaction
        }

        clearInvocations(mockDesktopScrimController)
        taskPositioner.onDragPositioningEnd(
            displayId = 0,
            x = endBounds.right.toFloat(),
            y = endBounds.bottom.toFloat(),
        )
        // Desktop scrim is updated at the end of drag-resize.
        verify(mockDesktopScrimController)
            .updateDesktopScrimOnResize(displayId = 0, taskId = TASK_ID, newBounds = endBounds)

        // Start animation.
        taskPositioner.startAnimation(
            mockTransitionBinder,
            info = mock<TransitionInfo>(),
            startTransaction = mock<SurfaceControl.Transaction>(),
            finishTransaction = mock<SurfaceControl.Transaction>(),
            finishCallback = mock<Transitions.TransitionFinishCallback>(),
        )
        verify(mockTaskResizer).cleanup(any())

        verifyNoInteractions(mockTaskMover)
    }

    @Test
    fun testResizeCuj_beginsAndEnds() = runOnUiThread {
        // Start.
        taskPositioner.onDragPositioningStart(
            ctrlType =
                DragPositioningCallback.CTRL_TYPE_RIGHT or DragPositioningCallback.CTRL_TYPE_BOTTOM,
            displayId = 0,
            x = STARTING_BOUNDS.right.toFloat(),
            y = STARTING_BOUNDS.bottom.toFloat(),
            inputMethodType = DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )
        verify(mockInteractionJankMonitor)
            .begin(any<InteractionJankMonitor.Configuration.Builder>())

        // First move, simulate a bounds change in the mock.
        val movedBounds = Rect(STARTING_BOUNDS)
        movedBounds.right += 100
        movedBounds.bottom += 100
        whenever(mockTaskResizer.onResizeUpdate(any(), any(), any())).doAnswer { invocation ->
            val session = invocation.getArgument<DragSession>(0)
            session.repositionTaskBounds.set(movedBounds)
            false
        }

        taskPositioner.onDragPositioningMove(
            displayId = 0,
            x = movedBounds.right.toFloat(),
            y = movedBounds.bottom.toFloat(),
        )

        // End.
        taskPositioner.onDragPositioningEnd(
            displayId = 0,
            x = movedBounds.right.toFloat(),
            y = movedBounds.bottom.toFloat(),
        )

        // Start animation.
        taskPositioner.startAnimation(
            mockTransitionBinder,
            info = mock<TransitionInfo>(),
            startTransaction = mock<SurfaceControl.Transaction>(),
            finishTransaction = mock<SurfaceControl.Transaction>(),
            finishCallback = mock<Transitions.TransitionFinishCallback>(),
        )
        verify(mockInteractionJankMonitor).end(Cuj.CUJ_DESKTOP_MODE_RESIZE_WINDOW)

        verify(mockInteractionJankMonitor, never()).end(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
    }

    @Test
    fun testMove() = runOnUiThread {
        // Start.
        taskPositioner.onDragPositioningStart(
            ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED,
            displayId = 0,
            x = STARTING_BOUNDS.left.toFloat(),
            y = STARTING_BOUNDS.top.toFloat(),
            inputMethodType = DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )

        // First move.
        val firstMoveBounds = Rect(STARTING_BOUNDS)
        firstMoveBounds.offset(100, 100)
        whenever(mockTaskMover.onMoveUpdate(any(), any(), any(), any())).doAnswer { invocation ->
            val session = invocation.getArgument<DragSession>(0)
            session.repositionTaskBounds.set(firstMoveBounds)
            null
        }

        taskPositioner.onDragPositioningMove(
            displayId = 1,
            x = firstMoveBounds.left.toFloat(),
            y = firstMoveBounds.top.toFloat(),
        )
        verify(mockTaskMover)
            .onMoveUpdate(
                any(),
                displayId = eq(1),
                x = eq(firstMoveBounds.left.toFloat()),
                y = eq(firstMoveBounds.top.toFloat()),
            )
        // Desktop scrim is updated on the first move.
        verify(mockDesktopScrimController)
            .updateDesktopScrimOnResize(
                displayId = 1,
                taskId = TASK_ID,
                newBounds = firstMoveBounds,
            )

        // Second move.
        val secondMoveBounds = Rect(firstMoveBounds)
        secondMoveBounds.offset(10, 10)
        whenever(mockTaskMover.onMoveUpdate(any(), any(), any(), any())).doAnswer { invocation ->
            val session = invocation.getArgument<DragSession>(0)
            session.repositionTaskBounds.set(secondMoveBounds)
            null
        }

        clearInvocations(mockDesktopScrimController)
        taskPositioner.onDragPositioningMove(
            displayId = 1,
            x = secondMoveBounds.left.toFloat(),
            y = secondMoveBounds.top.toFloat(),
        )
        // Desktop scrim is not updated on the second move.
        verify(mockDesktopScrimController, never()).updateDesktopScrimOnResize(any(), any(), any())

        // End.
        val endBounds = Rect(secondMoveBounds)
        endBounds.offset(50, 50)
        whenever(mockTaskMover.onMoveEnd(any(), any(), any(), any())).doAnswer { invocation ->
            val session = invocation.getArgument<DragSession>(0)
            session.repositionTaskBounds.set(endBounds)
            null
        }

        clearInvocations(mockDesktopScrimController)
        taskPositioner.onDragPositioningEnd(
            displayId = 2,
            x = endBounds.left.toFloat(),
            y = endBounds.top.toFloat(),
        )
        verify(mockTaskMover)
            .onMoveEnd(
                any(),
                displayId = eq(2),
                x = eq(endBounds.left.toFloat()),
                y = eq(endBounds.top.toFloat()),
            )
        // Desktop scrim is not updated at the end of drag-move.
        verify(mockDesktopScrimController, never()).updateDesktopScrimOnResize(any(), any(), any())

        // Start animation.
        taskPositioner.startAnimation(
            mockTransitionBinder,
            info = mock<TransitionInfo>(),
            startTransaction = mock<SurfaceControl.Transaction>(),
            finishTransaction = mock<SurfaceControl.Transaction>(),
            finishCallback = mock<Transitions.TransitionFinishCallback>(),
        )

        verifyNoInteractions(mockTaskResizer)
    }

    @Test
    fun testMove_withBoundsRestoration() = runOnUiThread {
        whenever(mockTaskMover.onMoveUpdate(any(), any(), any(), any()))
            .thenReturn(mockWindowContainerTransaction)

        taskPositioner.onDragPositioningStart(
            ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED,
            displayId = 0,
            x = STARTING_BOUNDS.left.toFloat() + 50,
            y = STARTING_BOUNDS.top.toFloat() + 50,
            inputMethodType = DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )
        taskPositioner.onDragPositioningMove(
            displayId = 1,
            x = STARTING_BOUNDS.left.toFloat() + 150,
            y = STARTING_BOUNDS.top.toFloat() + 150,
        )

        verify(mockTransitions).startTransition(eq(WindowManager.TRANSIT_CHANGE), any(), any())
    }

    @Test
    fun testOnDragPositioningMove_violatingSizeConstraints() = runOnUiThread {
        taskPositioner.onDragPositioningStart(
            ctrlType = DragPositioningCallback.CTRL_TYPE_RIGHT,
            displayId = 0,
            x = STARTING_BOUNDS.right.toFloat(),
            y = STARTING_BOUNDS.top.toFloat(),
            inputMethodType = DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )

        // Simulate violating size constraints.
        whenever(mockTaskResizer.onResizeUpdate(any(), any(), any())).thenReturn(true)

        val result =
            taskPositioner.onDragPositioningMove(
                displayId = 0,
                x = STARTING_BOUNDS.right.toFloat() + 100,
                y = STARTING_BOUNDS.top.toFloat(),
            )
        assertTrue(result.violatingSizeConstraints)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun testOnDragPositioningMove_callsCommitTaskCornerRadius() = runOnUiThread {
        taskPositioner.onDragPositioningStart(
            ctrlType = DragPositioningCallback.CTRL_TYPE_RIGHT,
            displayId = 0,
            x = STARTING_BOUNDS.right.toFloat(),
            y = STARTING_BOUNDS.top.toFloat(),
            inputMethodType = DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )

        // Simulate a bounds change.
        val movedBounds = Rect(STARTING_BOUNDS)
        movedBounds.right += 100
        whenever(mockTaskResizer.onResizeUpdate(any(), any(), any())).doAnswer { invocation ->
            val session = invocation.getArgument<DragSession>(0)
            session.repositionTaskBounds.set(movedBounds)
            false
        }

        taskPositioner.onDragPositioningMove(
            displayId = 1,
            x = movedBounds.right.toFloat(),
            y = movedBounds.top.toFloat(),
        )

        verify(mockWindowDecoration)
            .commitTaskCornerRadius(
                t = any(),
                onlyCommitWhenChanged = eq(true),
                displayId = eq(1),
                taskBounds = eq(movedBounds),
                cornerRadius = eq(null),
            )
    }

    @Test
    fun testOnDragPositioningMove_dragSessionNull_ignoresMove() = runOnUiThread {
        val result = taskPositioner.onDragPositioningMove(0, 200f, 200f)

        assertEquals(Rect(), result.repositionTaskBounds)
        assertFalse(result.violatingSizeConstraints)

        verifyNoInteractions(mockTaskResizer)
        verifyNoInteractions(mockTaskMover)
    }

    @Test
    fun testOnDragPositioningEnd_dragSessionNull_ignoresEnd() = runOnUiThread {
        val result = taskPositioner.onDragPositioningEnd(0, 50f, 50f)

        val expectedBounds = Rect(STARTING_BOUNDS)
        assertEquals(expectedBounds, result)

        verifyNoInteractions(mockTaskResizer)
        verifyNoInteractions(mockTaskMover)
    }

    @Test
    fun testResize_windowNotFocused_movesToFront() = runOnUiThread {
        whenever(mockWindowDecoration.hasGlobalFocus).thenReturn(false)

        taskPositioner.onDragPositioningStart(
            DragPositioningCallback.CTRL_TYPE_RIGHT,
            0,
            100f,
            100f,
            DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )

        verify(mockDesktopTasksController).moveTaskToFront(mockWindowDecoration.taskInfo)
    }

    @Test
    fun testResize_windowFocused_doesNotMoveToFront() = runOnUiThread {
        whenever(mockWindowDecoration.hasGlobalFocus).thenReturn(true)

        taskPositioner.onDragPositioningStart(
            DragPositioningCallback.CTRL_TYPE_RIGHT,
            0,
            100f,
            100f,
            DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )

        verify(mockDesktopTasksController, never()).moveTaskToFront(any())
    }

    @Test
    fun testMove_withBoundsRestoration_noSavedBounds_isMaximized() = runOnUiThread {
        whenever(mockDesktopRepository.hasBoundsBeforeSnapOrMaximize(any())).thenReturn(false)

        val stableBounds = Rect(0, 0, 1000, 1000)
        val displayLayout = mock<DisplayLayout>()
        doAnswer { invocation ->
                val rect = invocation.getArgument<Rect>(0)
                rect.set(stableBounds)
                Unit
            }
            .whenever(displayLayout)
            .getStableBounds(any())
        whenever(mockDisplayController.getDisplayLayout(any())).thenReturn(displayLayout)
        mockWindowDecoration.taskInfo.configuration.windowConfiguration.windowingMode =
            android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
        mockWindowDecoration.taskInfo.configuration.windowConfiguration.setBounds(stableBounds)

        whenever(mockTaskMover.onMoveUpdate(any(), any(), any(), any()))
            .thenReturn(mockWindowContainerTransaction)

        taskPositioner.onDragPositioningStart(
            DragPositioningCallback.CTRL_TYPE_UNDEFINED,
            0,
            150f,
            150f,
            DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )
        taskPositioner.onDragPositioningMove(1, 250f, 250f)

        verify(mockTransitions)
            .startTransition(eq(android.view.WindowManager.TRANSIT_CHANGE), any(), any())
        verify(mockTaskMover).onMoveUpdate(any(), eq(1), eq(250f), eq(250f))
    }

    @Test
    fun testMove_noSavedBounds_isTiled_doesNotRestoreBounds() = runOnUiThread {
        whenever(mockDesktopRepository.hasBoundsBeforeSnapOrMaximize(any())).thenReturn(false)

        val stableBounds = Rect(0, 0, 1000, 1000)
        val displayLayout = mock<DisplayLayout>()
        doAnswer { invocation ->
                val rect = invocation.getArgument<Rect>(0)
                rect.set(stableBounds)
                Unit
            }
            .whenever(displayLayout)
            .getStableBounds(any())
        whenever(mockDisplayController.getDisplayLayout(any())).thenReturn(displayLayout)

        val snappedBounds = Rect(0, 0, 500, 1000)
        mockWindowDecoration.taskInfo.isResizeable = true
        mockWindowDecoration.taskInfo.configuration.windowConfiguration.windowingMode =
            android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
        mockWindowDecoration.taskInfo.configuration.windowConfiguration.setBounds(snappedBounds)

        taskPositioner.onDragPositioningStart(
            DragPositioningCallback.CTRL_TYPE_UNDEFINED,
            0,
            150f,
            150f,
            DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )
        taskPositioner.onDragPositioningMove(1, 250f, 250f)

        verify(mockTransitions, never())
            .startTransition(eq(android.view.WindowManager.TRANSIT_CHANGE), any(), any())
        verify(mockTaskMover).onMoveUpdate(any(), eq(1), eq(250f), eq(250f))
    }

    @Test
    fun testOnDragCancelled_resize_cleansUpResizer() = runOnUiThread {
        taskPositioner.onDragPositioningStart(
            DragPositioningCallback.CTRL_TYPE_RIGHT,
            0,
            150f,
            150f,
            DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )

        taskPositioner.onDragCancelled()

        verify(mockTaskResizer).onResizeCancelled(any())
        verify(mockTaskMover, never()).onMoveCancelled(any())
        verify(mockInteractionJankMonitor).cancel(Cuj.CUJ_DESKTOP_MODE_RESIZE_WINDOW)
    }

    @Test
    fun testOnDragCancelled_move_cleansUpMover() = runOnUiThread {
        taskPositioner.onDragPositioningStart(
            DragPositioningCallback.CTRL_TYPE_UNDEFINED,
            0,
            150f,
            150f,
            DragPositioningCallback.INPUT_METHOD_TYPE_UNKNOWN,
        )

        taskPositioner.onDragCancelled()

        verify(mockTaskResizer, never()).onResizeCancelled(any())
        verify(mockTaskMover).onMoveCancelled(any())
        verify(mockInteractionJankMonitor).cancel(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
        verify(mockInteractionJankMonitor).cancel(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW)
    }

    companion object {
        private const val TASK_ID = 5
        private val STARTING_BOUNDS = Rect(100, 100, 200, 200)
    }
}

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
package com.android.wm.shell.desktopmode

import android.graphics.Point
import android.graphics.Rect
import android.os.IBinder
import android.testing.AndroidTestingRunner
import android.view.SurfaceControl
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import com.android.internal.jank.Cuj
import com.android.internal.jank.InteractionJankMonitor
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.common.MultiDisplayDragMoveIndicatorController
import com.android.wm.shell.transition.Transitions
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.whenever

/**
 * Test class for {@link WindowDragTransitionHandler}
 *
 * Usage: atest WMShellUnitTests:WindowDragTransitionHandlerTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class WindowDragTransitionHandlerTest : ShellTestCase() {
    private lateinit var handler: WindowDragTransitionHandler
    private val mockTransitions: Transitions = mock()
    private val mockTransition: IBinder = mock()
    private val mockRequestInfo: TransitionRequestInfo = mock()
    private val mockTransitionInfo: TransitionInfo = mock()
    private val mockStartTransaction: SurfaceControl.Transaction = mock()
    private val mockFinishTransaction: SurfaceControl.Transaction = mock()
    private val mockFinishCallback: Transitions.TransitionFinishCallback = mock()
    private val mockMultiDisplayDragMoveIndicatorController =
        mock<MultiDisplayDragMoveIndicatorController>()
    private val mockInteractionJankMonitor = mock<InteractionJankMonitor>()

    @Before
    fun setUp() {
        handler =
            WindowDragTransitionHandler(
                mockTransitions,
                mockMultiDisplayDragMoveIndicatorController,
                mockInteractionJankMonitor,
            )
        whenever(mockStartTransaction.setWindowCrop(any(), any(), any()))
            .thenReturn(mockStartTransaction)
        whenever(mockFinishTransaction.setWindowCrop(any(), any(), any()))
            .thenReturn(mockFinishTransaction)
    }

    @Test
    fun handleRequest_anyRequest_returnsNull() {
        val result = handler.handleRequest(mockTransition, mockRequestInfo)
        assert(result == null)
    }

    @Test
    fun startAnimation_verifyTransformationsApplied() {
        val mockChange1 = mock<TransitionInfo.Change>()
        val leash1 = mock<SurfaceControl>()
        val endBounds1 = Rect(0, 0, 50, 50)
        val endPosition1 = Point(5, 5)
        val taskInfo = TestRunningTaskInfoBuilder().setTaskId(10).build()

        whenever(mockChange1.leash).doReturn(leash1)
        whenever(mockChange1.endAbsBounds).doReturn(endBounds1)
        whenever(mockChange1.endRelOffset).doReturn(endPosition1)
        whenever(mockChange1.taskInfo).doReturn(taskInfo)

        val mockChange2 = mock<TransitionInfo.Change>()
        val leash2 = mock<SurfaceControl>()
        val endBounds2 = Rect(100, 100, 200, 150)
        val endPosition2 = Point(15, 25)

        whenever(mockChange2.leash).doReturn(leash2)
        whenever(mockChange2.endAbsBounds).doReturn(endBounds2)
        whenever(mockChange2.endRelOffset).doReturn(endPosition2)

        whenever(mockTransitionInfo.changes).doReturn(listOf(mockChange1, mockChange2))

        handler.startAnimation(
            mockTransition,
            mockTransitionInfo,
            mockStartTransaction,
            mockFinishTransaction,
            mockFinishCallback,
        )

        verify(mockStartTransaction).setWindowCrop(leash1, endBounds1.width(), endBounds1.height())
        verify(mockStartTransaction)
            .setPosition(leash1, endPosition1.x.toFloat(), endPosition1.y.toFloat())
        verify(mockStartTransaction).setWindowCrop(leash2, endBounds2.width(), endBounds2.height())
        verify(mockStartTransaction)
            .setPosition(leash2, endPosition2.x.toFloat(), endPosition2.y.toFloat())
        verify(mockStartTransaction).apply()
        verify(mockFinishCallback).onTransitionFinished(null)

        verify(mockMultiDisplayDragMoveIndicatorController)
            .onDragEnd(eq(10), eq(mockFinishTransaction))
        verify(mockInteractionJankMonitor).end(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW_RELEASE)
    }

    @Test
    fun startAnimation_crossDisplay_endsJank() {
        val mockTransition = mock<IBinder>()
        val mockFinishCallback = mock<Transitions.TransitionFinishCallback>()
        val mockTransitionInfo = mock<TransitionInfo>()

        val leash = mock<SurfaceControl>()
        val mockChange = mock<TransitionInfo.Change>()
        whenever(mockChange.leash).doReturn(leash)
        whenever(mockChange.endAbsBounds).doReturn(Rect(0, 0, 100, 100))
        whenever(mockChange.endRelOffset).doReturn(Point(0, 0))
        whenever(mockChange.isCrossDisplay).doReturn(true)

        whenever(mockTransitionInfo.changes).doReturn(listOf(mockChange))

        handler.startAnimation(
            mockTransition,
            mockTransitionInfo,
            mockStartTransaction,
            mockFinishTransaction,
            mockFinishCallback,
        )

        verify(mockInteractionJankMonitor)
            .end(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW_RELEASE)
    }

    @Test
    fun onTransitionConsumed_doesNotDisposeIndicators() {
        handler.onTransitionConsumed(mockTransition, false, mockFinishTransaction)
        verify(mockMultiDisplayDragMoveIndicatorController, never()).disposeAllIndicators(any())
        verify(mockInteractionJankMonitor).cancel(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW_RELEASE)
        verify(mockInteractionJankMonitor)
            .cancel(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW_RELEASE)
    }

    @Test
    fun onTransitionConsumed_registeredTransition_clearsIndicatorsForTask() {
        val taskId = 123
        val mockWct = mock<WindowContainerTransaction>()
        whenever(mockTransitions.startTransition(any(), eq(mockWct), eq(handler)))
            .thenReturn(mockTransition)
        handler.startTransition(mockWct, taskId)
        handler.onTransitionConsumed(mockTransition, true, mockFinishTransaction)
        verify(mockMultiDisplayDragMoveIndicatorController)
            .onDragEnd(eq(taskId), eq(mockFinishTransaction))
        verify(mockInteractionJankMonitor).cancel(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW_RELEASE)
        verify(mockInteractionJankMonitor)
            .cancel(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW_RELEASE)
    }

    @Test
    fun startAnimation_clearsRegisteredTransition() {
        val taskId = 123
        val mockWct = mock<WindowContainerTransaction>()
        whenever(mockTransitions.startTransition(any(), eq(mockWct), eq(handler)))
            .thenReturn(mockTransition)
        handler.startTransition(mockWct, taskId)

        whenever(mockTransitionInfo.changes).doReturn(emptyList())
        handler.startAnimation(
            mockTransition,
            mockTransitionInfo,
            mockStartTransaction,
            mockFinishTransaction,
            mockFinishCallback,
        )

        // Because startAnimation cleared it, onTransitionConsumed should not call
        // disposeAllIndicators
        handler.onTransitionConsumed(mockTransition, true, mockFinishTransaction)
        verify(mockMultiDisplayDragMoveIndicatorController, never()).disposeAllIndicators(any())
    }
}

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

package com.android.wm.shell.shared.bubbles

import android.os.Handler
import android.testing.AndroidTestingRunner
import android.view.MotionEvent
import android.view.View
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@RunWith(AndroidTestingRunner::class)
@SmallTest
class RelativeTouchListenerTest : ShellTestCase() {

    private lateinit var listener: TestRelativeTouchListener
    private lateinit var mockView: View
    private lateinit var mockHandler: Handler

    @Before
    fun setUp() {
        mockView = mock<View>()
        mockHandler = mock<Handler>()

        whenever(mockView.context).thenReturn(mContext)
        whenever(mockView.handler).thenReturn(mockHandler)
        whenever(mockView.translationX).thenReturn(100f)
        whenever(mockView.translationY).thenReturn(200f)

        listener = TestRelativeTouchListener()
    }

    @Test
    fun testOnDown_returnsTrue_onTouchReturnsTrue() {
        listener.onDownReturnValue = true

        val event = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val handled = listener.onTouch(mockView, event)

        assertTrue(handled)
        assertEquals(1, listener.downEvents.size)
        val (view, clickEvent) = listener.downEvents[0]
        assertEquals(mockView, view)
        assertEquals(event, clickEvent)
    }

    @Test
    fun testOnDown_returnsFalse_onTouchReturnsFalse() {
        listener.onDownReturnValue = false

        val event = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val handled = listener.onTouch(mockView, event)

        assertFalse(handled)
        assertEquals(1, listener.downEvents.size)
    }

    @Test
    fun testOnClick_calledWhenNoDrag_onClickReturnsFalse() {
        listener.onDownReturnValue = true
        listener.onClickReturnValue = false

        val downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        listener.onTouch(mockView, downEvent)

        val upEvent = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_UP, 10f, 20f, 0)
        val handled = listener.onTouch(mockView, upEvent)

        assertTrue(handled)
        assertEquals(1, listener.clickEvents.size)
        assertEquals(mockView, listener.clickEvents[0].first)
        assertEquals(upEvent, listener.clickEvents[0].second)

        verify(mockView).performClick()
    }

    @Test
    fun testOnClick_calledWhenNoDrag_onClickReturnsTrue() {
        listener.onDownReturnValue = true
        listener.onClickReturnValue = true

        val downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        listener.onTouch(mockView, downEvent)

        val upEvent = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_UP, 10f, 20f, 0)
        val handled = listener.onTouch(mockView, upEvent)

        assertTrue(handled)
        assertEquals(1, listener.clickEvents.size)

        // Since onClick returned true, performClick should NOT be called
        verify(mockView, never()).performClick()
    }

    @Test
    fun testOnMove_calledWhenDraggedPastTouchSlop() {
        listener.onDownReturnValue = true

        val downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        listener.onTouch(mockView, downEvent)

        // Move by a value greater than standard touch slop (e.g. 100px)
        val moveEvent = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_MOVE, 110f, 120f, 0)
        val handled = listener.onTouch(mockView, moveEvent)

        assertTrue(handled)
        assertEquals(1, listener.moveEvents.size)
        val expectedMoveParams =
            TestRelativeTouchListener.MoveEventParams(
                mockView,
                moveEvent,
                100f, // viewInitialX
                200f, // viewInitialY
                100f, // dx (110 - 10)
                100f, // dy (120 - 20)
            )
        assertEquals(expectedMoveParams, listener.moveEvents[0])
    }

    @Test
    fun testOnMove_notCalledWhenDraggedWithinTouchSlop() {
        listener.onDownReturnValue = true

        val downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        listener.onTouch(mockView, downEvent)

        // Move by very small amount (e.g. 1px) which should be within touch slop
        val moveEvent = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_MOVE, 11f, 21f, 0)
        val handled = listener.onTouch(mockView, moveEvent)

        assertTrue(handled)
        assertEquals(0, listener.moveEvents.size)
    }

    @Test
    fun testOnUp_calledWithCorrectCoordinates() {
        listener.onDownReturnValue = true

        val downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        listener.onTouch(mockView, downEvent)

        // Drag past touch slop
        val moveEvent = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_MOVE, 110f, 120f, 0)
        listener.onTouch(mockView, moveEvent)

        val upEvent = MotionEvent.obtain(0L, 20L, MotionEvent.ACTION_UP, 110f, 120f, 0)
        val handled = listener.onTouch(mockView, upEvent)

        assertTrue(handled)
        assertEquals(1, listener.upEvents.size)
        val expectedUpParams =
            TestRelativeTouchListener.UpEventParams(
                mockView,
                upEvent,
                100f, // viewInitialX
                200f, // viewInitialY
                100f, // dx (110 - 10)
                100f, // dy (120 - 20)
            )
        assertEquals(expectedUpParams, listener.upEvents[0])
    }

    @Test
    fun testOnCancel_calledWhenCancelEventReceived() {
        listener.onDownReturnValue = true

        val downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        listener.onTouch(mockView, downEvent)

        val cancelEvent = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_CANCEL, 10f, 20f, 0)
        val handled = listener.onTouch(mockView, cancelEvent)

        assertTrue(handled)
        assertEquals(1, listener.cancelEvents.size)
        assertEquals(mockView, listener.cancelEvents[0].first)
        assertEquals(cancelEvent, listener.cancelEvents[0].second)
    }

    @Test
    fun testLongClick_performedWhenLongClickable() {
        listener.onDownReturnValue = true
        whenever(mockView.isLongClickable).thenReturn(true)
        whenever(mockView.performLongClick()).thenReturn(true)

        val downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        listener.onTouch(mockView, downEvent)

        // Capture the runnable posted to View.handler
        val runnableCaptor = argumentCaptor<Runnable>()
        verify(mockHandler).postDelayed(runnableCaptor.capture(), any())

        // Run the posted long press runnable
        runnableCaptor.firstValue.run()

        verify(mockView).performLongClick()

        // Subsequent move events should be ignored since performedLongClick = true
        val moveEvent = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_MOVE, 110f, 120f, 0)
        listener.onTouch(mockView, moveEvent)
        assertEquals(0, listener.moveEvents.size)
    }

    @Test
    fun testLongClick_notPerformedWhenNotLongClickable() {
        listener.onDownReturnValue = true
        whenever(mockView.isLongClickable).thenReturn(false)
        whenever(mockView.performLongClick()).thenReturn(false)

        val downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        listener.onTouch(mockView, downEvent)

        // Capture the runnable posted to View.handler
        val runnableCaptor = argumentCaptor<Runnable>()
        verify(mockHandler).postDelayed(runnableCaptor.capture(), any())

        // Run the posted long press runnable
        runnableCaptor.firstValue.run()

        verify(mockView, never()).performLongClick()

        // Subsequent move events should work
        val moveEvent = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_MOVE, 110f, 120f, 0)
        listener.onTouch(mockView, moveEvent)
        assertEquals(1, listener.moveEvents.size)
    }

    private class TestRelativeTouchListener : RelativeTouchListener() {
        var onDownReturnValue = true
        var onClickReturnValue = false

        val downEvents = mutableListOf<Pair<View, MotionEvent>>()
        val moveEvents = mutableListOf<MoveEventParams>()
        val upEvents = mutableListOf<UpEventParams>()
        val cancelEvents = mutableListOf<Pair<View, MotionEvent>>()
        val clickEvents = mutableListOf<Pair<View, MotionEvent>>()

        data class MoveEventParams(
            val v: View,
            val ev: MotionEvent,
            val viewInitialX: Float,
            val viewInitialY: Float,
            val dx: Float,
            val dy: Float,
        )

        data class UpEventParams(
            val v: View,
            val ev: MotionEvent,
            val viewInitialX: Float,
            val viewInitialY: Float,
            val dx: Float,
            val dy: Float,
        )

        override fun onDown(v: View, ev: MotionEvent): Boolean {
            downEvents.add(v to ev)
            return onDownReturnValue
        }

        override fun onMove(
            v: View,
            ev: MotionEvent,
            viewInitialX: Float,
            viewInitialY: Float,
            dx: Float,
            dy: Float,
        ) {
            moveEvents.add(MoveEventParams(v, ev, viewInitialX, viewInitialY, dx, dy))
        }

        override fun onUp(
            v: View,
            ev: MotionEvent,
            viewInitialX: Float,
            viewInitialY: Float,
            dx: Float,
            dy: Float,
            velX: Float,
            velY: Float,
        ) {
            upEvents.add(UpEventParams(v, ev, viewInitialX, viewInitialY, dx, dy))
        }

        override fun onCancel(v: View, ev: MotionEvent, viewInitialX: Float, viewInitialY: Float) {
            cancelEvents.add(v to ev)
        }

        override fun onClick(
            v: View,
            ev: MotionEvent,
            viewInitialX: Float,
            viewInitialY: Float,
        ): Boolean {
            clickEvents.add(v to ev)
            return onClickReturnValue
        }
    }
}

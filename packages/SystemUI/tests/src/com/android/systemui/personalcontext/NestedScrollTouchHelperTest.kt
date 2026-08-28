/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.personalcontext

import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.service.personalcontext.embedded.IInsightSurfaceClient
import android.service.personalcontext.embedded.InsightSurfaceClientInfo
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.view.View.SCROLL_AXIS_HORIZONTAL
import android.view.View.SCROLL_AXIS_VERTICAL
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import java.util.UUID
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
class NestedScrollTouchHelperTest : SysuiTestCase() {

    @Mock private lateinit var mockClient: IInsightSurfaceClient

    private lateinit var hostView: FrameLayout
    private lateinit var clientInfo: InsightSurfaceClientInfo
    private var touchSlop: Int = 0
    private var canHostScrollHorizontally: (Int) -> Boolean = { false }

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        hostView = FrameLayout(mContext)
        touchSlop = ViewConfiguration.get(mContext).scaledTouchSlop
        clientInfo = createClientInfo(axes = SCROLL_AXIS_HORIZONTAL or SCROLL_AXIS_VERTICAL)
    }

    @Test
    fun dispatchTouchEvent_actionDown_forwardsToChildrenAndReturnsTrue() {
        val helper = createHelper()
        var superDispatched = false
        val downEvent = obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f)

        val result =
            helper.dispatchTouchEvent(downEvent) {
                superDispatched = true
                false
            }

        assertThat(result).isTrue()
        assertThat(superDispatched).isTrue()
        verify(mockClient, never()).onScrollStart(anyInt())
    }

    @Test
    fun dispatchTouchEvent_verticalDragCrossingTouchSlop_dispatchesStartAndDelta() {
        val helper = createHelper()
        val downTime = SystemClock.uptimeMillis()

        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime))

        val moveDeltaY = touchSlop + 30f
        val moveEvent =
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f, 100f + moveDeltaY, downTime)
        helper.dispatchTouchEvent(moveEvent)

        verify(mockClient).onScrollStart(SCROLL_AXIS_VERTICAL)
        verify(mockClient).onScrollDelta(eq(0f), eq(moveDeltaY))
    }

    @Test
    fun dispatchTouchEvent_verticalDrag_locksToVerticalAndIgnoresHorizontalMovement() {
        val helper = createHelper()
        val downTime = SystemClock.uptimeMillis()

        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime))

        // Trigger vertical lock
        val initialMoveY = touchSlop + 20f
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f, 100f + initialMoveY, downTime)
        )
        assertThat(helper.isLockedToVertical()).isTrue()

        clearInvocations(mockClient)

        // Subsequent diagonal movement
        val diagonalMoveDeltaY = 30f
        val diagonalMove =
            obtainMotionEvent(
                MotionEvent.ACTION_MOVE,
                150f,
                100f + initialMoveY + diagonalMoveDeltaY,
                downTime,
            )
        helper.dispatchTouchEvent(diagonalMove)

        // dx must be suppressed (0f), only dy dispatched
        verify(mockClient).onScrollDelta(eq(0f), eq(diagonalMoveDeltaY))
    }

    @Test
    fun dispatchTouchEvent_horizontalDragWhenHostCannotScroll_dispatchesHorizontalNestedScroll() {
        canHostScrollHorizontally = { false }
        val helper = createHelper()
        val downTime = SystemClock.uptimeMillis()

        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime))

        val moveDeltaX = touchSlop + 30f
        val moveEvent =
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f + moveDeltaX, 100f, downTime)
        helper.dispatchTouchEvent(moveEvent)

        verify(mockClient).onScrollStart(SCROLL_AXIS_HORIZONTAL)
        verify(mockClient).onScrollDelta(eq(moveDeltaX), eq(0f))
    }

    @Test
    fun dispatchTouchEvent_horizontalDragWhenHostCanScroll_doesNotNestedScroll() {
        canHostScrollHorizontally = { true }
        val helper = createHelper()
        val downTime = SystemClock.uptimeMillis()

        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime))

        val moveDeltaX = touchSlop + 30f
        val moveEvent =
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f + moveDeltaX, 100f, downTime)
        helper.dispatchTouchEvent(moveEvent)

        verify(mockClient, never()).onScrollStart(anyInt())
        verify(mockClient, never()).onScrollDelta(anyFloat(), anyFloat())
    }

    @Test
    fun dispatchTouchEvent_horizontalDragReversalIntoScrollableHost_stopsNestedScrollAndResumesSuper() {
        var hostCanScroll = false
        canHostScrollHorizontally = { hostCanScroll }
        val helper = createHelper()
        val downTime = SystemClock.uptimeMillis()

        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime))

        // Drag when host cannot scroll -> starts nested scrolling
        val moveDeltaX = touchSlop + 30f
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f + moveDeltaX, 100f, downTime)
        )
        verify(mockClient).onScrollStart(SCROLL_AXIS_HORIZONTAL)
        verify(mockClient).onScrollDelta(eq(moveDeltaX), eq(0f))

        clearInvocations(mockClient)

        // Reversal into scrollable host -> stops nested scroll and resumes super dispatch
        hostCanScroll = true
        var superDispatched = false
        val reverseMoveEvent =
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f + moveDeltaX - 20f, 100f, downTime)
        val consumed =
            helper.dispatchTouchEvent(reverseMoveEvent) {
                superDispatched = true
                true
            }

        verify(mockClient).onScrollStop(eq(SCROLL_AXIS_HORIZONTAL), eq(0f), eq(0f))
        assertThat(superDispatched).isTrue()
        assertThat(consumed).isTrue()
    }

    @Test
    fun dispatchTouchEvent_verticalDragOnScrollableChild_childHandlesUntilEdgeReached() {
        var childCanScroll = true
        val scrollableChild =
            object : View(mContext) {
                init {
                    layout(0, 0, 400, 400)
                }

                override fun canScrollVertically(direction: Int): Boolean = childCanScroll
            }
        hostView.addView(scrollableChild)

        val helper = createHelper()
        val downTime = SystemClock.uptimeMillis()

        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime))

        // Child can scroll: helper does not nested scroll
        val moveDeltaY = touchSlop + 20f
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f, 100f + moveDeltaY, downTime)
        )
        verify(mockClient, never()).onScrollStart(anyInt())

        // Child hits scroll edge (canScrollVertically returns false)
        childCanScroll = false
        val edgeMoveDeltaY = 25f
        val nextMoveEvent =
            obtainMotionEvent(
                MotionEvent.ACTION_MOVE,
                100f,
                100f + moveDeltaY + edgeMoveDeltaY,
                downTime,
            )
        helper.dispatchTouchEvent(nextMoveEvent)

        verify(mockClient).onScrollStart(SCROLL_AXIS_VERTICAL)
        verify(mockClient).onScrollDelta(eq(0f), eq(edgeMoveDeltaY))
    }

    @Test
    fun dispatchTouchEvent_transitionToNestedScroll_sendsCancelToChildren() {
        val helper = createHelper()
        val downTime = SystemClock.uptimeMillis()

        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime))

        var receivedCancel = false
        val moveDeltaY = touchSlop + 30f
        val moveEvent =
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f, 100f + moveDeltaY, downTime)

        helper.dispatchTouchEvent(moveEvent) { dispatchedEvent ->
            if (dispatchedEvent.action == MotionEvent.ACTION_CANCEL) {
                receivedCancel = true
            }
            true
        }

        assertThat(receivedCancel).isTrue()
    }

    @Test
    fun dispatchTouchEvent_whileNestedScrolling_consumesMoveWithoutCallingSuper() {
        val helper = createHelper()
        val downTime = SystemClock.uptimeMillis()

        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime))

        // Transition to nested scrolling
        val moveDeltaY = touchSlop + 30f
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f, 100f + moveDeltaY, downTime)
        )

        var superDispatched = false
        val nextMoveEvent =
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f, 100f + moveDeltaY + 20f, downTime)
        val consumed =
            helper.dispatchTouchEvent(nextMoveEvent) {
                superDispatched = true
                true
            }

        assertThat(consumed).isTrue()
        assertThat(superDispatched).isFalse()
    }

    @Test
    fun dispatchTouchEvent_actionUpAfterNestedScroll_dispatchesScrollStopAndConsumes() {
        val helper = createHelper()
        val downTime = SystemClock.uptimeMillis()

        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime))

        val moveDeltaY = touchSlop + 50f
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f, 100f + moveDeltaY, downTime)
        )

        var superDispatched = false
        val upEvent = obtainMotionEvent(MotionEvent.ACTION_UP, 100f, 100f + moveDeltaY, downTime)
        val consumed =
            helper.dispatchTouchEvent(upEvent) {
                superDispatched = true
                true
            }

        assertThat(consumed).isTrue()
        assertThat(superDispatched).isFalse()
        verify(mockClient).onScrollStop(eq(SCROLL_AXIS_VERTICAL), anyFloat(), anyFloat())
    }

    @Test
    fun dispatchTouchEvent_actionCancelAfterNestedScroll_stopsNestedScrollWithZeroVelocity() {
        val helper = createHelper()
        val downTime = SystemClock.uptimeMillis()

        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime))

        val moveDeltaY = touchSlop + 50f
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f, 100f + moveDeltaY, downTime)
        )

        val cancelEvent =
            obtainMotionEvent(MotionEvent.ACTION_CANCEL, 100f, 100f + moveDeltaY, downTime)
        helper.dispatchTouchEvent(cancelEvent)

        verify(mockClient).onScrollStop(SCROLL_AXIS_VERTICAL, 0f, 0f)
    }

    @Test
    fun dispatchTouchEvent_fastSwipeStartingOnChild_preservesVelocityAcrossFullGestureOnUp() {
        var childCanScroll = true
        val scrollableChild =
            object : View(mContext) {
                init {
                    layout(0, 0, 400, 400)
                }

                override fun canScrollVertically(direction: Int): Boolean = childCanScroll
            }
        hostView.addView(scrollableChild)

        val helper = createHelper()
        val downTime = 1000L

        // ACTION_DOWN at t=1000
        helper.dispatchTouchEvent(
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 100f, 100f, 0)
        )

        // Fast movement while child is scrolling locally (t=1010, t=1020)
        helper.dispatchTouchEvent(
            MotionEvent.obtain(downTime, downTime + 10, MotionEvent.ACTION_MOVE, 100f, 200f, 0)
        )
        helper.dispatchTouchEvent(
            MotionEvent.obtain(downTime, downTime + 20, MotionEvent.ACTION_MOVE, 100f, 300f, 0)
        )

        // Child hits boundary at t=1030; only one nested move occurs before UP
        childCanScroll = false
        helper.dispatchTouchEvent(
            MotionEvent.obtain(downTime, downTime + 30, MotionEvent.ACTION_MOVE, 100f, 400f, 0)
        )

        // ACTION_UP at t=1040
        helper.dispatchTouchEvent(
            MotionEvent.obtain(downTime, downTime + 40, MotionEvent.ACTION_UP, 100f, 500f, 0)
        )

        // Velocity should be non-zero (> minFlingVelocity) calculated across the entire swipe
        val captor = ArgumentCaptor.forClass(Float::class.java)
        verify(mockClient).onScrollStop(eq(SCROLL_AXIS_VERTICAL), eq(0f), captor.capture())
        assertThat(captor.value).isGreaterThan(0f)
    }

    @Test
    fun dispatchTouchEvent_actionPointerUp_handsOffActivePointerWithoutDeltaJump() {
        val helper = createHelper()
        val downTime = SystemClock.uptimeMillis()

        // Pointer 0 DOWN at (100, 100)
        val pointerProperties =
            arrayOf(
                MotionEvent.PointerProperties().apply { id = 0 },
                MotionEvent.PointerProperties().apply { id = 1 },
            )
        val pointerCoords =
            arrayOf(
                MotionEvent.PointerCoords().apply {
                    x = 100f
                    y = 100f
                },
                MotionEvent.PointerCoords().apply {
                    x = 200f
                    y = 200f
                },
            )

        val downEvent =
            MotionEvent.obtain(
                downTime,
                downTime,
                MotionEvent.ACTION_DOWN,
                1,
                pointerProperties,
                pointerCoords,
                0,
                0,
                1f,
                1f,
                0,
                0,
                0,
                0,
            )
        helper.dispatchTouchEvent(downEvent)

        // Start nested scrolling on pointer 0
        val moveEvent =
            MotionEvent.obtain(
                downTime,
                downTime + 10,
                MotionEvent.ACTION_MOVE,
                2,
                pointerProperties,
                arrayOf(
                    MotionEvent.PointerCoords().apply {
                        x = 100f
                        y = 100f + touchSlop + 30f
                    },
                    MotionEvent.PointerCoords().apply {
                        x = 200f
                        y = 200f
                    },
                ),
                0,
                0,
                1f,
                1f,
                0,
                0,
                0,
                0,
            )
        helper.dispatchTouchEvent(moveEvent)
        clearInvocations(mockClient)

        // Lift Pointer 0 (ACTION_POINTER_UP at index 0)
        val pointerUpEvent =
            MotionEvent.obtain(
                downTime,
                downTime + 20,
                MotionEvent.ACTION_POINTER_UP or (0 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2,
                pointerProperties,
                arrayOf(
                    MotionEvent.PointerCoords().apply {
                        x = 100f
                        y = 100f + touchSlop + 30f
                    },
                    MotionEvent.PointerCoords().apply {
                        x = 200f
                        y = 200f
                    },
                ),
                0,
                0,
                1f,
                1f,
                0,
                0,
                0,
                0,
            )
        helper.dispatchTouchEvent(pointerUpEvent)

        // Pointer 1 moves by pointerMoveDeltaY
        val pointerMoveDeltaY = 25f
        val nextMoveEvent =
            MotionEvent.obtain(
                downTime,
                downTime + 30,
                MotionEvent.ACTION_MOVE,
                1,
                arrayOf(pointerProperties[1]),
                arrayOf(
                    MotionEvent.PointerCoords().apply {
                        x = 200f
                        y = 200f + pointerMoveDeltaY
                    }
                ),
                0,
                0,
                1f,
                1f,
                0,
                0,
                0,
                0,
            )
        helper.dispatchTouchEvent(nextMoveEvent)

        // Delta must be pointerMoveDeltaY (pointer 1's displacement), not a jump from pointer 0
        verify(mockClient).onScrollDelta(eq(0f), eq(pointerMoveDeltaY))
    }

    @Test
    fun dispatchTouchEvent_verticalDragWhenVerticalAxisDisabled_locksLocallyWithoutClientDispatch() {
        clientInfo = createClientInfo(axes = SCROLL_AXIS_HORIZONTAL)
        val helper = createHelper()
        val downTime = SystemClock.uptimeMillis()

        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime))

        val moveDeltaY = touchSlop + 30f
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f, 100f + moveDeltaY, downTime)
        )

        assertThat(helper.isLockedToVertical()).isTrue()
        verify(mockClient, never()).onScrollStart(anyInt())
        verify(mockClient, never()).onScrollDelta(anyFloat(), anyFloat())
    }

    @Test
    fun updateClientInfo_updatesNestedScrollAxes_disablesVerticalNestedScrolling() {
        val helper = createHelper()
        val downTime1 = SystemClock.uptimeMillis()

        // 1. Initial gesture with SCROLL_AXIS_VERTICAL enabled -> triggers nested scroll
        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime1))
        val moveDeltaY = touchSlop + 30f
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f, 100f + moveDeltaY, downTime1)
        )
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_UP, 100f, 100f + moveDeltaY, downTime1)
        )

        verify(mockClient).onScrollStart(eq(SCROLL_AXIS_VERTICAL))
        clearInvocations(mockClient)

        // 2. Update clientInfo to SCROLL_AXIS_NONE
        val updatedClientInfo = createClientInfo(axes = View.SCROLL_AXIS_NONE)
        helper.onClientInfoUpdated(updatedClientInfo)

        // 3. Second vertical gesture -> nested scroll should now be suppressed
        val downTime2 = SystemClock.uptimeMillis()
        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime2))
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f, 100f + moveDeltaY, downTime2)
        )
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_UP, 100f, 100f + moveDeltaY, downTime2)
        )

        verify(mockClient, never()).onScrollStart(anyInt())
        verify(mockClient, never()).onScrollDelta(anyFloat(), anyFloat())
    }

    @Test
    fun onClientInfoUpdated_updatesNestedScrollAxes_enablesHorizontalNestedScrolling() {
        clientInfo = createClientInfo(axes = View.SCROLL_AXIS_NONE)
        val helper = createHelper()
        val downTime1 = SystemClock.uptimeMillis()

        // 1. Initial horizontal gesture with SCROLL_AXIS_NONE -> nested scroll suppressed
        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime1))
        val moveDeltaX = touchSlop + 30f
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f + moveDeltaX, 100f, downTime1)
        )
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_UP, 100f + moveDeltaX, 100f, downTime1)
        )

        verify(mockClient, never()).onScrollStart(anyInt())

        // 2. Update clientInfo to SCROLL_AXIS_HORIZONTAL
        val updatedClientInfo = createClientInfo(axes = SCROLL_AXIS_HORIZONTAL)
        helper.onClientInfoUpdated(updatedClientInfo)

        // 3. Second horizontal gesture -> nested scroll should now trigger
        val downTime2 = SystemClock.uptimeMillis()
        helper.dispatchTouchEvent(obtainMotionEvent(MotionEvent.ACTION_DOWN, 100f, 100f, downTime2))
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_MOVE, 100f + moveDeltaX, 100f, downTime2)
        )
        helper.dispatchTouchEvent(
            obtainMotionEvent(MotionEvent.ACTION_UP, 100f + moveDeltaX, 100f, downTime2)
        )

        verify(mockClient).onScrollStart(eq(SCROLL_AXIS_HORIZONTAL))
    }

    private fun createHelper(): NestedScrollTouchHelper {
        return NestedScrollTouchHelper(
            hostView = hostView,
            clientInfo = clientInfo,
            canHostScrollHorizontally = canHostScrollHorizontally,
        )
    }

    private fun obtainMotionEvent(
        action: Int,
        x: Float,
        y: Float,
        downTime: Long = SystemClock.uptimeMillis(),
    ): MotionEvent {
        return MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
    }

    private fun createClientInfo(axes: Int): InsightSurfaceClientInfo {
        return InsightSurfaceClientInfo(
            UUID.randomUUID(),
            Display.DEFAULT_DISPLAY,
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            Color.valueOf(Color.BLUE),
            axes,
            /* nestedScrollAxisLocked= */ false,
            /* shouldBlur= */ false,
            /* themeResourceId= */ 0,
            "com.android.systemui.personalcontext",
            Configuration(),
            Bundle(),
            mockClient,
        )
    }
}

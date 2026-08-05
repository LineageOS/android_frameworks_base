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

package com.android.systemui.personalcontext

import android.service.personalcontext.embedded.InsightSurfaceClientInfo
import android.testing.TestableLooper.RunWithLooper
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper(setAsMainLooper = true)
class EmbeddedHorizontalScrollViewTest : SysuiTestCase() {

    @Mock private lateinit var clientInfo: InsightSurfaceClientInfo

    private lateinit var scrollView: EmbeddedHorizontalScrollView

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        scrollView = EmbeddedHorizontalScrollView(context, clientInfo)
    }

    @Test
    fun init_configuresViewProperties() {
        assertThat(scrollView.isFillViewport).isTrue()
        assertThat(scrollView.isHorizontalScrollBarEnabled).isFalse()
    }

    @Test
    fun dispatchTouchEvent_whenHorizontalScrollSupported_dispatchesToClient() {
        whenever(clientInfo.nestedScrollAxes).thenReturn(View.SCROLL_AXIS_HORIZONTAL)

        sendEvent(MotionEvent.ACTION_DOWN, x = 100f, y = 100f)
        sendEvent(MotionEvent.ACTION_MOVE, x = 300f, y = 100f)

        verify(clientInfo).onScrollStart(View.SCROLL_AXIS_HORIZONTAL)
        verify(clientInfo).onScrollDelta(200f, 0f)

        sendEvent(MotionEvent.ACTION_UP, x = 300f, y = 100f)
        verify(clientInfo).onScrollStop(View.SCROLL_AXIS_HORIZONTAL, 0f, 0f)
    }

    @Test
    fun dispatchTouchEvent_whenVerticalScrollSupported_dispatchesToClient() {
        whenever(clientInfo.nestedScrollAxes).thenReturn(View.SCROLL_AXIS_VERTICAL)

        sendEvent(MotionEvent.ACTION_DOWN, x = 100f, y = 100f)
        sendEvent(MotionEvent.ACTION_MOVE, x = 100f, y = 300f)

        verify(clientInfo).onScrollStart(View.SCROLL_AXIS_VERTICAL)
        verify(clientInfo).onScrollDelta(0f, 200f)

        sendEvent(MotionEvent.ACTION_UP, x = 100f, y = 300f)
        verify(clientInfo).onScrollStop(View.SCROLL_AXIS_VERTICAL, 0f, 0f)
    }

    @Test
    fun dispatchTouchEvent_whenScrollNotSupported_doesNotDispatchToClient() {
        whenever(clientInfo.nestedScrollAxes).thenReturn(View.SCROLL_AXIS_NONE)

        sendEvent(MotionEvent.ACTION_DOWN, x = 100f, y = 100f)
        sendEvent(MotionEvent.ACTION_MOVE, x = 300f, y = 300f)

        verify(clientInfo, never()).onScrollStart(View.SCROLL_AXIS_HORIZONTAL)
        verify(clientInfo, never()).onScrollStart(View.SCROLL_AXIS_VERTICAL)
        verify(clientInfo, never()).onScrollDelta(200f, 200f)

        sendEvent(MotionEvent.ACTION_UP, x = 300f, y = 300f)
        verify(clientInfo, never()).onScrollStop(anyInt(), anyFloat(), anyFloat())
    }

    @Test
    fun dispatchTouchEvent_whenOnScrollStartThrowsException_doesNotCrash() {
        whenever(clientInfo.nestedScrollAxes).thenReturn(View.SCROLL_AXIS_HORIZONTAL)
        whenever(clientInfo.onScrollStart(View.SCROLL_AXIS_HORIZONTAL))
            .thenThrow(RuntimeException("Test"))

        sendEvent(MotionEvent.ACTION_DOWN)
        sendEvent(MotionEvent.ACTION_MOVE, x = 300f, y = 100f)

        verify(clientInfo).onScrollStart(View.SCROLL_AXIS_HORIZONTAL)
    }

    @Test
    fun dispatchTouchEvent_whenOnScrollDeltaThrowsException_doesNotCrash() {
        whenever(clientInfo.nestedScrollAxes).thenReturn(View.SCROLL_AXIS_HORIZONTAL)
        whenever(clientInfo.onScrollDelta(200f, 0f)).thenThrow(RuntimeException("Test"))

        sendEvent(MotionEvent.ACTION_DOWN)
        sendEvent(MotionEvent.ACTION_MOVE, x = 300f, y = 100f)

        verify(clientInfo).onScrollDelta(200f, 0f)
    }

    @Test
    fun dispatchTouchEvent_whenOnScrollStopThrowsException_doesNotCrash() {
        whenever(clientInfo.nestedScrollAxes).thenReturn(View.SCROLL_AXIS_HORIZONTAL)
        whenever(clientInfo.onScrollStop(View.SCROLL_AXIS_HORIZONTAL, 0f, 0f))
            .thenThrow(RuntimeException("Test"))

        sendEvent(MotionEvent.ACTION_DOWN)
        sendEvent(MotionEvent.ACTION_MOVE, x = 300f, y = 100f)
        sendEvent(MotionEvent.ACTION_UP, x = 300f, y = 100f)

        verify(clientInfo).onScrollStop(View.SCROLL_AXIS_HORIZONTAL, 0f, 0f)
    }

    private fun sendEvent(action: Int, x: Float = 100f, y: Float = 100f) {
        val ev = MotionEvent.obtain(0, 0, action, x, y, 0)
        scrollView.dispatchTouchEvent(ev)
        ev.recycle()
    }

    @Test
    fun dispatchTouchEvent_withActionCancel_dispatchesScrollStop() {
        whenever(clientInfo.nestedScrollAxes).thenReturn(View.SCROLL_AXIS_HORIZONTAL)

        sendEvent(MotionEvent.ACTION_DOWN, x = 100f, y = 100f)
        sendEvent(MotionEvent.ACTION_MOVE, x = 300f, y = 100f)

        verify(clientInfo).onScrollStart(View.SCROLL_AXIS_HORIZONTAL)
        verify(clientInfo).onScrollDelta(200f, 0f)

        sendEvent(MotionEvent.ACTION_CANCEL, x = 300f, y = 100f)
        verify(clientInfo).onScrollStop(View.SCROLL_AXIS_HORIZONTAL, 0f, 0f)
    }

    @Test
    fun dispatchTouchEvent_whenMoveBelowTouchSlop_doesNotDispatchToClient() {
        whenever(clientInfo.nestedScrollAxes).thenReturn(View.SCROLL_AXIS_HORIZONTAL)

        sendEvent(MotionEvent.ACTION_DOWN, x = 100f, y = 100f)
        sendEvent(MotionEvent.ACTION_MOVE, x = 101f, y = 100f)

        verify(clientInfo, never()).onScrollStart(anyInt())
        verify(clientInfo, never()).onScrollDelta(anyFloat(), anyFloat())
    }

    @Test
    fun dispatchTouchEvent_nestedScroll_doesNotDispatchToClient() {
        whenever(clientInfo.nestedScrollAxes).thenReturn(View.SCROLL_AXIS_HORIZONTAL)
        val spyScrollView = spy(scrollView)
        doReturn(true).whenever(spyScrollView).canScrollHorizontally(anyInt())

        val evDown = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 100f, 100f, 0)
        spyScrollView.dispatchTouchEvent(evDown)
        evDown.recycle()

        val evMove = MotionEvent.obtain(0, 50, MotionEvent.ACTION_MOVE, 300f, 100f, 0)
        spyScrollView.dispatchTouchEvent(evMove)
        evMove.recycle()

        verify(clientInfo, never()).onScrollStart(anyInt())
        verify(clientInfo, never()).onScrollDelta(anyFloat(), anyFloat())
    }

    @Test
    fun dispatchTouchEvent_whenMultipleMoveEvents_dispatchesScrollStartOnlyOnce() {
        whenever(clientInfo.nestedScrollAxes).thenReturn(View.SCROLL_AXIS_HORIZONTAL)

        sendEvent(MotionEvent.ACTION_DOWN, x = 100f, y = 100f)
        sendEvent(MotionEvent.ACTION_MOVE, x = 300f, y = 100f)
        sendEvent(MotionEvent.ACTION_MOVE, x = 500f, y = 100f)

        verify(clientInfo, times(1)).onScrollStart(View.SCROLL_AXIS_HORIZONTAL)
        verify(clientInfo, times(2)).onScrollDelta(200f, 0f)
    }

    @Test
    fun dispatchTouchEvent_withoutMove_doesNotDispatchScrollStop() {
        whenever(clientInfo.nestedScrollAxes).thenReturn(View.SCROLL_AXIS_HORIZONTAL)

        sendEvent(MotionEvent.ACTION_DOWN, x = 100f, y = 100f)
        sendEvent(MotionEvent.ACTION_UP, x = 100f, y = 100f)

        verify(clientInfo, never()).onScrollStart(anyInt())
        verify(clientInfo, never()).onScrollStop(anyInt(), anyFloat(), anyFloat())
    }
}

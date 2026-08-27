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

import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.service.personalcontext.embedded.IInsightSurfaceClient
import android.service.personalcontext.embedded.InsightSurfaceClientInfo
import android.testing.TestableLooper.RunWithLooper
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import java.util.UUID
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper(setAsMainLooper = true)
class EmbeddedScrollLayoutTest : SysuiTestCase() {

    @Mock private lateinit var mockClient: IInsightSurfaceClient

    private lateinit var clientInfo: InsightSurfaceClientInfo
    private lateinit var layout: EmbeddedScrollLayout

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        clientInfo =
            InsightSurfaceClientInfo(
                UUID.randomUUID(),
                Display.DEFAULT_DISPLAY,
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
                Color.valueOf(Color.TRANSPARENT),
                View.SCROLL_AXIS_HORIZONTAL or View.SCROLL_AXIS_VERTICAL,
                /* nestedScrollAxisLocked= */ false,
                /* shouldBlur= */ false,
                /* themeResourceId= */ 0,
                "com.android.systemui.personalcontext",
                Configuration(),
                Bundle(),
                mockClient,
            )
        layout = EmbeddedScrollLayout(mContext, clientInfo)
    }

    @Test
    fun onTouchEvent_returnsTrue() {
        val downTime = SystemClock.uptimeMillis()
        val downEvent =
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 100f, 100f, 0)
        assertThat(layout.onTouchEvent(downEvent)).isTrue()
        downEvent.recycle()
    }

    @Test
    fun dispatchTouchEvent_verticalDragCrossingTouchSlop_dispatchesToClient() {
        val downTime = SystemClock.uptimeMillis()
        val downEvent =
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 100f, 100f, 0)
        layout.dispatchTouchEvent(downEvent)
        downEvent.recycle()

        val touchSlop = ViewConfiguration.get(mContext).scaledTouchSlop
        val moveDeltaY = touchSlop + 40f
        val moveEvent =
            MotionEvent.obtain(
                downTime,
                downTime + 20,
                MotionEvent.ACTION_MOVE,
                100f,
                100f + moveDeltaY,
                0,
            )
        layout.dispatchTouchEvent(moveEvent)
        moveEvent.recycle()

        verify(mockClient).onScrollStart(View.SCROLL_AXIS_VERTICAL)
        verify(mockClient).onScrollDelta(eq(0f), anyFloat())
    }
}

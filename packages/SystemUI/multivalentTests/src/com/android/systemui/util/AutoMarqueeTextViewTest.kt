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

package com.android.systemui.util

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.testing.TestableLooper
import android.text.TextUtils
import android.view.Display
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
class AutoMarqueeTextViewTest : SysuiTestCase() {

    private val displayManager = mock<DisplayManager>()
    private val displayListenerCaptor = argumentCaptor<DisplayManager.DisplayListener>()
    private val display = mock<Display>()
    private val handler = mock<Handler>()

    private lateinit var underTest: AutoMarqueeTextView

    @Before
    fun setUp() {
        mContext.addMockSystemService(DisplayManager::class.java, displayManager)
        whenever(display.displayId).thenReturn(Display.DEFAULT_DISPLAY)
        whenever(display.state).thenReturn(Display.STATE_ON)
        whenever(display.committedState).thenReturn(Display.STATE_ON)

        underTest = TestAutoMarqueeTextView(mContext, display, handler)
        underTest.layoutParams =
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
    }

    @Test
    fun onAttachedToWindow_registersListener_ellipsizeEnd() {
        underTest.onAttachedToWindow()

        verify(displayManager).registerDisplayListener(any(), any())
        assertThat(underTest.ellipsize).isEqualTo(TextUtils.TruncateAt.END)
    }

    @Test
    fun onDetachedFromWindow_unregistersListener() {
        underTest.onAttachedToWindow()
        underTest.onVisibilityAggregated(true)
        verify(displayManager).registerDisplayListener(any(), any())
        assertThat(underTest.ellipsize).isEqualTo(TextUtils.TruncateAt.MARQUEE)

        underTest.onDetachedFromWindow()
        verify(displayManager).unregisterDisplayListener(any())
    }

    @Test
    fun onVisibilityAggregated_whenDisplayIsOn_ellipsizeMarquee() {
        underTest.onAttachedToWindow()

        underTest.onVisibilityAggregated(true)
        assertThat(underTest.ellipsize).isEqualTo(TextUtils.TruncateAt.MARQUEE)

        underTest.onVisibilityAggregated(false)
        assertThat(underTest.ellipsize).isEqualTo(TextUtils.TruncateAt.END)
    }

    @Test
    fun onVisibilityAggregated_whenDisplayIsOff_ellipsizeEnd() {
        whenever(display.state).thenReturn(Display.STATE_OFF)
        whenever(display.committedState).thenReturn(Display.STATE_OFF)
        underTest.onAttachedToWindow()

        underTest.onVisibilityAggregated(true)
        assertThat(underTest.ellipsize).isEqualTo(TextUtils.TruncateAt.END)

        underTest.onVisibilityAggregated(false)
        assertThat(underTest.ellipsize).isEqualTo(TextUtils.TruncateAt.END)
    }

    @Test
    fun onDisplayChanged_whenAttachedToWindow_ellipsizeUpdates() {
        underTest.onAttachedToWindow()
        verify(displayManager).registerDisplayListener(displayListenerCaptor.capture(), any())

        underTest.onVisibilityAggregated(true)
        assertThat(underTest.ellipsize).isEqualTo(TextUtils.TruncateAt.MARQUEE)

        // While transition is in progress (state is OFF but committedState is ON), marquee remains
        whenever(display.state).thenReturn(Display.STATE_OFF)
        whenever(display.committedState).thenReturn(Display.STATE_ON)
        displayListenerCaptor.lastValue.onDisplayChanged(display.displayId)
        assertThat(underTest.ellipsize).isEqualTo(TextUtils.TruncateAt.MARQUEE)

        // Once transition completes (committedState is OFF), marquee stops
        whenever(display.committedState).thenReturn(Display.STATE_OFF)
        displayListenerCaptor.lastValue.onDisplayChanged(display.displayId)
        assertThat(underTest.ellipsize).isEqualTo(TextUtils.TruncateAt.END)

        whenever(display.state).thenReturn(Display.STATE_ON)
        whenever(display.committedState).thenReturn(Display.STATE_ON)
        displayListenerCaptor.lastValue.onDisplayChanged(display.displayId)
        assertThat(underTest.ellipsize).isEqualTo(TextUtils.TruncateAt.MARQUEE)
    }

    private class TestAutoMarqueeTextView(
        context: Context,
        private val mockDisplay: Display,
        private val mockHandler: Handler,
    ) : AutoMarqueeTextView(context) {

        override fun getDisplay(): Display {
            return mockDisplay
        }

        override fun getHandler(): Handler {
            return mockHandler
        }
    }
}

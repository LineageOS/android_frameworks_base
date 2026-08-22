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

package com.android.keyguard

import android.hardware.display.DisplayManager
import android.hardware.display.displayManager
import android.testing.TestableLooper
import android.text.TextUtils
import android.view.Display
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmos
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
class CarrierTextControllerTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val view = mock<CarrierText>()
    private val display = mock<Display>()
    private val displayListenerCaptor = argumentCaptor<DisplayManager.DisplayListener>()
    private val visibilityListenerCaptor = argumentCaptor<CarrierText.OnVisibilityChangedListener>()

    private lateinit var underTest: CarrierTextController

    @Before
    fun setUp() {
        mContext.addMockSystemService(DisplayManager::class.java, kosmos.displayManager)
        whenever(view.context).thenReturn(mContext)
        whenever(view.display).thenReturn(display)
        whenever(display.displayId).thenReturn(Display.DEFAULT_DISPLAY)
        whenever(view.visibility).thenReturn(View.VISIBLE)

        underTest = CarrierTextController(view, kosmos.carrierTextManagerBuilder)
        underTest.init()
    }

    @Test
    fun onViewAttached() = kosmos.runTest {
        configure(isDisplayOn = true, isDisplayStateCommitted = true)

        underTest.onViewAttached()

        verify(view).setSelected(true)
        verify(view).setOnVisibilityChangedListener(any())
        verify(displayManager).registerDisplayListener(any(), anyOrNull())
    }

    @Test
    fun onViewDetached() = kosmos.runTest {
        configure(isDisplayOn = true, isDisplayStateCommitted = true)
        underTest.onViewAttached()

        underTest.onViewDetached()

        verify(view).setSelected(false)
        verify(view).setOnVisibilityChangedListener(isNull())
        verify(displayManager).unregisterDisplayListener(any())
    }

    @Test
    fun whenVisible_andDisplayIsOn_ellipsizeIsMarquee() = kosmos.runTest {
        configure(isDisplayOn = true, isDisplayStateCommitted = true)
        attachAndCapture()

        verify(view).ellipsize = TextUtils.TruncateAt.MARQUEE
    }

    @Test
    fun whenVisible_andDisplayIsOff_ellipsizeIsEnd() = kosmos.runTest {
        configure(isDisplayOn = false, isDisplayStateCommitted = true)
        attachAndCapture()

        verify(view).ellipsize = TextUtils.TruncateAt.END
    }

    @Test
    fun whenNotVisible_andDisplayIsOn_ellipsizeIsEnd() = kosmos.runTest {
        configure(isDisplayOn = true, isDisplayStateCommitted = true)
        attachAndCapture()
        verify(view).ellipsize = TextUtils.TruncateAt.MARQUEE

        visibilityListenerCaptor.lastValue.onVisibilityChanged(View.GONE)

        verify(view).ellipsize = TextUtils.TruncateAt.END
    }

    @Test
    fun whenNotVisible_andDisplayIsOff_ellipsizeIsEnd() = kosmos.runTest {
        configure(isDisplayOn = false, isDisplayStateCommitted = true)
        attachAndCapture()

        visibilityListenerCaptor.lastValue.onVisibilityChanged(View.GONE)

        verify(view, atLeastOnce()).ellipsize = TextUtils.TruncateAt.END
    }

    @Test
    fun onDisplayChanged_duringTransitionToOff_keepsMarquee() = kosmos.runTest {
        configure(isDisplayOn = true, isDisplayStateCommitted = true)
        attachAndCapture()
        verify(view).ellipsize = TextUtils.TruncateAt.MARQUEE
        configure(isDisplayOn = false, isDisplayStateCommitted = false)

        displayListenerCaptor.lastValue.onDisplayChanged(display.displayId)

        verify(view, never()).ellipsize = TextUtils.TruncateAt.END
    }

    @Test
    fun onDisplayChanged_transitionToOffCompleted_stopsMarquee() = kosmos.runTest {
        configure(isDisplayOn = true, isDisplayStateCommitted = true)
        attachAndCapture()
        verify(view).ellipsize = TextUtils.TruncateAt.MARQUEE
        configure(isDisplayOn = false, isDisplayStateCommitted = true)

        displayListenerCaptor.lastValue.onDisplayChanged(display.displayId)

        verify(view).ellipsize = TextUtils.TruncateAt.END
    }

    private fun Kosmos.attachAndCapture() {
        underTest.onViewAttached()
        verify(view).setOnVisibilityChangedListener(visibilityListenerCaptor.capture())
        verify(displayManager).registerDisplayListener(displayListenerCaptor.capture(), anyOrNull())
    }

    private fun configure(isDisplayOn: Boolean, isDisplayStateCommitted: Boolean) {
        whenever(display.state)
            .thenReturn(if (isDisplayOn) Display.STATE_ON else Display.STATE_DOZE)
        whenever(display.committedState)
            .thenReturn(
                if (isDisplayStateCommitted) {
                    if (isDisplayOn) Display.STATE_ON else Display.STATE_DOZE
                } else {
                    if (isDisplayOn) Display.STATE_DOZE else Display.STATE_ON
                }
            )
    }
}

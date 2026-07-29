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

package android.hardware.input

import android.platform.test.annotations.DisabledOnRavenwood
import android.platform.test.annotations.Presubmit
import android.view.MotionEvent
import com.android.server.testutils.whenever
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoJUnitRunner

/** Tests for [VirtualTouchpad]. */
@Presubmit
@RunWith(MockitoJUnitRunner::class)
@DisabledOnRavenwood(reason = "VirtualTouchpad is not supported on Ravenwood")
class VirtualTouchpadTest {

    @get:Rule val mockitoJunitRule = MockitoJUnit.rule()

    @Mock private lateinit var virtualTouchpadConfig: VirtualTouchpadConfig
    @Mock private lateinit var virtualInputDevice: IVirtualTouchpad

    private lateinit var virtualTouchpad: VirtualTouchpad

    @Before
    fun setup() {
        virtualTouchpad = VirtualTouchpad(virtualTouchpadConfig, virtualInputDevice)
    }

    @Test
    fun sendTouchEvents_validEvents_callsInputDevice() {
        val event =
            VirtualTouchEvent.Builder()
                .setPointerId(1)
                .setToolType(VirtualTouchEvent.TOOL_TYPE_FINGER)
                .setAction(VirtualTouchEvent.ACTION_DOWN)
                .setX(100f)
                .setY(200f)
                .setEventTimeNanos(1000L)
                .build()
        val events = arrayOf(event)
        whenever(virtualInputDevice.sendTouchEvents(any())).thenReturn(true)

        virtualTouchpad.sendTouchEvents(events)

        verify(virtualInputDevice).sendTouchEvents(any())
    }

    @Test(expected = IllegalStateException::class)
    fun sendTouchEvents_failedInjection_throwsIllegalStateException() {
        val event =
            VirtualTouchEvent.Builder()
                .setPointerId(1)
                .setToolType(VirtualTouchEvent.TOOL_TYPE_FINGER)
                .setAction(VirtualTouchEvent.ACTION_DOWN)
                .setX(100f)
                .setY(200f)
                .setEventTimeNanos(1000L)
                .build()
        val events = arrayOf(event)
        whenever(virtualInputDevice.sendTouchEvents(any())).thenReturn(false)

        virtualTouchpad.sendTouchEvents(events)
    }

    @Test
    fun sendButtonEvent_validEvent_callsInputDevice() {
        val event =
            VirtualTouchpadButtonEvent(
                MotionEvent.ACTION_BUTTON_PRESS,
                MotionEvent.BUTTON_PRIMARY,
                1000L,
            )
        whenever(virtualInputDevice.sendButtonEvent(any())).thenReturn(true)

        virtualTouchpad.sendButtonEvent(event)

        verify(virtualInputDevice).sendButtonEvent(event.aidl)
    }
}

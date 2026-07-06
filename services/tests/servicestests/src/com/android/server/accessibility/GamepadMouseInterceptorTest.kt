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

package com.android.server.accessibility

import android.Manifest
import android.content.Context
import android.hardware.input.BaseVirtualInputDeviceConfig
import android.hardware.input.IInputManager
import android.hardware.input.IVirtualMouse
import android.hardware.input.InputManager
import android.hardware.input.InputManagerGlobal
import android.os.IBinder
import android.os.RemoteException
import android.os.test.TestLooper
import android.platform.test.annotations.Presubmit
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.testing.TestableContext
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.annotation.RequiresPermission
import androidx.test.core.app.ApplicationProvider
import com.android.server.testutils.OffsettableClock
import com.google.common.truth.Truth.assertThat
import java.util.LinkedList
import java.util.Queue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.Mockito.any
import org.mockito.MockitoAnnotations

/**
 * Integration tests for {@link GamepadMouseInterceptor}
 *
 * Build/Install/Run: atest FrameworksServicesTests:com.android.server.accessibility.GamepadMouseInterceptorTest
 */
@Presubmit
class GamepadMouseInterceptorTest {
    companion object {
        const val DISPLAY_ID = 1
        const val GAMEPAD_DEVICE_ID = 100
        const val VIRTUAL_DEVICE_ID = 456
        const val KEYBOARD_DEVICE_ID = 789

        const val USER_ID = 0
    }

    private lateinit var gamepadMouseInterceptor: GamepadMouseInterceptor
    private lateinit var gamepadInputDevice: InputDevice
    private lateinit var keyboardInputDevice: InputDevice
    private lateinit var testLooper: TestLooper

    private val clock = OffsettableClock()
    private val nextInterceptor = TrackingInterceptor()

    @get:Rule val mCheckFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @get:Rule
    val testableContext = TestableContext(ApplicationProvider.getApplicationContext<Context>())

    @Mock private lateinit var mockAms: AccessibilityManagerService
    @Mock private lateinit var iInputManager: IInputManager
    private lateinit var testSession: InputManagerGlobal.TestSession
    private lateinit var mockInputManager: InputManager

    @Mock private lateinit var mockVirtualMouse: IVirtualMouse
    @Mock private lateinit var mockTraceManager: AccessibilityTraceManager

    private val testTimeSource =
        object : TimeSource {
            override fun uptimeMillis(): Long {
                return clock.now()
            }
        }

    @Before
    @Throws(RemoteException::class)
    fun setUp() {
        MockitoAnnotations.openMocks(this)

        testSession = InputManagerGlobal.createTestSession(iInputManager)
        mockInputManager = InputManager(testableContext)
        testableContext.addMockSystemService(InputManager::class.java, mockInputManager)

        gamepadInputDevice = createGamepadDevice(GAMEPAD_DEVICE_ID, /* isVirtual= */ false)
        keyboardInputDevice = createKeyboardDevice(KEYBOARD_DEVICE_ID)

        Mockito.`when`(iInputManager.getInputDevice(GAMEPAD_DEVICE_ID)).thenReturn(gamepadInputDevice)
        Mockito.`when`(iInputManager.getInputDevice(KEYBOARD_DEVICE_ID)).thenReturn(keyboardInputDevice)

        Mockito.`when`(
            iInputManager.createVirtualMouse(
                any(IBinder::class.java),
                any(BaseVirtualInputDeviceConfig::class.java))
        )
            .thenReturn(mockVirtualMouse)

        Mockito.`when`(iInputManager.inputDeviceIds)
            .thenReturn(intArrayOf(GAMEPAD_DEVICE_ID, VIRTUAL_DEVICE_ID, KEYBOARD_DEVICE_ID))
        Mockito.`when`(mockAms.traceManager).thenReturn(mockTraceManager)
    }

    @After
    fun tearDown() {
        testLooper.dispatchAll()
        if (this::testSession.isInitialized) {
            testSession.close()
        }
    }

    @RequiresPermission(Manifest.permission.INJECT_EVENTS)
    private fun setupGamepadMouseInterceptor() {
        testLooper = TestLooper { clock.now() }
        gamepadMouseInterceptor =
            GamepadMouseInterceptor(
                mockAms,
                testableContext,
                testLooper.looper,
                DISPLAY_ID,
                testTimeSource,
                USER_ID,
            )

        gamepadMouseInterceptor.next = nextInterceptor
        gamepadMouseInterceptor.mCreateVirtualMouseThread.join()
    }

    @Test
    fun whenNonGamepadKeyEventArrives_eventIsPassedToNextInterceptor() {
        setupGamepadMouseInterceptor()
        val downTime = clock.now()
        val downEvent =
            KeyEvent(
                downTime,
                downTime,
                KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_Q,
                0,
                0,
                KEYBOARD_DEVICE_ID,
                0,
            )
        gamepadMouseInterceptor.onKeyEvent(downEvent, 0)
        testLooper.dispatchAll()

        assertThat(nextInterceptor.keyEvents).hasSize(1)
        verifyKeyEventsEqual(downEvent, nextInterceptor.keyEvents.poll()!!)
    }

    @Test
    fun whenNonGamepadMotionEventArrives_eventIsPassedToNextInterceptor() {
        setupGamepadMouseInterceptor()
        val eventTime = clock.now()
        val motionEvent = createMotionEvent(
            KEYBOARD_DEVICE_ID,
            eventTime,
            axisX = 0.5f,
            axisY = 0.5f,
        )
        gamepadMouseInterceptor.onMotionEvent(motionEvent, motionEvent, 0)
        testLooper.dispatchAll()

        assertThat(nextInterceptor.motionEvents).hasSize(1)
        verifyMotionEventsEqual(motionEvent, nextInterceptor.motionEvents.poll()!!)
    }

    private fun verifyKeyEventsEqual(expected: KeyEvent, received: KeyEvent) {
        assertThat(received.keyCode).isEqualTo(expected.keyCode)
        assertThat(received.action).isEqualTo(expected.action)
        assertThat(received.downTime).isEqualTo(expected.downTime)
        assertThat(received.eventTime).isEqualTo(expected.eventTime)
    }

    private fun verifyMotionEventsEqual(expected: MotionEvent, received: MotionEvent) {
        assertThat(received.deviceId).isEqualTo(expected.deviceId)
        assertThat(received.action).isEqualTo(expected.action)
        assertThat(received.downTime).isEqualTo(expected.downTime)
        assertThat(received.eventTime).isEqualTo(expected.eventTime)
    }

    private fun createGamepadDevice(
        deviceId: Int,
        isVirtual: Boolean,
    ): InputDevice =
        InputDevice.Builder()
            .setId(deviceId)
            .setName("Gamepad $deviceId")
            .setDescriptor("descriptor $deviceId")
            .setIsVirtualDevice(isVirtual)
            .setSources(InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK)
            .build()

    private fun createKeyboardDevice(deviceId: Int): InputDevice =
        InputDevice.Builder()
            .setId(deviceId)
            .setName("Keyboard $deviceId")
            .setDescriptor("descriptor $deviceId")
            .setSources(InputDevice.SOURCE_KEYBOARD)
            .setKeyboardType(InputDevice.KEYBOARD_TYPE_ALPHABETIC)
            .build()

    private fun createMotionEvent(
        deviceId: Int,
        eventTime: Long,
        axisX: Float = 0f,
        axisY: Float = 0f,
    ): MotionEvent {
        val properties = arrayOf(MotionEvent.PointerProperties().apply { id = 0 })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            setAxisValue(MotionEvent.AXIS_X, axisX)
            setAxisValue(MotionEvent.AXIS_Y, axisY)
        })
        return MotionEvent.obtain(
            eventTime,
            eventTime,
            MotionEvent.ACTION_MOVE,
            1,
            properties,
            coords,
            0,
            0,
            1f,
            1f,
            deviceId,
            0,
            InputDevice.SOURCE_JOYSTICK or InputDevice.SOURCE_GAMEPAD,
            0,
        )
    }

    private class TrackingInterceptor : BaseEventStreamTransformation() {
        val keyEvents: Queue<KeyEvent> = LinkedList()
        val motionEvents: Queue<MotionEvent> = LinkedList()

        override fun onKeyEvent(event: KeyEvent, policyFlags: Int) {
            keyEvents.add(event)
        }

        override fun onMotionEvent(event: MotionEvent, rawEvent: MotionEvent, policyFlags: Int) {
            motionEvents.add(event.copy())
        }
    }
}
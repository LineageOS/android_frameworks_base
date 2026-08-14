/*
 * Copyright 2024 The Android Open Source Project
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

import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManagerGlobal
import com.android.server.pm.UserManagerInternal
import android.hardware.input.IInputManager
import android.hardware.input.InputManager
import android.hardware.input.InputManagerGlobal
import android.os.SystemClock
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.util.SparseArray
import android.view.Display
import android.view.Display.DEFAULT_DISPLAY
import android.view.DisplayAdjustments
import android.view.DisplayInfo
import android.view.IInputFilterHost
import android.view.InputDevice.SOURCE_JOYSTICK
import android.view.InputDevice.SOURCE_STYLUS
import android.view.InputDevice.SOURCE_TOUCHSCREEN
import android.view.InputEvent
import android.view.MotionEvent
import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_HOVER_ENTER
import android.view.MotionEvent.ACTION_HOVER_EXIT
import android.view.MotionEvent.ACTION_HOVER_MOVE
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_UP
import android.view.WindowManagerPolicyConstants.FLAG_PASS_TO_USER
import androidx.test.platform.app.InstrumentationRegistry
import com.android.cts.input.BlockingQueueEventVerifier
import com.android.cts.input.inputeventmatchers.withDeviceId
import com.android.cts.input.inputeventmatchers.withMotionAction
import com.android.cts.input.inputeventmatchers.withSource
import com.android.server.LocalServices
import com.android.server.accessibility.gestures.EventDispatcher
import com.android.server.accessibility.magnification.MagnificationProcessor
import com.android.server.wm.WindowManagerInternal
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.LinkedBlockingQueue
import org.hamcrest.Matchers.allOf
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.Mockito.doAnswer
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.whenever

/**
 * Create a MotionEvent with the provided action, eventTime, and source
 */
fun createMotionEvent(action: Int, downTime: Long, eventTime: Long, source: Int, deviceId: Int):
        MotionEvent {
    val x = 1f
    val y = 2f
    val pressure = 3f
    val size = 1f
    val metaState = 0
    val xPrecision = 0f
    val yPrecision = 0f
    val edgeFlags = 0
    val displayId = DEFAULT_DISPLAY
    return MotionEvent.obtain(
        downTime, eventTime, action, x, y, pressure, size, metaState,
        xPrecision, yPrecision, deviceId, edgeFlags, source, displayId
    )
}

/**
 * Tests for AccessibilityInputFilter, focusing on the input event processing as seen by the callers
 * of the InputFilter interface.
 * The main interaction with AccessibilityInputFilter in these tests is with the filterInputEvent
 * and sendInputEvent APIs of InputFilter.
 */
@RunWith(AndroidTestingRunner::class)
@TestableLooper.RunWithLooper
class AccessibilityInputFilterInputTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private companion object {
        const val ALL_A11Y_FEATURES =
            (AccessibilityInputFilter.FLAG_FEATURE_AUTOCLICK or
                AccessibilityInputFilter.FLAG_FEATURE_TOUCH_EXPLORATION or
                AccessibilityInputFilter.FLAG_FEATURE_CONTROL_SCREEN_MAGNIFICATION or
                AccessibilityInputFilter.FLAG_FEATURE_TRIGGERED_SCREEN_MAGNIFICATION or
                AccessibilityInputFilter.FLAG_FEATURE_INJECT_MOTION_EVENTS or
                AccessibilityInputFilter.FLAG_FEATURE_FILTER_KEY_EVENTS)
        const val STYLUS_SOURCE = SOURCE_STYLUS or SOURCE_TOUCHSCREEN

        // Safe margin to advance testableLooper to ensure TouchExplorer's delayed messages
        // (EX: 2000ms gesture detection timeout) are processed.
        const val A11Y_DELAYED_MSG_TIMEOUT_MS = 5000L
    }

    @Rule
    @JvmField
    val mocks: MockitoRule = MockitoJUnit.rule()

    @Rule
    @JvmField
    val mCheckFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @Rule
    @JvmField
    val mSetFlagsRule: SetFlagsRule = SetFlagsRule()

    @Mock
    private lateinit var mockA11yController: WindowManagerInternal.AccessibilityControllerInternal

    @Mock
    private lateinit var mockWindowManagerService: WindowManagerInternal

    @Mock
    private lateinit var mockMagnificationProcessor: MagnificationProcessor

    @Mock
    private lateinit var mockUserManagerInternal: UserManagerInternal

    @Mock
    private lateinit var inputManager: IInputManager
    private lateinit var inputManagerGlobalSession: InputManagerGlobal.TestSession

    private val inputEvents = LinkedBlockingQueue<InputEvent>()
    private val verifier = BlockingQueueEventVerifier(inputEvents)

    @Mock
    private lateinit var host: IInputFilterHost
    private lateinit var testableLooper: TestableLooper
    private lateinit var ams: AccessibilityManagerService
    private lateinit var context: Context
    private lateinit var a11yInputFilter: AccessibilityInputFilter
    private lateinit var displayList: ArrayList<Display>
    private val touchDeviceId = 1
    private val fromTouchScreen = allOf(withDeviceId(touchDeviceId), withSource(SOURCE_TOUCHSCREEN))
    private val fromInjectedTouchScreen =
        allOf(
            withDeviceId(EventDispatcher.VIRTUAL_TOUCHSCREEN_DEVICE_ID),
            withSource(SOURCE_TOUCHSCREEN)
        )
    private val stylusDeviceId = 2
    private val fromStylus = allOf(withDeviceId(stylusDeviceId), withSource(STYLUS_SOURCE))
    private val fromInjectedStylus =
        allOf(
            withDeviceId(EventDispatcher.VIRTUAL_TOUCHSCREEN_DEVICE_ID),
            withSource(STYLUS_SOURCE)
        )
    private val joystickDeviceId = 3
    private val fromJoystick =
        allOf(
            withDeviceId(joystickDeviceId),
            withSource(SOURCE_JOYSTICK),
            withMotionAction(ACTION_MOVE)
        )

    @Before
    fun setUp() {
        testableLooper = TestableLooper.get(this)
        context = Mockito.spy(ContextWrapper(instrumentation.context))
        LocalServices.removeServiceForTest(WindowManagerInternal::class.java)
        LocalServices.addService(WindowManagerInternal::class.java, mockWindowManagerService)
        LocalServices.removeServiceForTest(UserManagerInternal::class.java)
        LocalServices.addService(UserManagerInternal::class.java, mockUserManagerInternal)
        inputManagerGlobalSession = InputManagerGlobal.createTestSession(inputManager)
        val inputManager = InputManager(context)
        doReturn(inputManager).whenever(context).getSystemService(Mockito.eq(Context.INPUT_SERVICE))

        whenever(mockA11yController.isAccessibilityTracingEnabled).thenReturn(false)
        whenever(
            mockWindowManagerService.accessibilityController
        ).thenReturn(
            mockA11yController
        )

        ams = Mockito.spy(AccessibilityManagerService(context))
        displayList = arrayListOf(createStubDisplay(DEFAULT_DISPLAY, DisplayInfo()))
        doReturn(displayList).whenever(ams).validDisplayList
        doReturn(mockMagnificationProcessor).whenever(ams).magnificationProcessor

        doAnswer {
            val event = it.getArgument(0) as MotionEvent
            inputEvents.add(MotionEvent.obtain(event))
        }.whenever(host).sendInputEvent(any(), anyInt())

        a11yInputFilter = AccessibilityInputFilter(context, ams,
            SparseArray(0),
            SparseArray(0),
            testableLooper.looper)
        a11yInputFilter.install(host)
        testableLooper.processAllMessages()
    }

    @After
    fun tearDown() {
        if (this::a11yInputFilter.isInitialized) {
            a11yInputFilter.uninstall()
            testableLooper.processAllMessages()
        }
        if (this::inputManagerGlobalSession.isInitialized) {
            inputManagerGlobalSession.close()
        }
        LocalServices.removeServiceForTest(WindowManagerInternal::class.java)
        LocalServices.removeServiceForTest(UserManagerInternal::class.java)
        if (this::ams.isInitialized) {
            ams.unregisterObservers()
        }
    }

    /**
     * When no features are enabled, the events pass through the filter without getting modified.
     */
    @Test
    fun testSingleDeviceTouchEventsWithoutA11yFeatures() {
        enableFeatures(0)

        val downTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, downTime, downTime)
        verifier.assertReceivedMotion(allOf(fromTouchScreen, withMotionAction(ACTION_DOWN)))

        sendTouchEvent(ACTION_MOVE, downTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(allOf(fromTouchScreen, withMotionAction(ACTION_MOVE)))

        sendTouchEvent(ACTION_UP, downTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(allOf(fromTouchScreen, withMotionAction(ACTION_UP)))

        verifier.assertNoEvents()
    }

    @Test
    fun testTouchEventsWithTouchExplorationIgnoredOnProxyedDisplay() {
        val proxiedDisplay = DEFAULT_DISPLAY + 1
        displayList.add(createStubDisplay(proxiedDisplay, DisplayInfo()))
        doReturn(true).whenever(ams).isDisplayProxyed(proxiedDisplay)
        enableFeatures(AccessibilityInputFilter.FLAG_FEATURE_TOUCH_EXPLORATION)
        val downTime = SystemClock.uptimeMillis()

        sendTouchEvent(ACTION_DOWN, downTime, downTime, displayId = proxiedDisplay)
        // DOWN event on proxied display does not get transformed
        verifier.assertReceivedMotion(allOf(fromTouchScreen, withMotionAction(ACTION_DOWN)))

        sendTouchEvent(ACTION_DOWN, downTime, downTime, displayId = DEFAULT_DISPLAY)
        // DOWN event on non-proxied display gets transformed to HOVER_ENTER
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        verifier.assertNoEvents()
    }

    /**
     * Enable all a11y features and send a touchscreen stream of DOWN -> MOVE -> UP events.
     * These get converted into HOVER_ENTER -> HOVER_MOVE -> HOVER_EXIT events by the input filter.
     */
    @Test
    fun testSingleDeviceTouchEventsWithAllA11yFeatures() {
        enableFeatures(ALL_A11Y_FEATURES)

        val downTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, downTime, downTime)
        // DOWN event gets transformed to HOVER_ENTER
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        // MOVE becomes HOVER_MOVE
        sendTouchEvent(ACTION_MOVE, downTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_MOVE)
            )
        )

        // UP becomes HOVER_EXIT
        sendTouchEvent(ACTION_UP, downTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_EXIT)
            )
        )

        verifier.assertNoEvents()
    }

    /**
     * Enable all a11y features and send a touchscreen stream of DOWN -> CANCEL -> DOWN events.
     * These get converted into HOVER_ENTER -> HOVER_EXIT -> HOVER_ENTER events by the input filter.
     */
    @Test
    fun testTouchDownCancelDownWithAllA11yFeatures() {
        enableFeatures(ALL_A11Y_FEATURES)

        val downTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, downTime, downTime)
        // DOWN event gets transformed to HOVER_ENTER
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        // CANCEL becomes HOVER_EXIT
        sendTouchEvent(ACTION_CANCEL, downTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_EXIT)
            )
        )

        // DOWN again! New hover is expected
        val newDownTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, newDownTime, newDownTime)
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        verifier.assertNoEvents()
    }

    /**
     * Enable all a11y features and send a stylus stream of DOWN -> CANCEL -> DOWN events.
     * These get converted into HOVER_ENTER -> HOVER_EXIT -> HOVER_ENTER events by the input filter.
     * This test is the same as above, but for stylus events.
     */
    @Test
    fun testStylusDownCancelDownWithAllA11yFeatures() {
        enableFeatures(ALL_A11Y_FEATURES)

        val downTime = SystemClock.uptimeMillis()
        sendStylusEvent(ACTION_DOWN, downTime, downTime)
        // DOWN event gets transformed to HOVER_ENTER
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedStylus,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        // CANCEL becomes HOVER_EXIT
        sendStylusEvent(ACTION_CANCEL, downTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedStylus,
                withMotionAction(ACTION_HOVER_EXIT)
            )
        )

        // DOWN again! New hover is expected
        val newDownTime = SystemClock.uptimeMillis()
        sendStylusEvent(ACTION_DOWN, newDownTime, newDownTime)
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedStylus,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        verifier.assertNoEvents()
    }

    /**
     * Enable all a11y features and send a stylus stream and then a touch stream.
     */
    @Test
    fun testStylusThenTouch() {
        enableFeatures(ALL_A11Y_FEATURES)

        val downTime = SystemClock.uptimeMillis()
        sendStylusEvent(ACTION_DOWN, downTime, downTime)
        // DOWN event gets transformed to HOVER_ENTER
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedStylus,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        // CANCEL becomes HOVER_EXIT
        sendStylusEvent(ACTION_CANCEL, downTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedStylus,
                withMotionAction(ACTION_HOVER_EXIT)
            )
        )

        val newDownTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, newDownTime, newDownTime)
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        verifier.assertNoEvents()
    }

    /**
     * Enable all a11y features and send a touchscreen event stream. In the middle of the gesture,
     * disable the a11y features.
     * When the a11y features are disabled, the filter generates HOVER_EXIT for the injected
     * stream and ACTION_CANCEL for the original stream, without further input from the
     * dispatcher.
     */
    @Test
    fun testSingleDeviceTouchEventsDisableFeaturesMidGesture() {
        enableFeatures(ALL_A11Y_FEATURES)

        val downTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, downTime, downTime)

        // DOWN event gets transformed to HOVER_ENTER
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )
        verifier.assertNoEvents()

        enableFeatures(0)
        // Consume the HOVER_EXIT from TouchExplorer cleanup
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_EXIT)
            )
        )

        // Verify injected ACTION_CANCEL from AccessibilityInputFilter#resetStreamStateForDisplay()
        verifier.assertReceivedMotion(
            allOf(
                withMotionAction(ACTION_CANCEL),
                withDeviceId(touchDeviceId)
            )
        )

        // As the original gesture continues, no additional events should be getting sent by the
        // filter because the HOVER_EXIT and ACTION_CANCEL above already effectively finished
        // the current gesture.
        // We set mLastActiveDeviceMotionEvent to null after sending a cancel, so all following
        // ACTION_MOVE and ACTION_UP should be dropped.
        sendTouchEvent(ACTION_MOVE, downTime, SystemClock.uptimeMillis())
        verifier.assertNoEvents()

        sendTouchEvent(ACTION_UP, downTime, SystemClock.uptimeMillis())
        verifier.assertNoEvents()
    }

    /**
     * Check multi-device behaviour when all a11y features are disabled. The events should pass
     * through unmodified, but only from the active (first) device.
     * The events from the inactive device should be dropped.
     * In this test, we are injecting a touchscreen event stream and a stylus event stream,
     * interleaved.
     */
    @Test
    fun testMultiDeviceEventsWithoutA11yFeatures() {
        enableFeatures(0)

        val touchDownTime = SystemClock.uptimeMillis()

        // Touch device - ACTION_DOWN
        sendTouchEvent(ACTION_DOWN, touchDownTime, touchDownTime)
        verifier.assertReceivedMotion(allOf(fromTouchScreen, withMotionAction(ACTION_DOWN)))

        // Stylus device - ACTION_DOWN
        val stylusDownTime = SystemClock.uptimeMillis()
        sendStylusEvent(ACTION_DOWN, stylusDownTime, stylusDownTime)
        verifier.assertReceivedMotion(allOf(fromTouchScreen, withMotionAction(ACTION_CANCEL)))
        verifier.assertReceivedMotion(allOf(fromStylus, withMotionAction(ACTION_DOWN)))

        // Touch device - ACTION_MOVE
        sendTouchEvent(ACTION_MOVE, touchDownTime, SystemClock.uptimeMillis())
        // Touch event is dropped
        verifier.assertNoEvents()

        // Stylus device - ACTION_MOVE
        sendStylusEvent(ACTION_MOVE, stylusDownTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(allOf(fromStylus, withMotionAction(ACTION_MOVE)))

        // Touch device - ACTION_UP
        sendTouchEvent(ACTION_UP, touchDownTime, SystemClock.uptimeMillis())
        // Touch event is dropped
        verifier.assertNoEvents()

        // Stylus device - ACTION_UP
        sendStylusEvent(ACTION_UP, stylusDownTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(allOf(fromStylus, withMotionAction(ACTION_UP)))

        verifier.assertNoEvents()
    }

    /**
     * Check multi-device behaviour when all a11y features are enabled. The events should be
     * modified accordingly, like DOWN events getting converted to hovers.
     * Only a single device should be active (the latest device to start a new gesture).
     * In this test, we are injecting a touchscreen event stream and a stylus event stream,
     * interleaved.
     */
    @Test
    fun testMultiDeviceEventsWithAllA11yFeatures() {
        enableFeatures(ALL_A11Y_FEATURES)

        // Touch device - ACTION_DOWN
        val touchDownTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, touchDownTime, touchDownTime)
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        // Stylus device - ACTION_DOWN
        val stylusDownTime = SystemClock.uptimeMillis()
        sendStylusEvent(ACTION_DOWN, stylusDownTime, stylusDownTime)
        // Touch is canceled and stylus is started
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_EXIT)
            )
        )
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedStylus,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        // Touch device - ACTION_MOVE
        sendTouchEvent(ACTION_MOVE, touchDownTime, SystemClock.uptimeMillis())
        // Stylus is active now; touch is ignored
        verifier.assertNoEvents()

        // Stylus device - ACTION_MOVE
        sendStylusEvent(ACTION_MOVE, stylusDownTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedStylus,
                withMotionAction(ACTION_HOVER_MOVE)
            )
        )

        // Touch device - ACTION_UP
        sendTouchEvent(ACTION_UP, touchDownTime, SystemClock.uptimeMillis())
        // Stylus is still active; touch is ignored
        verifier.assertNoEvents()

        sendStylusEvent(ACTION_UP, stylusDownTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedStylus,
                withMotionAction(ACTION_HOVER_EXIT)
            )
        )

        // Now stylus is done, and a new touch gesture will work!
        val newTouchDownTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, newTouchDownTime, newTouchDownTime)
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        verifier.assertNoEvents()
    }

    /**
     * Check multi-device behaviour when all a11y features are enabled. The events should be
     * modified accordingly, like DOWN events getting converted to hovers.
     * Only a single device should be active at a given time. The touch events start and end
     * while stylus is active. Check that the latest device is always given preference.
     */
    @Test
    fun testStylusWithTouchInTheMiddle() {
        enableFeatures(ALL_A11Y_FEATURES)

        // Stylus device - ACTION_DOWN
        val stylusDownTime = SystemClock.uptimeMillis()
        sendStylusEvent(ACTION_DOWN, stylusDownTime, stylusDownTime)
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedStylus,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        // Touch device - ACTION_DOWN
        val touchDownTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, touchDownTime, touchDownTime)
        // Touch DOWN causes stylus to get canceled
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedStylus,
                withMotionAction(ACTION_HOVER_EXIT)
            )
        )
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        // Touch device - ACTION_MOVE
        sendTouchEvent(ACTION_MOVE, touchDownTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_MOVE)
            )
        )

        sendStylusEvent(ACTION_MOVE, stylusDownTime, SystemClock.uptimeMillis())
        // Stylus is ignored because touch is active now
        verifier.assertNoEvents()

        sendTouchEvent(ACTION_UP, touchDownTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedTouchScreen,
                withMotionAction(ACTION_HOVER_EXIT)
            )
        )

        sendStylusEvent(ACTION_UP, stylusDownTime, SystemClock.uptimeMillis())
        // The UP stylus event is also ignored
        verifier.assertNoEvents()

        // Now stylus works again, because touch gesture is finished
        val newStylusDownTime = SystemClock.uptimeMillis()
        sendStylusEvent(ACTION_DOWN, newStylusDownTime, newStylusDownTime)
        verifier.assertReceivedMotion(
            allOf(
                fromInjectedStylus,
                withMotionAction(ACTION_HOVER_ENTER)
            )
        )

        verifier.assertNoEvents()
    }

    /**
     * Send some joystick events and ensure they pass through normally.
     */
    @Test
    fun testJoystickEvents() {
        enableFeatures(ALL_A11Y_FEATURES)

        sendJoystickEvent()
        verifier.assertReceivedMotion(fromJoystick)

        sendJoystickEvent()
        verifier.assertReceivedMotion(fromJoystick)

        sendJoystickEvent()
        verifier.assertReceivedMotion(fromJoystick)
    }

    @Test
    fun testMotionEvents_midGestureFeatureEnable_shouldPassOrphanedUpToSuper() {
        enableFeatures(0)

        val downTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, downTime, downTime)

        enableFeatures(ALL_A11Y_FEATURES)

        inputEvents.clear()

        val eventTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_UP, downTime, eventTime)
        verifier.assertReceivedMotion(allOf(fromTouchScreen, withMotionAction(ACTION_UP)))
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_STUCK_POINTERS_ON_RECONFIG)
    fun testMotionEvents_midGestureReconfiguration_shouldPassOrphanedUpToSuper() {
        enableFeatures(AccessibilityInputFilter.FLAG_FEATURE_TRIGGERED_SCREEN_MAGNIFICATION)

        val downTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, downTime, downTime)

        enableFeatures(ALL_A11Y_FEATURES)

        inputEvents.clear()

        val eventTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_UP, downTime, eventTime)

        verifier.assertReceivedMotion(allOf(fromTouchScreen, withMotionAction(ACTION_UP)))
    }

    @Test
    @DisableFlags(Flags.FLAG_FIX_STUCK_POINTERS_ON_RECONFIG)
    fun testMotionEvents_midGestureReconfiguration_flagDisabled_dropsEvents() {
        enableFeatures(AccessibilityInputFilter.FLAG_FEATURE_TRIGGERED_SCREEN_MAGNIFICATION)

        val downTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, downTime, downTime)

        enableFeatures(ALL_A11Y_FEATURES)

        inputEvents.clear()

        val eventTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_UP, downTime, eventTime)

        verifier.assertNoEvents()
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_STUCK_POINTERS_ON_RECONFIG)
    fun testMotionEvents_reEstablishesDeviceTracking_onIntermediateEvent() {
        enableFeatures(AccessibilityInputFilter.FLAG_FEATURE_TRIGGERED_SCREEN_MAGNIFICATION)
        val downTime = SystemClock.uptimeMillis()
        enableFeatures(ALL_A11Y_FEATURES)

        inputEvents.clear()

        // Send orphaned intermediate event from Device 0. Should fall-through successfully.
        val move0 = createMotionEvent(
            ACTION_MOVE,
            downTime,
            SystemClock.uptimeMillis(),
            SOURCE_TOUCHSCREEN,
            deviceId = 0
        )
        send(move0)
        verifier.assertReceivedMotion(allOf(withDeviceId(0), withMotionAction(ACTION_MOVE)))

        // Send concurrent intermediate event from Device 1. Should now be BLOCKED.
        val move1 = createMotionEvent(
            ACTION_MOVE,
            downTime,
            SystemClock.uptimeMillis(),
            SOURCE_TOUCHSCREEN,
            deviceId = 1
        )
        send(move1)
        verifier.assertNoEvents()
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_STUCK_POINTERS_ON_RECONFIG)
    fun testCancelEventUsesDispatchedTimestampCache_flagEnabled() {
        enableFeatures(AccessibilityInputFilter.FLAG_FEATURE_TOUCH_EXPLORATION)

        val rawTime = SystemClock.uptimeMillis()
        val rawEvent =
            createMotionEvent(ACTION_DOWN, rawTime, rawTime, SOURCE_TOUCHSCREEN, touchDeviceId)
        a11yInputFilter.filterInputEvent(rawEvent, FLAG_PASS_TO_USER)
        testableLooper.processAllMessages()

        val modifiedDownTimeNanos = (rawTime + 100) * 1_000_000L
        val transformedEvent = AccessibilityMotionEventBuilder.fromBaseEvent(rawEvent)
            .setDownTimeNanos(modifiedDownTimeNanos)
            .setEventTimeNanos(modifiedDownTimeNanos)
            .build()

        a11yInputFilter.onMotionEvent(transformedEvent, rawEvent, FLAG_PASS_TO_USER)
        testableLooper.processAllMessages()

        inputEvents.clear()

        enableFeatures(0)

        val capturedEvent = inputEvents.poll() as MotionEvent
        assertThat(capturedEvent.actionMasked).isEqualTo(ACTION_CANCEL)
        assertThat(capturedEvent.downTimeNanos).isEqualTo(modifiedDownTimeNanos)
    }

    @Test
    @DisableFlags(Flags.FLAG_FIX_STUCK_POINTERS_ON_RECONFIG)
    fun testCancelEventIgnoresDispatchedTimestampCache_flagDisabled() {
        enableFeatures(AccessibilityInputFilter.FLAG_FEATURE_TOUCH_EXPLORATION)

        val rawTime = SystemClock.uptimeMillis()
        val rawEvent =
            createMotionEvent(ACTION_DOWN, rawTime, rawTime, SOURCE_TOUCHSCREEN, touchDeviceId)
        a11yInputFilter.filterInputEvent(rawEvent, FLAG_PASS_TO_USER)
        testableLooper.processAllMessages()

        val modifiedDownTimeNanos = (rawTime + 100) * 1_000_000L
        val transformedEvent = AccessibilityMotionEventBuilder.fromBaseEvent(rawEvent)
            .setDownTimeNanos(modifiedDownTimeNanos)
            .setEventTimeNanos(modifiedDownTimeNanos)
            .build()

        a11yInputFilter.onMotionEvent(transformedEvent, rawEvent, FLAG_PASS_TO_USER)
        testableLooper.processAllMessages()

        inputEvents.clear()

        enableFeatures(0)

        val capturedEvent = inputEvents.poll() as MotionEvent
        assertThat(capturedEvent.actionMasked).isEqualTo(ACTION_CANCEL)
        assertThat(capturedEvent.downTimeNanos).isEqualTo(rawTime * 1_000_000L)
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_STUCK_POINTERS_ON_RECONFIG)
    fun testHoverEventPreemption() {
        enableFeatures(AccessibilityInputFilter.FLAG_FEATURE_TRIGGERED_SCREEN_MAGNIFICATION)

        // 1. Start hover gesture with Stylus (device 2)
        val hoverTime = SystemClock.uptimeMillis()
        val hoverEnter = createMotionEvent(
            ACTION_HOVER_ENTER,
            hoverTime,
            hoverTime,
            STYLUS_SOURCE,
            deviceId = stylusDeviceId
        )
        send(hoverEnter)
        verifier.assertReceivedMotion(allOf(fromStylus, withMotionAction(ACTION_HOVER_ENTER)))

        // 2. Start touch gesture (device 1) -> preempts stylus
        val touchTime = SystemClock.uptimeMillis()
        sendTouchEvent(ACTION_DOWN, touchTime, touchTime)
        // Stylus is canceled (HOVER_EXIT sent in output, and device 2 added to preempted set)
        verifier.assertReceivedMotion(allOf(fromStylus, withMotionAction(ACTION_HOVER_EXIT)))
        verifier.assertReceivedMotion(allOf(fromTouchScreen, withMotionAction(ACTION_DOWN)))

        // 3. Send physical HOVER_EXIT from Stylus while touch is still active
        val hoverExit = createMotionEvent(
            ACTION_HOVER_EXIT,
            hoverTime,
            SystemClock.uptimeMillis(),
            STYLUS_SOURCE,
            deviceId = stylusDeviceId
        )
        send(hoverExit)
        // Should be dropped because touch is active and stylus is preempted
        verifier.assertNoEvents()

        // 4. Touch gesture finishes
        sendTouchEvent(ACTION_UP, touchTime, SystemClock.uptimeMillis())
        verifier.assertReceivedMotion(allOf(fromTouchScreen, withMotionAction(ACTION_UP)))

        // 5. Start new hover gesture with Stylus
        val newHoverTime = SystemClock.uptimeMillis()
        val newHoverEnter = createMotionEvent(
            ACTION_HOVER_ENTER,
            newHoverTime,
            newHoverTime,
            STYLUS_SOURCE,
            deviceId = stylusDeviceId
        )
        send(newHoverEnter)
        verifier.assertReceivedMotion(allOf(fromStylus, withMotionAction(ACTION_HOVER_ENTER)))
    }

    private fun createStubDisplay(displayId: Int, displayInfo: DisplayInfo): Display {
        val display = Display(
            DisplayManagerGlobal.getInstance(), displayId,
            displayInfo, DisplayAdjustments.DEFAULT_DISPLAY_ADJUSTMENTS
        )
        return display
    }

    private fun sendTouchEvent(action: Int, downTime: Long, eventTime: Long, displayId: Int = DEFAULT_DISPLAY) {
        if (action == ACTION_DOWN) {
            assertThat(eventTime).isEqualTo(downTime)
        }
        val event =
            createMotionEvent(action, downTime, eventTime, SOURCE_TOUCHSCREEN, touchDeviceId)
        event.displayId = displayId
        send(event)
    }

    private fun sendStylusEvent(action: Int, downTime: Long, eventTime: Long) {
        if (action == ACTION_DOWN) {
            assertThat(eventTime).isEqualTo(downTime)
        }
        send(createMotionEvent(action, downTime, eventTime, STYLUS_SOURCE, stylusDeviceId))
    }

    private fun sendJoystickEvent() {
        val time = SystemClock.uptimeMillis()
        send(createMotionEvent(ACTION_MOVE, time, time, SOURCE_JOYSTICK, joystickDeviceId))
    }

    private fun send(event: InputEvent) {
        // We need to make a copy of the event before sending it to the filter, because the filter
        // will recycle it, but the caller of this function might want to still be able to use
        // this event for subsequent checks
        val eventCopy = if (event is MotionEvent) MotionEvent.obtain(event) else event
        a11yInputFilter.filterInputEvent(eventCopy, FLAG_PASS_TO_USER)
        // First pass - all immediate messages
        testableLooper.processAllMessages()
        // Second pass - any delayed messages posted by immediate messages
        testableLooper.moveTimeForward(A11Y_DELAYED_MSG_TIMEOUT_MS)
        testableLooper.processAllMessages()
    }

    private fun enableFeatures(features: Int) {
        instrumentation.runOnMainSync { a11yInputFilter.setUserAndEnabledFeatures(0, features) }
    }
}

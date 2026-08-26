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

package com.android.inputmethodservice

import android.content.pm.PackageManager
import android.provider.Settings
import android.server.wm.LockScreenSession
import android.server.wm.WindowManagerStateHelper
import android.server.wm.settings.SettingsSession
import android.view.Display.DEFAULT_DISPLAY
import android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
import android.view.inputmethod.cts.util.InputMethodVisibilityVerifier.expectImeInvisible
import android.view.inputmethod.cts.util.InputMethodVisibilityVerifier.expectImeVisible
import android.view.inputmethod.cts.util.TestUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.apps.inputmethod.simpleime.testing.TestActivity
import com.android.compatibility.common.util.SystemUtil
import com.android.cts.input.injectinputinprocess.clickOnViewCenter
import com.android.cts.mockime.ImeEventStream
import com.android.cts.mockime.ImeEventStreamTestUtils.DEFAULT_TIMEOUT
import com.android.cts.mockime.ImeEventStreamTestUtils.eventMatcher
import com.android.cts.mockime.ImeEventStreamTestUtils.expectEvent
import com.android.cts.mockime.ImeSettings
import com.android.cts.mockime.MockImeSession
import com.android.internal.R
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.desktop.DisplayDevice
import platform.test.desktop.DisplayPeripheral
import platform.test.desktop.DisplaySize
import platform.test.desktop.PeripheralDeviceTestRule
import platform.test.desktop.PeripheralType

/**
 * End-to-end integration test verifying IME behavior across primary and secondary displays.
 */
@RunWith(AndroidJUnit4::class)
class CrossDisplayImeTest {

    @get:Rule val peripheralDeviceRule = PeripheralDeviceTestRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val wmState = WindowManagerStateHelper()

    private lateinit var mockImeSession: MockImeSession

    @Before
    fun setUp() {
        assumeTrue(
            "The device should support activities on secondary display for this test",
            context.packageManager.hasSystemFeature(
                PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS
            ),
        )
        assumeTrue(
            "The device should support desktop mode for this test",
            context.resources.getBoolean(R.bool.config_isDesktopModeSupported)
        )

        mockImeSession =
            MockImeSession.create(context, instrumentation.uiAutomation, ImeSettings.Builder())
    }

    @After
    fun tearDown() {
        try {
            TestActivity.getInstance()?.finish()
        } catch (e: Exception) {
            // Ignore error during activity finish
        }
        if (::mockImeSession.isInitialized) {
            mockImeSession.close()
        }
    }

    @Test
    fun testImeVisibilityOnSecondaryDisplay() {
        val stream = mockImeSession.openEventStream()

        // 1. Create simulated secondary display via PeripheralDeviceTestRule
        val secondaryDisplayId = createSimulatedDisplay()

        // 2. Launch test app on primary display and show IME
        launchTestActivityOnPrimary()
        clickEditTextAndVerifyIme(stream, DEFAULT_DISPLAY)

        // 3. Move app window to secondary display
        moveAppWindowToNextDisplay(secondaryDisplayId)

        // 4. Tap EditText and verify IME on secondary display
        clickEditTextAndVerifyIme(stream, secondaryDisplayId)
    }

    @Test
    fun testImeVisibilityOnSecondaryDisplayAfterMirroring() {
        val stream = mockImeSession.openEventStream()

        // 1. Create simulated secondary display via PeripheralDeviceTestRule
        val secondaryDisplayId = createSimulatedDisplay()

        // 2. Launch test app on primary display and show IME
        launchTestActivityOnPrimary()
        clickEditTextAndVerifyIme(stream, DEFAULT_DISPLAY)

        // Stop PeripheralDeviceTestRule's background topology monitor since toggling mirroring
        // changes the display topology away from extended desktop mode.
        peripheralDeviceRule.stopMonitoring()

        SettingsSession(
            Settings.Secure.getUriFor(Settings.Secure.MIRROR_BUILT_IN_DISPLAY),
            Settings.Secure::getInt,
            Settings.Secure::putInt,
        ).use { mirrorSession ->
            // 3. Switch external display mode to "mirroring"
            mirrorSession.set(1)
            wmState.waitForAppTransitionIdleOnDisplay(DEFAULT_DISPLAY)
            wmState.waitForAppTransitionIdleOnDisplay(secondaryDisplayId)

            // 4. Check IME is still shown
            expectImeVisible(DEFAULT_TIMEOUT, "IME must still be visible in mirroring mode")

            // 5. Switch back to extended display (non-mirroring) mode
            mirrorSession.set(0)
            wmState.waitForAppTransitionIdleOnDisplay(DEFAULT_DISPLAY)
            wmState.waitForAppTransitionIdleOnDisplay(secondaryDisplayId)

            // 6. Move app window to secondary display
            moveAppWindowToNextDisplay(secondaryDisplayId)

            // 7. Tap EditText and verify IME on secondary display
            clickEditTextAndVerifyIme(stream, secondaryDisplayId)
        }
    }

    @Test
    fun testImeHiddenOnSecondaryDisplayWhenKeyguardLocked() {
        val stream = mockImeSession.openEventStream()

        val secondaryDisplayId = createSimulatedDisplay()
        launchTestActivityOnDisplay(secondaryDisplayId)
        clickEditTextAndVerifyIme(stream, secondaryDisplayId)

        // Prevent onImeFocusLost from resetting requested visible types on focus loss so that
        // WindowManager's DisplayPolicy determines IME visibility behind keyguard.
        instrumentation.runOnMainSync {
            TestActivity.getInstance()?.window?.setSoftInputMode(SOFT_INPUT_STATE_UNCHANGED)
        }

        LockScreenSession(instrumentation, wmState).use { lockScreenSession ->
            lockScreenSession.gotoKeyguard()
            expectImeInvisible(
                DEFAULT_TIMEOUT,
                "IME must be invisible on secondary display when keyguard is locked",
                secondaryDisplayId,
            )
        }
    }

    private fun launchTestActivityOnDisplay(displayId: Int = DEFAULT_DISPLAY) {
        val activity = TestActivity.startSync(instrumentation, displayId)
        wmState.waitForAppTransitionIdleOnDisplay(displayId)

        TestUtils.waitOnMainUntil(
            { activity.editText.hasWindowFocus() && activity.editText.isFocused },
            DEFAULT_TIMEOUT.toMillis(),
        )
    }

    private fun launchTestActivityOnPrimary() {
        launchTestActivityOnDisplay(DEFAULT_DISPLAY)
    }

    /**
     * Requests a 1080p simulated display from [peripheralDeviceRule] and returns its display ID.
     */
    private fun createSimulatedDisplay(): Int {
        val peripheralRequest = DisplayPeripheral(PeripheralType.SIMULATED, DisplaySize.SIZE_1080P)
        val response = peripheralDeviceRule.requestPeripherals(peripheralRequest)
        val displayDevice =
            response.devices.filterIsInstance<DisplayDevice>().firstOrNull()
                ?: error("Failed to start display")
        val secondaryDisplayId = displayDevice.displayId
        wmState.waitForAppTransitionIdleOnDisplay(secondaryDisplayId)
        return secondaryDisplayId
    }

    /**
     * Moves the currently focused window to the next display via the meta + ctrl + D
     * keyboard shortcut (KEY_GESTURE_TYPE_MOVE_TO_NEXT_DISPLAY), and waits for the app transition
     * and window focus to settle on [expectedDisplayId].
     */
    private fun moveAppWindowToNextDisplay(expectedDisplayId: Int) {
        SystemUtil.runShellCommandOrThrow("input keycombination META_LEFT CTRL_LEFT D")

        wmState.waitForAppTransitionIdleOnDisplay(expectedDisplayId)

        TestUtils.waitOnMainUntil(
            {
                val activity = TestActivity.getInstance()
                activity != null &&
                    activity.display?.displayId == expectedDisplayId &&
                    activity.editText.hasWindowFocus()
            },
            DEFAULT_TIMEOUT.toMillis(),
        )
    }

    /**
     * Clicks the test activity's EditText and verifies that the IME becomes visible on [displayId].
     */
    private fun clickEditTextAndVerifyIme(
        stream: ImeEventStream,
        displayId: Int = DEFAULT_DISPLAY,
    ) {
        instrumentation.runOnMainSync {
            val editText =
                checkNotNull(TestActivity.getInstance()?.editText) {
                    "TestActivity editText not found"
                }
            clickOnViewCenter(editText)
        }

        expectEvent(stream, eventMatcher("onStartInputView"), DEFAULT_TIMEOUT)
        expectImeVisible(
            DEFAULT_TIMEOUT,
            "IME must be visible after tapping EditText on display $displayId",
            displayId,
        )
    }
}

/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.scenarios

import android.app.Instrumentation
import android.tools.Rotation
import android.tools.device.apphelpers.CalculatorAppHelper
import android.tools.traces.parsers.WindowManagerStateHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.cts.input.EvdevInputEventCodes
import com.android.launcher3.tapl.LauncherInstrumentation
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.SimpleAppHelper
import org.junit.After
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

@Ignore("Test Base Class")
abstract class OpenAppFromAllAppsUsingKeyboard(val rotation: Rotation = Rotation.ROTATION_0) :
    TestScenarioBase(rotation) {

    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val tapl = LauncherInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val device = UiDevice.getInstance(instrumentation)
    val testApp = DesktopModeAppHelper(SimpleAppHelper(instrumentation))
    val calculatorApp = CalculatorAppHelper(instrumentation)

    @Before
    fun setup() {
        testApp.enterDesktopMode(wmHelper, device)
        tapl.launcherProcessInfo.showTaskbarIfHidden()
    }

    @Test
    open fun openAppFromAllAppsUsingKeyboard() {
        val keyboard =
            uinputDeviceRule.createKeyboard(
                instrumentation = instrumentation,
                keys = listOf("KEY_TAB", "KEY_DOWN", "KEY_ENTER"),
            )
        // Search for a specific app to be able to validate it's been open
        val calculatorAppIcon =
            tapl.launchedAppState.taskbar
                .openAllAppsFromKeyboardShortcut()
                .qsb
                .showSearchResult()
                .searchForInput(calculatorApp.appName)
                .findAppIcon(calculatorApp.appName)

        val isFloatingSearchBar = com.android.launcher3.Flags.allAppsFloatingSearchBar()
        val keyCode =
            if (isFloatingSearchBar) {
                EvdevInputEventCodes.KEY_TAB
            } else {
                EvdevInputEventCodes.KEY_DOWN
            }
        val focusReason = if (isFloatingSearchBar) "tab key press" else "down key press"

        sendKeyPress(keyboard, keyCode)
        calculatorAppIcon.waitForFocus(focusReason)
        sendKeyPress(keyboard, EvdevInputEventCodes.KEY_ENTER)
        wmHelper
            .StateSyncBuilder()
            .withFreeformApp(calculatorApp)
            .withAppTransitionIdle()
            .waitForAndVerify()
    }

    @After
    fun teardown() {
        calculatorApp.exit()
        testApp.exit()
    }

    companion object {
        const val TIMEOUT = 1000L
    }
}

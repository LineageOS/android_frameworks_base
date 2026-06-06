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

package com.android.wm.shell.scenarios

import android.app.Instrumentation
import android.tools.Rotation
import android.tools.traces.parsers.WindowManagerStateHelper
import android.view.Display.DEFAULT_DISPLAY
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.SimpleAppHelper
import com.android.wm.shell.shared.desktopmode.DesktopState
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

/** Base scenario test for asserting home visibility behind desktop. */
@Ignore("Test Base Class")
abstract class DesktopVisibleHome : TestScenarioBase(Rotation.ROTATION_0) {

    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val device = UiDevice.getInstance(instrumentation)

    private val app = DesktopModeAppHelper(SimpleAppHelper(instrumentation))

    @Before
    fun setup() {
        val desktopState = DesktopState.fromContext(instrumentation.context)
        Assume.assumeTrue(
            "Skipped because device does not support desktop or flag isn't active",
            desktopState.shouldShowHomeBehindDesktop(DEFAULT_DISPLAY),
        )

        // Ensure home screen is visible initially
        device.pressHome()
        wmHelper.StateSyncBuilder().withHomeActivityVisible(DEFAULT_DISPLAY).waitForAndVerify()
    }

    @After
    fun teardown() {
        app.exit(wmHelper)
    }

    @Test
    fun testHomeStaysVisibleBehindFreeformWindow() {
        // Launch the app in desktop/freeform mode
        app.enterDesktopMode(wmHelper, device)

        // Assert home screen stack is preserved underneath the overlaying desktop frame
        val isHomeVisible = wmHelper.currentState.wmState.isHomeActivityVisible(DEFAULT_DISPLAY)
        assertTrue(
            "Launcher Home stack must remain visibly alive beneath freeform layout bounds",
            isHomeVisible,
        )
    }
}

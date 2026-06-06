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
import android.platform.test.annotations.RequiresFlagsDisabled
import android.tools.Rotation
import android.tools.traces.ConditionsFactory
import android.tools.traces.parsers.WindowManagerStateHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.ImmersiveAppHelper
import com.android.window.flags.Flags
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

@Ignore("Test Base Class")
@RequiresFlagsDisabled(Flags.FLAG_DISABLE_DESKTOP_WINDOWING_FULL_IMMERSIVE)
abstract class EnterImmersiveViaHeaderMenu(val rotation: Rotation = Rotation.ROTATION_0) :
    TestScenarioBase(rotation) {

    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val device = UiDevice.getInstance(instrumentation)
    private val immersiveAppHelper = ImmersiveAppHelper(instrumentation)
    val immersiveApp = DesktopModeAppHelper(immersiveAppHelper)

    @Before
    fun setup() {
        immersiveAppHelper.launchViaIntent(wmHelper)
        immersiveApp.enterDesktopMode(wmHelper, device, isImmersiveApp = true)
    }

    @Test
    open fun enterImmersiveViaHeaderMenu() {
        immersiveApp.enterImmersiveMode(wmHelper, device)
        assertTrue(
            "System bar should not be visible when entering immersive mode.",
            wmHelper
                .StateSyncBuilder()
                .withAppTransitionIdle()
                .add(ConditionsFactory.isStatusBarVisible().negate())
                .add(ConditionsFactory.isNavOrTaskBarVisible().negate())
                .waitFor(),
        )
    }

    @After
    fun teardown() {
        immersiveApp.exit(wmHelper)
    }
}

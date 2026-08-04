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

import android.app.ActivityOptions
import android.app.Instrumentation
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.tools.NavBar
import android.tools.Rotation
import android.tools.traces.parsers.WindowManagerStateHelper
import android.view.Display
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.launcher3.tapl.LauncherInstrumentation
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.MailAppHelper
import com.android.server.wm.flicker.helpers.SimpleAppHelper
import com.android.window.flags.Flags
import com.android.wm.shell.Utils
import org.junit.After
import org.junit.Assume
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test

/**
 * Base scenario test for switch between desktop app and full screen app, triggered via quick
 * switch.
 */
@Ignore("Base Test Class")
abstract class SwitchBetweenDesktopAndFullScreenViaQuickSwitch(
    val navigationMode: NavBar = NavBar.MODE_GESTURAL,
    val rotation: Rotation = Rotation.ROTATION_0,
) : TestScenarioBase(rotation) {
    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val tapl = LauncherInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val device = UiDevice.getInstance(instrumentation)
    val testApp = DesktopModeAppHelper(SimpleAppHelper(instrumentation))
    val mailApp = DesktopModeAppHelper(MailAppHelper(instrumentation))

    @Rule @JvmField val testSetup = Utils.testSetupRule(navigationMode, rotation)

    @Before
    fun setup() {
        Assume.assumeTrue(
            Flags.enableFullscreenWindowControls() &&
                Utils.isInDesktopFirstMode(wmHelper, Display.DEFAULT_DISPLAY)
        )

        // Set up apps
        mailApp.launchViaIntent(
            wmHelper,
            options =
                ActivityOptions.makeBasic().apply {
                    launchWindowingMode = WINDOWING_MODE_FULLSCREEN
                },
        )

        testApp.launchViaIntent(
            wmHelper,
            options =
                ActivityOptions.makeBasic().apply { launchWindowingMode = WINDOWING_MODE_FREEFORM },
        )
    }

    @Test
    open fun triggerViaQuickSwitch() {
        tapl.getLaunchedAppState().quickSwitchToPreviousApp()
        wmHelper.StateSyncBuilder().withFullScreenApp(mailApp).waitForAndVerify()
    }

    @After
    fun teardown() {
        testApp.exit()
    }
}

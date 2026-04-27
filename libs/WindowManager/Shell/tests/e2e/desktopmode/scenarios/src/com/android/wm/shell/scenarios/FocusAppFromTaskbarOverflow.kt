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
import android.tools.device.apphelpers.BrowserAppHelper
import android.tools.device.apphelpers.CalculatorAppHelper
import android.tools.device.apphelpers.ClockAppHelper
import android.tools.device.apphelpers.MessagingAppHelper
import android.tools.traces.parsers.WindowManagerStateHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.launcher3.tapl.LauncherInstrumentation
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.SimpleAppHelper
import org.junit.After
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

@Ignore("Test Base Class")
abstract class FocusAppFromTaskbarOverflow(val rotation: Rotation = Rotation.ROTATION_0) :
    TestScenarioBase() {

    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val tapl = LauncherInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val device = UiDevice.getInstance(instrumentation)
    private val browserAppHelper = BrowserAppHelper(instrumentation)
    private val browserApp = DesktopModeAppHelper(browserAppHelper)

    // Keep this to a max of 4 apps as there's a limit to number of open apps, which will get
    // minimized once more are opened, and might alter the tasks recency ordering. All these 4 apps
    // would be put inside overflow group
    private val firstApp = DesktopModeAppHelper(CalculatorAppHelper(instrumentation))
    private val secondApp = DesktopModeAppHelper(ClockAppHelper())
    private val thirdApp = DesktopModeAppHelper(SimpleAppHelper(instrumentation))
    private val fourthApp = DesktopModeAppHelper(MessagingAppHelper(instrumentation))

    @Before
    fun setup() {
        browserAppHelper.launchViaIntent(wmHelper)
        browserAppHelper.closePopupsIfNeeded(device)
        browserApp.enterDesktopMode(wmHelper, device)
        tapl.launcherProcessInfo.showTaskbarIfHidden()

        // Sets limit to exactly the number of default pinned app icons + 3.
        // 3 refers to: All-apps icon + divider + icon to show overflow tasks.
        // This ensures existing pinned apps are kept and all apps launched will be grouped inside
        // taskbar_overflow_view.
        val currentCount = tapl.launchedAppState.taskbar.iconNames.size
        tapl.launcherProcessInfo.limitMaxNumberOfTaskbarIcons(currentCount + 3)

        firstApp.launchViaIntent(wmHelper)
        secondApp.launchViaIntent(wmHelper)
        thirdApp.launchViaIntent(wmHelper)
        fourthApp.launchViaIntent(wmHelper)
    }

    @Test
    open fun focusAppFromTaskbarOverflow() {
        tapl.launchedAppState.taskbar.launchTaskFromTaskbarOverflowByRecencyIndex(0)
        tapl.launchedAppState.assertAppInDesktop(firstApp.packageName)
    }

    @After
    fun teardown() {
        browserApp.exit(wmHelper)
        firstApp.exit(wmHelper)
        secondApp.exit(wmHelper)
        thirdApp.exit(wmHelper)
        fourthApp.exit(wmHelper)

        tapl.launcherProcessInfo.limitMaxNumberOfTaskbarIcons(-1)
    }
}

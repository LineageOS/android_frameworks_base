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
import android.tools.device.apphelpers.CalculatorAppHelper
import android.tools.traces.parsers.WindowManagerStateHelper
import android.view.KeyEvent.KEYCODE_META_RIGHT
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.launcher3.tapl.LauncherInstrumentation
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.KeyEventHelper
import com.android.server.wm.flicker.helpers.SimpleAppHelper
import com.android.wm.shell.flicker.utils.SplitScreenUtils
import org.junit.After
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

@Ignore("Test Base Class")
abstract class SplitScreenTestBase(private val rotation: Rotation = Rotation.ROTATION_0) :
    TestScenarioBase(rotation) {

    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val tapl = LauncherInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val device = UiDevice.getInstance(instrumentation)
    private val keyEventHelper = KeyEventHelper(instrumentation)
    val leftTestApp = DesktopModeAppHelper(SimpleAppHelper(instrumentation))
    val rightTestApp = CalculatorAppHelper(instrumentation)

    @Before
    fun setup() {
        leftTestApp.enterDesktopMode(wmHelper, device)
    }

    @Test
    open fun enterSplitFromCaptionBarButtonTest() {
        enterSplitFromCaptionBarButton()
    }

    @Test
    open fun splitScreenResizeTwoAppsTest() {
        enterSplitFromCaptionBarButton()
        resizeBothApps()
    }

    @Test
    open fun splitScreenAppsPersistAfterOverviewTest() {
        enterSplitFromCaptionBarButton()
        showOverview()
        returnToSplitScreen()
    }

    @Test
    open fun splitScreenDividerShownThenHiddenAfterRemovingAppTest() {
        enterSplitFromCaptionBarButton()
        removeSplitApp(removeLeft = true)
    }

    fun enterSplitFromCaptionBarButton() {
        leftTestApp.exitDesktopModeToSplitScreenWithDesktopLayoutMenu(wmHelper, device)
        keyEventHelper.press(KEYCODE_META_RIGHT)
        tapl.allApps.getAppIcon(rightTestApp.appName).launchIntoSplitScreen()
        SplitScreenUtils.waitForSplitComplete(wmHelper, leftTestApp, rightTestApp)
    }

    fun resizeBothApps() {
        SplitScreenUtils.dragDividerToResizeAndWait(device, wmHelper)
    }

    fun showOverview() {
        tapl.getLaunchedAppState().switchToOverview()
    }

    fun returnToSplitScreen() {
        tapl.overview.currentTask.open()
        SplitScreenUtils.waitForSplitComplete(wmHelper, leftTestApp, rightTestApp)
    }

    fun removeSplitApp(removeLeft: Boolean) {
        if (removeLeft) leftTestApp.exit() else rightTestApp.exit()
    }

    @After
    fun teardown() {
        leftTestApp.exit()
        rightTestApp.exit()
    }
}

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

import android.app.ActivityOptions
import android.app.Instrumentation
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.tools.Rotation
import android.tools.traces.parsers.WindowManagerStateHelper
import android.view.KeyEvent.KEYCODE_META_RIGHT
import androidx.test.platform.app.InstrumentationRegistry
import com.android.launcher3.tapl.LauncherInstrumentation
import com.android.server.wm.flicker.helpers.KeyEventHelper
import com.android.wm.shell.flicker.utils.SplitScreenUtils
import org.junit.After
import org.junit.Ignore
import org.junit.Test

/**
 * Test class for testing split screen entry points and second-app selection in desktop mode.
 *
 * This test suite covers:
 * - Invoking split screen from the Overview task actions menu on a fullscreen app.
 * - Selecting a running fullscreen task from Overview as the second split app.
 * - Selecting the second split app directly from Taskbar app icons.
 */
@Ignore("Test Base Class")
abstract class SplitScreenDesktopEntryTestBase(
    private val rotation: Rotation = Rotation.ROTATION_0
) : TestScenarioBase(rotation) {

    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val tapl = LauncherInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val keyEventHelper = KeyEventHelper(instrumentation)
    private val primaryApp = SplitScreenUtils.getPrimary(instrumentation)
    private val secondaryApp = SplitScreenUtils.getSecondary(instrumentation)

    @Test
    open fun enterSplitFromOverviewActionMenuTest() {
        enterSplitFromOverviewActionMenu()
    }

    @Test
    open fun selectFullscreenAppFromOverviewForSplitTest() {
        selectFullscreenAppFromOverviewForSplit()
    }

    @Test
    open fun selectSecondAppFromTaskbarTest() {
        selectSecondAppFromTaskbar()
    }

    private fun enterSplitFromOverviewActionMenu() {
        // Launch primary app in fullscreen so its Overview task menu displays the Split option
        primaryApp.launchViaIntent(
            wmHelper,
            options =
                ActivityOptions.makeBasic().apply {
                    launchWindowingMode = WINDOWING_MODE_FULLSCREEN
                },
        )
        val overview = tapl.launchedAppState.switchToOverview()
        overview.currentTask.tapMenu().tapSplitMenuItem()
        selectSecondAppFromAllApps()
    }

    private fun selectFullscreenAppFromOverviewForSplit() {
        // Launch both apps directly in fullscreen
        primaryApp.launchViaIntent(
            wmHelper,
            options =
                ActivityOptions.makeBasic().apply {
                    launchWindowingMode = WINDOWING_MODE_FULLSCREEN
                },
        )
        secondaryApp.launchViaIntent(
            wmHelper,
            options =
                ActivityOptions.makeBasic().apply {
                    launchWindowingMode = WINDOWING_MODE_FULLSCREEN
                },
        )

        // Enter split select from secondary app's Overview task menu, then tap primary app
        // thumbnail
        val splitSelect =
            tapl.launchedAppState.switchToOverview().currentTask.tapMenu().tapSplitMenuItem()
        splitSelect.currentTask.open()
        SplitScreenUtils.waitForSplitComplete(wmHelper, primaryApp, secondaryApp)
    }

    private fun selectSecondAppFromTaskbar() {
        primaryApp.launchViaIntent(
            wmHelper,
            options =
                ActivityOptions.makeBasic().apply {
                    launchWindowingMode = WINDOWING_MODE_FULLSCREEN
                },
        )
        val splitSelect =
            tapl.launchedAppState.switchToOverview().currentTask.tapMenu().tapSplitMenuItem()
        val taskbar = checkNotNull(splitSelect.taskbar) { "Taskbar not found in split select" }
        val targetAppName = taskbar.iconNames.first { it != primaryApp.appName }
        taskbar.getAppIcon(targetAppName).launchIntoSplitScreen()
        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle()
            .withWindowSurfaceAppeared(primaryApp)
            .withSplitDividerVisible()
            .waitForAndVerify()
    }

    private fun selectSecondAppFromAllApps() {
        keyEventHelper.press(KEYCODE_META_RIGHT)
        tapl.allApps.getAppIcon(secondaryApp.appName).launchIntoSplitScreen()
        SplitScreenUtils.waitForSplitComplete(wmHelper, primaryApp, secondaryApp)
    }

    @After
    open fun teardown() {
        primaryApp.exit()
        secondaryApp.exit()
    }
}

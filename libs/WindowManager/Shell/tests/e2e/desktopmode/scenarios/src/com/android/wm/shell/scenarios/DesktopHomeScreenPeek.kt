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
import android.platform.test.annotations.RequiresFlagsEnabled
import android.tools.NavBar
import android.tools.PlatformConsts.DEFAULT_DISPLAY
import android.tools.Rotation
import android.tools.traces.ConditionsFactory
import android.tools.traces.parsers.WindowManagerStateHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.launcher3.tapl.LauncherInstrumentation
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.MailAppHelper
import com.android.window.flags.Flags
import com.android.wm.shell.shared.desktopmode.DesktopState
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

/** Base scenario test for peeking the home screen from desktop mode. */
@Ignore("Test Base Class")
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
abstract class DesktopHomeScreenPeek(
    rotation: Rotation = Rotation.ROTATION_0,
    navigationMode: NavBar = NavBar.MODE_GESTURAL,
) : TestScenarioBase(rotation, navigationMode) {

    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val tapl = LauncherInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val device = UiDevice.getInstance(instrumentation)
    private val mailApp = MailAppHelper(instrumentation)
    val testApp = DesktopModeAppHelper(mailApp)

    @Before
    fun setup() {
        assumeTrue(DesktopState.fromContext(instrumentation.context).canEnterDesktopMode)
        testApp.enterDesktopMode(wmHelper, device)
        testApp.openTasks(wmHelper, numTasks = 3)
    }

    @Test
    fun desktopHomeScreenPeek() {
        peekHomeScreen(wmHelper, device, instrumentation, mailApp, testApp)
    }

    @After
    fun teardown() {
        unpeekHomeScreen(wmHelper, device, instrumentation, mailApp, testApp)
        testApp.exit()
    }

    /**
     * Peeks the desktop task by translating it to the edge of the screen.
     *
     * Verifies the tasks are translated, and if required the home activity visibility.
     */
    protected fun peekHomeScreen(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        instrumentation: Instrumentation,
        mailApp: MailAppHelper,
        testApp: DesktopModeAppHelper,
    ) {
        device.waitForIdle()
        instrumentation.uiAutomation.executeShellCommand("wm shell desktopmode peek")
        val desktopState = DesktopState.fromContext(instrumentation.context)
        wmHelper
            .StateSyncBuilder()
            .withFreeformApp(mailApp.componentMatcher)
            .withAppTransitionIdle()
            .withLayerVisible(testApp)
            .withHomeActivityVisible()
            .add("App windows are peeked to the side") { dump ->
                val tasks =
                    dump.wmState.rootTasks.filter { it.containsActivity(mailApp.componentMatcher) }
                if (tasks.isEmpty()) return@add false
                tasks.all { task ->
                    val displayRect =
                        dump.wmState.getDisplay(task.displayId)?.displayRect ?: return@all false
                    val bounds = task.bounds
                    // Check if the task mid-point is off-screen.
                    bounds.centerX() < displayRect.left || bounds.centerX() > displayRect.right
                }
            }
            .waitForAndVerify()
    }

    /**
     * Unpeeks the desktop task by returning to its original bounds on the screen.
     *
     * Verifies if required the home activity visibility.
     */
    protected fun unpeekHomeScreen(
        wmHelper: WindowManagerStateHelper,
        device: UiDevice,
        instrumentation: Instrumentation,
        mailApp: MailAppHelper,
        testApp: DesktopModeAppHelper,
    ) {
        device.waitForIdle()
        instrumentation.uiAutomation.executeShellCommand("wm shell desktopmode unpeek")
        val desktopState = DesktopState.fromContext(instrumentation.context)
        wmHelper
            .StateSyncBuilder()
            .withFreeformApp(mailApp.componentMatcher)
            .withAppTransitionIdle()
            .withLayerVisible(testApp)
            .add("App windows are no longer peeked") { dump ->
                val tasks =
                    dump.wmState.rootTasks.filter { it.containsActivity(mailApp.componentMatcher) }
                if (tasks.isEmpty()) return@add false
                tasks.all { task ->
                    val displayRect =
                        dump.wmState.getDisplay(task.displayId)?.displayRect ?: return@all false
                    val bounds = task.bounds
                    // Check if the task mid-point is back on-screen.
                    bounds.centerX() >= displayRect.left && bounds.centerX() <= displayRect.right
                }
            }
            .apply {
                if (desktopState.shouldShowHomeBehindDesktop(DEFAULT_DISPLAY)) {
                    withHomeActivityVisible()
                } else {
                    add(ConditionsFactory.isHomeActivityVisible(DEFAULT_DISPLAY).negate())
                }
            }
            .waitForAndVerify()
    }
}

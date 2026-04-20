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
import android.tools.NavBar
import android.tools.PlatformConsts.DEFAULT_DISPLAY
import android.tools.Rotation
import android.tools.traces.ConditionsFactory
import android.tools.traces.parsers.WindowManagerStateHelper
import androidx.test.uiautomator.UiDevice
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.MailAppHelper
import com.android.wm.shell.shared.desktopmode.DesktopState
import org.junit.Ignore

@Ignore("Base Test Class")
abstract class DesktopHomeScreenPeekBase(
    rotation: Rotation = Rotation.ROTATION_0,
    navigationMode: NavBar = NavBar.MODE_GESTURAL,
) : TestScenarioBase(rotation, navigationMode) {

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
            .apply {
                if (desktopState.shouldShowHomeBehindDesktop) {
                    add(ConditionsFactory.isHomeActivityVisible(DEFAULT_DISPLAY).negate())
                } else {
                    withHomeActivityVisible()
                }
            }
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
                if (desktopState.shouldShowHomeBehindDesktop) {
                    withHomeActivityVisible()
                } else {
                    add(ConditionsFactory.isHomeActivityVisible(DEFAULT_DISPLAY).negate())
                }
            }
            .waitForAndVerify()
    }
}

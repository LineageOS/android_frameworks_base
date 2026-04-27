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

import android.platform.test.annotations.RequiresFlagsEnabled
import android.tools.PlatformConsts
import android.tools.traces.parsers.WindowManagerStateHelper
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import androidx.test.uiautomator.UiDevice
import com.android.launcher3.tapl.LauncherInstrumentation
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.KeyEventHelper
import com.android.server.wm.flicker.helpers.MailAppHelper
import com.android.server.wm.flicker.helpers.SimpleAppHelper
import com.android.window.flags.Flags
import com.android.wm.shell.Utils
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Base scenario test for switching desks via keyboard shortcuts. */
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
abstract class SwitchDeskViaKeyboardShortcut : TestScenarioBase() {
    private val instrumentation = getInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val device = UiDevice.getInstance(instrumentation)
    private val tapl = LauncherInstrumentation()
    private val testApp = DesktopModeAppHelper(SimpleAppHelper(instrumentation))
    private val testApp2 = DesktopModeAppHelper(MailAppHelper(instrumentation))
    private val keyEventHelper = KeyEventHelper(instrumentation)

    @Test
    open fun switchRightToEmptyDesk() {
        // Open the app in Desk 1.
        testApp.enterDesktopMode(wmHelper, device)
        // Create Desk 2, and return to Desk 1.
        Utils.switchToOverview(tapl, wmHelper)
            .createDeskViaClickAddDesktopButton()
            .getCurrentTask()
            .open()
        wmHelper.StateSyncBuilder().withFreeformApp(testApp).waitForAndVerify()

        // Switch right to Desk 2.
        keyEventHelper.press(
            KeyEvent.KEYCODE_RIGHT_BRACKET,
            KeyEvent.META_META_ON or KeyEvent.META_CTRL_ON
        )

        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle()
            .withWindowSurfaceDisappeared(testApp)
            .withActivityState(testApp, PlatformConsts.STATE_STOPPED)
            .waitForAndVerify()
    }

    @Test
    open fun switchRightToNonEmptyDesk() {
        // Open app1 in Desk 1.
        testApp.enterDesktopMode(wmHelper, device)
        // Create Desk 2, and activate it.
        Utils.switchToOverview(tapl, wmHelper)
            .createDeskViaClickAddDesktopButton()
            .apply { flingBackward() }
            .getCurrentTask()
            .open()
        // Launch app2 in Desk 2.
        testApp2.enterDesktopMode(wmHelper, device)
        // Go back to Desk 1 using overview.
        Utils.switchToOverview(tapl, wmHelper)
            .apply { flingForward() }
            .getCurrentTask()
            .open()

        // Switch right to Desk 2.
        keyEventHelper.press(
            KeyEvent.KEYCODE_RIGHT_BRACKET,
            KeyEvent.META_META_ON or KeyEvent.META_CTRL_ON
        )
        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle()
            .withFreeformApp(testApp2)
            .withWindowSurfaceDisappeared(testApp)
            .withActivityState(testApp, PlatformConsts.STATE_STOPPED)
            .waitForAndVerify()
    }

    @Test
    open fun switchLeftToEmptyDesk() {
        // Open app 1 in Desk 1.
        testApp.enterDesktopMode(wmHelper, device)
        // Create Desk 2 and Desk 3, and activate Desk 3.
        Utils.switchToOverview(tapl, wmHelper)
            .createDeskViaClickAddDesktopButton()
            .createDeskViaClickAddDesktopButton()
            .apply { flingBackward() }
            .getCurrentTask()
            .open()
       // Open app2 in Desk 3.
        testApp2.enterDesktopMode(wmHelper, device)

        // Switch left to Desk 2.
        keyEventHelper.press(
            KeyEvent.KEYCODE_LEFT_BRACKET,
            KeyEvent.META_META_ON or KeyEvent.META_CTRL_ON
        )

        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle()
            .withWindowSurfaceDisappeared(testApp)
            .withActivityState(testApp, PlatformConsts.STATE_STOPPED)
            .withWindowSurfaceDisappeared(testApp2)
            .withActivityState(testApp2, PlatformConsts.STATE_STOPPED)
            .waitForAndVerify()
    }

    @Test
    open fun switchLeftToNonEmptyDesk() {
        // Open app1 in Desk 1.
        testApp.enterDesktopMode(wmHelper, device)
        // Create Desk 2, and activate it.
        Utils.switchToOverview(tapl, wmHelper)
            .createDeskViaClickAddDesktopButton()
            .apply { flingBackward() }
            .getCurrentTask()
            .open()
        // Launch app2 in Desk 2.
        testApp2.enterDesktopMode(wmHelper, device)

        // Switch left to Desk 1.
        keyEventHelper.press(
            KeyEvent.KEYCODE_LEFT_BRACKET,
            KeyEvent.META_META_ON or KeyEvent.META_CTRL_ON
        )

        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle()
            .withFreeformApp(testApp)
            .withWindowSurfaceDisappeared(testApp2)
            .withActivityState(testApp2, PlatformConsts.STATE_STOPPED)
            .waitForAndVerify()
    }

    @After
    fun teardown() {
        testApp.exit(wmHelper)
        testApp2.exit(wmHelper)
    }
}

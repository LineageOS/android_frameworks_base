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

import android.platform.test.annotations.WithDesktopTest
import android.tools.Rotation
import android.view.Display.DEFAULT_DISPLAY
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.MailAppHelper
import com.android.window.flags.Flags
import com.android.wm.shell.Utils
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import org.junit.After
import org.junit.Assume
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

@Ignore("Test Base Class")
abstract class EnterDesktopWithDragExistingWindows
constructor(
    val rotation: Rotation = Rotation.ROTATION_0,
    isResizeable: Boolean = true,
    isLandscapeApp: Boolean = true,
) : DesktopScenarioCustomAppTestBase(isResizeable, isLandscapeApp, rotation) {

    private val mailAppHelper = MailAppHelper(instrumentation)
    private val mailAppDesktopHelper = DesktopModeAppHelper(mailAppHelper)

    private val desktopConfig = DesktopConfig.fromContext(instrumentation.context)
    private val hasTaskLimit = desktopConfig.maxTaskLimit > 0
    private val numWindows = if (hasTaskLimit) desktopConfig.maxTaskLimit - 1 else 15

    @Before
    fun setup() {
        // Entering desktop mode with drag doesn't work with the fullscreen window control
        // TODO(b/499840635): Update tests to check the new behavior
        Assume.assumeFalse(
            Utils.isInDesktopFirstMode(wmHelper, DEFAULT_DISPLAY) &&
                Flags.enableFullscreenWindowControls()
        )
        mailAppDesktopHelper.enterDesktopMode(wmHelper, device)
        mailAppDesktopHelper.openTasks(wmHelper, numTasks = numWindows)
        mailAppDesktopHelper.exitDesktopModeToFullScreenViaKeyboard(wmHelper)
    }

    @WithDesktopTest
    @Test
    open fun reenterDesktopWithDrag() {
        // By default this method uses drag to desktop
        mailAppDesktopHelper.enterDesktopMode(wmHelper, device, shouldUseDragToDesktop = true)
    }

    @After
    fun teardown() {
        mailAppDesktopHelper.exit(wmHelper)
    }
}

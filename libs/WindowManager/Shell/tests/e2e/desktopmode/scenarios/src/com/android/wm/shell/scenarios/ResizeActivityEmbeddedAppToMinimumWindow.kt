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
import android.graphics.Rect
import android.tools.Rotation
import android.tools.device.apphelpers.SettingsHelper
import android.tools.traces.parsers.WindowManagerStateHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import org.junit.After
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

/**
 * Base scenario test for resizing an activity embedding desktop app window to minimum windows by
 * dragging with the corner.
 */
@Ignore("Test Base Class")
abstract class ResizeActivityEmbeddedAppToMinimumWindow(
    val rotation: Rotation = Rotation.ROTATION_0
) : ResizeAppScenarioTestBase(rotation) {
    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val device = UiDevice.getInstance(instrumentation)
    val settingsApp = DesktopModeAppHelper(SettingsHelper(instrumentation))

    @Before
    fun setup() {
        settingsApp.enterDesktopMode(wmHelper, device)
        // Maximize app windows to see the two-pane view.
        settingsApp.toggleDesktopAppMaximizeState(wmHelper, device)
    }

    @Test
    open fun resizeAppWithCornerResize() {
        val task =
            wmHelper.currentState.wmState.getTaskForActivity(settingsApp)
                ?: error("Unable to find task for $settingsApp")
        val initialBounds =
            Rect(task.bounds.left, task.bounds.top, task.bounds.right, task.bounds.bottom)

        settingsApp.cornerResize(
            wmHelper,
            device,
            DesktopModeAppHelper.Corners.RIGHT_TOP,
            horizontalChange = -1500,
            verticalChange = 1500,
        )

        val finalTask =
            wmHelper.currentState.wmState.getTaskForActivity(settingsApp)
                ?: error("Unable to find task for $settingsApp")
        val finalBounds =
            Rect(
                finalTask.bounds.left,
                finalTask.bounds.top,
                finalTask.bounds.right,
                finalTask.bounds.bottom,
            )

        assertWindowResizedFromTopRight(
            initialBounds,
            finalBounds,
            horizontalChange = -1500,
            verticalChange = 1500,
        )
    }

    @After
    fun teardown() {
        settingsApp.exit(wmHelper)
    }
}

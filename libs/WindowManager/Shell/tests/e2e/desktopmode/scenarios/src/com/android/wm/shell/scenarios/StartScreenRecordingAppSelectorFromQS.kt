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
import android.platform.systemui_tapl.controller.QuickSettingsController
import android.platform.systemui_tapl.ui.Root
import android.tools.traces.parsers.WindowManagerStateHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.launcher3.tapl.LauncherInstrumentation
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.SimpleAppHelper
import com.android.server.wm.flicker.helpers.StartMediaProjectionAppHelper
import org.junit.After
import org.junit.Assume
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

/**
 * Test for starting screen recording from a QS Tile while in Desktop:
 * - Start Desktop Mode by moving an app to Desktop.
 * - Open the notification shade and use a QuickSettings Tile for start screen recording.
 * - Then make sure the panel for single app selection appears.
 */
@Ignore("Test Base Class")
abstract class StartScreenRecordingAppSelectorFromQS() : TestScenarioBase() {

    val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    val tapl = LauncherInstrumentation()
    val wmHelper = WindowManagerStateHelper(instrumentation)
    val device = UiDevice.getInstance(instrumentation)

    private val mediaProjectionAppHelper = StartMediaProjectionAppHelper(instrumentation)
    private val testApp = DesktopModeAppHelper(SimpleAppHelper(instrumentation))

    @Before
    fun setup() {
        // On desktop devices, the "Screen capture" QS tile and pre-capture UI are used instead of
        // the "Screen record" QS tile and dialog. Since the pre-capture UI does not support the app
        // selector dialog, skip this test when that UI is enabled.
        Assume.assumeFalse(mediaProjectionAppHelper.isComposeUI)
        QuickSettingsController.get().addAsFirstTile(SCREEN_RECORD_TILE_NAME)
        testApp.enterDesktopMode(wmHelper, device)
        openScreenRecorder()
    }

    @Test
    open fun startMediaProjection() {
        mediaProjectionAppHelper.startMediaProjectionAppSelector()
    }

    @After
    fun teardown() {
        testApp.exit()
    }

    protected fun openScreenRecorder() {
        val quickSettings = Root.get().openQuickSettings()

        val screenRecordTile = quickSettings.findComposeTile("Screen record")
        screenRecordTile.click()
    }

    companion object {
        const val SCREEN_RECORD_TILE_NAME = "screenrecord"
    }
}

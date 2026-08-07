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
import android.content.res.Configuration
import android.graphics.Rect
import android.tools.Rotation
import android.tools.traces.parsers.WindowManagerStateHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.ImeAppHelper
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

/** Base scenario test to verify that an app in desktop mode moves above the IME when triggered. */
@Ignore("Test Base Class")
abstract class AppMovesAboveIme(rotation: Rotation = Rotation.ROTATION_0) :
    TestScenarioBase(rotation = rotation) {

    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val device = UiDevice.getInstance(instrumentation)

    private val rawImeApp = ImeAppHelper(instrumentation)
    private val imeApp = DesktopModeAppHelper(rawImeApp)

    private var initialShowImeSetting: String? = null

    @Before
    fun setup() {
        assumeFalse(
            "Skipping test: Physical keyboard detected (IME may be hidden)",
            hasPhysicalKeyboard(),
        )

        initialShowImeSetting =
            device.executeShellCommand("settings get secure show_ime_with_hard_keyboard").trim()
        // Set setting to 1 (force IME shown even with physical keyboard)
        device.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1")

        imeApp.launchViaIntent(wmHelper)
    }

    private fun hasPhysicalKeyboard(): Boolean {
        val config = instrumentation.targetContext.resources.configuration
        return config.keyboard == Configuration.KEYBOARD_QWERTY
    }

    @Test
    open fun appMovesAboveImeWhenTriggered() {
        imeApp.enterDesktopMode(wmHelper, device)

        val initialBounds = wmHelper.getWindowRegion(rawImeApp).bounds
        val displayRect = getDisplayRect()
        val targetY = displayRect.bottom - initialBounds.height() - VERTICAL_OFFSET_PX
        val startX = initialBounds.centerX()
        val startY = initialBounds.top
        val dragAmount = targetY - startY
        imeApp.dragWindow(startX, startY, startX, startY + dragAmount, wmHelper, device)
        val positionedBounds = wmHelper.getWindowRegion(rawImeApp).bounds

        rawImeApp.openIME(wmHelper)

        val finalBounds = wmHelper.getWindowRegion(rawImeApp).bounds
        assertThat(finalBounds).isNotEqualTo(positionedBounds)
        assertThat(finalBounds.top).isLessThan(positionedBounds.top)
    }

    @After
    fun teardown() {
        initialShowImeSetting?.let {
            val valueToRestore = if (it.isEmpty()) "null" else it
            device.executeShellCommand(
                "settings put secure show_ime_with_hard_keyboard $valueToRestore"
            )
        }
        imeApp.exit()
    }

    private fun getDisplayRect(): Rect =
        wmHelper.currentState.wmState.getDefaultDisplay()?.displayRect
            ?: throw IllegalStateException("Default display is null")

    companion object {
        /**
         * Vertical offset in pixels to ensure the app window is positioned slightly above the very
         * bottom of the screen before triggering IME.
         */
        private const val VERTICAL_OFFSET_PX = 50
    }
}

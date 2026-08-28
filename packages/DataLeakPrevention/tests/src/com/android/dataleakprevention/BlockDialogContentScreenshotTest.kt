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

package com.android.dataleakprevention

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters
import platform.test.screenshot.DeviceEmulationSpec
import platform.test.screenshot.Displays
import platform.test.screenshot.ScreenshotTestRule
import platform.test.screenshot.getEmulatedDevicePathConfig
import platform.test.screenshot.matchers.MSSIMMatcher
import platform.test.screenshot.utils.compose.ComposeScreenshotTestRule

/**
 * Screenshot tests for the [BlockDialogContent] composable.
 *
 * How to Run the Tests:
 * 1. Build the test target: m DataLeakPreventionAppTests
 *
 * 2. Run the tests via atest (must be run on an active user userdebug/eng build): atest
 *    DataLeakPreventionAppTests:com.android.dataleakprevention.BlockDialogContentScreenshotTest
 *
 * How to Update Golden Images (Baselines): When adding new tests or if layout styles change, you
 * can update the checked-in goldens in one step:
 * frameworks/base/packages/DataLeakPrevention/tests/update-goldens.sh
 */
@RunWith(ParameterizedAndroidJunit4::class)
@HiltAndroidTest
class BlockDialogContentScreenshotTest(private val emulationSpec: DeviceEmulationSpec) {

    @get:Rule(order = 0) val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1) val screenshotUpdateRule = ScreenshotUpdateRule(emulationSpec)

    @get:Rule(order = 2)
    val screenshotRule =
        ComposeScreenshotTestRule(
            emulationSpec = emulationSpec,
            screenshotRule =
                ScreenshotTestRule(
                    DataLeakPreventionGoldenPathManager(getEmulatedDevicePathConfig(emulationSpec))
                ),
            useV2ComposeTestRule = false,
            customMatcher = MSSIMMatcher(0.98), // Tolerates ~2% subpixel anti-aliasing differences
        )

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @Test
    fun blockDialogContent_allFields_top() {
        screenshotTest(
            goldenIdentifier = "blockDialogContent_allFields_top",
            title = "A " + "really ".repeat(10) + "long title",
            mainContent = "A " + "really ".repeat(100) + "long main content",
            adminMessage = "A " + "really ".repeat(160) + "long admin message",
        )
    }

    @Test
    fun blockDialogContent_allFields_bottom() {
        screenshotTest(
            goldenIdentifier = "blockDialogContent_allFields_bottom",
            title = "A " + "really ".repeat(10) + "long title",
            mainContent = "A " + "really ".repeat(100) + "long main content",
            adminMessage = "A " + "really ".repeat(160) + "long admin message",
            scrollToBottom = true,
        )
    }

    @Test
    fun blockDialogContent_noAdminMessage() {
        screenshotTest(goldenIdentifier = "blockDialogContent_noAdminMessage")
    }

    private fun screenshotTest(
        goldenIdentifier: String,
        title: String = "Work transfer blocked",
        mainContent: String =
            "Sharing files from your work profile to personal apps is not allowed by corporate policy.",
        adminMessage: String? = null,
        scrollToBottom: Boolean = false,
    ) {
        // Target the dialog node itself using the isDialog semantics matcher
        val viewFinder = { screenshotRule.composeRule.onNode(isDialog()) }

        val beforeScreenshot = {
            if (scrollToBottom) {
                screenshotRule.composeRule.onNode(hasScrollAction()).performTouchInput { swipeUp() }
            }
        }

        // Pass all parameters explicitly to avoid synthetic $default method mismatches at runtime
        screenshotRule.screenshotTest(
            goldenIdentifier = goldenIdentifier,
            clearFocus = false,
            beforeScreenshot = beforeScreenshot,
            setupActivity = {},
            viewFinder = viewFinder,
            captureNodeOnly = true,
            content = {
                DataLeakPreventionTheme(
                    darkTheme = emulationSpec.isDarkTheme,
                    dynamicColor = false,
                ) {
                    BlockDialogContent(
                        title = title,
                        mainContent = mainContent,
                        adminMessage = adminMessage,
                        modifier = Modifier.heightIn(max = 600.dp),
                        onDismiss = {},
                    )
                }
            },
        )
    }

    private companion object {
        /**
         * Device emulation specs for desktop and phone.
         *
         * It creates both light and dark theme screenshots, as well as landscape and portrait
         * screenshots.
         *
         * @see platform.test.screenshot.DefaultDeviceEmulationSpec
         */
        @Parameters(name = "{0}")
        @JvmStatic
        fun getDeviceEmulationSpecs() =
            DeviceEmulationSpec.forDisplays(Displays.Phone, Displays.Desktop)
    }
}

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

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.screenshot.DeviceEmulationSpec
import platform.test.screenshot.Displays
import platform.test.screenshot.getEmulatedDevicePathConfig
import platform.test.screenshot.utils.compose.ComposeScreenshotTestRule

/**
 * Screenshot tests for the [BlockDialogContent] composable.
 *
 * How to Run the Tests:
 * 1. Build the test target:
 *    m DataLeakPreventionAppTests
 *
 * 2. Run the tests via atest (must be run on an active user userdebug/eng build):
 *    atest DataLeakPreventionAppTests:com.android.dataleakprevention.BlockDialogContentScreenshotTest
 *
 * How to Update Golden Images (Baselines):
 * When adding new tests or if layout styles change, you can update the checked-in goldens:
 * 1. Run the tests. They will generate "actual" images in the test sandbox directory on the device:
 *    atest DataLeakPreventionAppTests
 *
 * 2. Pull the generated actual images from the device directly into the assets folder:
 *    adb pull /data/user/10/com.android.dataleakprevention.tests/files/dataleakprevention_screenshots/<hash>_actual_phone_light_portrait_blockDialogContent_allFields_lightTheme.png \
 *        frameworks/base/packages/DataLeakPrevention/tests/assets/phone/light_portrait_blockDialogContent_allFields_lightTheme.png
 *
 * 3. Re-run atest to verify that tests are now passing with the newly generated goldens!
 */
@RunWith(AndroidJUnit4::class)
class BlockDialogContentScreenshotTest {

    private val emulationSpec = DeviceEmulationSpec(
        display = Displays.Phone,
        isDarkTheme = false,
        isLandscape = false
    )

    @get:Rule
    val screenshotRule = ComposeScreenshotTestRule(
        emulationSpec,
        DataLeakPreventionGoldenPathManager(getEmulatedDevicePathConfig(emulationSpec))
    )

    @Test
    fun blockDialogContent_allFields_lightTheme() {
        screenshotTest(
            goldenIdentifier = "blockDialogContent_allFields_lightTheme",
            darkTheme = false,
            title = "A " + "really ".repeat(10) + "long title",
            adminMessage = "Please contact IT support at ext 5555 or visit go/dlp-help for policy details."
        )
    }

    @Test
    fun blockDialogContent_allFields_darkTheme() {
        screenshotTest(
            goldenIdentifier = "blockDialogContent_allFields_darkTheme",
            darkTheme = true,
            mainContent = "A " + "really ".repeat(100) + "long main content",
            adminMessage = "A " + "really ".repeat(160) + "long admin message",
            scrollToBottom = true
        )
    }

    @Test
    fun blockDialogContent_noAdminMessage_lightTheme() {
        screenshotTest(
            goldenIdentifier = "blockDialogContent_noAdminMessage_lightTheme",
            darkTheme = false,
        )
    }

    @Test
    fun blockDialogContent_noAdminMessage_darkTheme() {
        screenshotTest(
            goldenIdentifier = "blockDialogContent_noAdminMessage_darkTheme",
            darkTheme = true,
        )
    }

    private fun screenshotTest(
        goldenIdentifier: String,
        darkTheme: Boolean,
        title: String = "Work transfer blocked",
        mainContent: String =
            "Sharing files from your work profile to personal apps is not allowed by corporate policy.",
        adminMessage: String? = null,
        scrollToBottom: Boolean = false
    ) {
        // Target the dialog node itself using the isDialog semantics matcher
        val viewFinder = {
            screenshotRule.composeRule.onNode(isDialog())
        }

        val beforeScreenshot = {
            if (scrollToBottom) {
                screenshotRule.composeRule.onNode(hasScrollAction()).performTouchInput {
                    swipeUp()
                }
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
                    darkTheme = darkTheme,
                    dynamicColor = false
                ) {
                    BlockDialogContent(
                        title = title,
                        mainContent = mainContent,
                        adminMessage = adminMessage,
                        onDismiss = {}
                    )
                }
            }
        )
    }
}

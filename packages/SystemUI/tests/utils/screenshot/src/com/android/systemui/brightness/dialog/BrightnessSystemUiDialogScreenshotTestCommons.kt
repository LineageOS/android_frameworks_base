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

package com.android.systemui.brightness.dialog

import android.content.applicationContext
import android.view.windowManager
import com.android.systemui.accessibility.data.repository.accessibilityRepository
import com.android.systemui.brightness.data.model.LinearBrightness
import com.android.systemui.brightness.data.repository.fakeScreenBrightnessRepository
import com.android.systemui.brightness.dialog.ui.brightnessSystemUiDialogFactory
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testScope
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import platform.test.screenshot.utils.compose.ComposeScreenshotTestRule

/** Timeout for the data and domain logic to be ready for the screenshot */
private val initializationTimeout = 5.seconds

/** Timeout of each test. */
private val testTimeout = 20.seconds

object BrightnessSystemUiDialogScreenshotTestCommons {

    private fun Kosmos.setupTestDefaults() {
        accessibilityRepository.setRecommendedTimeout(10.seconds)
        fakeScreenBrightnessRepository.setMinMaxBrightness(
            LinearBrightness(0f),
            LinearBrightness(1f),
        )
        fakeScreenBrightnessRepository.setBrightness(LinearBrightness(0.5f))
    }

    fun Kosmos.screenshotState(
        screenshotRule: ComposeScreenshotTestRule,
        identifier: String,
        triggeredByBrightnessKey: Boolean = false,
        triggerWindowToken: android.os.IBinder? = null,
        isExpandedAudioTileDetailsEnabled: Boolean = false,
        prepareState: suspend Kosmos.() -> Unit = {},
        onDialogCreated: Kosmos.() -> Unit = {},
    ): TestResult =
        testScope.runTest(testTimeout) {
            screenshotRule.dialogScreenshotTest(
                goldenIdentifier = identifier,
                frameLimit = 500,
                shouldWaitForTheDialog = { false },
                waitForIdle = { onDialogCreated() },
            ) { activity ->
                runBlocking {
                    withTimeout(initializationTimeout) {
                        applicationContext = activity
                        windowManager = activity.windowManager
                        setupTestDefaults()
                        prepareState()
                    }
                }

                val resolvedToken =
                    if (triggerWindowToken != null) {
                        activity.window?.decorView?.windowToken
                            ?: activity.window?.attributes?.token
                    } else {
                        null
                    }

                brightnessSystemUiDialogFactory
                    .create(
                        triggeredByBrightnessKey = triggeredByBrightnessKey,
                        triggerWindowToken = resolvedToken,
                        isExpandedAudioTileDetailsEnabled = isExpandedAudioTileDetailsEnabled,
                    )
                    .createDialog()
            }
        }
}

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

import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import platform.test.screenshot.DeviceEmulationSpec

class ScreenshotUpdateRule(
    private val emulationSpec: DeviceEmulationSpec,
    private val updateScriptPath: String = DEFAULT_UPDATE_SCRIPT_PATH,
) : TestRule {

    override fun apply(base: Statement, description: Description): Statement {
        return object : Statement() {
            override fun evaluate() {
                try {
                    base.evaluate()
                } catch (e: AssertionError) {
                    val message = e.message ?: ""
                    if (
                        message.contains("Image mismatch") ||
                            message.contains("Missing golden image") ||
                            message.contains("Sizes are different")
                    ) {
                        val goldenRelPath = extractGoldenPath(message, description)
                        val errorMessage =
                            "Missing or mismatched golden: $goldenRelPath\n" +
                                "To update all goldens, run:\n" +
                                "  $updateScriptPath"

                        val shortError =
                            AssertionError("$errorMessage\n\nUnderlying error:\n${e.message}", e)
                        shortError.stackTrace = emptyArray()
                        throw shortError
                    }
                    throw e
                }
            }
        }
    }

    private fun extractGoldenPath(errorMessage: String, description: Description): String {
        val match = Regex("'([^']+\\.png)'").find(errorMessage)
        if (match != null) {
            return match.groupValues[1]
        }

        val deviceName = emulationSpec.display.name.lowercase()
        val theme = if (emulationSpec.isDarkTheme) "dark" else "light"
        val orientation = if (emulationSpec.isLandscape) "landscape" else "portrait"
        val testName = description.methodName.substringBefore('[')
        return "$deviceName/${theme}_${orientation}_$testName.png"
    }

    companion object {
        const val DEFAULT_UPDATE_SCRIPT_PATH =
            "frameworks/base/packages/DataLeakPrevention/tests/update-goldens.sh"
    }
}

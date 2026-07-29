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

package com.android.server.display.config

import android.content.res.Resources
import android.testing.TestableContext
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.internal.R
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

private const val BRIGHTENING_DEBOUNCE_INT = 4000
private const val DARKENING_DEBOUNCE_INT = 8000

private val REASON_DISPLAY_OK = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
    DisplayConfigSourceReason.REASON_NONE)

private val REASON_GLOBAL_OK = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
    DisplayConfigSourceReason.REASON_NONE)

private val REASON_IDLE_MISSING = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
    DisplayConfigSourceReason.REASON_IDLE_MISSING)

private val REASON_ALL_MISSING = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_DEFAULT,
    DisplayConfigSourceReason.REASON_DISPLAY_MISSING)

private val REASON_INTERACTIVE_MISSING_GLOBAL = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
    DisplayConfigSourceReason.REASON_DISPLAY_MISSING)

private val REASON_INTERACTIVE_AND_IDLE_MISSING_GLOBAL = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
    DisplayConfigSourceReason.REASON_DISPLAY_MISSING
            or DisplayConfigSourceReason.REASON_IDLE_MISSING)

@SmallTest
@RunWith(JUnit4::class)
class AutoBrightnessConfigDataTest {

    @get:Rule
    val mContext: TestableContext = TestableContext(
        InstrumentationRegistry.getInstrumentation().context
    )

    private val mResources: Resources
        get() = mContext.resources

    private fun setUpResources() {
        mContext.getOrCreateTestableResources().addOverride(
            R.integer.config_autoBrightnessBrighteningLightDebounce,
            BRIGHTENING_DEBOUNCE_INT)
        mContext.getOrCreateTestableResources().addOverride(
            R.integer.config_autoBrightnessDarkeningLightDebounce,
            DARKENING_DEBOUNCE_INT)
    }

    @Test
    fun loadAutoBrightnessConfigData_fromDisplayConfiguration() {
        val config = createDisplayConfiguration {
            autoBrightnessConfig(
                brighteningLightDebounce = "2000",
                darkeningLightDebounce = "3000",
                brighteningLightDebounceIdle = "4000",
                darkeningLightDebounceIdle = "5000",
                brighteningRampGamma = "1.5",
                darkeningRampGamma = "2.0"
            )
        }

        val data = AutoBrightnessConfigData.loadAutoBrightnessConfigData(config, mResources)

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = 2000L,
            brighteningReason = REASON_DISPLAY_OK,
            darkeningDebounce = 3000L,
            darkeningReason = REASON_DISPLAY_OK,
            brighteningDebounceIdle = 4000L,
            brighteningDebounceIdleReason = REASON_DISPLAY_OK,
            darkeningDebounceIdle = 5000L,
            darkeningDebounceIdleReason = REASON_DISPLAY_OK,
            brighteningGamma = 1.5f,
            brighteningGammaReason = REASON_DISPLAY_OK,
            darkeningGamma = 2.0f,
            darkeningGammaReason = REASON_DISPLAY_OK
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun loadAutoBrightnessConfigData_missingIdleDebounces() {
        val config = createDisplayConfiguration {
            autoBrightnessConfig(
                brighteningLightDebounce = "2000",
                darkeningLightDebounce = "3000"
            )
        }

        val data = AutoBrightnessConfigData.loadAutoBrightnessConfigData(config, mResources)

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = 2000L,
            brighteningReason = REASON_DISPLAY_OK,
            darkeningDebounce = 3000L,
            darkeningReason = REASON_DISPLAY_OK,
            brighteningDebounceIdle = 2000L,
            brighteningDebounceIdleReason = REASON_IDLE_MISSING,
            darkeningDebounceIdle = 3000L,
            darkeningDebounceIdleReason = REASON_IDLE_MISSING,
            brighteningGamma = Float.NaN,
            brighteningGammaReason = REASON_ALL_MISSING,
            darkeningGamma = Float.NaN,
            darkeningGammaReason = REASON_ALL_MISSING
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun loadAutoBrightnessConfigData_missingInteractiveDebounces() {
        val config = createDisplayConfiguration {
            autoBrightnessConfig()
        }

        setUpResources()

        val data = AutoBrightnessConfigData.loadAutoBrightnessConfigData(config, mResources)

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = BRIGHTENING_DEBOUNCE_INT.toLong(),
            brighteningReason = REASON_INTERACTIVE_MISSING_GLOBAL,
            darkeningDebounce = DARKENING_DEBOUNCE_INT.toLong(),
            darkeningReason = REASON_INTERACTIVE_MISSING_GLOBAL,
            brighteningDebounceIdle = BRIGHTENING_DEBOUNCE_INT.toLong(),
            brighteningDebounceIdleReason = REASON_INTERACTIVE_AND_IDLE_MISSING_GLOBAL,
            darkeningDebounceIdle = DARKENING_DEBOUNCE_INT.toLong(),
            darkeningDebounceIdleReason = REASON_INTERACTIVE_AND_IDLE_MISSING_GLOBAL,
            brighteningGamma = Float.NaN,
            brighteningGammaReason = REASON_ALL_MISSING,
            darkeningGamma = Float.NaN,
            darkeningGammaReason = REASON_ALL_MISSING
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun testLoadFromConfigXml() {
        setUpResources()

        val data = AutoBrightnessConfigData.loadFromConfigXml(mResources,
            DisplayConfigSourceReason.REASON_NONE)

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = BRIGHTENING_DEBOUNCE_INT.toLong(),
            brighteningReason = REASON_GLOBAL_OK,
            darkeningDebounce = DARKENING_DEBOUNCE_INT.toLong(),
            darkeningReason = REASON_GLOBAL_OK,
            brighteningDebounceIdle = BRIGHTENING_DEBOUNCE_INT.toLong(),
            brighteningDebounceIdleReason = REASON_GLOBAL_OK,
            darkeningDebounceIdle = DARKENING_DEBOUNCE_INT.toLong(),
            darkeningDebounceIdleReason = REASON_GLOBAL_OK,
            brighteningGamma = Float.NaN,
            brighteningGammaReason = REASON_ALL_MISSING,
            darkeningGamma = Float.NaN,
            darkeningGammaReason = REASON_ALL_MISSING
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun testLoadFromConfigXml_invalidValues_fallsBackToDefaults() {
        mContext.getOrCreateTestableResources().addOverride(
            R.integer.config_autoBrightnessBrighteningLightDebounce, -1)
        mContext.getOrCreateTestableResources().addOverride(
            R.integer.config_autoBrightnessDarkeningLightDebounce, -100)

        val data = AutoBrightnessConfigData.loadFromConfigXml(mResources,
            DisplayConfigSourceReason.REASON_DISPLAY_MISSING)

        val expectedReason = DisplayConfigSourceReason(
            DisplayConfigSourceReason.SOURCE_DEFAULT,
            DisplayConfigSourceReason.REASON_GLOBAL_INVALID
                    or DisplayConfigSourceReason.REASON_DISPLAY_MISSING)

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = -1L,
            brighteningReason = expectedReason,
            darkeningDebounce = -1L,
            darkeningReason = expectedReason,
            brighteningDebounceIdle = -1L,
            brighteningDebounceIdleReason = expectedReason,
            darkeningDebounceIdle = -1L,
            darkeningDebounceIdleReason = expectedReason,
            brighteningGamma = Float.NaN,
            brighteningGammaReason = expectedReason,
            darkeningGamma = Float.NaN,
            darkeningGammaReason = expectedReason
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun testLoadDefaultValues() {
        val data = AutoBrightnessConfigData.loadDefaultValues(
            DisplayConfigSourceReason.REASON_DISPLAY_MISSING)

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = -1L,
            brighteningReason = REASON_ALL_MISSING,
            darkeningDebounce = -1L,
            darkeningReason = REASON_ALL_MISSING,
            brighteningDebounceIdle = -1L,
            brighteningDebounceIdleReason = REASON_ALL_MISSING,
            darkeningDebounceIdle = -1L,
            darkeningDebounceIdleReason = REASON_ALL_MISSING,
            brighteningGamma = Float.NaN,
            brighteningGammaReason = REASON_ALL_MISSING,
            darkeningGamma = Float.NaN,
            darkeningGammaReason = REASON_ALL_MISSING
        )

        assertConfigEquals(data, expected)
    }

    private fun assertConfigEquals(actual: AutoBrightnessConfigData,
            expected: AutoBrightnessConfigData) {
        assertThat(actual.debounceConfig).isEqualTo(expected.debounceConfig)

        if (expected.gammasConfig.brightening.isNaN()) {
            assertThat(actual.gammasConfig.brightening).isNaN()
        } else {
            assertThat(actual.gammasConfig.brightening).isEqualTo(expected.gammasConfig.brightening)
        }

        if (expected.gammasConfig.darkening.isNaN()) {
            assertThat(actual.gammasConfig.darkening).isNaN()
        } else {
            assertThat(actual.gammasConfig.darkening).isEqualTo(expected.gammasConfig.darkening)
        }
    }

    @Test
    fun testToString_formatsAsTableCorrectly() {
        val data = createAutoBrightnessConfigData(
            brighteningDebounce = 2000L,
            brighteningReason = REASON_DISPLAY_OK,
            darkeningDebounce = 3000L,
            darkeningReason = REASON_DISPLAY_OK,
            brighteningDebounceIdle = 4000L,
            brighteningDebounceIdleReason = REASON_IDLE_MISSING,
            darkeningDebounceIdle = 5000L,
            darkeningDebounceIdleReason = REASON_IDLE_MISSING,
            brighteningGamma = 1.5f,
            brighteningGammaReason = REASON_DISPLAY_OK,
            darkeningGamma = 2.0f,
            darkeningGammaReason = REASON_DISPLAY_OK
        )

        val result = data.toString()

        val dashes = "-".repeat(100)
        val headerReason = "Source & Reasons".padEnd(100)
        val displayReason = "src:display_xml".padEnd(100)
        val idleReason = "src:display_xml, display_xml:IDLE_MISSING".padEnd(100)

        val expected = "\n" +
                "  LightDebounces:\n" +
                "  | Parameter        | Value           | " + headerReason + " |\n" +
                "  | ---------------- | --------------- | " + dashes + " |\n" +
                "  | brightening      | 2000            | " + displayReason + " |\n" +
                "  | darkening        | 3000            | " + displayReason + " |\n" +
                "  | brighteningIdle  | 4000            | " + idleReason + " |\n" +
                "  | darkeningIdle    | 5000            | " + idleReason + " |\n\n" +
                "  RampGammas:\n" +
                "  | Parameter        | Value           | " + headerReason + " |\n" +
                "  | ---------------- | --------------- | " + dashes + " |\n" +
                "  | brightening      | 1.50            | " + displayReason + " |\n" +
                "  | darkening        | 2.00            | " + displayReason + " |"

        assertThat(result).isEqualTo(expected)
    }

    @Test
    fun loadAutoBrightnessConfigData_incorrectIdleValues() {
        val config = createDisplayConfiguration {
            autoBrightnessConfig(
                brighteningLightDebounce = "2000",
                darkeningLightDebounce = "3000",
                brighteningLightDebounceIdle = "-1",
                darkeningLightDebounceIdle = "-500"
            )
        }

        val data = AutoBrightnessConfigData.loadAutoBrightnessConfigData(config, mResources)

        val expectedReason = DisplayConfigSourceReason(
            DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
            DisplayConfigSourceReason.REASON_IDLE_INVALID)

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = 2000L,
            brighteningReason = REASON_DISPLAY_OK,
            darkeningDebounce = 3000L,
            darkeningReason = REASON_DISPLAY_OK,
            brighteningDebounceIdle = 2000L,
            brighteningDebounceIdleReason = expectedReason,
            darkeningDebounceIdle = 3000L,
            darkeningDebounceIdleReason = expectedReason,
            brighteningGamma = Float.NaN,
            brighteningGammaReason = REASON_ALL_MISSING,
            darkeningGamma = Float.NaN,
            darkeningGammaReason = REASON_ALL_MISSING
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun loadAutoBrightnessConfigData_incorrectInteractiveValues() {
        val config = createDisplayConfiguration {
            autoBrightnessConfig(
                brighteningLightDebounce = "-1",
                darkeningLightDebounce = "-500"
            )
        }

        setUpResources()

        val data = AutoBrightnessConfigData.loadAutoBrightnessConfigData(config, mResources)

        val expectedReason = DisplayConfigSourceReason(
            DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
            DisplayConfigSourceReason.REASON_DISPLAY_INVALID)

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = BRIGHTENING_DEBOUNCE_INT.toLong(),
            brighteningReason = expectedReason,
            darkeningDebounce = DARKENING_DEBOUNCE_INT.toLong(),
            darkeningReason = expectedReason,
            brighteningDebounceIdle = BRIGHTENING_DEBOUNCE_INT.toLong(),
            brighteningDebounceIdleReason = DisplayConfigSourceReason(
                DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
                DisplayConfigSourceReason.REASON_DISPLAY_INVALID
                        or DisplayConfigSourceReason.REASON_IDLE_MISSING),
            darkeningDebounceIdle = DARKENING_DEBOUNCE_INT.toLong(),
            darkeningDebounceIdleReason = DisplayConfigSourceReason(
                DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
                DisplayConfigSourceReason.REASON_DISPLAY_INVALID
                        or DisplayConfigSourceReason.REASON_IDLE_MISSING),
            brighteningGamma = Float.NaN,
            brighteningGammaReason = REASON_ALL_MISSING,
            darkeningGamma = Float.NaN,
            darkeningGammaReason = REASON_ALL_MISSING
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun loadAutoBrightnessConfigData_incorrectGlobalXmlValues() {
        val config = createDisplayConfiguration {
            autoBrightnessConfig()
        }

        mContext.getOrCreateTestableResources().addOverride(
            R.integer.config_autoBrightnessBrighteningLightDebounce, -1)
        mContext.getOrCreateTestableResources().addOverride(
            R.integer.config_autoBrightnessDarkeningLightDebounce, -100)

        val data = AutoBrightnessConfigData.loadAutoBrightnessConfigData(config, mResources)

        val expectedReason = DisplayConfigSourceReason(
            DisplayConfigSourceReason.SOURCE_DEFAULT,
            DisplayConfigSourceReason.REASON_DISPLAY_MISSING
                    or DisplayConfigSourceReason.REASON_GLOBAL_INVALID)

        val expectedIdleReason = DisplayConfigSourceReason(
            DisplayConfigSourceReason.SOURCE_DEFAULT,
            DisplayConfigSourceReason.REASON_DISPLAY_MISSING
                    or DisplayConfigSourceReason.REASON_GLOBAL_INVALID
                    or DisplayConfigSourceReason.REASON_IDLE_MISSING)

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = -1L,
            brighteningReason = expectedReason,
            darkeningDebounce = -1L,
            darkeningReason = expectedReason,
            brighteningDebounceIdle = -1L,
            brighteningDebounceIdleReason = expectedIdleReason,
            darkeningDebounceIdle = -1L,
            darkeningDebounceIdleReason = expectedIdleReason,
            brighteningGamma = Float.NaN,
            brighteningGammaReason = REASON_ALL_MISSING,
            darkeningGamma = Float.NaN,
            darkeningGammaReason = REASON_ALL_MISSING
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun loadAutoBrightnessConfigData_fallingBackToDefaultBecauseEverythingElseIsMissing() {
        mContext.getOrCreateTestableResources().addOverride(
            R.integer.config_autoBrightnessBrighteningLightDebounce, -1)
        mContext.getOrCreateTestableResources().addOverride(
            R.integer.config_autoBrightnessDarkeningLightDebounce, -100)

        val data = AutoBrightnessConfigData.loadAutoBrightnessConfigData(
            null, mResources)

        val expectedReason = DisplayConfigSourceReason(
            DisplayConfigSourceReason.SOURCE_DEFAULT,
            DisplayConfigSourceReason.REASON_DISPLAY_MISSING
                    or DisplayConfigSourceReason.REASON_GLOBAL_INVALID)

        val expectedIdleReason = DisplayConfigSourceReason(
            DisplayConfigSourceReason.SOURCE_DEFAULT,
            DisplayConfigSourceReason.REASON_DISPLAY_MISSING
                    or DisplayConfigSourceReason.REASON_GLOBAL_INVALID
                    or DisplayConfigSourceReason.REASON_IDLE_MISSING)

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = -1L,
            brighteningReason = expectedReason,
            darkeningDebounce = -1L,
            darkeningReason = expectedReason,
            brighteningDebounceIdle = -1L,
            brighteningDebounceIdleReason = expectedIdleReason,
            darkeningDebounceIdle = -1L,
            darkeningDebounceIdleReason = expectedIdleReason,
            brighteningGamma = Float.NaN,
            brighteningGammaReason = REASON_ALL_MISSING,
            darkeningGamma = Float.NaN,
            darkeningGammaReason = REASON_ALL_MISSING
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun loadAutoBrightnessConfigData_withInvalidDebounceInDisplayXml_fallsBackToGlobalXml() {
        setUpResources()
        val config = createDisplayConfiguration {
            autoBrightnessConfig(
                brighteningLightDebounce = "-100",
                darkeningLightDebounce = "-200",
                brighteningLightDebounceIdle = "-300",
                darkeningLightDebounceIdle = "-400"
            )
        }

        val data = AutoBrightnessConfigData.loadAutoBrightnessConfigData(config, mResources)

        val expectedReason = DisplayConfigSourceReason(
            DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
            DisplayConfigSourceReason.REASON_DISPLAY_INVALID
        )
        val expectedIdleReason = DisplayConfigSourceReason(
            DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
            DisplayConfigSourceReason.REASON_DISPLAY_INVALID
                    or DisplayConfigSourceReason.REASON_IDLE_INVALID
        )

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = BRIGHTENING_DEBOUNCE_INT.toLong(),
            brighteningReason = expectedReason,
            darkeningDebounce = DARKENING_DEBOUNCE_INT.toLong(),
            darkeningReason = expectedReason,
            brighteningDebounceIdle = BRIGHTENING_DEBOUNCE_INT.toLong(),
            brighteningDebounceIdleReason = expectedIdleReason,
            darkeningDebounceIdle = DARKENING_DEBOUNCE_INT.toLong(),
            darkeningDebounceIdleReason = expectedIdleReason,
            brighteningGamma = Float.NaN,
            brighteningGammaReason = REASON_ALL_MISSING,
            darkeningGamma = Float.NaN,
            darkeningGammaReason = REASON_ALL_MISSING
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun loadAutoBrightnessConfigData_withInvalidDebounceInDisplayXmlAndGlobalXml_fallsBackToDefault() {
        mContext.getOrCreateTestableResources().addOverride(
            R.integer.config_autoBrightnessBrighteningLightDebounce, -1
        )
        mContext.getOrCreateTestableResources().addOverride(
            R.integer.config_autoBrightnessDarkeningLightDebounce, -10
        )
        val config = createDisplayConfiguration {
            autoBrightnessConfig(
                brighteningLightDebounce = "-100",
                darkeningLightDebounce = "-200"
            )
        }

        val data = AutoBrightnessConfigData.loadAutoBrightnessConfigData(config, mResources)

        val expectedReason = DisplayConfigSourceReason(
            DisplayConfigSourceReason.SOURCE_DEFAULT,
            DisplayConfigSourceReason.REASON_DISPLAY_INVALID
                    or DisplayConfigSourceReason.REASON_GLOBAL_INVALID
        )
        val expectedIdleReason = DisplayConfigSourceReason(
            DisplayConfigSourceReason.SOURCE_DEFAULT,
            DisplayConfigSourceReason.REASON_DISPLAY_INVALID
                    or DisplayConfigSourceReason.REASON_GLOBAL_INVALID
                    or DisplayConfigSourceReason.REASON_IDLE_MISSING
        )

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = -1L,
            brighteningReason = expectedReason,
            darkeningDebounce = -1L,
            darkeningReason = expectedReason,
            brighteningDebounceIdle = -1L,
            brighteningDebounceIdleReason = expectedIdleReason,
            darkeningDebounceIdle = -1L,
            darkeningDebounceIdleReason = expectedIdleReason,
            brighteningGamma = Float.NaN,
            brighteningGammaReason = REASON_ALL_MISSING,
            darkeningGamma = Float.NaN,
            darkeningGammaReason = REASON_ALL_MISSING
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun loadAutoBrightnessConfigData_withInvalidGammasInDisplayXml_fallsBackToDefault() {
        setUpResources()
        val config = createDisplayConfiguration {
            autoBrightnessConfig(
                brighteningRampGamma = "-0.5",
                darkeningRampGamma = "0.0"
            )
        }

        val data = AutoBrightnessConfigData.loadAutoBrightnessConfigData(config, mResources)

        val expectedGammaReason = DisplayConfigSourceReason(
            DisplayConfigSourceReason.SOURCE_DEFAULT,
            DisplayConfigSourceReason.REASON_DISPLAY_INVALID
        )

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = BRIGHTENING_DEBOUNCE_INT.toLong(),
            brighteningReason = REASON_INTERACTIVE_MISSING_GLOBAL,
            darkeningDebounce = DARKENING_DEBOUNCE_INT.toLong(),
            darkeningReason = REASON_INTERACTIVE_MISSING_GLOBAL,
            brighteningDebounceIdle = BRIGHTENING_DEBOUNCE_INT.toLong(),
            brighteningDebounceIdleReason = REASON_INTERACTIVE_AND_IDLE_MISSING_GLOBAL,
            darkeningDebounceIdle = DARKENING_DEBOUNCE_INT.toLong(),
            darkeningDebounceIdleReason = REASON_INTERACTIVE_AND_IDLE_MISSING_GLOBAL,
            brighteningGamma = Float.NaN,
            brighteningGammaReason = expectedGammaReason,
            darkeningGamma = Float.NaN,
            darkeningGammaReason = expectedGammaReason
        )

        assertConfigEquals(data, expected)
    }
}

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
            R.integer.config_autoBrightnessBrighteningLightDebounce, BRIGHTENING_DEBOUNCE_INT)
        mContext.getOrCreateTestableResources().addOverride(
            R.integer.config_autoBrightnessDarkeningLightDebounce, DARKENING_DEBOUNCE_INT)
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
            darkeningDebounce = 3000L,
            brighteningDebounceIdle = 4000L,
            darkeningDebounceIdle = 5000L,
            brighteningGamma = 1.5f,
            darkeningGamma = 2.0f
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
            darkeningDebounce = 3000L,
            brighteningDebounceIdle = 2000L,
            darkeningDebounceIdle = 3000L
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
            darkeningDebounce = DARKENING_DEBOUNCE_INT.toLong(),
            brighteningDebounceIdle = BRIGHTENING_DEBOUNCE_INT.toLong(),
            darkeningDebounceIdle = DARKENING_DEBOUNCE_INT.toLong()
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun testLoadFromConfigXml() {
        setUpResources()

        val data = AutoBrightnessConfigData.loadFromConfigXml(mResources)

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = BRIGHTENING_DEBOUNCE_INT.toLong(),
            darkeningDebounce = DARKENING_DEBOUNCE_INT.toLong(),
            brighteningDebounceIdle = BRIGHTENING_DEBOUNCE_INT.toLong(),
            darkeningDebounceIdle = DARKENING_DEBOUNCE_INT.toLong()
        )

        assertConfigEquals(data, expected)
    }

    @Test
    fun testLoadDefaultValues() {
        val data = AutoBrightnessConfigData.loadDefaultValues()

        val expected = createAutoBrightnessConfigData(
            brighteningDebounce = -1L,
            darkeningDebounce = -1L,
            brighteningDebounceIdle = -1L,
            darkeningDebounceIdle = -1L
        )

        assertConfigEquals(data, expected)
    }

    private fun assertConfigEquals(actual: AutoBrightnessConfigData, expected: AutoBrightnessConfigData) {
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
}

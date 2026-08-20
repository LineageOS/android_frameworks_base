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
import com.android.internal.display.BrightnessSynchronizer
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

private const val FAST_RAMP_RATE_INT = 180
private const val SLOW_RAMP_RATE_INT = 60
private val REASON_DISPLAY = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
    DisplayConfigSourceReason.REASON_NONE)
private val REASON_GLOBAL = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
    DisplayConfigSourceReason.REASON_NONE)
private val REASON_GLOBAL_MISSING = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
    DisplayConfigSourceReason.REASON_DISPLAY_MISSING)
private val REASON_DEFAULT_MISSING = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_DEFAULT,
    DisplayConfigSourceReason.REASON_DISPLAY_MISSING or
            DisplayConfigSourceReason.REASON_GLOBAL_MISSING)

private val REASON_GLOBAL_INVALID = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
    DisplayConfigSourceReason.REASON_DISPLAY_INVALID)
private val REASON_DEFAULT_INVALID = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_DEFAULT,
    DisplayConfigSourceReason.REASON_DISPLAY_INVALID or
            DisplayConfigSourceReason.REASON_GLOBAL_MISSING)

private val REASON_DISPLAY_IDLE_MISSING = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
    DisplayConfigSourceReason.REASON_IDLE_MISSING)
private val REASON_GLOBAL_IDLE_MISSING = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
    DisplayConfigSourceReason.REASON_DISPLAY_MISSING or
            DisplayConfigSourceReason.REASON_IDLE_MISSING)
private val REASON_DEFAULT_IDLE_MISSING = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_DEFAULT,
    DisplayConfigSourceReason.REASON_DISPLAY_MISSING
            or DisplayConfigSourceReason.REASON_GLOBAL_MISSING
            or DisplayConfigSourceReason.REASON_IDLE_MISSING)
private val REASON_DISPLAY_IDLE_INVALID = DisplayConfigSourceReason(
    DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
    DisplayConfigSourceReason.REASON_IDLE_INVALID)

@SmallTest
@RunWith(JUnit4::class)
class BrightnessAnimationConfigDataTest {

    @get:Rule
    val mContext: TestableContext = TestableContext(
        InstrumentationRegistry.getInstrumentation().context
    )

    private val mResources: Resources
        get() = mContext.resources

    private fun setUpResources() {
        mContext.getOrCreateTestableResources().addOverride(
                R.integer.config_brightness_ramp_rate_fast, FAST_RAMP_RATE_INT)
        mContext.getOrCreateTestableResources().addOverride(
                R.integer.config_brightness_ramp_rate_slow, SLOW_RAMP_RATE_INT)
    }

    @Test
    fun loadBrightnessAnimationConfigData_fromDisplayConfiguration() {
        val config = createDisplayConfiguration {
            brightnessRampConfig()
        }

        val data = BrightnessAnimationConfigData
            .loadBrightnessAnimationConfigData(config, mResources)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = 0.01f, fastIncrease = 0.02f,
            slowDecrease = 0.03f, slowIncrease = 0.04f,
            slowDecreaseIdle = 0.05f, slowIncreaseIdle = 0.06f,
            decreaseMaxMillis = 3000L, increaseMaxMillis = 2000L,
            decreaseMaxIdleMillis = 5000L, increaseMaxIdleMillis = 4000L,
            ratesNormalReason = REASON_DISPLAY, ratesIdleReason = REASON_DISPLAY,
            durationsNormalReason = REASON_DISPLAY, durationsIdleReason = REASON_DISPLAY
        )


        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadBrightnessAnimationConfigData_missingIdleConfig() {
        val config = createDisplayConfiguration {
            brightnessRampConfig(
                slowDecreaseIdle = null,
                slowIncreaseIdle = null,
                decreaseMaxIdleMillis = null,
                increaseMaxIdleMillis = null
            )
        }

        val data = BrightnessAnimationConfigData
            .loadBrightnessAnimationConfigData(config, mResources)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = 0.01f, fastIncrease = 0.02f,
            slowDecrease = 0.03f, slowIncrease = 0.04f,
            slowDecreaseIdle = 0.03f, slowIncreaseIdle = 0.04f,
            decreaseMaxMillis = 3000L, increaseMaxMillis = 2000L,
            decreaseMaxIdleMillis = 3000L, increaseMaxIdleMillis = 2000L,
            ratesNormalReason = REASON_DISPLAY, ratesIdleReason = REASON_DISPLAY_IDLE_MISSING,
            durationsNormalReason = REASON_DISPLAY, durationsIdleReason =
                REASON_DISPLAY_IDLE_MISSING
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadBrightnessAnimationConfigData_missingRates() {
        val config = createDisplayConfiguration {
            brightnessRampConfig(slowDecrease = null)
        }

        setUpResources()
        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(
            config, mResources)

        val expectedFast = BrightnessSynchronizer.brightnessIntToFloat(FAST_RAMP_RATE_INT)
        val expectedSlow = BrightnessSynchronizer.brightnessIntToFloat(SLOW_RAMP_RATE_INT)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = expectedFast, fastIncrease = expectedFast,
            slowDecrease = expectedSlow, slowIncrease = expectedSlow,
            slowDecreaseIdle = 0.05f, slowIncreaseIdle = 0.06f,
            decreaseMaxMillis = 3000L, increaseMaxMillis = 2000L,
            decreaseMaxIdleMillis = 5000L, increaseMaxIdleMillis = 4000L,
            ratesNormalReason = REASON_GLOBAL_MISSING, ratesIdleReason = REASON_DISPLAY,
            durationsNormalReason = REASON_DISPLAY, durationsIdleReason = REASON_DISPLAY
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadBrightnessAnimationConfigData_missingDurations() {
        val config = createDisplayConfiguration {
            brightnessRampConfig(
                increaseMaxMillis = "2000",
                decreaseMaxMillis = null
            )
        }

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(
            config, mResources)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = 0.01f, fastIncrease = 0.02f,
            slowDecrease = 0.03f, slowIncrease = 0.04f,
            slowDecreaseIdle = 0.05f, slowIncreaseIdle = 0.06f,
            decreaseMaxMillis = 0L, increaseMaxMillis = 0L,
            decreaseMaxIdleMillis = 5000L, increaseMaxIdleMillis = 4000L,
            ratesNormalReason = REASON_DISPLAY, ratesIdleReason = REASON_DISPLAY,
            durationsNormalReason = REASON_DEFAULT_MISSING, durationsIdleReason = REASON_DISPLAY
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadBrightnessAnimationConfigData_missingIdleDurations() {
        val config = createDisplayConfiguration {
            brightnessRampConfig(
                decreaseMaxMillis = "3000",
                increaseMaxMillis = "2000",
                increaseMaxIdleMillis = "4000",
                decreaseMaxIdleMillis = null
            )
        }

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(
            config, mResources)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = 0.01f, fastIncrease = 0.02f,
            slowDecrease = 0.03f, slowIncrease = 0.04f,
            slowDecreaseIdle = 0.05f, slowIncreaseIdle = 0.06f,
            decreaseMaxMillis = 3000L, increaseMaxMillis = 2000L,
            decreaseMaxIdleMillis = 3000L, increaseMaxIdleMillis = 2000L,
            ratesNormalReason = REASON_DISPLAY, ratesIdleReason = REASON_DISPLAY,
            durationsNormalReason = REASON_DISPLAY, durationsIdleReason =
                REASON_DISPLAY_IDLE_MISSING
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadBrightnessAnimationConfigData_missingDisplayConfiguration() {
        val config = createDisplayConfiguration()

        setUpResources()

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(config,
            mResources)

        val expectedFast = BrightnessSynchronizer.brightnessIntToFloat(FAST_RAMP_RATE_INT)
        val expectedSlow = BrightnessSynchronizer.brightnessIntToFloat(SLOW_RAMP_RATE_INT)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = expectedFast, fastIncrease = expectedFast,
            slowDecrease = expectedSlow, slowIncrease = expectedSlow,
            slowDecreaseIdle = expectedSlow, slowIncreaseIdle = expectedSlow,
            decreaseMaxMillis = 0L, increaseMaxMillis = 0L,
            decreaseMaxIdleMillis = 0L, increaseMaxIdleMillis = 0L,
            ratesNormalReason = REASON_GLOBAL_MISSING, ratesIdleReason = REASON_GLOBAL_IDLE_MISSING,
            durationsNormalReason = REASON_DEFAULT_MISSING, durationsIdleReason =
                REASON_DEFAULT_IDLE_MISSING
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadBrightnessAnimationConfigData_nullConfig() {
        setUpResources()

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(
            null, mResources)

        val expectedFast = BrightnessSynchronizer.brightnessIntToFloat(FAST_RAMP_RATE_INT)
        val expectedSlow = BrightnessSynchronizer.brightnessIntToFloat(SLOW_RAMP_RATE_INT)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = expectedFast, fastIncrease = expectedFast,
            slowDecrease = expectedSlow, slowIncrease = expectedSlow,
            slowDecreaseIdle = expectedSlow, slowIncreaseIdle = expectedSlow,
            decreaseMaxMillis = 0L, increaseMaxMillis = 0L,
            decreaseMaxIdleMillis = 0L, increaseMaxIdleMillis = 0L,
            ratesNormalReason = REASON_GLOBAL_MISSING, ratesIdleReason = REASON_GLOBAL_IDLE_MISSING,
            durationsNormalReason = REASON_DEFAULT_MISSING, durationsIdleReason =
                REASON_DEFAULT_IDLE_MISSING
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadBrightnessAnimationConfigData_invalidRates() {
        val config = createDisplayConfiguration {
            brightnessRampConfig(fastDecrease = "-1.0")
        }

        setUpResources()

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(
            config, mResources)

        val expectedFast = BrightnessSynchronizer.brightnessIntToFloat(FAST_RAMP_RATE_INT)
        val expectedSlow = BrightnessSynchronizer.brightnessIntToFloat(SLOW_RAMP_RATE_INT)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = expectedFast, fastIncrease = expectedFast,
            slowDecrease = expectedSlow, slowIncrease = expectedSlow,
            slowDecreaseIdle = 0.05f, slowIncreaseIdle = 0.06f,
            decreaseMaxMillis = 3000L, increaseMaxMillis = 2000L,
            decreaseMaxIdleMillis = 5000L, increaseMaxIdleMillis = 4000L,
            ratesNormalReason = REASON_GLOBAL_INVALID, ratesIdleReason = REASON_DISPLAY,
            durationsNormalReason = REASON_DISPLAY, durationsIdleReason = REASON_DISPLAY
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadBrightnessAnimationConfigData_invalidIdleRates() {
        val config = createDisplayConfiguration {
            brightnessRampConfig(slowDecreaseIdle = "-1.0")
        }

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(
            config, mResources)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = 0.01f, fastIncrease = 0.02f,
            slowDecrease = 0.03f, slowIncrease = 0.04f,
            slowDecreaseIdle = 0.03f, slowIncreaseIdle = 0.04f,
            decreaseMaxMillis = 3000L, increaseMaxMillis = 2000L,
            decreaseMaxIdleMillis = 5000L, increaseMaxIdleMillis = 4000L,
            ratesNormalReason = REASON_DISPLAY, ratesIdleReason = REASON_DISPLAY_IDLE_INVALID,
            durationsNormalReason = REASON_DISPLAY, durationsIdleReason = REASON_DISPLAY
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadBrightnessAnimationConfigData_invalidDurations() {
        val config = createDisplayConfiguration {
            brightnessRampConfig(increaseMaxMillis = "-1")
        }

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(
            config, mResources)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = 0.01f, fastIncrease = 0.02f,
            slowDecrease = 0.03f, slowIncrease = 0.04f,
            slowDecreaseIdle = 0.05f, slowIncreaseIdle = 0.06f,
            decreaseMaxMillis = 0L, increaseMaxMillis = 0L,
            decreaseMaxIdleMillis = 5000L, increaseMaxIdleMillis = 4000L,
            ratesNormalReason = REASON_DISPLAY, ratesIdleReason = REASON_DISPLAY,
            durationsNormalReason = REASON_DEFAULT_INVALID, durationsIdleReason = REASON_DISPLAY
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadBrightnessAnimationConfigData_invalidIdleDurations() {
        val config = createDisplayConfiguration {
            brightnessRampConfig(increaseMaxIdleMillis = "-1")
        }

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(
            config, mResources)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = 0.01f, fastIncrease = 0.02f,
            slowDecrease = 0.03f, slowIncrease = 0.04f,
            slowDecreaseIdle = 0.05f, slowIncreaseIdle = 0.06f,
            decreaseMaxMillis = 3000L, increaseMaxMillis = 2000L,
            decreaseMaxIdleMillis = 3000L, increaseMaxIdleMillis = 2000L,
            ratesNormalReason = REASON_DISPLAY, ratesIdleReason = REASON_DISPLAY,
            durationsNormalReason = REASON_DISPLAY, durationsIdleReason =
                REASON_DISPLAY_IDLE_INVALID
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadFromConfigXml() {
        setUpResources()

        val fallbackFlags = DisplayConfigSourceReason.REASON_DISPLAY_MISSING
        val data = BrightnessAnimationConfigData.loadFromConfigXml(
            mResources, fallbackFlags)

        val expectedFast = BrightnessSynchronizer.brightnessIntToFloat(FAST_RAMP_RATE_INT)
        val expectedSlow = BrightnessSynchronizer.brightnessIntToFloat(SLOW_RAMP_RATE_INT)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = expectedFast, fastIncrease = expectedFast,
            slowDecrease = expectedSlow, slowIncrease = expectedSlow,
            slowDecreaseIdle = expectedSlow, slowIncreaseIdle = expectedSlow,
            decreaseMaxMillis = 0L, increaseMaxMillis = 0L,
            decreaseMaxIdleMillis = 0L, increaseMaxIdleMillis = 0L,
            ratesNormalReason = REASON_GLOBAL_MISSING, ratesIdleReason = REASON_GLOBAL_MISSING,
            durationsNormalReason = REASON_DEFAULT_MISSING, durationsIdleReason =
                REASON_DEFAULT_MISSING
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadDefaultValues() {
        val fallbackFlags = DisplayConfigSourceReason.REASON_DISPLAY_MISSING or
                DisplayConfigSourceReason.REASON_GLOBAL_MISSING
        val data = BrightnessAnimationConfigData.loadDefaultValues(fallbackFlags)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = android.os.PowerManager.BRIGHTNESS_MAX,
            fastIncrease = android.os.PowerManager.BRIGHTNESS_MAX,
            slowDecrease = android.os.PowerManager.BRIGHTNESS_MAX,
            slowIncrease = android.os.PowerManager.BRIGHTNESS_MAX,
            slowDecreaseIdle = android.os.PowerManager.BRIGHTNESS_MAX,
            slowIncreaseIdle = android.os.PowerManager.BRIGHTNESS_MAX,
            decreaseMaxMillis = 0L,
            increaseMaxMillis = 0L,
            decreaseMaxIdleMillis = 0L,
            increaseMaxIdleMillis = 0L,
            ratesNormalReason = REASON_DEFAULT_MISSING, ratesIdleReason = REASON_DEFAULT_MISSING,
            durationsNormalReason = REASON_DEFAULT_MISSING, durationsIdleReason =
                REASON_DEFAULT_MISSING
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testToString() {
        val fallbackFlags = DisplayConfigSourceReason.REASON_DISPLAY_MISSING or
                DisplayConfigSourceReason.REASON_GLOBAL_MISSING
        val data = BrightnessAnimationConfigData.loadDefaultValues(fallbackFlags)
        val expected = "  Screen Brightness Animation Ramp Rates:\n" +
                "  | Parameter                 | Value           | Source Reason                                                                    |\n" +
                "  | ------------------------- | --------------- | -------------------------------------------------------------------------------- |\n" +
                "  | Fast Decrease             | 1.00            | src:default, display_xml:MISSING, global_xml:MISSING                             |\n" +
                "  | Fast Increase             | 1.00            | src:default, display_xml:MISSING, global_xml:MISSING                             |\n" +
                "  | Slow Decrease             | 1.00            | src:default, display_xml:MISSING, global_xml:MISSING                             |\n" +
                "  | Slow Increase             | 1.00            | src:default, display_xml:MISSING, global_xml:MISSING                             |\n" +
                "  | Slow Decrease (Idle)      | 1.00            | src:default, display_xml:MISSING, global_xml:MISSING                             |\n" +
                "  | Slow Increase (Idle)      | 1.00            | src:default, display_xml:MISSING, global_xml:MISSING                             |\n" +
                "\n" +
                "  Screen Brightness Animation Transition Durations:\n" +
                "  | Parameter                 | Value (ms)      | Source Reason                                                                    |\n" +
                "  | ------------------------- | --------------- | -------------------------------------------------------------------------------- |\n" +
                "  | Decrease Max              | 0               | src:default, display_xml:MISSING, global_xml:MISSING                             |\n" +
                "  | Increase Max              | 0               | src:default, display_xml:MISSING, global_xml:MISSING                             |\n" +
                "  | Decrease Max (Idle)       | 0               | src:default, display_xml:MISSING, global_xml:MISSING                             |\n" +
                "  | Increase Max (Idle)       | 0               | src:default, display_xml:MISSING, global_xml:MISSING                             |"

        assertThat(data.toString()).isEqualTo(expected)
    }
}

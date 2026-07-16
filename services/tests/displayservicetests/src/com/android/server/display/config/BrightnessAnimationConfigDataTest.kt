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

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(config, mResources)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = 0.01f, fastIncrease = 0.02f,
            slowDecrease = 0.03f, slowIncrease = 0.04f,
            slowDecreaseIdle = 0.05f, slowIncreaseIdle = 0.06f,
            decreaseMaxMillis = 3000L, increaseMaxMillis = 2000L,
            decreaseMaxIdleMillis = 5000L, increaseMaxIdleMillis = 4000L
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

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(config, mResources)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = 0.01f, fastIncrease = 0.02f,
            slowDecrease = 0.03f, slowIncrease = 0.04f,
            slowDecreaseIdle = 0.03f, slowIncreaseIdle = 0.04f,
            decreaseMaxMillis = 3000L, increaseMaxMillis = 2000L,
            decreaseMaxIdleMillis = 3000L, increaseMaxIdleMillis = 2000L
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadBrightnessAnimationConfigData_missingRates() {
        val config = createDisplayConfiguration {
            brightnessRampConfig(slowDecrease = null)
        }

        setUpResources()

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(config, mResources)

        val expectedFast = BrightnessSynchronizer.brightnessIntToFloat(FAST_RAMP_RATE_INT)
        val expectedSlow = BrightnessSynchronizer.brightnessIntToFloat(SLOW_RAMP_RATE_INT)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = expectedFast, fastIncrease = expectedFast,
            slowDecrease = expectedSlow, slowIncrease = expectedSlow,
            slowDecreaseIdle = 0.05f, slowIncreaseIdle = 0.06f,
            decreaseMaxMillis = 3000L, increaseMaxMillis = 2000L,
            decreaseMaxIdleMillis = 5000L, increaseMaxIdleMillis = 4000L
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

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(config, mResources)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = 0.01f, fastIncrease = 0.02f,
            slowDecrease = 0.03f, slowIncrease = 0.04f,
            slowDecreaseIdle = 0.05f, slowIncreaseIdle = 0.06f,
            decreaseMaxMillis = 0L, increaseMaxMillis = 0L,
            decreaseMaxIdleMillis = 5000L, increaseMaxIdleMillis = 4000L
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

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(config, mResources)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = 0.01f, fastIncrease = 0.02f,
            slowDecrease = 0.03f, slowIncrease = 0.04f,
            slowDecreaseIdle = 0.05f, slowIncreaseIdle = 0.06f,
            decreaseMaxMillis = 3000L, increaseMaxMillis = 2000L,
            decreaseMaxIdleMillis = 3000L, increaseMaxIdleMillis = 2000L
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadBrightnessAnimationConfigData_missingDisplayConfiguration() {
        val config = createDisplayConfiguration()

        setUpResources()

        val data = BrightnessAnimationConfigData.loadBrightnessAnimationConfigData(config, mResources)

        val expectedFast = BrightnessSynchronizer.brightnessIntToFloat(FAST_RAMP_RATE_INT)
        val expectedSlow = BrightnessSynchronizer.brightnessIntToFloat(SLOW_RAMP_RATE_INT)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = expectedFast, fastIncrease = expectedFast,
            slowDecrease = expectedSlow, slowIncrease = expectedSlow,
            slowDecreaseIdle = expectedSlow, slowIncreaseIdle = expectedSlow,
            decreaseMaxMillis = 0L, increaseMaxMillis = 0L,
            decreaseMaxIdleMillis = 0L, increaseMaxIdleMillis = 0L
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadFromConfigXml() {
        setUpResources()

        val data = BrightnessAnimationConfigData.loadFromConfigXml(mResources)

        val expectedFast = BrightnessSynchronizer.brightnessIntToFloat(FAST_RAMP_RATE_INT)
        val expectedSlow = BrightnessSynchronizer.brightnessIntToFloat(SLOW_RAMP_RATE_INT)

        val expected = createBrightnessAnimationConfigData(
            fastDecrease = expectedFast, fastIncrease = expectedFast,
            slowDecrease = expectedSlow, slowIncrease = expectedSlow,
            slowDecreaseIdle = expectedSlow, slowIncreaseIdle = expectedSlow,
            decreaseMaxMillis = 0L, increaseMaxMillis = 0L,
            decreaseMaxIdleMillis = 0L, increaseMaxIdleMillis = 0L
        )

        assertThat(data).isEqualTo(expected)
    }

    @Test
    fun testLoadDefaultValues() {
        val data = BrightnessAnimationConfigData.loadDefaultValues()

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
            increaseMaxIdleMillis = 0L
        )

        assertThat(data).isEqualTo(expected)
    }
}

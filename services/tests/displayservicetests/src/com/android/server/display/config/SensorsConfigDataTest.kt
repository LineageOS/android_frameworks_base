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
import android.os.PowerManager
import android.testing.TestableContext
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.internal.R
import com.android.internal.display.BrightnessSynchronizer
import com.android.internal.display.BrightnessUtils
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

private const val LIGHT_SENSOR_TYPE = "android.sensor.light"
private const val COLOR_SENSOR_TYPE = "android.sensor.color"
private const val DOZE_BRIGHTNESS_INT = 64

@SmallTest
@RunWith(JUnit4::class)
class SensorsConfigDataTest {

    @get:Rule
    val mContext: TestableContext = TestableContext(
        InstrumentationRegistry.getInstrumentation().context
    )

    private val mResources: Resources
        get() = mContext.resources

    private val mBacklightToBrightness: (Float) -> Float = { backlight -> backlight * 0.5f }

    private fun setUpResources() {
        mContext.getOrCreateTestableResources().addOverride(
            R.string.config_displayLightSensorType, LIGHT_SENSOR_TYPE
        )
        mContext.getOrCreateTestableResources().addOverride(
            R.string.config_displayWhiteBalanceColorTemperatureSensorName, COLOR_SENSOR_TYPE
        )
        mContext.getOrCreateTestableResources().addOverride(
            R.dimen.config_screenBrightnessDozeFloat, BrightnessUtils.INVALID_BRIGHTNESS_IN_CONFIG
        )
        mContext.getOrCreateTestableResources().addOverride(
            R.integer.config_screenBrightnessDoze, DOZE_BRIGHTNESS_INT
        )
    }

    @Test
    fun load_fromDisplayConfiguration() {
        val config = createDisplayConfiguration {
            sensorsConfigData(
                lightSensorType = "custom.light.sensor",
                lightSensorName = "Custom Light",
                screenOffSensorType = "custom.screenoff.sensor",
                screenOffSensorName = "Custom ScreenOff",
                colorSensorType = "custom.color.sensor",
                colorSensorName = "Custom Color",
                proxSensorType = "custom.prox.sensor",
                proxSensorName = "Custom Prox",
                tempSensorType = "DISPLAY",
                tempSensorName = "Custom Temp",
                screenOffLux = listOf("10", "50", "100"),
                dozeBrightnessValues = listOf("0.2", "-1", "0.8"),
                defaultDozeBrightness = "0.4"
            )
        }

        val data = SensorsConfigData.load(
            config, mResources, mBacklightToBrightness
        )

        val expected = createSensorsConfigData(
            ambientLightSensor = createSensorData("custom.light.sensor", "Custom Light"),
            screenOffBrightnessSensor = createSensorData("custom.screenoff.sensor",
                "Custom ScreenOff"),
            colorSensor = createSensorData("custom.color.sensor", "Custom Color"),
            proximitySensor = createSensorData("custom.prox.sensor", "Custom Prox"),
            tempSensor = createSensorData("DISPLAY", "Custom Temp"),
            screenOffBrightnessSensorValueToLux = intArrayOf(10, 50, 100),
            dozeBrightnessSensorValueToBrightness = floatArrayOf(0.1f, -1.0f, 0.4f),
            defaultDozeBrightness = 0.2f
        )

        assertThat(data.sensorsData).isEqualTo(expected.sensorsData)
        assertThat(data.screenOffBrightnessData.sensor)
            .isEqualTo(expected.screenOffBrightnessData.sensor)
        assertThat(data.screenOffBrightnessData.sensorValueToLux)
            .isEqualTo(expected.screenOffBrightnessData.sensorValueToLux)
        assertThat(data.dozeBrightnessData.sensorValueToBrightness)
            .isEqualTo(expected.dozeBrightnessData.sensorValueToBrightness)
        assertThat(data.dozeBrightnessData.defaultDozeBrightness)
            .isEqualTo(expected.dozeBrightnessData.defaultDozeBrightness)
    }

    @Test
    fun load_missingSensorsFallbackToResources() {
        setUpResources()

        val config = createDisplayConfiguration {
            // Empty displayConfiguration
        }

        val data = SensorsConfigData.load(
            config, mResources, mBacklightToBrightness
        )

        val expected = createSensorsConfigData(
            ambientLightSensor = createSensorData(type = LIGHT_SENSOR_TYPE, name = ""),
            colorSensor = createSensorData(type = COLOR_SENSOR_TYPE, name = ""),
            proximitySensor = createSensorData(),
            tempSensor = createSensorData(type = SensorData.TEMPERATURE_TYPE_SKIN),
            screenOffBrightnessSensor = createSensorData(),
            defaultDozeBrightness = BrightnessSynchronizer
                .brightnessIntToFloat(DOZE_BRIGHTNESS_INT)
        )

        assertThat(data.sensorsData).isEqualTo(expected.sensorsData)
        assertThat(data.screenOffBrightnessData.sensor)
            .isEqualTo(expected.screenOffBrightnessData.sensor)
        assertThat(data.screenOffBrightnessData.sensorValueToLux).isNull()
        assertThat(data.dozeBrightnessData.sensorValueToBrightness).isNull()
        assertThat(data.dozeBrightnessData.defaultDozeBrightness)
            .isEqualTo(expected.dozeBrightnessData.defaultDozeBrightness)
    }

    @Test
    fun load_nullConfigFallbackToResources() {
        setUpResources()

        val data = SensorsConfigData.load(
            null, mResources, mBacklightToBrightness
        )

        val expected = createSensorsConfigData(
            ambientLightSensor = createSensorData(type = LIGHT_SENSOR_TYPE, name = ""),
            colorSensor = createSensorData(type = COLOR_SENSOR_TYPE, name = ""),
            proximitySensor = createSensorData(),
            tempSensor = createSensorData(type = SensorData.TEMPERATURE_TYPE_SKIN),
            screenOffBrightnessSensor = createSensorData(),
            defaultDozeBrightness = BrightnessSynchronizer
                .brightnessIntToFloat(DOZE_BRIGHTNESS_INT)
        )

        assertThat(data.sensorsData).isEqualTo(expected.sensorsData)
        assertThat(data.screenOffBrightnessData.sensor)
            .isEqualTo(expected.screenOffBrightnessData.sensor)
        assertThat(data.screenOffBrightnessData.sensorValueToLux).isNull()
        assertThat(data.dozeBrightnessData.sensorValueToBrightness).isNull()
        assertThat(data.dozeBrightnessData.defaultDozeBrightness)
            .isEqualTo(expected.dozeBrightnessData.defaultDozeBrightness)
    }

    @Test
    fun load_partialSensorsFallbackIndependently() {
        setUpResources()

        // Only lightSensor and defaultDozeBrightness are specified in XML
        val config = createDisplayConfiguration {
            sensorsConfigData(
                lightSensorType = "custom.light.sensor",
                lightSensorName = "Custom Light",
                defaultDozeBrightness = "0.6"
            )
        }

        val data = SensorsConfigData.load(
            config, mResources, mBacklightToBrightness
        )

        val expected = createSensorsConfigData(
            ambientLightSensor = createSensorData("custom.light.sensor", "Custom Light"),
            colorSensor = createSensorData(type = COLOR_SENSOR_TYPE, name = ""),
            proximitySensor = createSensorData(),
            tempSensor = createSensorData(type = SensorData.TEMPERATURE_TYPE_SKIN),
            screenOffBrightnessSensor = createSensorData(),
            defaultDozeBrightness = 0.3f
        )

        assertThat(data.sensorsData).isEqualTo(expected.sensorsData)
        assertThat(data.screenOffBrightnessData.sensor)
            .isEqualTo(expected.screenOffBrightnessData.sensor)
        assertThat(data.screenOffBrightnessData.sensorValueToLux).isNull()
        assertThat(data.dozeBrightnessData.sensorValueToBrightness).isNull()
        assertThat(data.dozeBrightnessData.defaultDozeBrightness)
            .isEqualTo(expected.dozeBrightnessData.defaultDozeBrightness)
    }

    @Test
    fun load_fallbackToFloatDozeResource() {
        mContext.getOrCreateTestableResources().addOverride(
            R.dimen.config_screenBrightnessDozeFloat, 0.45f
        )

        val config = createDisplayConfiguration { }

        val data = SensorsConfigData.load(
            config, mResources, mBacklightToBrightness
        )

        assertThat(data.dozeBrightnessData.defaultDozeBrightness).isEqualTo(0.45f)
    }

    @Test
    fun load_emptyProxSensorReturnsNull() {
        val config = createDisplayConfiguration {
            sensorsConfigData(
                proxSensorType = "",
                proxSensorName = ""
            )
        }

        val data = SensorsConfigData.load(
            config, mResources, mBacklightToBrightness
        )

        assertThat(data.sensorsData.proximitySensor).isNull()
    }

    @Test
    fun loadFromConfigXml() {
        setUpResources()

        val data = SensorsConfigData.loadFromConfigXml(mResources)

        val expected = createSensorsConfigData(
            ambientLightSensor = createSensorData(type = LIGHT_SENSOR_TYPE, name = ""),
            colorSensor = createSensorData(type = COLOR_SENSOR_TYPE, name = ""),
            proximitySensor = createSensorData(),
            tempSensor = createSensorData(type = SensorData.TEMPERATURE_TYPE_SKIN),
            screenOffBrightnessSensor = createSensorData(),
            defaultDozeBrightness = BrightnessSynchronizer.brightnessIntToFloat(DOZE_BRIGHTNESS_INT)
        )

        assertThat(data.sensorsData).isEqualTo(expected.sensorsData)
        assertThat(data.screenOffBrightnessData.sensor)
            .isEqualTo(expected.screenOffBrightnessData.sensor)
        assertThat(data.screenOffBrightnessData.sensorValueToLux).isNull()
        assertThat(data.dozeBrightnessData.sensorValueToBrightness).isNull()
        assertThat(data.dozeBrightnessData.defaultDozeBrightness)
            .isEqualTo(expected.dozeBrightnessData.defaultDozeBrightness)
    }

    @Test
    fun loadDefaultValues() {
        val data = SensorsConfigData.loadDefaultValues()

        val expected = createSensorsConfigData(
            ambientLightSensor = createSensorData(),
            colorSensor = createSensorData(),
            proximitySensor = createSensorData(),
            tempSensor = createSensorData(type = SensorData.TEMPERATURE_TYPE_SKIN),
            screenOffBrightnessSensor = createSensorData(),
            defaultDozeBrightness = PowerManager.BRIGHTNESS_INVALID_FLOAT
        )

        assertThat(data.sensorsData).isEqualTo(expected.sensorsData)
        assertThat(data.screenOffBrightnessData.sensor)
            .isEqualTo(expected.screenOffBrightnessData.sensor)
        assertThat(data.screenOffBrightnessData.sensorValueToLux).isNull()
        assertThat(data.dozeBrightnessData.sensorValueToBrightness).isNull()
        assertThat(data.dozeBrightnessData.defaultDozeBrightness)
            .isEqualTo(expected.dozeBrightnessData.defaultDozeBrightness)
    }
}

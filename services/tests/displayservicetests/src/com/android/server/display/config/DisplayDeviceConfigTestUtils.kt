/*
 * Copyright (C) 2024 The Android Open Source Project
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

import android.os.PowerManager
import android.util.Spline
import android.util.Xml
import android.view.SurfaceControl.WorkDuration
import com.android.server.display.config.HighBrightnessModeData.HDR_PERCENT_OF_SCREEN_REQUIRED_DEFAULT
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import org.xmlpull.v1.XmlSerializer

@JvmOverloads
fun createSensorData(
    type: String? = null,
    name: String? = null,
    minRefreshRate: Float = 0f,
    maxRefreshRate: Float = Float.POSITIVE_INFINITY,
    supportedModes: List<SupportedModeData> = emptyList()
): SensorData {
    return SensorData(type, name, minRefreshRate, maxRefreshRate, supportedModes)
}

@JvmOverloads
fun createDefaultRefreshRateData(
    refreshRate: Int = 60,
    peakRefreshRate: Int = 60,
    refreshRateInHbmHdr: Int = 60,
    refreshRateInHbmSunlight: Int = 60,
    workDurations: WorkDuration? = null
): RefreshRateData.DefaultData {
    return RefreshRateData.DefaultData(
        refreshRate,
        peakRefreshRate,
        refreshRateInHbmHdr,
        refreshRateInHbmSunlight,
        workDurations
    )
}

@JvmOverloads
fun createLowPowerData(
    supportedModes: List<SupportedModeData> = emptyList(),
    workDurations: WorkDuration? = null
): RefreshRateData.LowPowerData {
    return RefreshRateData.LowPowerData(supportedModes, workDurations)
}

@JvmOverloads
fun createBlockingZone(
    supportedModes: List<SupportedModeData> = emptyList(),
    defaultRefreshRate: Int = 60,
    displayBrightnessThresholds: kotlin.FloatArray = kotlin.floatArrayOf(),
    ambientBrightnessThresholds: kotlin.FloatArray = kotlin.floatArrayOf(),
    thermalMapId: String? = null
): RefreshRateData.BlockingZoneData {
    return RefreshRateData.BlockingZoneData(
        supportedModes, defaultRefreshRate, displayBrightnessThresholds,
        ambientBrightnessThresholds, thermalMapId
    )
}

@JvmOverloads
fun createRefreshRateData(
    defaultData: RefreshRateData.DefaultData = createDefaultRefreshRateData(),
    lowPowerData: RefreshRateData.LowPowerData = createLowPowerData(),
    lowerBlockingZone: RefreshRateData.BlockingZoneData = createBlockingZone(),
    higherBlockingZone: RefreshRateData.BlockingZoneData =
        createBlockingZone(defaultRefreshRate = 0),
    idleTimeouts: RefreshRateData.IdleScreenTimeoutData =
        RefreshRateData.IdleScreenTimeoutData(java.util.Collections.emptyList()),
    arr: RefreshRateData.AdaptiveRefreshRateData =
        RefreshRateData.AdaptiveRefreshRateData(false, java.util.Collections.emptyList()),
    profiles: RefreshRateData.RefreshRateProfileData =
        RefreshRateData.RefreshRateProfileData(java.util.Collections.emptyMap()),
    limitations: RefreshRateData.RefreshRateLimitationData =
        RefreshRateData.RefreshRateLimitationData(java.util.Collections.emptyList())
): RefreshRateData {
    return RefreshRateData(
        defaultData, lowPowerData, lowerBlockingZone, higherBlockingZone,
        idleTimeouts, arr, profiles, limitations
    )
}

@JvmOverloads
fun createHdrBrightnessData(
    maxBrightnessLimits: Map<Float, Float> = mapOf(Pair(500f, 0.6f)),
    brightnessIncreaseDebounceMillis: Long = 1000,
    screenBrightnessRampIncrease: Float = 0.02f,
    brightnessDecreaseDebounceMillis: Long = 3000,
    screenBrightnessRampDecrease: Float = 0.04f,
    transitionPoint: Float = 0.65f,
    minimumHdrPercentOfScreenForNbm: Float = HDR_PERCENT_OF_SCREEN_REQUIRED_DEFAULT,
    minimumHdrPercentOfScreenForHbm: Float = HDR_PERCENT_OF_SCREEN_REQUIRED_DEFAULT,
    allowInLowPowerMode: Boolean = false,
    allowInMaxThermalStatus: Int = android.os.PowerManager.THERMAL_STATUS_SHUTDOWN,
    sdrToHdrRatioSpline: Spline? = null,
    highestHdrSdrRatio: Float = 1f
): HdrBrightnessData {
    return HdrBrightnessData(
        maxBrightnessLimits,
        brightnessIncreaseDebounceMillis,
        screenBrightnessRampIncrease,
        brightnessDecreaseDebounceMillis,
        screenBrightnessRampDecrease,
        transitionPoint,
        minimumHdrPercentOfScreenForNbm,
        minimumHdrPercentOfScreenForHbm,
        allowInLowPowerMode,
        allowInMaxThermalStatus,
        sdrToHdrRatioSpline,
        highestHdrSdrRatio
    )
}

fun XmlSerializer.highBrightnessMode(
    enabled: String = "true",
    transitionPoint: String = "0.67",
    minimumLux: String = "2500",
    timeWindowSecs: String = "200",
    timeMaxSecs: String = "30",
    timeMinSecs: String = "3",
    refreshRateRange: Pair<String, String>? = null,
    allowInLowPowerMode: String? = null,
    minimumHdrPercentOfScreen: String? = null,
    sdrHdrRatioMap: List<Pair<String, String>>? = null,
) {
    element("highBrightnessMode") {
        attribute("", "enabled", enabled)
        element("transitionPoint", transitionPoint)
        element("minimumLux", minimumLux)
        element("timing") {
            element("timeWindowSecs", timeWindowSecs)
            element("timeMaxSecs", timeMaxSecs)
            element("timeMinSecs", timeMinSecs)
        }
        pair("refreshRate", "minimum", "maximum", refreshRateRange)
        element("allowInLowPowerMode", allowInLowPowerMode)
        element("minimumHdrPercentOfScreen", minimumHdrPercentOfScreen)
        map("sdrHdrRatioMap", "point", "sdrNits", "hdrRatio", sdrHdrRatioMap)
    }
}

fun XmlSerializer.hdrBrightnessConfig(
    brightnessMap: List<Pair<String, String>> = listOf(Pair("500", "0.6")),
    brightnessIncreaseDebounceMillis: String = "1000",
    screenBrightnessRampIncrease: String = "0.02",
    brightnessDecreaseDebounceMillis: String = "3000",
    screenBrightnessRampDecrease: String = "0.04",
    minimumHdrPercentOfScreenForNbm: String? = null,
    minimumHdrPercentOfScreenForHbm: String? = null,
    allowInLowPowerMode: String? = null,
    allowInMaxThermalStatus: String? = null,
    sdrHdrRatioMap: List<Pair<String, String>>? = null,
) {
    element("hdrBrightnessConfig") {
        map("brightnessMap", "point", "first", "second", brightnessMap)
        element("brightnessIncreaseDebounceMillis", brightnessIncreaseDebounceMillis)
        element("screenBrightnessRampIncrease", screenBrightnessRampIncrease)
        element("brightnessDecreaseDebounceMillis", brightnessDecreaseDebounceMillis)
        element("screenBrightnessRampDecrease", screenBrightnessRampDecrease)
        element("minimumHdrPercentOfScreenForNbm", minimumHdrPercentOfScreenForNbm)
        element("minimumHdrPercentOfScreenForHbm", minimumHdrPercentOfScreenForHbm)
        element("allowInLowPowerMode", allowInLowPowerMode)
        element("allowInMaxThermalStatus", allowInMaxThermalStatus)
        map("sdrHdrRatioMap", "point", "first", "second", sdrHdrRatioMap)
    }
}

fun XmlSerializer.defaultWorkDurations(
    lateWorkDuration: String,
    earlyWorkDuration: String,
    appWorkDuration: String
) {
    element("defaultWorkDurations") {
        element("lateWorkDuration", lateWorkDuration)
        element("earlyWorkDuration", earlyWorkDuration)
        element("appWorkDuration", appWorkDuration)
    }
}


fun XmlSerializer.thermalThrottlingWorkDurations(
    lateWorkDuration: String,
    earlyWorkDuration: String,
    appWorkDuration: String
) {
    element("thermalThrottlingWorkDurations") {
        element("lateWorkDuration", lateWorkDuration)
        element("earlyWorkDuration", earlyWorkDuration)
        element("appWorkDuration", appWorkDuration)
    }
}

fun XmlSerializer.lowPowerWorkDurations(
    lateWorkDuration: String,
    earlyWorkDuration: String,
    appWorkDuration: String
) {
    element("lowPowerWorkDurations") {
        element("lateWorkDuration", lateWorkDuration)
        element("earlyWorkDuration", earlyWorkDuration)
        element("appWorkDuration", appWorkDuration)
    }
}

fun XmlSerializer.thermalThrottling(content: XmlSerializer.() -> Unit) {
    element("thermalThrottling") {
        content()
    }
}

fun XmlSerializer.workDurationsThrottlingMap(content: XmlSerializer.() -> Unit) {
    element("workDurationsThrottlingMap") {
        content()
    }
}

fun XmlSerializer.workDurationsThrottlingPair(content: XmlSerializer.() -> Unit) {
    element("workDurationsThrottlingPair") {
        content()
    }
}

enum class ThermalStatusEnum(val value: String) {
    NONE("none"),
    LIGHT("light"),
    MODERATE("moderate"),
    SEVERE("severe"),
    CRITICAL("critical"),
    EMERGENCY("emergency"),
    SHUTDOWN("shutdown");

    /**
     * Converts the enum to the corresponding android.os.PowerManager.THERMAL_STATUS_* constant.
     */
    fun toPowerManagerConstant(): Int {
        return when (this) {
            NONE -> 0 // PowerManager.THERMAL_STATUS_NONE
            LIGHT -> 1 // PowerManager.THERMAL_STATUS_LIGHT
            MODERATE -> 2 // PowerManager.THERMAL_STATUS_MODERATE
            SEVERE -> 3 // PowerManager.THERMAL_STATUS_SEVERE
            CRITICAL -> 4 // PowerManager.THERMAL_STATUS_CRITICAL
            EMERGENCY -> 5 // PowerManager.THERMAL_STATUS_EMERGENCY
            SHUTDOWN -> 6 // PowerManager.THERMAL_STATUS_SHUTDOWN
        }
    }

    override fun toString() = value
}

fun XmlSerializer.thermalStatus(status: ThermalStatusEnum) {
    element("thermalStatus", status.value) // Output "none", "severe", etc.
}

fun XmlSerializer.refreshRateConfigs(content: XmlSerializer.() -> Unit) {
    element("refreshRate") {
        content()
    }
}

fun XmlSerializer.frameRateVelocityDataConfig(
    frameRateVelocityMapping: List<Pair<String, String>>? = null,
) {
    map("frameRateVelocityMapping", "point", "first", "second", frameRateVelocityMapping)
}


// Keep defaults in sync with createBrightnessAnimationConfigData
@JvmOverloads
fun createBrightnessAnimationConfigData(
    fastDecrease: Float = 0.01f,
    fastIncrease: Float = 0.02f,
    slowDecrease: Float = 0.03f,
    slowIncrease: Float = 0.04f,
    slowDecreaseIdle: Float = 0.05f,
    slowIncreaseIdle: Float = 0.06f,
    decreaseMaxMillis: Long = 3000L,
    increaseMaxMillis: Long = 2000L,
    decreaseMaxIdleMillis: Long = 5000L,
    increaseMaxIdleMillis: Long = 4000L,
    ratesNormalReason: DisplayConfigSourceReason = DisplayConfigSourceReason(
        DisplayConfigSourceReason.SOURCE_UNKNOWN, DisplayConfigSourceReason.REASON_NONE),
    ratesIdleReason: DisplayConfigSourceReason = DisplayConfigSourceReason(
        DisplayConfigSourceReason.SOURCE_UNKNOWN, DisplayConfigSourceReason.REASON_NONE),
    durationsNormalReason: DisplayConfigSourceReason = DisplayConfigSourceReason(
        DisplayConfigSourceReason.SOURCE_UNKNOWN, DisplayConfigSourceReason.REASON_NONE),
    durationsIdleReason: DisplayConfigSourceReason = DisplayConfigSourceReason(
        DisplayConfigSourceReason.SOURCE_UNKNOWN, DisplayConfigSourceReason.REASON_NONE)
): BrightnessAnimationConfigData {
    return BrightnessAnimationConfigData(
        BrightnessAnimationConfigData.RampRates(
            fastDecrease, ratesNormalReason,
            fastIncrease, ratesNormalReason,
            slowDecrease, ratesNormalReason,
            slowIncrease, ratesNormalReason,
            slowDecreaseIdle, ratesIdleReason,
            slowIncreaseIdle, ratesIdleReason
        ),
        BrightnessAnimationConfigData.RampDurations(
            decreaseMaxMillis, durationsNormalReason,
            increaseMaxMillis, durationsNormalReason,
            decreaseMaxIdleMillis, durationsIdleReason,
            increaseMaxIdleMillis, durationsIdleReason
        )
    )
}

// Keep defaults in sync with brightnessRampConfig
fun XmlSerializer.brightnessRampConfig(
    fastDecrease: String? = "0.01",
    fastIncrease: String? = "0.02",
    slowDecrease: String? = "0.03",
    slowIncrease: String? = "0.04",
    slowDecreaseIdle: String? = "0.05",
    slowIncreaseIdle: String? = "0.06",
    decreaseMaxMillis: String? = "3000",
    increaseMaxMillis: String? = "2000",
    decreaseMaxIdleMillis: String? = "5000",
    increaseMaxIdleMillis: String? = "4000"
) {
    element("screenBrightnessRampFastDecrease", fastDecrease)
    element("screenBrightnessRampFastIncrease", fastIncrease)
    element("screenBrightnessRampSlowDecrease", slowDecrease)
    element("screenBrightnessRampSlowIncrease", slowIncrease)
    element("screenBrightnessRampSlowDecreaseIdle", slowDecreaseIdle)
    element("screenBrightnessRampSlowIncreaseIdle", slowIncreaseIdle)
    element("screenBrightnessRampDecreaseMaxMillis", decreaseMaxMillis)
    element("screenBrightnessRampIncreaseMaxMillis", increaseMaxMillis)
    element("screenBrightnessRampDecreaseMaxIdleMillis", decreaseMaxIdleMillis)
    element("screenBrightnessRampIncreaseMaxIdleMillis", increaseMaxIdleMillis)
}

fun createDisplayConfiguration(content: XmlSerializer.() -> Unit = { }): DisplayConfiguration {
    val byteArrayOutputStream = ByteArrayOutputStream()
    val xmlSerializer = Xml.newSerializer()
    OutputStreamWriter(byteArrayOutputStream).use { writer ->
        xmlSerializer.setOutput(writer)
        xmlSerializer.startDocument("UTF-8", true)
        xmlSerializer.startTag("", "displayConfiguration")
        xmlSerializer.content()
        xmlSerializer.endTag("", "displayConfiguration")
        xmlSerializer.endDocument()
    }
    return XmlParser.read(ByteArrayInputStream(byteArrayOutputStream.toByteArray()))
}

fun XmlSerializer.autoBrightnessConfig(
    brighteningLightDebounce: String? = null,
    darkeningLightDebounce: String? = null,
    brighteningLightDebounceIdle: String? = null,
    darkeningLightDebounceIdle: String? = null,
    brighteningRampGamma: String? = null,
    darkeningRampGamma: String? = null
) {
    element("autoBrightness") {
        element("brighteningLightDebounceMillis", brighteningLightDebounce)
        element("darkeningLightDebounceMillis", darkeningLightDebounce)
        element("brighteningLightDebounceIdleMillis", brighteningLightDebounceIdle)
        element("darkeningLightDebounceIdleMillis", darkeningLightDebounceIdle)
        element("brighteningRampGamma", brighteningRampGamma)
        element("darkeningRampGamma", darkeningRampGamma)
    }
}

@JvmOverloads
fun createAutoBrightnessConfigData(
    brighteningDebounce: Long = -1L,
    brighteningReason: DisplayConfigSourceReason = DisplayConfigSourceReason(
        DisplayConfigSourceReason.SOURCE_UNKNOWN, DisplayConfigSourceReason.REASON_NONE),
    darkeningDebounce: Long = -1L,
    darkeningReason: DisplayConfigSourceReason = DisplayConfigSourceReason(
        DisplayConfigSourceReason.SOURCE_UNKNOWN, DisplayConfigSourceReason.REASON_NONE),
    brighteningDebounceIdle: Long = -1L,
    brighteningDebounceIdleReason: DisplayConfigSourceReason = DisplayConfigSourceReason(
        DisplayConfigSourceReason.SOURCE_UNKNOWN, DisplayConfigSourceReason.REASON_NONE),
    darkeningDebounceIdle: Long = -1L,
    darkeningDebounceIdleReason: DisplayConfigSourceReason = DisplayConfigSourceReason(
        DisplayConfigSourceReason.SOURCE_UNKNOWN, DisplayConfigSourceReason.REASON_NONE),
    brighteningGamma: Float = Float.NaN,
    brighteningGammaReason: DisplayConfigSourceReason = DisplayConfigSourceReason(
        DisplayConfigSourceReason.SOURCE_UNKNOWN, DisplayConfigSourceReason.REASON_NONE),
    darkeningGamma: Float = Float.NaN,
    darkeningGammaReason: DisplayConfigSourceReason = DisplayConfigSourceReason(
        DisplayConfigSourceReason.SOURCE_UNKNOWN, DisplayConfigSourceReason.REASON_NONE)
): AutoBrightnessConfigData {
    return AutoBrightnessConfigData(
        AutoBrightnessConfigData.LightDebounces(
            brighteningDebounce, brighteningReason,
            darkeningDebounce, darkeningReason,
            brighteningDebounceIdle, brighteningDebounceIdleReason,
            darkeningDebounceIdle, darkeningDebounceIdleReason
        ),
        AutoBrightnessConfigData.RampGammas(
            brighteningGamma, brighteningGammaReason,
            darkeningGamma, darkeningGammaReason
        )
    )
}

@JvmOverloads
fun createSensorsConfigData(
    ambientLightSensor: SensorData = createSensorData(),
    colorSensor: SensorData = createSensorData(),
    proximitySensor: SensorData? = createSensorData(),
    tempSensor: SensorData = createSensorData(type = SensorData.TEMPERATURE_TYPE_SKIN),
    screenOffBrightnessSensor: SensorData = createSensorData(),
    screenOffBrightnessSensorValueToLux: IntArray? = null,
    dozeBrightnessSensorValueToBrightness: kotlin.FloatArray? = null,
    defaultDozeBrightness: Float = PowerManager.BRIGHTNESS_INVALID_FLOAT
): SensorsConfigData {
    return SensorsConfigData(
        SensorsConfigData.SensorsData(
            ambientLightSensor,
            colorSensor,
            proximitySensor,
            tempSensor
        ),
        SensorsConfigData.ScreenOffBrightnessData(
            screenOffBrightnessSensor,
            screenOffBrightnessSensorValueToLux
        ),
        SensorsConfigData.DozeBrightnessData(
            dozeBrightnessSensorValueToBrightness,
            defaultDozeBrightness
        )
    )
}

fun XmlSerializer.sensorsConfigData(
    lightSensorType: String? = null,
    lightSensorName: String? = null,
    screenOffSensorType: String? = null,
    screenOffSensorName: String? = null,
    colorSensorType: String? = null,
    colorSensorName: String? = null,
    proxSensorType: String? = null,
    proxSensorName: String? = null,
    tempSensorType: String? = null,
    tempSensorName: String? = null,
    screenOffLux: List<String>? = null,
    dozeBrightnessValues: List<String>? = null,
    defaultDozeBrightness: String? = null
) {
    if (lightSensorType != null || lightSensorName != null) {
        element("lightSensor") {
            element("type", lightSensorType)
            element("name", lightSensorName)
        }
    }
    if (screenOffSensorType != null || screenOffSensorName != null) {
        element("screenOffBrightnessSensor") {
            element("type", screenOffSensorType)
            element("name", screenOffSensorName)
        }
    }
    if (colorSensorType != null || colorSensorName != null) {
        element("colorSensor") {
            element("type", colorSensorType)
            element("name", colorSensorName)
        }
    }
    if (proxSensorType != null || proxSensorName != null) {
        element("proxSensor") {
            element("type", proxSensorType)
            element("name", proxSensorName)
        }
    }
    if (tempSensorType != null || tempSensorName != null) {
        element("tempSensor") {
            element("type", tempSensorType)
            element("name", tempSensorName)
        }
    }
    screenOffLux?.let { list ->
        element("screenOffBrightnessSensorValueToLux") {
            list.forEach { item -> element("item", item) }
        }
    }
    dozeBrightnessValues?.let { list ->
        element("dozeBrightnessSensorValueToBrightness") {
            list.forEach { item -> element("item", item) }
        }
    }
    element("defaultDozeBrightness", defaultDozeBrightness)
}

private fun XmlSerializer.map(
    rootName: String,
    nodeName: String,
    keyName: String,
    valueName: String,
    map: List<Pair<String, String>>?
) {
    map?.let { m ->
        element(rootName) {
            m.forEach { e -> pair(nodeName, keyName, valueName, e) }
        }
    }
}

private fun XmlSerializer.pair(
    nodeName: String,
    keyName: String,
    valueName: String,
    pair: Pair<String, String>?
) {
    pair?.let {
        element(nodeName) {
            element(keyName, pair.first)
            element(valueName, pair.second)
        }
    }
}

fun XmlSerializer.element(name: String, content: String?) {
    if (content != null) {
        startTag("", name)
        text(content)
        endTag("", name)
    }
}

fun XmlSerializer.element(name: String, content: XmlSerializer.() -> Unit) {
    startTag("", name)
    content()
    endTag("", name)
}

fun XmlSerializer.attribute(namespace: String?, name: String, value: String) {
    this.attribute(namespace, name, value)
}

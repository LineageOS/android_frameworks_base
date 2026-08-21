/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.server.display.config;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.res.Resources;
import android.text.TextUtils;

import com.android.internal.annotations.VisibleForTesting;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Uniquely identifies a Sensor, with the combination of Type and Name.
 */
public class SensorData {

    public static final String TEMPERATURE_TYPE_DISPLAY = "DISPLAY";
    public static final String TEMPERATURE_TYPE_SKIN = "SKIN";
    private static final SensorData UNSPECIFIED_SENSOR_DATA = new SensorData(
            /* type= */ null, /* name= */ null);

    @Nullable
    public final String type;
    @Nullable
    public final String name;
    public final float minRefreshRate;
    public final float maxRefreshRate;
    public final List<SupportedModeData> supportedModes;

    private SensorData(@Nullable String type, @Nullable String name) {
        this(type, name, /* minRefreshRate= */ 0f, /* maxRefreshRate= */ Float.POSITIVE_INFINITY,
                /* supportedModes= */ List.of());
    }

    @VisibleForTesting
    SensorData(@Nullable String type, @Nullable String name,
            float minRefreshRate, float maxRefreshRate, List<SupportedModeData> supportedModes) {
        this.type = type;
        this.name = name;
        this.minRefreshRate = minRefreshRate;
        this.maxRefreshRate = maxRefreshRate;
        this.supportedModes = Collections.unmodifiableList(supportedModes);
    }

    /**
     * @return True if the sensor matches both the specified name and type, or one if only one
     * is specified (not-empty). Always returns false if both parameters are null or empty.
     */
    public boolean matches(@Nullable String sensorName, @Nullable String sensorType) {
        final boolean isNameSpecified = !TextUtils.isEmpty(sensorName);
        final boolean isTypeSpecified = !TextUtils.isEmpty(sensorType);
        return (isNameSpecified || isTypeSpecified)
                && (!isNameSpecified || sensorName.equals(name))
                && (!isTypeSpecified || sensorType.equals(type));
    }

    //equals() and hashCode() methods will be removed in a follow-up CL: b/546034122
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        SensorData that = (SensorData) o;
        return Float.compare(that.minRefreshRate, minRefreshRate) == 0
                && Float.compare(that.maxRefreshRate, maxRefreshRate) == 0
                && Objects.equals(type, that.type)
                && Objects.equals(name, that.name)
                && Objects.equals(supportedModes, that.supportedModes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, name, minRefreshRate, maxRefreshRate, supportedModes);
    }

    @Override
    public String toString() {
        return "SensorData{"
                + "type= " + type
                + ", name= " + name
                + ", refreshRateRange: [" + minRefreshRate + ", " + maxRefreshRate + "]"
                + ", supportedModes=" + supportedModes
                + '}';
    }

    /**
     * Loads ambient light sensor data from DisplayConfiguration and if missing from resources xml
     */
    public static SensorData loadAmbientLightSensorConfig(DisplayConfiguration config,
            Resources resources) {
        SensorDetails sensorDetails = config.getLightSensor();
        if (sensorDetails != null) {
            return loadSensorData(sensorDetails);
        } else {
            return loadAmbientLightSensorConfig(resources);
        }
    }

    /**
     * Loads ambient light sensor data from resources xml
     */
    public static SensorData loadAmbientLightSensorConfig(Resources resources) {
        return new SensorData(
                resources.getString(com.android.internal.R.string.config_displayLightSensorType),
                /* name= */ "");
    }

    /**
     * Loads color sensor data from DisplayConfiguration and if missing from resources xml
     */
    public static SensorData loadColorSensorConfig(DisplayConfiguration config,
            Resources resources) {
        SensorDetails sensorDetails = config.getColorSensor();
        if (sensorDetails != null) {
            return loadSensorData(sensorDetails);
        } else {
            return loadColorSensorConfig(resources);
        }
    }

    /**
     * Loads color sensor data from resources xml
     */
    public static SensorData loadColorSensorConfig(Resources resources) {
        // config_displayWhiteBalanceColorTemperatureSensorName used to lookup sensor
        // by type in SensorManager
        return new SensorData(
                resources.getString(
                        com.android.internal.R.string
                                .config_displayWhiteBalanceColorTemperatureSensorName),
                /* name= */ "");
    }

    /**
     * Loads screen off brightness sensor data from DisplayConfiguration
     */
    public static SensorData loadScreenOffBrightnessSensorConfig(DisplayConfiguration config) {
        SensorDetails sensorDetails = config.getScreenOffBrightnessSensor();
        if (sensorDetails != null) {
            return loadSensorData(sensorDetails);
        } else {
            return UNSPECIFIED_SENSOR_DATA;
        }
    }

    /**
     * Loads proximity sensor data from DisplayConfiguration
     */
    @Nullable
    public static SensorData loadProxSensorConfig(DisplayConfiguration config) {
        List<SensorDetails> sensorDetailsList = config.getProxSensor();
        if (sensorDetailsList.isEmpty()) {
            return UNSPECIFIED_SENSOR_DATA;
        }

        SensorDetails selectedSensor = null;
        for (SensorDetails sensorDetails : sensorDetailsList) {
            if (sensorDetails.getFeatureFlag() != null) {
                // Ignore sensors with feature flags.
                continue;
            }
            selectedSensor = sensorDetails;
            break;
        }

        if (selectedSensor == null) {
            return UNSPECIFIED_SENSOR_DATA;
        }

        // <proxSensor> with empty values to the config means no sensor should be used.
        // See also {@link com.android.server.display.utils.SensorUtils}
        if ("".equals(selectedSensor.getName()) && "".equals(selectedSensor.getType())) {
            return null;
        }

        return loadSensorData(selectedSensor);
    }

    /**
     * Loads temperature sensor data for no config case. (Type: SKIN, Name: null)
     */
    public static SensorData loadTempSensorUnspecifiedConfig() {
        return new SensorData(TEMPERATURE_TYPE_SKIN,  /* name= */ null);
    }

    /**
     * Loads temperature sensor data from given display config.
     * If empty or null config given default to (Type: SKIN, Name: null)
     */
    public static SensorData loadTempSensorConfig(DisplayConfiguration config) {
        SensorDetails sensorDetails = config.getTempSensor();
        if (sensorDetails == null) {
            return loadTempSensorUnspecifiedConfig();
        }
        String name = sensorDetails.getName();
        String type = sensorDetails.getType();
        if (TextUtils.isEmpty(type) || TextUtils.isEmpty(name)) {
            type = TEMPERATURE_TYPE_SKIN;
            name = null;
        }
        return new SensorData(type, name);
    }

    /**
     * Loads sensor unspecified config, this means system should use default sensor.
     * See also {@link com.android.server.display.utils.SensorUtils}
     */
    @NonNull
    public static SensorData loadSensorUnspecifiedConfig() {
        return UNSPECIFIED_SENSOR_DATA;
    }

    private static SensorData loadSensorData(@NonNull SensorDetails sensorDetails) {
        float minRefreshRate = 0f;
        float maxRefreshRate = Float.POSITIVE_INFINITY;
        RefreshRateRange rr = sensorDetails.getRefreshRate();
        if (rr != null) {
            minRefreshRate = rr.getMinimum().floatValue();
            maxRefreshRate = rr.getMaximum().floatValue();
        }
        List<SupportedModeData> supportedModes = SupportedModeData.load(
                sensorDetails.getSupportedModes());

        return new SensorData(sensorDetails.getType(), sensorDetails.getName(), minRefreshRate,
                maxRefreshRate, supportedModes);
    }
}

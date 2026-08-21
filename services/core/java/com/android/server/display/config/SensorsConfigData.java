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

package com.android.server.display.config;

import static com.android.internal.display.BrightnessUtils.INVALID_BRIGHTNESS_IN_CONFIG;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.res.Resources;
import android.os.PowerManager;

import com.android.internal.display.BrightnessSynchronizer;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.function.Function;

/**
 * Data container for sensor configurations and doze brightness parameters.
 *
 * @param sensorsData Physical active sensors associated with the display.
 * @param screenOffBrightnessData Screen-off light sensor and lux estimate
 *                                mapping used during wakeup.
 * @param dozeBrightnessData Doze brightness sensor mappings and default doze brightness.
 */
public record SensorsConfigData(
        SensorsData sensorsData,
        ScreenOffBrightnessData screenOffBrightnessData,
        DozeBrightnessData dozeBrightnessData) {

    /**
     * Loads sensor configuration data from display configuration or system resources.
     */
    public static SensorsConfigData load(
            @Nullable DisplayConfiguration config,
            @NonNull Resources res,
            @NonNull Function<Float, Float> backlightToBrightness) {
        return new SensorsConfigData(
                SensorsData.load(config, res),
                ScreenOffBrightnessData.load(config),
                DozeBrightnessData.load(config, res, backlightToBrightness));
    }

    /**
     * Loads default sensor configuration data from global config.xml resources.
     */
    public static SensorsConfigData loadFromConfigXml(@NonNull Resources res) {
        return new SensorsConfigData(
                SensorsData.loadFromConfigXml(res),
                ScreenOffBrightnessData.loadFromConfigXml(),
                DozeBrightnessData.loadFromConfigXml(res));
    }

    /**
     * Loads default sensor configuration data when
     * no display config or xml resources are available.
     */
    public static SensorsConfigData loadDefaultValues() {
        return new SensorsConfigData(
                SensorsData.loadDefaultValues(),
                ScreenOffBrightnessData.loadDefaultValues(),
                DozeBrightnessData.loadDefaultValues());
    }

    /**
     * Data container for physical active sensors associated with the display.
     *
     * @param ambientLightSensor The details of the ambient light sensor
     *                           associated with this display.
     * @param colorSensor The details of the color sensor associated with this display.
     * @param proximitySensor The details of the proximity sensor associated with this display.
     *                        Is null when no sensor should be used for that display.
     * @param tempSensor The details of the temperature sensor associated with this display.
     *                   Throttling will be based on thermal status of this sensor.
     *                   For empty values default back to sensor of TYPE_SKIN.
     */
    public record SensorsData(
            @NonNull SensorData ambientLightSensor,
            @NonNull SensorData colorSensor,
            @Nullable SensorData proximitySensor,
            @NonNull SensorData tempSensor) {

        private static SensorsData load(
                @Nullable DisplayConfiguration config, @NonNull Resources res) {
            SensorData ambientLight = config != null
                    ? SensorData.loadAmbientLightSensorConfig(config, res)
                    : SensorData.loadAmbientLightSensorConfig(res);

            SensorData color = config != null
                    ? SensorData.loadColorSensorConfig(config, res)
                    : SensorData.loadColorSensorConfig(res);

            SensorData prox = config != null
                    ? SensorData.loadProxSensorConfig(config)
                    : SensorData.loadSensorUnspecifiedConfig();

            SensorData temp = config != null
                    ? SensorData.loadTempSensorConfig(config)
                    : SensorData.loadTempSensorUnspecifiedConfig();

            return new SensorsData(ambientLight, color, prox, temp);
        }

        private static SensorsData loadFromConfigXml(@NonNull Resources res) {
            return new SensorsData(
                    SensorData.loadAmbientLightSensorConfig(res),
                    SensorData.loadColorSensorConfig(res),
                    SensorData.loadSensorUnspecifiedConfig(),
                    SensorData.loadTempSensorUnspecifiedConfig());
        }

        private static SensorsData loadDefaultValues() {
            return new SensorsData(
                    SensorData.loadSensorUnspecifiedConfig(),
                    SensorData.loadSensorUnspecifiedConfig(),
                    SensorData.loadSensorUnspecifiedConfig(),
                    SensorData.loadTempSensorUnspecifiedConfig());
        }
    }

    /**
     * Data container for screen-off light sensor and lux estimate mapping used during wakeup.
     *
     * @param sensor The details of the doze/screen-off brightness sensor
     *               associated with this display.
     * @param sensorValueToLux A mapping between screen off sensor values and lux values.
     */
    public record ScreenOffBrightnessData(
            @NonNull SensorData sensor,
            @Nullable int[] sensorValueToLux) {

        private static ScreenOffBrightnessData load(@Nullable DisplayConfiguration config) {
            SensorData sensor = config != null
                    ? SensorData.loadScreenOffBrightnessSensorConfig(config)
                    : SensorData.loadSensorUnspecifiedConfig();

            int[] sensorValueToLux = loadScreenOffBrightnessSensorValueToLux(config);

            return new ScreenOffBrightnessData(sensor, sensorValueToLux);
        }

        private static ScreenOffBrightnessData loadFromConfigXml() {
            return new ScreenOffBrightnessData(
                    SensorData.loadSensorUnspecifiedConfig(),
                    /* sensorValueToLux= */ null);
        }

        private static ScreenOffBrightnessData loadDefaultValues() {
            return new ScreenOffBrightnessData(
                    SensorData.loadSensorUnspecifiedConfig(),
                    /* sensorValueToLux= */ null);
        }

        private static int[] loadScreenOffBrightnessSensorValueToLux(
                @Nullable DisplayConfiguration config) {
            if (config == null) {
                return null;
            }
            IntegerArray sensorValueToLux = config.getScreenOffBrightnessSensorValueToLux();
            if (sensorValueToLux == null) {
                return null;
            }
            List<BigInteger> items = sensorValueToLux.getItem();
            int[] result = new int[items.size()];
            for (int i = 0; i < items.size(); i++) {
                result[i] = items.get(i).intValue();
            }
            return result;
        }
    }

    /**
     * Data container for doze brightness sensor mappings and default doze brightness.
     *
     * @param sensorValueToBrightness The mapping between doze brightness sensor values and
     *                                brightness values.
     * @param defaultDozeBrightness The default doze brightness to use while no other doze
     *                              brightness is available.
     */
    public record DozeBrightnessData(
            @Nullable float[] sensorValueToBrightness,
            float defaultDozeBrightness) {

        private static final int KEEP_CURRENT_BRIGHTNESS = -1;

        private static DozeBrightnessData load(
                @Nullable DisplayConfiguration config,
                @NonNull Resources res,
                @NonNull Function<Float, Float> backlightToBrightness) {
            float[] sensorValueToBrightness = loadDozeBrightnessSensorValueToBrightness(
                    config, backlightToBrightness);
            float defaultDozeBrightness = loadDefaultDozeBrightness(
                    config, res, backlightToBrightness);
            return new DozeBrightnessData(sensorValueToBrightness, defaultDozeBrightness);
        }

        private static DozeBrightnessData loadFromConfigXml(@NonNull Resources res) {
            return new DozeBrightnessData(
                    /* sensorValueToBrightness= */ null,
                    loadDefaultDozeBrightnessFromResources(res));
        }

        private static DozeBrightnessData loadDefaultValues() {
            return new DozeBrightnessData(
                    /* sensorValueToBrightness= */ null,
                    PowerManager.BRIGHTNESS_INVALID_FLOAT);
        }

        private static float[] loadDozeBrightnessSensorValueToBrightness(
                @Nullable DisplayConfiguration config,
                @NonNull Function<Float, Float> backlightToBrightness) {
            if (config == null || config.getDozeBrightnessSensorValueToBrightness() == null) {
                return null;
            }
            List<BigDecimal> values = config.getDozeBrightnessSensorValueToBrightness().getItem();
            float[] result = new float[values.size()];
            for (int i = 0; i < values.size(); i++) {
                float backlight = values.get(i).floatValue();
                if (backlight != KEEP_CURRENT_BRIGHTNESS) {
                    result[i] = backlightToBrightness.apply(backlight);
                } else {
                    result[i] = KEEP_CURRENT_BRIGHTNESS;
                }
            }
            return result;
        }

        private static float loadDefaultDozeBrightness(
                @Nullable DisplayConfiguration config,
                @NonNull Resources res,
                @NonNull Function<Float, Float> backlightToBrightness) {
            if (config != null && config.getDefaultDozeBrightness() != null) {
                float backlight = config.getDefaultDozeBrightness().floatValue();
                return backlightToBrightness.apply(backlight);
            }
            return loadDefaultDozeBrightnessFromResources(res);
        }

        private static float loadDefaultDozeBrightnessFromResources(@NonNull Resources res) {
            float defaultDozeBrightness = res.getFloat(
                    com.android.internal.R.dimen.config_screenBrightnessDozeFloat);
            if (defaultDozeBrightness == INVALID_BRIGHTNESS_IN_CONFIG) {
                defaultDozeBrightness = BrightnessSynchronizer.brightnessIntToFloat(
                        res.getInteger(
                                com.android.internal.R.integer.config_screenBrightnessDoze));
            }
            return defaultDozeBrightness;
        }
    }
}

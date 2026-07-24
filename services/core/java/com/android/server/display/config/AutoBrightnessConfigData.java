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

import android.content.res.Resources;

import java.math.BigDecimal;

/**
 * Data container for auto-brightness configuration parameters.
 */
public record AutoBrightnessConfigData(
        LightDebounces debounceConfig,
        RampGammas gammasConfig) {

    // Invalid value of AutoBrightness brightening and darkening light debounce
    private static final int INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE = -1;

    /**
     * Loads auto-brightness configuration data from display configuration or system resources.
     */
    public static AutoBrightnessConfigData loadAutoBrightnessConfigData(
            DisplayConfiguration config, Resources res) {
        AutoBrightness autoBrightness = config != null ? config.getAutoBrightness() : null;
        return new AutoBrightnessConfigData(
                LightDebounces.load(autoBrightness, res),
                RampGammas.load(autoBrightness));
    }

    /**
     * Loads default auto-brightness configuration data from global config.xml resources.
     */
    public static AutoBrightnessConfigData loadFromConfigXml(Resources res) {
        return new AutoBrightnessConfigData(
                LightDebounces.loadFromConfigXml(res),
                new RampGammas(Float.NaN, Float.NaN));
    }

    /**
     * Loads default auto-brightness configuration data when no display config or xml
     * resources available.
     */
    public static AutoBrightnessConfigData loadDefaultValues() {
        return new AutoBrightnessConfigData(
                new LightDebounces(INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE,
                        INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE,
                        INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE,
                        INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE),
                new RampGammas(Float.NaN, Float.NaN));
    }

    /**
     * Container for auto-brightness light debounce values (ms).
     */
    public record LightDebounces(
            long brightening,
            long darkening,
            long brighteningIdle,
            long darkeningIdle) {
        /**
         * Loads default debounce values from global config.xml resources.
         */
        public static LightDebounces loadFromConfigXml(Resources res) {
            long brightening = res.getInteger(
                    com.android.internal.R.integer.config_autoBrightnessBrighteningLightDebounce);
            long darkening = res.getInteger(
                    com.android.internal.R.integer.config_autoBrightnessDarkeningLightDebounce);
            return new LightDebounces(brightening, darkening, brightening, darkening);
        }

        /**
         * Loads debounce values from display config or falls back to system resources.
         */
        public static LightDebounces load(AutoBrightness autoBrightnessConfig, Resources res) {
            long brightening;
            long darkening;
            long brighteningIdle;
            long darkeningIdle;

            if (autoBrightnessConfig == null
                    || autoBrightnessConfig.getBrighteningLightDebounceMillis() == null) {
                brightening = res.getInteger(
                        com.android.internal.R.integer
                                .config_autoBrightnessBrighteningLightDebounce);
            } else {
                brightening = autoBrightnessConfig.getBrighteningLightDebounceMillis().longValue();
            }

            if (autoBrightnessConfig == null
                    || autoBrightnessConfig.getDarkeningLightDebounceMillis() == null) {
                darkening = res.getInteger(
                        com.android.internal.R.integer.config_autoBrightnessDarkeningLightDebounce);
            } else {
                darkening = autoBrightnessConfig.getDarkeningLightDebounceMillis().longValue();
            }

            if (autoBrightnessConfig == null
                    || autoBrightnessConfig.getBrighteningLightDebounceIdleMillis() == null) {
                brighteningIdle = brightening;
            } else {
                brighteningIdle = autoBrightnessConfig.getBrighteningLightDebounceIdleMillis()
                        .longValue();
            }

            if (autoBrightnessConfig == null
                    || autoBrightnessConfig.getDarkeningLightDebounceIdleMillis() == null) {
                darkeningIdle = darkening;
            } else {
                darkeningIdle = autoBrightnessConfig.getDarkeningLightDebounceIdleMillis()
                        .longValue();
            }

            return new LightDebounces(brightening, darkening, brighteningIdle, darkeningIdle);
        }
    }

    /**
     * Container for auto-brightness gamma ramp values.
     */
    public record RampGammas(
            float brightening,
            float darkening) {
        /**
         * Loads gamma values from display config.
         */
        public static RampGammas load(AutoBrightness autoBrightnessConfig) {
            float brightening = Float.NaN;
            float darkening = Float.NaN;

            if (autoBrightnessConfig != null) {
                BigDecimal brighteningGamma = autoBrightnessConfig.getBrighteningRampGamma();
                if (brighteningGamma != null) {
                    brightening = brighteningGamma.floatValue();
                }
                BigDecimal darkeningGamma = autoBrightnessConfig.getDarkeningRampGamma();
                if (darkeningGamma != null) {
                    darkening = darkeningGamma.floatValue();
                }
            }

            return new RampGammas(brightening, darkening);
        }
    }
}

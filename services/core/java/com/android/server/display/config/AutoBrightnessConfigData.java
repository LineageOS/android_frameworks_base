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

/**
 * Data container for auto-brightness configuration parameters.
 */
public record AutoBrightnessConfigData(
        LightDebounces debounceConfig,
        RampGammas gammasConfig) {

    // Invalid value of AutoBrightness brightening and darkening light debounce
    private static final int INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE = -1;

    // TODO: b/542041592 -> deprecate "toString" method
    @Override
    public String toString() {
        return String.format(
                "\n  LightDebounces:\n"
                        + "  | %-16s | %-15s | %-100s |\n"
                        + "  | ---------------- | --------------- | ------------------"
                        + "-----------------------------------------------------------"
                        + "----------------------- |\n"
                        + "  | %-16s | %-15d | %-100s |\n"
                        + "  | %-16s | %-15d | %-100s |\n"
                        + "  | %-16s | %-15d | %-100s |\n"
                        + "  | %-16s | %-15d | %-100s |\n\n"
                        + "  RampGammas:\n"
                        + "  | %-16s | %-15s | %-100s |\n"
                        + "  | ---------------- | --------------- | -------------------"
                        + "------------------------------------------------------------"
                        + "--------------------- |\n"
                        + "  | %-16s | %-15.2f | %-100s |\n"
                        + "  | %-16s | %-15.2f | %-100s |",
                "Parameter", "Value", "Source & Reasons",
                "brightening", debounceConfig.brightening(), debounceConfig.brighteningReason(),
                "darkening", debounceConfig.darkening(), debounceConfig.darkeningReason(),
                "brighteningIdle", debounceConfig.brighteningIdle(),
                debounceConfig.brighteningIdleReason(),
                "darkeningIdle", debounceConfig.darkeningIdle(),
                debounceConfig.darkeningIdleReason(),
                "Parameter", "Value", "Source & Reasons",
                "brightening", gammasConfig.brightening(), gammasConfig.brighteningReason(),
                "darkening", gammasConfig.darkening(), gammasConfig.darkeningReason()
        );
    }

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
    public static AutoBrightnessConfigData loadFromConfigXml(
            Resources res, int fallbackReasonFlags) {
        DisplayConfigSourceReason reason = new DisplayConfigSourceReason(
                DisplayConfigSourceReason.SOURCE_DEFAULT,
                fallbackReasonFlags);
        return new AutoBrightnessConfigData(
                LightDebounces.loadFromConfigXml(res, fallbackReasonFlags),
                new RampGammas(Float.NaN, reason, Float.NaN, reason));
    }

    /**
     * Loads default auto-brightness configuration data when no display config or xml
     * resources available.
     */
    public static AutoBrightnessConfigData loadDefaultValues(int fallbackReasonFlags) {
        DisplayConfigSourceReason defaultReason = new DisplayConfigSourceReason(
                DisplayConfigSourceReason.SOURCE_DEFAULT,
                fallbackReasonFlags);

        return new AutoBrightnessConfigData(
                new LightDebounces(
                        INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE, defaultReason,
                        INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE, defaultReason,
                        INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE, defaultReason,
                        INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE, defaultReason),
                new RampGammas(Float.NaN, defaultReason, Float.NaN, defaultReason));
    }

    /**
     * Container for auto-brightness light debounce values (ms).
     */
    public record LightDebounces(
            long brightening,
            DisplayConfigSourceReason brighteningReason,
            long darkening,
            DisplayConfigSourceReason darkeningReason,
            long brighteningIdle,
            DisplayConfigSourceReason brighteningIdleReason,
            long darkeningIdle,
            DisplayConfigSourceReason darkeningIdleReason) {

        /**
         * Loads default debounce values from global config.xml resources.
         */

        public static LightDebounces loadFromConfigXml(Resources res, int fallbackReasonFlags) {
            long brightening = res.getInteger(
                    com.android.internal.R.integer.config_autoBrightnessBrighteningLightDebounce);
            long darkening = res.getInteger(
                    com.android.internal.R.integer.config_autoBrightnessDarkeningLightDebounce);

            int srcB = DisplayConfigSourceReason.SOURCE_GLOBAL_XML;
            int srcD = DisplayConfigSourceReason.SOURCE_GLOBAL_XML;
            int reasonBFlags = DisplayConfigSourceReason.REASON_NONE;
            int reasonDFlags = DisplayConfigSourceReason.REASON_NONE;

            if (brightening < 0) {
                brightening = INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE;
                reasonBFlags |= DisplayConfigSourceReason.REASON_GLOBAL_INVALID;
                srcB = DisplayConfigSourceReason.SOURCE_DEFAULT;
            }
            if (darkening < 0) {
                darkening = INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE;
                reasonDFlags |= DisplayConfigSourceReason.REASON_GLOBAL_INVALID;
                srcD = DisplayConfigSourceReason.SOURCE_DEFAULT;
            }

            DisplayConfigSourceReason reasonB = new DisplayConfigSourceReason(srcB,
                    reasonBFlags | fallbackReasonFlags);
            DisplayConfigSourceReason reasonD = new DisplayConfigSourceReason(srcD,
                    reasonDFlags | fallbackReasonFlags);

            return new LightDebounces(brightening, reasonB, darkening, reasonD,
                    brightening, reasonB, darkening, reasonD);
        }

        /**
         * Loads debounce values from display config or falls back to system resources.
         */
        public static LightDebounces load(AutoBrightness autoBrightnessConfig, Resources res) {
            long brightening;
            int srcB = DisplayConfigSourceReason.SOURCE_DISPLAY_XML;
            int reasonBFlags = DisplayConfigSourceReason.REASON_NONE;

            if (autoBrightnessConfig == null
                    || autoBrightnessConfig.getBrighteningLightDebounceMillis() == null) {
                srcB = DisplayConfigSourceReason.SOURCE_GLOBAL_XML;
                reasonBFlags |= DisplayConfigSourceReason.REASON_DISPLAY_MISSING;
                brightening = res.getInteger(com.android.internal.R.integer
                        .config_autoBrightnessBrighteningLightDebounce);
                if (brightening < 0) {
                    reasonBFlags |= DisplayConfigSourceReason.REASON_GLOBAL_INVALID;
                    brightening = INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE;
                    srcB = DisplayConfigSourceReason.SOURCE_DEFAULT;
                }
            } else {
                brightening = autoBrightnessConfig.getBrighteningLightDebounceMillis().longValue();
                if (brightening < 0) {
                    reasonBFlags |= DisplayConfigSourceReason.REASON_DISPLAY_INVALID;
                    brightening = res.getInteger(com.android.internal.R.integer
                            .config_autoBrightnessBrighteningLightDebounce);
                    srcB = DisplayConfigSourceReason.SOURCE_GLOBAL_XML;
                    if (brightening < 0) {
                        brightening = INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE;
                        srcB = DisplayConfigSourceReason.SOURCE_DEFAULT;
                        reasonBFlags |= DisplayConfigSourceReason.REASON_GLOBAL_INVALID;
                    }
                }
            }
            DisplayConfigSourceReason reasonB = new DisplayConfigSourceReason(srcB, reasonBFlags);

            long darkening;
            int srcD = DisplayConfigSourceReason.SOURCE_DISPLAY_XML;
            int reasonDFlags = DisplayConfigSourceReason.REASON_NONE;

            if (autoBrightnessConfig == null
                    || autoBrightnessConfig.getDarkeningLightDebounceMillis() == null) {
                srcD = DisplayConfigSourceReason.SOURCE_GLOBAL_XML;
                reasonDFlags |= DisplayConfigSourceReason.REASON_DISPLAY_MISSING;
                darkening = res.getInteger(com.android.internal.R.integer
                        .config_autoBrightnessDarkeningLightDebounce);
                if (darkening < 0) {
                    reasonDFlags |= DisplayConfigSourceReason.REASON_GLOBAL_INVALID;
                    darkening = INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE;
                    srcD = DisplayConfigSourceReason.SOURCE_DEFAULT;
                }
            } else {
                darkening = autoBrightnessConfig.getDarkeningLightDebounceMillis().longValue();
                if (darkening < 0) {
                    reasonDFlags |= DisplayConfigSourceReason.REASON_DISPLAY_INVALID;
                    darkening = res.getInteger(com.android.internal.R.integer
                            .config_autoBrightnessDarkeningLightDebounce);
                    srcD = DisplayConfigSourceReason.SOURCE_GLOBAL_XML;
                    if (darkening < 0) {
                        darkening = INVALID_AUTO_BRIGHTNESS_LIGHT_DEBOUNCE;
                        srcD = DisplayConfigSourceReason.SOURCE_DEFAULT;
                        reasonDFlags |= DisplayConfigSourceReason.REASON_GLOBAL_INVALID;
                    }
                }
            }
            DisplayConfigSourceReason reasonD = new DisplayConfigSourceReason(srcD, reasonDFlags);

            // Fall back to interactive debounce values if idle values are missing or invalid
            long brighteningIdle;
            DisplayConfigSourceReason reasonBIdle;
            if (autoBrightnessConfig == null
                    || autoBrightnessConfig.getBrighteningLightDebounceIdleMillis() == null) {
                brighteningIdle = brightening;
                reasonBIdle = new DisplayConfigSourceReason(reasonB.flags()
                        | DisplayConfigSourceReason.REASON_IDLE_MISSING);
            } else {
                long val = autoBrightnessConfig.getBrighteningLightDebounceIdleMillis().longValue();
                if (val < 0) {
                    brighteningIdle = brightening;
                    reasonBIdle = new DisplayConfigSourceReason(reasonB.flags()
                            | DisplayConfigSourceReason.REASON_IDLE_INVALID);
                } else {
                    brighteningIdle = val;
                    reasonBIdle = new DisplayConfigSourceReason(DisplayConfigSourceReason
                            .SOURCE_DISPLAY_XML, DisplayConfigSourceReason.REASON_NONE);
                }
            }

            long darkeningIdle;
            DisplayConfigSourceReason reasonDIdle;
            if (autoBrightnessConfig == null
                    || autoBrightnessConfig.getDarkeningLightDebounceIdleMillis() == null) {
                darkeningIdle = darkening;
                reasonDIdle = new DisplayConfigSourceReason(reasonD.flags()
                        | DisplayConfigSourceReason.REASON_IDLE_MISSING);
            } else {
                long val = autoBrightnessConfig.getDarkeningLightDebounceIdleMillis().longValue();
                if (val < 0) {
                    darkeningIdle = darkening;
                    reasonDIdle = new DisplayConfigSourceReason(reasonD.flags()
                            | DisplayConfigSourceReason.REASON_IDLE_INVALID);
                } else {
                    darkeningIdle = val;
                    reasonDIdle = new DisplayConfigSourceReason(DisplayConfigSourceReason
                            .SOURCE_DISPLAY_XML, DisplayConfigSourceReason.REASON_NONE);
                }
            }

            return new LightDebounces(brightening, reasonB, darkening, reasonD,
                    brighteningIdle, reasonBIdle, darkeningIdle, reasonDIdle);
        }
    }

    /**
     * Container for auto-brightness gamma ramp values.
     */
    public record RampGammas(
            float brightening,
            DisplayConfigSourceReason brighteningReason,
            float darkening,
            DisplayConfigSourceReason darkeningReason) {

        /**
         * Loads gamma values from display config.
         */
        public static RampGammas load(AutoBrightness autoBrightnessConfig) {
            float brightening;
            int srcB = DisplayConfigSourceReason.SOURCE_DISPLAY_XML;
            int reasonBFlags = DisplayConfigSourceReason.REASON_NONE;

            if (autoBrightnessConfig == null
                    || autoBrightnessConfig.getBrighteningRampGamma() == null) {
                srcB = DisplayConfigSourceReason.SOURCE_DEFAULT;
                reasonBFlags |= DisplayConfigSourceReason.REASON_DISPLAY_MISSING;
                brightening = Float.NaN;
            } else {
                brightening = autoBrightnessConfig.getBrighteningRampGamma().floatValue();
                if (Float.isNaN(brightening) || brightening <= 0) {
                    reasonBFlags |= DisplayConfigSourceReason.REASON_DISPLAY_INVALID;
                    brightening = Float.NaN;
                    srcB = DisplayConfigSourceReason.SOURCE_DEFAULT;
                }
            }
            DisplayConfigSourceReason reasonB = new DisplayConfigSourceReason(srcB, reasonBFlags);

            float darkening;
            int srcD = DisplayConfigSourceReason.SOURCE_DISPLAY_XML;
            int reasonDFlags = DisplayConfigSourceReason.REASON_NONE;

            if (autoBrightnessConfig == null
                    || autoBrightnessConfig.getDarkeningRampGamma() == null) {
                srcD = DisplayConfigSourceReason.SOURCE_DEFAULT;
                reasonDFlags |= DisplayConfigSourceReason.REASON_DISPLAY_MISSING;
                darkening = Float.NaN;
            } else {
                darkening = autoBrightnessConfig.getDarkeningRampGamma().floatValue();
                if (Float.isNaN(darkening) || darkening <= 0) {
                    reasonDFlags |= DisplayConfigSourceReason.REASON_DISPLAY_INVALID;
                    darkening = Float.NaN;
                    srcD = DisplayConfigSourceReason.SOURCE_DEFAULT;
                }
            }
            DisplayConfigSourceReason reasonD = new DisplayConfigSourceReason(srcD, reasonDFlags);

            return new RampGammas(brightening, reasonB, darkening, reasonD);
        }
    }
}

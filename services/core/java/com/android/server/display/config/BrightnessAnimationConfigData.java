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

import android.annotation.Nullable;
import android.content.res.Resources;
import android.os.PowerManager;
import android.util.Slog;

import com.android.internal.display.BrightnessSynchronizer;

import java.math.BigDecimal;
import java.math.BigInteger;

/**
 * Data container for screen brightness animation ramp rates and duration
 * ceilings.
 */
public record BrightnessAnimationConfigData(RampRates rates, RampDurations durations) {
    private static final String TAG = "BrightnessAnimationConfigData";

    private static final float DEFAULT_RATE = PowerManager.BRIGHTNESS_MAX;
    private static final long DEFAULT_DURATION_CEILING_MILLIS = 0L;

    /**
     * Loads brightness animation ramp values from display device config XML, with
     * fallbacks to interactive ramps and global config.xml resources when needed.
     *
     * @param config The parsed {@link DisplayConfiguration} from the device-specific XML.
     * @param res System {@link Resources} for loading global fallbacks.
     * @return A fully populated {@link BrightnessAnimationConfigData} instance.
     */
    public static BrightnessAnimationConfigData loadBrightnessAnimationConfigData(
            @Nullable DisplayConfiguration config, Resources res) {
        return new BrightnessAnimationConfigData(
                RampRates.load(config, res),
                RampDurations.load(config, res));
    }

    /**
     * Loads default brightness animation ramp values from global config.xml
     * resources.
     *
     * @param res System {@link Resources} for loading global values.
     * @param fallbackReasonFlags The bitmask flags of fallback reasons encountered so far.
     * @return A {@link BrightnessAnimationConfigData} populated with global fallback values.
     */
    public static BrightnessAnimationConfigData loadFromConfigXml(Resources res,
            int fallbackReasonFlags) {
        return new BrightnessAnimationConfigData(
                RampRates.loadFromConfigXml(res, fallbackReasonFlags),
                RampDurations.loadFromConfigXml(res, fallbackReasonFlags));
    }

    /**
     * Loads default brightness animation ramp values when no display config or xml
     * config is available.
     *
     * @param fallbackReasonFlags The bitmask flags of fallback reasons encountered so far.
     * @return A {@link BrightnessAnimationConfigData} populated with static default values.
     */
    public static BrightnessAnimationConfigData loadDefaultValues(int fallbackReasonFlags) {
        return new BrightnessAnimationConfigData(
                RampRates.loadDefaultValues(fallbackReasonFlags),
                RampDurations.loadDefaultValues(fallbackReasonFlags));
    }

    private static boolean allNotNull(Object... values) {
        for (Object value : values) {
            if (value == null) return false;
        }
        return true;
    }

    private static boolean anyNotNull(Object... values) {
        for (Object value : values) {
            if (value != null) return true;
        }
        return false;
    }

    @Override
    public String toString() {
        return "  Screen Brightness Animation Ramp Rates:"
                + rates.toString()
                + "\n\n  Screen Brightness Animation Transition Durations:"
                + durations.toString();
    }

    /**
     * Data container for screen brightness animation ramp rates (unit/s).
     */
    public record RampRates(
            float fastDecrease, DisplayConfigSourceReason fastDecreaseReason,
            float fastIncrease, DisplayConfigSourceReason fastIncreaseReason,
            float slowDecrease, DisplayConfigSourceReason slowDecreaseReason,
            float slowIncrease, DisplayConfigSourceReason slowIncreaseReason,
            float slowDecreaseIdle, DisplayConfigSourceReason slowDecreaseIdleReason,
            float slowIncreaseIdle, DisplayConfigSourceReason slowIncreaseIdleReason) {

        /**
         * Loads default ramp durations when no display config or xml resources are available.
         */
        public static RampRates loadDefaultValues(int fallbackReasonFlags) {
            int flags = DisplayConfigSourceReason.SOURCE_DEFAULT | fallbackReasonFlags;
            DisplayConfigSourceReason reason = new DisplayConfigSourceReason(flags);
            return new RampRates(
                    DEFAULT_RATE, reason, DEFAULT_RATE, reason,
                    DEFAULT_RATE, reason, DEFAULT_RATE, reason,
                    DEFAULT_RATE, reason, DEFAULT_RATE, reason);
        }

        /**
         * Loads default ramp rates from global config.xml resources.
         */
        public static RampRates loadFromConfigXml(Resources res, int fallbackReasonFlags) {
            float fastUp = BrightnessSynchronizer.brightnessIntToFloat(
                    res.getInteger(com.android.internal.R
                            .integer.config_brightness_ramp_rate_fast));
            float slowUp = BrightnessSynchronizer.brightnessIntToFloat(
                    res.getInteger(com.android.internal.R
                            .integer.config_brightness_ramp_rate_slow));
            DisplayConfigSourceReason reason = new DisplayConfigSourceReason(
                    DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
                    fallbackReasonFlags);
            return new RampRates(fastUp, reason, fastUp, reason, slowUp, reason, slowUp, reason,
                    slowUp, reason, slowUp, reason);
        }

        /**
         * Loads ramp rates from display config or falls back to system resources.
         *
         * @param config The parsed {@link DisplayConfiguration} from the device-specific XML.
         * @param res System {@link Resources} for loading global fallbacks.
         * @return A fully populated {@link RampRates} instance with accumulated fallback reasons.
         */
        public static RampRates load(@Nullable DisplayConfiguration config, Resources res) {
            BigDecimal fastDownDecimal =
                    config == null ? null : config.getScreenBrightnessRampFastDecrease();
            BigDecimal fastUpDecimal =
                    config == null ? null : config.getScreenBrightnessRampFastIncrease();
            BigDecimal slowDownDecimal =
                    config == null ? null : config.getScreenBrightnessRampSlowDecrease();
            BigDecimal slowUpDecimal =
                    config == null ? null : config.getScreenBrightnessRampSlowIncrease();

            float fastDecrease;
            float fastIncrease;
            float slowDecrease;
            float slowIncrease;
            DisplayConfigSourceReason fastDecreaseReason;
            DisplayConfigSourceReason fastIncreaseReason;
            DisplayConfigSourceReason slowDecreaseReason;
            DisplayConfigSourceReason slowIncreaseReason;

            if (allNotNull(fastDownDecimal, fastUpDecimal, slowDownDecimal, slowUpDecimal)) {
                fastDecrease = fastDownDecimal.floatValue();
                fastIncrease = fastUpDecimal.floatValue();
                slowDecrease = slowDownDecimal.floatValue();
                slowIncrease = slowUpDecimal.floatValue();

                if (fastDecrease < 0 || fastIncrease < 0 || slowDecrease < 0 || slowIncrease < 0) {
                    Slog.w(TAG, "Per display brightness ramp values ignored because "
                            + "at least one value is negative in display device config");
                    int fallbackFlags = DisplayConfigSourceReason.REASON_DISPLAY_INVALID;
                    RampRates fallbackRates = loadFromConfigXml(res, fallbackFlags);
                    fastDecrease = fallbackRates.fastDecrease();
                    fastIncrease = fallbackRates.fastIncrease();
                    slowDecrease = fallbackRates.slowDecrease();
                    slowIncrease = fallbackRates.slowIncrease();
                    fastDecreaseReason = fallbackRates.fastDecreaseReason();
                    fastIncreaseReason = fallbackRates.fastIncreaseReason();
                    slowDecreaseReason = fallbackRates.slowDecreaseReason();
                    slowIncreaseReason = fallbackRates.slowIncreaseReason();
                } else {
                    DisplayConfigSourceReason normalReason = new DisplayConfigSourceReason(
                            DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
                            DisplayConfigSourceReason.REASON_NONE);
                    fastDecreaseReason = normalReason;
                    fastIncreaseReason = normalReason;
                    slowDecreaseReason = normalReason;
                    slowIncreaseReason = normalReason;
                }
            } else {
                if (anyNotNull(fastDownDecimal, fastUpDecimal, slowDownDecimal, slowUpDecimal)) {
                    Slog.w(TAG, "Per display brightness ramp values ignored because not all "
                            + "values are present in display device config");
                }
                int fallbackFlags = DisplayConfigSourceReason.REASON_DISPLAY_MISSING;
                RampRates fallbackRates = loadFromConfigXml(res, fallbackFlags);
                fastDecrease = fallbackRates.fastDecrease();
                fastIncrease = fallbackRates.fastIncrease();
                slowDecrease = fallbackRates.slowDecrease();
                slowIncrease = fallbackRates.slowIncrease();
                fastDecreaseReason = fallbackRates.fastDecreaseReason();
                fastIncreaseReason = fallbackRates.fastIncreaseReason();
                slowDecreaseReason = fallbackRates.slowDecreaseReason();
                slowIncreaseReason = fallbackRates.slowIncreaseReason();
            }

            BigDecimal slowDownDecimalIdle =
                    config == null ? null : config.getScreenBrightnessRampSlowDecreaseIdle();
            BigDecimal slowUpDecimalIdle =
                    config == null ? null : config.getScreenBrightnessRampSlowIncreaseIdle();

            float slowDecreaseIdle;
            float slowIncreaseIdle;
            DisplayConfigSourceReason slowDecreaseIdleReason;
            DisplayConfigSourceReason slowIncreaseIdleReason;

            if (allNotNull(slowDownDecimalIdle, slowUpDecimalIdle)) {
                slowDecreaseIdle = slowDownDecimalIdle.floatValue();
                slowIncreaseIdle = slowUpDecimalIdle.floatValue();

                if (slowDecreaseIdle < 0 || slowIncreaseIdle < 0) {
                    Slog.w(TAG, "Per display idle brightness ramp values ignored because "
                            + "at least one value is negative in display device config");
                    slowDecreaseIdle = slowDecrease;
                    slowIncreaseIdle = slowIncrease;
                    slowDecreaseIdleReason = new DisplayConfigSourceReason(
                            slowDecreaseReason.flags()
                                    | DisplayConfigSourceReason.REASON_IDLE_INVALID);
                    slowIncreaseIdleReason = new DisplayConfigSourceReason(
                            slowIncreaseReason.flags()
                                    | DisplayConfigSourceReason.REASON_IDLE_INVALID);
                } else {
                    DisplayConfigSourceReason idleReason = new DisplayConfigSourceReason(
                            DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
                            DisplayConfigSourceReason.REASON_NONE);
                    slowDecreaseIdleReason = idleReason;
                    slowIncreaseIdleReason = idleReason;
                }
            } else {
                if (anyNotNull(slowDownDecimalIdle, slowUpDecimalIdle)) {
                    Slog.w(TAG, "Per display idle brightness ramp values "
                            + "ignored because not all "
                            + "values are present in display device config");
                }
                slowDecreaseIdle = slowDecrease;
                slowIncreaseIdle = slowIncrease;
                slowDecreaseIdleReason = new DisplayConfigSourceReason(
                        slowDecreaseReason.flags()
                                | DisplayConfigSourceReason.REASON_IDLE_MISSING);
                slowIncreaseIdleReason = new DisplayConfigSourceReason(
                        slowIncreaseReason.flags()
                                | DisplayConfigSourceReason.REASON_IDLE_MISSING);
            }

            return new RampRates(fastDecrease, fastDecreaseReason, fastIncrease,
                    fastIncreaseReason, slowDecrease, slowDecreaseReason,
                    slowIncrease, slowIncreaseReason, slowDecreaseIdle,
                    slowDecreaseIdleReason, slowIncreaseIdle, slowIncreaseIdleReason);
        }

        // TODO: ag/539578109 -> deprecate "toString" method
        @Override
        public String toString() {
            return String.format(
                    "\n  | %-25s | %-15s | %-80s |\n"
                            + "  | ------------------------- | --------------- | ----------"
                            + "------------------------------------------------------"
                            + "---------------- |\n"
                            + "  | %-25s | %-15.2f | %-80s |\n"
                            + "  | %-25s | %-15.2f | %-80s |\n"
                            + "  | %-25s | %-15.2f | %-80s |\n"
                            + "  | %-25s | %-15.2f | %-80s |\n"
                            + "  | %-25s | %-15.2f | %-80s |\n"
                            + "  | %-25s | %-15.2f | %-80s |",
                    "Parameter", "Value", "Source Reason",
                    "Fast Decrease", fastDecrease, fastDecreaseReason,
                    "Fast Increase", fastIncrease, fastIncreaseReason,
                    "Slow Decrease", slowDecrease, slowDecreaseReason,
                    "Slow Increase", slowIncrease, slowIncreaseReason,
                    "Slow Decrease (Idle)", slowDecreaseIdle, slowDecreaseIdleReason,
                    "Slow Increase (Idle)", slowIncreaseIdle, slowIncreaseIdleReason
            );
        }
    }

    /**
     * Data container for screen brightness animation transition duration ceilings
     * (ms).
     */
    public record RampDurations(
            long decreaseMaxMillis, DisplayConfigSourceReason decreaseMaxMillisReason,
            long increaseMaxMillis, DisplayConfigSourceReason increaseMaxMillisReason,
            long decreaseMaxIdleMillis, DisplayConfigSourceReason decreaseMaxIdleMillisReason,
            long increaseMaxIdleMillis, DisplayConfigSourceReason increaseMaxIdleMillisReason) {

        /**
         * Loads default ramp durations when no display config or xml resources are available.
         *
         * @param fallbackReasonFlags The bitmask flags of fallback reasons encountered so far.
         * @return A {@link RampDurations} populated with static default durations.
         */
        public static RampDurations loadDefaultValues(int fallbackReasonFlags) {
            int flags = DisplayConfigSourceReason.SOURCE_DEFAULT | fallbackReasonFlags;
            DisplayConfigSourceReason reason = new DisplayConfigSourceReason(flags);
            return new RampDurations(
                    DEFAULT_DURATION_CEILING_MILLIS, reason,
                    DEFAULT_DURATION_CEILING_MILLIS, reason,
                    DEFAULT_DURATION_CEILING_MILLIS, reason,
                    DEFAULT_DURATION_CEILING_MILLIS, reason);
        }

        /**
         * Loads default ramp durations from global config.xml resources, defaulting to 0ms.
         *
         * @param res System {@link Resources} for loading global resources.
         * @param fallbackReasonFlags The bitmask flags of fallback reasons encountered so far.
         * @return A {@link RampDurations} populated with global fallback durations.
         */
        public static RampDurations loadFromConfigXml(Resources res, int fallbackReasonFlags) {
            int flags = fallbackReasonFlags | DisplayConfigSourceReason.REASON_GLOBAL_MISSING;
            return loadDefaultValues(flags);
        }

        /**
         * Loads ramp durations from display config, defaulting to 0ms when not
         * specified.
         */
        public static RampDurations load(@Nullable DisplayConfiguration config, Resources res) {
            BigInteger increaseMax =
                    config == null ? null : config.getScreenBrightnessRampIncreaseMaxMillis();
            BigInteger decreaseMax =
                    config == null ? null : config.getScreenBrightnessRampDecreaseMaxMillis();

            long increaseMaxVal;
            long decreaseMaxVal;
            DisplayConfigSourceReason increaseMaxMillisReason;
            DisplayConfigSourceReason decreaseMaxMillisReason;

            if (allNotNull(increaseMax, decreaseMax)) {
                increaseMaxVal = increaseMax.longValue();
                decreaseMaxVal = decreaseMax.longValue();

                if (increaseMaxVal < 0 || decreaseMaxVal < 0) {
                    Slog.w(TAG, "Per display duration ceiling values ignored because "
                            + "at least one value is negative in display device config");
                    int fallbackFlags = DisplayConfigSourceReason.REASON_DISPLAY_INVALID;
                    RampDurations fallbackDurations = loadFromConfigXml(res, fallbackFlags);
                    increaseMaxVal = fallbackDurations.increaseMaxMillis();
                    decreaseMaxVal = fallbackDurations.decreaseMaxMillis();
                    increaseMaxMillisReason = fallbackDurations.increaseMaxMillisReason();
                    decreaseMaxMillisReason = fallbackDurations.decreaseMaxMillisReason();
                } else {
                    DisplayConfigSourceReason normalReason = new DisplayConfigSourceReason(
                            DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
                            DisplayConfigSourceReason.REASON_NONE);
                    increaseMaxMillisReason = normalReason;
                    decreaseMaxMillisReason = normalReason;
                }
            } else {
                if (anyNotNull(increaseMax, decreaseMax)) {
                    Slog.w(TAG, "Per display duration ceiling values ignored because not all "
                            + "values are present in display device config");
                }
                int fallbackFlags = DisplayConfigSourceReason.REASON_DISPLAY_MISSING;
                RampDurations fallbackDurations = loadFromConfigXml(res, fallbackFlags);
                increaseMaxVal = fallbackDurations.increaseMaxMillis();
                decreaseMaxVal = fallbackDurations.decreaseMaxMillis();
                increaseMaxMillisReason = fallbackDurations.increaseMaxMillisReason();
                decreaseMaxMillisReason = fallbackDurations.decreaseMaxMillisReason();
            }

            BigInteger increaseMaxIdle =
                    config == null ? null : config.getScreenBrightnessRampIncreaseMaxIdleMillis();
            BigInteger decreaseMaxIdle =
                    config == null ? null : config.getScreenBrightnessRampDecreaseMaxIdleMillis();

            long increaseMaxIdleVal;
            long decreaseMaxIdleVal;
            DisplayConfigSourceReason increaseMaxIdleMillisReason;
            DisplayConfigSourceReason decreaseMaxIdleMillisReason;

            if (allNotNull(increaseMaxIdle, decreaseMaxIdle)) {
                increaseMaxIdleVal = increaseMaxIdle.longValue();
                decreaseMaxIdleVal = decreaseMaxIdle.longValue();

                if (increaseMaxIdleVal < 0 || decreaseMaxIdleVal < 0) {
                    Slog.w(TAG, "Per display idle duration ceiling values ignored because "
                            + "at least one value is negative in display device config");
                    increaseMaxIdleVal = increaseMaxVal;
                    decreaseMaxIdleVal = decreaseMaxVal;
                    increaseMaxIdleMillisReason = new DisplayConfigSourceReason(
                            increaseMaxMillisReason.flags()
                                    | DisplayConfigSourceReason.REASON_IDLE_INVALID);
                    decreaseMaxIdleMillisReason = new DisplayConfigSourceReason(
                            decreaseMaxMillisReason.flags()
                                    | DisplayConfigSourceReason.REASON_IDLE_INVALID);
                } else {
                    DisplayConfigSourceReason idleReason = new DisplayConfigSourceReason(
                            DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
                            DisplayConfigSourceReason.REASON_NONE);
                    increaseMaxIdleMillisReason = idleReason;
                    decreaseMaxIdleMillisReason = idleReason;
                }
            } else {
                if (anyNotNull(increaseMaxIdle, decreaseMaxIdle)) {
                    Slog.w(TAG, "Per display idle duration ceiling values ignored "
                            + "because not all values are present in display device config");
                }
                increaseMaxIdleVal = increaseMaxVal;
                decreaseMaxIdleVal = decreaseMaxVal;
                increaseMaxIdleMillisReason = new DisplayConfigSourceReason(
                        increaseMaxMillisReason.flags()
                                | DisplayConfigSourceReason.REASON_IDLE_MISSING);
                decreaseMaxIdleMillisReason = new DisplayConfigSourceReason(
                        decreaseMaxMillisReason.flags()
                                | DisplayConfigSourceReason.REASON_IDLE_MISSING);
            }

            return new RampDurations(decreaseMaxVal, decreaseMaxMillisReason, increaseMaxVal,
                    increaseMaxMillisReason, decreaseMaxIdleVal, decreaseMaxIdleMillisReason,
                    increaseMaxIdleVal, increaseMaxIdleMillisReason);
        }

        // TODO: ag/539578109 -> deprecate "toString" method
        @Override
        public String toString() {
            return String.format(
                    "\n  | %-25s | %-15s | %-80s |\n"
                            + "  | ------------------------- | --------------- | ----------"
                            + "------------------------------------------------------"
                            + "---------------- |\n"
                            + "  | %-25s | %-15d | %-80s |\n"
                            + "  | %-25s | %-15d | %-80s |\n"
                            + "  | %-25s | %-15d | %-80s |\n"
                            + "  | %-25s | %-15d | %-80s |",
                    "Parameter", "Value (ms)", "Source Reason",
                    "Decrease Max", decreaseMaxMillis, decreaseMaxMillisReason,
                    "Increase Max", increaseMaxMillis, increaseMaxMillisReason,
                    "Decrease Max (Idle)", decreaseMaxIdleMillis, decreaseMaxIdleMillisReason,
                    "Increase Max (Idle)", increaseMaxIdleMillis, increaseMaxIdleMillisReason
            );
        }
    }
}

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
    private static final RampDurations DEFAULT_RAMP_DURATIONS = new RampDurations(
            DEFAULT_DURATION_CEILING_MILLIS, DEFAULT_DURATION_CEILING_MILLIS,
            DEFAULT_DURATION_CEILING_MILLIS, DEFAULT_DURATION_CEILING_MILLIS);
    private static final RampRates DEFAULT_RAMP_RATES = new RampRates(
            DEFAULT_RATE, DEFAULT_RATE, DEFAULT_RATE, DEFAULT_RATE,
            DEFAULT_RATE, DEFAULT_RATE);

    /**
     * Loads brightness animation ramp values from display device config XML, with
     * fallbacks to interactive ramps and global config.xml resources when needed.
     */
    public static BrightnessAnimationConfigData loadBrightnessAnimationConfigData(
            DisplayConfiguration config, Resources res) {
        return new BrightnessAnimationConfigData(
                RampRates.load(config, res),
                RampDurations.load(config, res));
    }

    /**
     * Loads default brightness animation ramp values from global config.xml
     * resources.
     */
    public static BrightnessAnimationConfigData loadFromConfigXml(Resources res) {
        return new BrightnessAnimationConfigData(
                RampRates.loadFromConfigXml(res), DEFAULT_RAMP_DURATIONS);
    }

    /**
     * Loads default brightness animation ramp values when no display config or xml
     * config is available.
     */
    public static BrightnessAnimationConfigData loadDefaultValues() {
        return new BrightnessAnimationConfigData(
                DEFAULT_RAMP_RATES, DEFAULT_RAMP_DURATIONS);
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

    /**
     * Data container for screen brightness animation ramp rates (unit/s).
     */
    public record RampRates(
            float fastDecrease,
            float fastIncrease,
            float slowDecrease,
            float slowIncrease,
            float slowDecreaseIdle,
            float slowIncreaseIdle) {
        /**
         * Loads default ramp rates from global config.xml resources...
         */
        public static RampRates loadFromConfigXml(Resources res) {
            float fastUp = BrightnessSynchronizer.brightnessIntToFloat(
                    res.getInteger(com.android.internal.R
                            .integer.config_brightness_ramp_rate_fast));
            float slowUp = BrightnessSynchronizer.brightnessIntToFloat(
                    res.getInteger(com.android.internal.R
                            .integer.config_brightness_ramp_rate_slow));
            return new RampRates(fastUp, fastUp, slowUp, slowUp, slowUp, slowUp);
        }

        /**
         * Loads ramp rates from display config or falls back to system resources.
         */
        public static RampRates load(DisplayConfiguration config, Resources res) {
            BigDecimal fastDownDecimal = config.getScreenBrightnessRampFastDecrease();
            BigDecimal fastUpDecimal = config.getScreenBrightnessRampFastIncrease();
            BigDecimal slowDownDecimal = config.getScreenBrightnessRampSlowDecrease();
            BigDecimal slowUpDecimal = config.getScreenBrightnessRampSlowIncrease();

            float fastDecrease;
            float fastIncrease;
            float slowDecrease;
            float slowIncrease;
            float slowDecreaseIdle;
            float slowIncreaseIdle;

            if (allNotNull(fastDownDecimal, fastUpDecimal, slowDownDecimal, slowUpDecimal)) {
                fastDecrease = fastDownDecimal.floatValue();
                fastIncrease = fastUpDecimal.floatValue();
                slowDecrease = slowDownDecimal.floatValue();
                slowIncrease = slowUpDecimal.floatValue();
            } else {
                if (anyNotNull(fastDownDecimal, fastUpDecimal, slowDownDecimal, slowUpDecimal)) {
                    Slog.w(TAG, "Per display brightness ramp values ignored because not all "
                            + "values are present in display device config");
                }
                RampRates fallback = loadFromConfigXml(res);
                fastDecrease = fallback.fastDecrease();
                fastIncrease = fallback.fastIncrease();
                slowDecrease = fallback.slowDecrease();
                slowIncrease = fallback.slowIncrease();
            }

            BigDecimal slowDownDecimalIdle = config.getScreenBrightnessRampSlowDecreaseIdle();
            BigDecimal slowUpDecimalIdle = config.getScreenBrightnessRampSlowIncreaseIdle();

            if (allNotNull(slowDownDecimalIdle, slowUpDecimalIdle)) {
                slowDecreaseIdle = slowDownDecimalIdle.floatValue();
                slowIncreaseIdle = slowUpDecimalIdle.floatValue();
            } else {
                if (anyNotNull(slowDownDecimalIdle, slowUpDecimalIdle)) {
                    Slog.w(TAG, "Per display idle brightness ramp values ignored because not all "
                            + "values are present in display device config");
                }
                slowDecreaseIdle = slowDecrease;
                slowIncreaseIdle = slowIncrease;
            }

            return new RampRates(fastDecrease, fastIncrease, slowDecrease, slowIncrease,
                    slowDecreaseIdle, slowIncreaseIdle);
        }
    }

    /**
     * Data container for screen brightness animation transition duration ceilings
     * (ms).
     */
    public record RampDurations(
            long decreaseMaxMillis,
            long increaseMaxMillis,
            long decreaseMaxIdleMillis,
            long increaseMaxIdleMillis) {
        /**
         * Loads ramp durations from display config, defaulting to 0ms when not
         * specified.
         */
        public static RampDurations load(DisplayConfiguration config, Resources res) {
            long increaseMaxVal = DEFAULT_DURATION_CEILING_MILLIS;
            long decreaseMaxVal = DEFAULT_DURATION_CEILING_MILLIS;
            long increaseMaxIdleVal = DEFAULT_DURATION_CEILING_MILLIS;
            long decreaseMaxIdleVal = DEFAULT_DURATION_CEILING_MILLIS;

            BigInteger increaseMax = config.getScreenBrightnessRampIncreaseMaxMillis();
            BigInteger decreaseMax = config.getScreenBrightnessRampDecreaseMaxMillis();

            if (allNotNull(increaseMax, decreaseMax)) {
                increaseMaxVal = increaseMax.longValue();
                decreaseMaxVal = decreaseMax.longValue();
                increaseMaxIdleVal = increaseMaxVal;
                decreaseMaxIdleVal = decreaseMaxVal;
            } else {
                if (anyNotNull(increaseMax, decreaseMax)) {
                    Slog.w(TAG, "Per display duration ceiling values ignored because not all "
                            + "values are present in display device config");
                }
            }

            BigInteger increaseMaxIdle = config.getScreenBrightnessRampIncreaseMaxIdleMillis();
            BigInteger decreaseMaxIdle = config.getScreenBrightnessRampDecreaseMaxIdleMillis();

            if (allNotNull(increaseMaxIdle, decreaseMaxIdle)) {
                increaseMaxIdleVal = increaseMaxIdle.longValue();
                decreaseMaxIdleVal = decreaseMaxIdle.longValue();
            } else {
                if (anyNotNull(increaseMaxIdle, decreaseMaxIdle)) {
                    Slog.w(TAG, "Per display idle duration ceiling values ignored because not all "
                            + "values are present in display device config");
                }
            }

            return new RampDurations(decreaseMaxVal, increaseMaxVal,
                    decreaseMaxIdleVal, increaseMaxIdleVal);
        }
    }
}

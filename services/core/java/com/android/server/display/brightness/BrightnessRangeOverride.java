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

package com.android.server.display.brightness;

import static android.os.PowerManager.BRIGHTNESS_MAX;
import static android.os.PowerManager.BRIGHTNESS_MIN;

import android.annotation.FloatRange;
import android.hardware.display.BrightnessRangeOverrideRequest;
import android.os.IBinder;

import com.android.internal.display.BrightnessSynchronizer;

/**
 * Represents a request to override the display brightness range.
 *
 * @param minBrightness           The minimum brightness value in the system scale.
 * @param maxBrightness           The maximum brightness value in the system scale.
 * @param reason                  The reason for the override.
 * @param animationDurationMillis The duration of the brightness animation in milliseconds.
 * @param token                   The caller's token.
 */
public record BrightnessRangeOverride(
        @FloatRange(from = 0f, to = 1f) float minBrightness,
        @FloatRange(from = 0f, to = 1f) float maxBrightness,
        @BrightnessRangeOverrideRequest.Reason int reason,
        long animationDurationMillis,
        IBinder token) {

    /** Returns true if {@link #animationDurationMillis} is set. */
    public boolean hasCustomAnimationDuration() {
        return animationDurationMillis != BrightnessRangeOverrideRequest.ANIMATION_DURATION_UNSET;
    }

    /**
     * Returns true if min/max brightness fields are set to
     * {@link android.os.PowerManager#BRIGHTNESS_MIN} and
     * {@link android.os.PowerManager#BRIGHTNESS_MAX}.
     */
    public boolean isFullBrightnessRange() {
        return BrightnessSynchronizer.floatEquals(minBrightness, BRIGHTNESS_MIN)
                && BrightnessSynchronizer.floatEquals(maxBrightness, BRIGHTNESS_MAX);
    }

    @Override
    public String toString() {
        return "BrightnessRangeOverride{"
                + "reason=" + BrightnessRangeOverrideRequest.reasonToString(reason)
                + ", minBrightness=" + minBrightness
                + ", maxBrightness=" + maxBrightness
                + ", animationDurationMillis=" + animationDurationMillis
                + '}';
    }
}

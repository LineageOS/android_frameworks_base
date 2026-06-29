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

package com.android.internal.vibrator.persistencev2;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.VibrationEffect;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Locale;

@android.ravenwood.annotation.RavenwoodKeepWholeClass
public final class XmlConstants {

    public static final String NAMESPACE = null;

    public static final String TAG_HAPTIC_PATTERN = "hapticPattern";
    public static final String TAG_HAPTIC_EFFECT = "hapticEffect";
    public static final String TAG_EVENT = "event";
    public static final String TAG_BASIC_ENVELOPE = "basicEnvelope";
    public static final String TAG_ADVANCED_ENVELOPE = "advancedEnvelope";
    public static final String TAG_BEATING_ENVELOPE = "beatingEnvelope";
    public static final String TAG_PRESET = "preset";
    public static final String TAG_CONTROL_POINT = "controlPoint";

    public static final String ATTRIBUTE_VERSION = "version";
    public static final String ATTRIBUTE_REPETITIONS = "repetitions";
    public static final String ATTRIBUTE_DURATION_MILLIS = "durationMillis";
    public static final String ATTRIBUTE_START_TIME_MILLIS = "startTimeMillis";
    public static final String ATTRIBUTE_INITIAL_SHARPNESS = "initialSharpness";
    public static final String ATTRIBUTE_INITIAL_FREQUENCY = "initialFrequency";
    public static final String ATTRIBUTE_SHARPNESS = "sharpness";
    public static final String ATTRIBUTE_BEATS_PER_SECOND = "beatsPerSecond";
    public static final String ATTRIBUTE_INTENSITY = "intensity";
    public static final String ATTRIBUTE_SCALE = "scale";
    public static final String ATTRIBUTE_AMPLITUDE = "amplitude";
    public static final String ATTRIBUTE_AMPLITUDE_SCALE = "amplitudeScale";
    public static final String ATTRIBUTE_FREQUENCY_HZ = "frequencyHz";
    public static final String ATTRIBUTE_PRESET_ENUM = "presetEnum";

    public static final int REPETITIONS_INFINITE = -1;


    /** Represent supported values for attribute presetEnum in {@link #TAG_PRESET} */
    public enum PresetEnum {
        CLICK(VibrationEffect.Preset.PRESET_CLICK),
        TICK(VibrationEffect.Preset.PRESET_TICK),
        LOW_TICK(VibrationEffect.Preset.PRESET_LOW_TICK);

        private final int mPresetId;

        PresetEnum(int id) {
            mPresetId = id;
        }

        @Nullable
        public static PresetEnum findById(int presetId) {
            for (PresetEnum name : PresetEnum.values()) {
                if (name.mPresetId == presetId) {
                    return name;
                }
            }
            return null;
        }

        @Nullable
        public static PresetEnum findByName(@NonNull String presetName) {
            try {
                return PresetEnum.valueOf(presetName.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        public int getPresetId() {
            return mPresetId;
        }

        @Override
        public String toString() {
            return name();
        }
    }
}

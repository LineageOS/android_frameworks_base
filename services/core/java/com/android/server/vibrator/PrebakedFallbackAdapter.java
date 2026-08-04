/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.vibrator;

import static android.os.Vibrator.VIBRATION_EFFECT_SUPPORT_YES;

import android.os.VibrationEffect;
import android.os.VibratorInfo;
import android.os.vibrator.Flags;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationConfig;
import android.os.vibrator.VibrationEffectSegment;
import android.util.Slog;
import android.util.SparseArray;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Adapter that replaces unsupported {@link PrebakedSegment} with fallback. */
final class PrebakedFallbackAdapter implements VibrationSegmentsAdapter {
    private static final String TAG = "PrebakedFallbackAdapter";

    private final SparseArray<VibrationEffect> mFallbackEffects;
    private final VibrationConfig mVibrationConfig;
    private final int mDefaultAmplitude;

    PrebakedFallbackAdapter(SparseArray<VibrationEffect> fallbackEffects,
            VibrationConfig vibrationConfig) {
        mFallbackEffects = fallbackEffects;
        mVibrationConfig = vibrationConfig;
        mDefaultAmplitude = vibrationConfig != null
                ? vibrationConfig.getDefaultVibrationAmplitude()
                : VibrationEffect.DEFAULT_AMPLITUDE;
    }

    @Override
    public int adaptToVibrator(VibratorInfo info, List<VibrationEffectSegment> segments,
            int repeatIndex, long repeatingDurationMillis) {
        for (int i = 0; i < segments.size(); i++) {
            if (!(segments.get(i) instanceof PrebakedSegment prebaked)) {
                continue;
            }
            int effectId = prebaked.getEffectId();
            if (info.isEffectSupported(effectId) == VIBRATION_EFFECT_SUPPORT_YES
                    || !prebaked.shouldFallback()) {
                continue;
            }
            VibrationEffect fallback = mFallbackEffects.get(effectId);
            if (!(fallback instanceof VibrationEffect.Composed composedFallback)) {
                continue;
            }
            List<VibrationEffectSegment> fallbackSegments =
                    new ArrayList<>(composedFallback.getSegments());
            long startTimeMillis = prebaked.getStartTimeMillis();
            if (startTimeMillis >= 0) {
                for (int j = 0; j < fallbackSegments.size(); j++) {
                    VibrationEffectSegment segment = fallbackSegments.get(j);
                    if (segment instanceof PrimitiveSegment) {
                        Slog.wtf(TAG, "Found PrimitiveSegment in fallback effect for "
                                + "PrebakedSegment. This co-existence should not happen.");
                        continue;
                    }
                    long segmentStartTimeMillis = segment.getStartTimeMillis();
                    long newStartTimeMillis = segmentStartTimeMillis;
                    if (segmentStartTimeMillis >= 0) {
                        newStartTimeMillis += startTimeMillis;
                    } else if (j == 0) {
                        // If the first segment has a negative start time, set it to the start time
                        // of the PrebakedSegment.
                        newStartTimeMillis = startTimeMillis;
                    }
                    fallbackSegments.set(j, segment.applyStartTime(newStartTimeMillis));
                }
            } else { // startTimeMillis < 0
                for (int j = 0; j < fallbackSegments.size(); j++) {
                    if (fallbackSegments.get(j) instanceof PrimitiveSegment) {
                        Slog.wtf(TAG, "Found PrimitiveSegment in fallback effect for "
                                + "PrebakedSegment. This co-existence should not happen.");
                        continue;
                    }
                    if (fallbackSegments.get(j).getStartTimeMillis() >= 0) {
                        Slog.wtf(TAG, "Found non-negative start time in fallback effect for "
                                + "PrebakedSegment without start time. This is not supported and "
                                + "should not happen.");
                        fallbackSegments.set(j, fallbackSegments.get(j).applyStartTime(-1));
                    }
                }
            }

            // Resolve default amplitudes and scale step segments in fallbackSegments by the
            // vibration scale factor corresponding to the PrebakedSegment's effect strength.
            // This ensures that fallback vibrations respect both the device default amplitude and
            // the intended effect strength (e.g. LIGHT click vs STRONG click), avoiding full-power
            // playback.
            if (Flags.fixClickFallbackAmplitudeIssue()) {
                float scaleFactor = getVibrationScaleFactor(prebaked.getEffectStrength());
                for (int j = 0; j < fallbackSegments.size(); j++) {
                    if (fallbackSegments.get(j) instanceof StepSegment step) {
                        fallbackSegments.set(j, step.resolve(mDefaultAmplitude).scale(scaleFactor));
                    }
                }
            }
            segments.remove(i);
            segments.addAll(i, fallbackSegments);
            int segmentsAdded = fallbackSegments.size() - 1;
            if (repeatIndex > i) {
                repeatIndex += segmentsAdded;
            }
            i += segmentsAdded;
        }
        return repeatIndex;
    }

    private float getVibrationScaleFactor(int effectStrength) {
        if (mVibrationConfig == null) {
            return 1.0f;
        }
        int intensity = VibrationAdapterUtil.effectStrengthToIntensity(effectStrength);
        return mVibrationConfig.getVibrationScaleFactor(intensity, 1.0f);
    }
}

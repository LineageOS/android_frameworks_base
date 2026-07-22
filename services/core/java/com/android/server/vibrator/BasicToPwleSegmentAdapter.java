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

package com.android.server.vibrator;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.hardware.vibrator.IVibrator;
import android.os.VibrationEffect;
import android.os.VibratorInfo;
import android.os.vibrator.BasicPwleSegment;
import android.os.vibrator.Flags;
import android.os.vibrator.PwleSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.util.MathUtils;
import android.util.Pair;
import android.util.Slog;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Adapts {@link BasicPwleSegment} instances to device-specific {@link PwleSegment}
 * representations, considering device capabilities such as the supported frequency range
 * (defined by the intersection points of the frequency-acceleration response curve with the
 * minimum sensitivity threshold) and the maximum achievable sensitivity level.
 *
 * <p>The segments will not be changed if the device doesn't have
 * {@link IVibrator#CAP_COMPOSE_PWLE_EFFECTS_V2}.
 */
final class BasicToPwleSegmentAdapter implements VibrationSegmentsAdapter {
    private static final String TAG = "BasicToPwleSegmentAdapter";

    @Override
    public int adaptToVibrator(VibratorInfo info, List<VibrationEffectSegment> segments,
            int repeatIndex, long repeatingDurationMillis) {
        if (!Flags.normalizedPwleEffects()
                || !info.hasCapability(IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2)) {
            // The vibrator does not have PWLE v2 capability, so keep the segments unchanged.
            return repeatIndex;
        }

        VibratorInfo.FrequencyProfile frequencyProfile = info.getFrequencyProfile();
        if (frequencyProfile.isEmpty()) {
            // The frequency profile has an invalid frequency range, so keep the segments unchanged.
            return repeatIndex;
        }

        float[] frequenciesHz = frequencyProfile.getFrequenciesHz();
        float[] accelerationsGs = frequencyProfile.getOutputAccelerationsGs();

        Pair<Float, Float> frequencyRangeHz = VibrationAdapterUtil.calculateFrequencyRangeHz(
                frequencyProfile);

        if (frequencyRangeHz == null) {
            // Failed to retrieve frequency range, so keep the segments unchanged.
            return repeatIndex;
        }
        float minFrequencyHz = frequencyRangeHz.first;
        float maxFrequencyHz = frequencyRangeHz.second;
        float resonantFrequencyHz = info.getResonantFrequencyHz();
        float maxSensitivityLevel = getMaxSensitivityLevel(frequenciesHz, accelerationsGs,
                minFrequencyHz, maxFrequencyHz);

        for (int i = 0; i < segments.size(); i++) {
            VibrationEffectSegment segment = segments.get(i);
            if (segment instanceof BasicPwleSegment basicPwleSegment) {
                PwleSegment pwleSegment = convertBasicToPwleSegment(frequencyProfile,
                        basicPwleSegment, minFrequencyHz, maxFrequencyHz, resonantFrequencyHz,
                        maxSensitivityLevel);
                segments.set(i, pwleSegment);
            }
        }

        return repeatIndex;
    }

    /**
     * Converts the {@link BasicPwleSegment} to its equivalent {@link PwleSegment} based on the
     * devices capabilities.
     */
    private static PwleSegment convertBasicToPwleSegment(
            @NonNull VibratorInfo.FrequencyProfile frequencyProfile,
            @NonNull BasicPwleSegment basicPwleSegment, float minFrequencyHz, float maxFrequencyHz,
            float resonantFrequencyHz, float maxSensitivityLevel) {

        float startFrequency =
                VibrationAdapterUtil.convertSharpnessToFrequencyHz(
                        basicPwleSegment.getStartSharpness(),
                        minFrequencyHz,
                        maxFrequencyHz,
                        resonantFrequencyHz);
        float endFrequency =
                VibrationAdapterUtil.convertSharpnessToFrequencyHz(
                        basicPwleSegment.getEndSharpness(),
                        minFrequencyHz,
                        maxFrequencyHz,
                        resonantFrequencyHz);

        float startAmplitude = convertIntensityToAmplitude(frequencyProfile,
                basicPwleSegment.getStartIntensity(), startFrequency, maxSensitivityLevel);
        float endAmplitude = convertIntensityToAmplitude(frequencyProfile,
                basicPwleSegment.getEndIntensity(), endFrequency, maxSensitivityLevel);

        return new PwleSegment(startAmplitude, endAmplitude, startFrequency, endFrequency,
                basicPwleSegment.getDuration(), basicPwleSegment.getStartTimeMillis());
    }

    /**
     * Calculates the amplitude for the vibrator, ranging [0.0, 1.0], based on the desired
     * intensity and the vibrator's capabilities at the specified frequency.
     *
     * <p>This method first converts the desired intensity to an equivalent acceleration value
     * based on the maximum sensitivity level within the sharpness range. It then compares this
     * desired acceleration to the maximum acceleration the vibrator can produce at the given
     * frequency.
     *
     * <p>If the desired acceleration exceeds the vibrator's capability, the method returns
     * 1.0 (maximum amplitude). Otherwise, it returns a normalized amplitude value, calculated as
     * the ratio of the desired acceleration to the maximum available acceleration at the given
     * frequency.
     */
    private static float convertIntensityToAmplitude(VibratorInfo.FrequencyProfile frequencyProfile,
            float intensity, float frequencyHz, float maxSensitivityLevel) {
        if (intensity == 0) {
            // Zero intensity should map to zero amplitude (i.e. vibrator off)
            // instead of 0 db SL (i.e. the minimum perceivable output).
            // This is for consistency with waveform envelopes, to ensure effects
            // are able to ramp from/to the vibrator off state.
            return 0;
        }

        float desiredAcceleration = convertIntensityToAccelerationGs(intensity, frequencyHz,
                maxSensitivityLevel);
        float availableAcceleration = frequencyProfile.getOutputAccelerationGs(
                frequencyHz);
        return desiredAcceleration >= availableAcceleration ? 1.0f
                : desiredAcceleration / availableAcceleration;
    }

    private static float getMaxSensitivityLevel(float[] frequenciesHz, float[] accelerationsGs,
            float minFrequencyHz, float maxFrequencyHz) {
        float maxAccelerationGs = Float.MIN_VALUE;
        int maxAccelerationIndex = -1;
        for (int i = 0; i < frequenciesHz.length; i++) {
            float frequency = frequenciesHz[i];
            if (frequency < minFrequencyHz) {
                continue;
            }
            if (frequency > maxFrequencyHz) {
                break;
            }
            if (accelerationsGs[i] > maxAccelerationGs) {
                maxAccelerationGs = accelerationsGs[i];
                maxAccelerationIndex = i;
            }
        }

        return convertDecibelToSensitivityLevel(convertAccelerationToDecibel(maxAccelerationGs),
                frequenciesHz[maxAccelerationIndex]);
    }

    private static float convertIntensityToAccelerationGs(float intensity, float frequencyHz,
            float maxSensitivityLevel) {
        return VibrationAdapterUtil.convertSensitivityLevelToAccelerationGs(
                intensity * maxSensitivityLevel, frequencyHz);
    }

    private static float convertAccelerationToDecibel(float accelerationGs) {
        return (float) (20 * Math.log10(accelerationGs));
    }

    private static float convertDecibelToSensitivityLevel(float db, float frequencyHz) {
        float minPerceptibleDbAtFrequency =
                VibrationAdapterUtil.getMinPerceptibleAccelerationDb(frequencyHz);
        return db - minPerceptibleDbAtFrequency;
    }
}

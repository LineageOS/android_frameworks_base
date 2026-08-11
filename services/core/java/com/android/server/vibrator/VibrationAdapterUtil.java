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

package com.android.server.vibrator;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Trace;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.vibrator.BasicPwleSegment;
import android.os.vibrator.Flags;
import android.os.vibrator.StepSegment;
import android.os.VibratorInfo;
import android.util.MathUtils;
import android.util.Pair;
import android.util.Slog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Utility for mapping continuous vibration effects into discrete StepSegment fallbacks.
 *
 * <p>This provides the core algorithms for translating piecewise linear envelopes into compatible
 * waveforms, managing limits, physical resonant dampening approximations, and Just Noticeable
 * Difference (JND) audio perceptual shifting. Both standard fallbacks and specialized adaptations
 * (like beating envelopes) utilize this pipeline.
 */
final class VibrationAdapterUtil {
    private static final String TAG = "VibrationAdapterUtil";

    private static final int MIN_REQUIRED_SENSITIVITY_DB_SL = 10;
    /**
     * An array of (frequency in Hz, minimum perceptible acceleration in dB) pairs.
     * Each pair represents the minimum output level (in dB) required for a human to perceive the
     * vibration at the corresponding frequency.
     */
    private static final Pair<Float, Float>[] MIN_PERCEPTIBLE_CURVE = new Pair[]{
            Pair.create(0.4f, -97.81f), Pair.create(2.0f, -69.86f),
            Pair.create(3.0f, -62.81f), Pair.create(4.0f, -58.81f),
            Pair.create(5.0f, -56.69f), Pair.create(6.0f, -54.77f),
            Pair.create(7.2f, -52.85f), Pair.create(8.0f, -51.77f),
            Pair.create(8.64f, -50.84f), Pair.create(10.0f, -48.90f),
            Pair.create(10.37f, -48.52f), Pair.create(12.44f, -46.50f),
            Pair.create(14.93f, -44.43f), Pair.create(15.0f, -44.35f),
            Pair.create(17.92f, -41.96f), Pair.create(20.0f, -40.36f),
            Pair.create(21.5f, -39.60f), Pair.create(25.0f, -37.48f),
            Pair.create(25.8f, -36.93f), Pair.create(30.0f, -34.31f),
            Pair.create(35.0f, -33.13f), Pair.create(40.0f, -32.81f),
            Pair.create(50.0f, -31.94f), Pair.create(60.0f, -31.77f),
            Pair.create(70.0f, -31.59f), Pair.create(72.0f, -31.55f),
            Pair.create(80.0f, -31.77f), Pair.create(86.4f, -31.94f),
            Pair.create(90.0f, -31.73f), Pair.create(100.0f, -31.90f),
            Pair.create(103.68f, -31.77f), Pair.create(124.42f, -31.70f),
            Pair.create(149.3f, -31.38f), Pair.create(150.0f, -31.35f),
            Pair.create(179.16f, -31.02f), Pair.create(200.0f, -30.86f),
            Pair.create(215.0f, -30.35f), Pair.create(250.0f, -28.98f),
            Pair.create(258.0f, -28.68f), Pair.create(300.0f, -26.81f),
            Pair.create(400.0f, -19.81f)
    };
    private static final float[] sMinPerceptibleFrequenciesHz =
            new float[MIN_PERCEPTIBLE_CURVE.length];
    private static final float[] sMinPerceptibleAccelerationsDb =
            new float[MIN_PERCEPTIBLE_CURVE.length];

    static {
        // Sort the 'MIN_PERCEPTIBLE_LEVEL' data in ascending order based on the
        // frequency values (first element of each pair).
        Arrays.sort(MIN_PERCEPTIBLE_CURVE, Comparator.comparing(pair -> pair.first));

        for (int i = 0; i < MIN_PERCEPTIBLE_CURVE.length; i++) {
            sMinPerceptibleFrequenciesHz[i] = MIN_PERCEPTIBLE_CURVE[i].first;
            sMinPerceptibleAccelerationsDb[i] = MIN_PERCEPTIBLE_CURVE[i].second;
        }
    }

    private static final float RESONANT_SHARPNESS_RATIO = 0.7f;
    private static final float INV_RESONANT_SHARPNESS_RATIO = 1f / RESONANT_SHARPNESS_RATIO;
    private static final float STEP_JND = 1.5f;
    private static final float MIN_AMPLITUDE_CHANGE = (1f / 255f) - 1e-6f;
    private static final int MIN_STEP_DURATION_MS = 5;
    private static final int PWLE_FALLBACK_STEP_MS = 1;
    private static final int SHORT_ZERO_AMPLITUDE_DURATION_MS = 30;
    private static final float SMALL_AMPLITUDE = 1f / 255f;
    private static final float MIN_AMPLITUDE_FOR_DB_CALCULATION = 0.001f;

    // These values mirror hardware boundaries to secure the system against unbounded memory
    // leaks from arbitrarily large piecewise effect envelopes.
    private static final int FALLBACK_MAX_ENVELOPE_SIZE = 128;
    private static final int FALLBACK_MAX_ENVELOPE_CONTROL_POINT_DURATION_MILLIS = 16383;

    static final class WaveformTransitionPoint {
        final long time;
        final float amplitude;

        WaveformTransitionPoint(long time, float amplitude) {
            this.time = time;
            this.amplitude = amplitude;
        }
    }

    /**
     * Converts a sequence of BasicPwleSegments into a staircase sequence of discrete StepSegments.
     * Maps sharpness to amplitude bounding via Q-factor simulation, groups continuous changes, and
     * steps down based on a JND severity threshold. Returns a set of mid-point rounded
     * StepSegments.
     */
    static List<StepSegment> adaptBasicPwleToStepWaveform(
            List<BasicPwleSegment> basicPwleSegments,
            float qFactor,
            boolean hasAmplitudeControl,
            long startTimeMillis,
            android.os.VibratorInfo info,
            VibrationFallbackTracker tracker) {

        Trace.traceBegin(
                Trace.TRACE_TAG_VIBRATOR, "VibrationAdapterUtil.basicPwleToWaveform");
        try {
            // 1. Duration Truncation Setup: Limit the overall fallback duration to protect system
            // resources from excessively long calculations. The limit is based on the theoretical
            // maximum duration of a fully supported PWLE composition (max size * max duration).
            long maxDuration = getOverallFallbackDurationLimitMs(info);

            float invQ = 1f / qFactor;

            List<WaveformTransitionPoint> detectedSteps = new ArrayList<>();

            // 2. JND Step Detection: Detect JND (Just Noticeable Difference) transition points.
            // We start by adding the initial transition point at t=0 based on the first segment.
            BasicPwleSegment firstPwleSegment = basicPwleSegments.get(0);
            float initialAmplitude =
                    generateAmplitude(
                            firstPwleSegment.getStartIntensity(),
                            firstPwleSegment.getStartSharpness(),
                            invQ);
            detectedSteps.add(new WaveformTransitionPoint(0, initialAmplitude));

            boolean truncated = false;
            long originalTotalDuration = 0;
            for (BasicPwleSegment segment : basicPwleSegments) {
                originalTotalDuration += segment.getDuration();
            }

            // Run the interpolation loop: Interpolate segments into 1ms steps, converting
            // intensity/sharpness to amplitude, and detect transition points while enforcing
            // the overall duration limit.
            long accumulatedDuration = 0;
            for (BasicPwleSegment segment : basicPwleSegments) {
                long segmentDuration = segment.getDuration();
                long allowedDuration = segmentDuration;

                if (segmentDuration > maxDuration - accumulatedDuration) {
                    allowedDuration = maxDuration - accumulatedDuration;
                    truncated = true;
                    if (allowedDuration <= 0) {
                        break;
                    }
                }

                int numSteps = (int) (segmentDuration / PWLE_FALLBACK_STEP_MS);
                if (numSteps == 0) {
                    continue;
                }
                int allowedSteps = (int) (allowedDuration / PWLE_FALLBACK_STEP_MS);

                float startIntensity = segment.getStartIntensity();
                float startSharpness = segment.getStartSharpness();
                float deltaIntensity = segment.getEndIntensity() - startIntensity;
                float deltaSharpness = segment.getEndSharpness() - startSharpness;

                long stepTime = accumulatedDuration; // Start time of the segment
                float invNumSteps = 1.0f / numSteps;
                float intensityStep = deltaIntensity * invNumSteps;
                float sharpnessStep = deltaSharpness * invNumSteps;
                for (int stepIdx = 0; stepIdx <= allowedSteps; stepIdx++) {
                    float stepIntensity = startIntensity + stepIdx * intensityStep;
                    float stepSharpness = startSharpness + stepIdx * sharpnessStep;
                    float amplitude = generateAmplitude(stepIntensity, stepSharpness, invQ);

                    detectAndAddStep(stepTime, amplitude, detectedSteps, stepIdx, allowedSteps);
                    stepTime += PWLE_FALLBACK_STEP_MS;
                }
                accumulatedDuration += allowedDuration;

                if (truncated) {
                    break;
                }
            }

            if (truncated && tracker != null) {
                tracker.recordTruncation(originalTotalDuration, maxDuration);
            }

            // 3. JND Midpoint Shifting: Convert the detected transition points into a staircase
            // of StepSegments. We shift the step boundaries to the midpoints between consecutive
            // transition points to center the JND steps and ensure a smoother perceptual ramp.
            List<StepSegment> staircase = new ArrayList<>();
            int stepCount = detectedSteps.size();
            if (stepCount <= 1) {
                return staircase;
            }

            long prevRoundedBoundary = detectedSteps.get(0).time;
            for (int stepIndex = 0; stepIndex < stepCount; stepIndex++) {
                float currentAmplitude = detectedSteps.get(stepIndex).amplitude;
                long currentPointTime = detectedSteps.get(stepIndex).time;
                long nextPointTime =
                        (stepIndex == stepCount - 1)
                                ? currentPointTime
                                : detectedSteps.get(stepIndex + 1).time;
                long currentRoundedBoundary =
                        (long) Math.rint((currentPointTime + nextPointTime) / 2.0);
                long duration = currentRoundedBoundary - prevRoundedBoundary;
                if (duration <= 0) continue;

                float roundedCurrentAmplitude = // Round to 3 decimals
                        (float) (Math.rint(currentAmplitude * 1000f) / 1000f);
                StepSegment lastSegment =
                        staircase.isEmpty() ? null : staircase.get(staircase.size() - 1);
                if (lastSegment != null
                        && Math.abs(lastSegment.getAmplitude() - roundedCurrentAmplitude) < 1e-6f) {
                    staircase.set(
                            staircase.size() - 1,
                            new StepSegment(
                                    roundedCurrentAmplitude,
                                    (int) (lastSegment.getDuration() + duration),
                                    lastSegment.getStartTimeMillis()));
                } else {
                    staircase.add(new StepSegment(roundedCurrentAmplitude, (int) duration));
                }
                prevRoundedBoundary = currentRoundedBoundary;
            }

            // 4. Append truncated silence: If the effect was truncated by the duration limit,
            // we append a silent (amplitude = 0) StepSegment for the remaining duration.
            // This preserves the original timeline and total duration of the effect.
            if (truncated) {
                long remainingDuration = originalTotalDuration - accumulatedDuration;
                if (remainingDuration > 0) {
                    int cappedRemainingDuration =
                            (int) Math.min(remainingDuration, (long) Integer.MAX_VALUE);
                    staircase.add(new StepSegment(0f, cappedRemainingDuration));
                }
            }

            // 5. Zero-Amplitude Hardware Fix: On devices with amplitude control, very short
            // zero-amplitude steps (pauses) can cause clicking or hardware latency. We replace
            // these short pauses (<= 30ms) with a tiny non-zero amplitude to keep the hardware
            // active.
            if (hasAmplitudeControl) {
                for (int stepIndex = 0; stepIndex < staircase.size(); stepIndex++) {
                    if (stepIndex != 0 && stepIndex != staircase.size() - 1) {
                        StepSegment step = staircase.get(stepIndex);
                        if (step.getAmplitude() == 0f
                                && step.getDuration() <= SHORT_ZERO_AMPLITUDE_DURATION_MS) {
                            staircase.set(
                                    stepIndex,
                                    new StepSegment(
                                            SMALL_AMPLITUDE,
                                            (int) step.getDuration(),
                                            step.getStartTimeMillis()));
                        }
                    }
                }
            }

            // Restore the original vibration start time (if anchored) onto the first segment
            // of the generated staircase to preserve the timeline alignment.
            if (startTimeMillis >= 0 && !staircase.isEmpty()) {
                StepSegment firstStaircaseSegment = staircase.get(0);
                staircase.set(
                        0, (StepSegment) firstStaircaseSegment.applyStartTime(startTimeMillis));
            }

            return staircase;
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
        }
    }

    /**
     * Detects if a new step should be added to the waveform approximation and adds it if so.
     *
     * @param time The current absolute time in the waveform.
     * @param amplitude The calculated amplitude at the current time.
     * @param detectedSteps The list of transition points being built.
     * @param stepIdx The index of the step within the current PWLE segment.
     * @param numSteps The total number of steps in the current PWLE segment.
     */
    private static void detectAndAddStep(
            long time,
            float amplitude,
            List<WaveformTransitionPoint> detectedSteps,
            int stepIdx,
            int numSteps) {

        WaveformTransitionPoint prevKeptPoint = detectedSteps.get(detectedSteps.size() - 1);
        float prevKeptAmplitude = prevKeptPoint.amplitude;
        long prevKeptTime = prevKeptPoint.time;

        float dbDiff = Math.abs(
                        20f * (float) Math.log10( Math.max(
                                    amplitude, MIN_AMPLITUDE_FOR_DB_CALCULATION)
                                      / Math.max( prevKeptAmplitude,
                                        MIN_AMPLITUDE_FOR_DB_CALCULATION)));

        if (dbDiff >= STEP_JND && Math.abs(amplitude - prevKeptAmplitude) >= MIN_AMPLITUDE_CHANGE) {
            if (time - prevKeptTime >= MIN_STEP_DURATION_MS) {
                detectedSteps.add(new WaveformTransitionPoint(time, amplitude));
            }
        }

        if (stepIdx == numSteps && detectedSteps.get(detectedSteps.size() - 1).time < time) {
            // Always include the end of a segment to ensure the staircase approximation
            // ends at the correct amplitude and preserves the total duration.
            detectedSteps.add(new WaveformTransitionPoint(time, amplitude));
        }
    }

    private static float generateAmplitude(float intensity, float sharpness, float invQ) {
        float sharpnessRatio = sharpness * INV_RESONANT_SHARPNESS_RATIO;
        float sharpnessRatio2 = sharpnessRatio * sharpnessRatio;

        float oneMinusRatio2 = 1f - sharpnessRatio2;
        float den1 = oneMinusRatio2 * oneMinusRatio2;

        float ratioOverQ = sharpnessRatio * invQ;
        float den2 = ratioOverQ * ratioOverQ;
        float den = (float) Math.sqrt(den1 + den2);
        float ratio = (sharpnessRatio2 * invQ) / den;

        // Clip ratio to [0, 1]
        ratio = Math.max(0f, Math.min(1f, ratio));
        return ratio * intensity;
    }

    static float convertSharpnessToFrequencyHz(float sharpness, float minFrequencyHz,
            float maxFrequencyHz, float resonantFrequencyHz) {
        if (Float.isNaN(resonantFrequencyHz)) {
            return MathUtils.constrainedMap(minFrequencyHz, maxFrequencyHz, 0, 1, sharpness);
        }

        if (Flags.beatingEffectApi()) {
            if (sharpness < VibrationEffect.RESONANT_FREQUENCY_SHARPNESS) {
                return MathUtils.constrainedMap(minFrequencyHz, resonantFrequencyHz, 0,
                        VibrationEffect.RESONANT_FREQUENCY_SHARPNESS, sharpness);
            }

            return MathUtils.constrainedMap(resonantFrequencyHz, maxFrequencyHz,
                    VibrationEffect.RESONANT_FREQUENCY_SHARPNESS, 1, sharpness);
        } else {
            if (sharpness < 0.7f) {
                return MathUtils.constrainedMap(minFrequencyHz, resonantFrequencyHz, 0,
                        0.7f, sharpness);
            }

            return MathUtils.constrainedMap(resonantFrequencyHz, maxFrequencyHz,
                    0.7f, 1, sharpness);
        }
    }

    /**
     * Determines the maximum duration bound allowing piecewise linear segments to scale without
     * causing an OutOfMemoryError in system_server. Uses hardware VibratorInfo fallbacks if absent.
     */
    static long getOverallFallbackDurationLimitMs(android.os.VibratorInfo info) {
        int maxEnvelopeSize = info.getMaxEnvelopeEffectSize();
        if (maxEnvelopeSize <= 0) {
            maxEnvelopeSize = FALLBACK_MAX_ENVELOPE_SIZE;
        }
        long maxControlPointDuration = info.getMaxEnvelopeEffectControlPointDurationMillis();
        if (maxControlPointDuration <= 0) {
            maxControlPointDuration = FALLBACK_MAX_ENVELOPE_CONTROL_POINT_DURATION_MILLIS;
        }
        return (long) maxEnvelopeSize * maxControlPointDuration;
    }

    static boolean isPWLESupported(VibratorInfo info) {
        return info.areEnvelopeEffectsSupported() && !info.getFrequencyProfile().isEmpty();
    }

    /**
     * Returns the supported frequency range within which {@link BasicPwleSegment}s are created.
     * This range, also referred to as the "sharpness range", is defined by the
     * minimum and maximum frequencies where the actuator's output acceleration exceeds the minimum
     * required sensitivity level.
     *
     * <p>The minimum frequency is the first point where the actuator's frequency to output
     * acceleration response curve intersects the minimum sensitivity threshold. The maximum
     * frequency is the last point where the output acceleration exceeds that threshold, or the
     * maximum available frequency if it never drops below the threshold again.
     *
     * @return The supported frequency range, or null if the minimum frequency cannot be determined.
     */
    @Nullable
    static Pair<Float, Float> calculateFrequencyRangeHz(
            @NonNull VibratorInfo.FrequencyProfile frequencyProfile) {
        if (frequencyProfile.isEmpty()) {
            return null;
        }
        float[] frequenciesHz = frequencyProfile.getFrequenciesHz();
        float[] accelerationsGs = frequencyProfile.getOutputAccelerationsGs();
        if (frequenciesHz == null || accelerationsGs == null) {
            return null;
        }
        return calculateFrequencyRangeHz(frequenciesHz, accelerationsGs);
    }

    /**
     * Returns the supported frequency range within which {@link BasicPwleSegment}s are created.
     * This range, also referred to as the "sharpness range", is defined by the
     * minimum and maximum frequencies where the actuator's output acceleration exceeds the minimum
     * required sensitivity level.
     *
     * <p>The minimum frequency is the first point where the actuator's frequency to output
     * acceleration response curve intersects the minimum sensitivity threshold. The maximum
     * frequency is the last point where the output acceleration exceeds that threshold, or the
     * maximum available frequency if it never drops below the threshold again.
     *
     * @return The supported frequency range, or null if the minimum frequency cannot be determined.
     */
    @Nullable
    static Pair<Float, Float> calculateFrequencyRangeHz(@NonNull float[] frequenciesHz,
            @NonNull float[] accelerationsGs) {
        float minFrequencyHz = Float.NaN;
        float maxFrequencyHz = Float.NaN;

        for (int i = 0; i < frequenciesHz.length; i++) {
            float minAcceptableOutputAcceleration = convertSensitivityLevelToAccelerationGs(
                    MIN_REQUIRED_SENSITIVITY_DB_SL, frequenciesHz[i]);
            if (Float.isNaN(minFrequencyHz)
                    && minAcceptableOutputAcceleration <= accelerationsGs[i]) {
                if (i == 0) {
                    minFrequencyHz = frequenciesHz[0];
                } else {
                    minFrequencyHz = MathUtils.constrainedMap(
                            frequenciesHz[i - 1], frequenciesHz[i],
                            accelerationsGs[i - 1], accelerationsGs[i],
                            minAcceptableOutputAcceleration);
                } // Found the lower bound
                break;
            }
        }

        if (Float.isNaN(minFrequencyHz)) {
            // Lower bound was not found
            Slog.e(TAG,
                    "Failed to retrieve frequency range. A valid frequency range must be "
                            + "available to create envelope vibration effects.");
            return null;
        }

        // Reversely iterate through the map to find the upper bound.
        for (int i = frequenciesHz.length - 1; i > 0 && frequenciesHz[i] > minFrequencyHz; i--) {
            float minAcceptableOutputAcceleration = convertSensitivityLevelToAccelerationGs(
                    MIN_REQUIRED_SENSITIVITY_DB_SL, frequenciesHz[i]);
            if (minAcceptableOutputAcceleration >= accelerationsGs[i]) {
                maxFrequencyHz = MathUtils.constrainedMap(
                        frequenciesHz[i - 1], frequenciesHz[i],
                        accelerationsGs[i - 1], accelerationsGs[i],
                        minAcceptableOutputAcceleration); // Found the upper bound
                return new Pair<>(minFrequencyHz, maxFrequencyHz);
            }
        }
        // If only the lower bound was found, set the upper bound to the maximum frequency.
        maxFrequencyHz = frequenciesHz[frequenciesHz.length - 1];
        return new Pair<>(minFrequencyHz, maxFrequencyHz);
    }

    static float convertSensitivityLevelToAccelerationGs(float sensitivityLevel,
            float frequencyHz) {
        return convertDecibelToAccelerationGs(
                convertSensitivityLevelToDecibel(sensitivityLevel, frequencyHz));
    }

    static float convertSensitivityLevelToDecibel(float sensitivityLevel,
            float frequencyHz) {
        float minPerceptibleDbAtFrequency = getMinPerceptibleAccelerationDb(frequencyHz);
        return sensitivityLevel + minPerceptibleDbAtFrequency;
    }

    static float convertDecibelToAccelerationGs(float db) {
        return (float) Math.pow(10, db / 20);
    }

    /**
     * Retrieves the minimum perceptible acceleration, in dB, for the specified frequency (hz).
     */
    static float getMinPerceptibleAccelerationDb(float frequencyHz) {

        if (frequencyHz <= sMinPerceptibleFrequenciesHz[0]) {
            return sMinPerceptibleAccelerationsDb[0];
        }
        if (frequencyHz >= sMinPerceptibleFrequenciesHz[sMinPerceptibleFrequenciesHz.length - 1]) {
            return sMinPerceptibleAccelerationsDb[sMinPerceptibleAccelerationsDb.length - 1];
        }

        int idx = Arrays.binarySearch(sMinPerceptibleFrequenciesHz, frequencyHz);
        if (idx >= 0) {
            return sMinPerceptibleAccelerationsDb[idx];
        }
        // This indicates that the value was not found in the list. Adjust index of the
        // insertion point to be at the lower bound.
        idx = -idx - 2;

        return MathUtils.constrainedMap(
                sMinPerceptibleAccelerationsDb[idx],
                sMinPerceptibleAccelerationsDb[idx + 1],
                sMinPerceptibleFrequenciesHz[idx], sMinPerceptibleFrequenciesHz[idx + 1],
                frequencyHz);
    }

    /**
     * Maps a {@link VibrationEffect#EFFECT_STRENGTH_LIGHT EFFECT_STRENGTH_*} value to the
     * corresponding {@link Vibrator#VIBRATION_INTENSITY_LOW VIBRATION_INTENSITY_*}.
     */
    static int effectStrengthToIntensity(int effectStrength) {
        return switch (effectStrength) {
            case VibrationEffect.EFFECT_STRENGTH_LIGHT -> Vibrator.VIBRATION_INTENSITY_LOW;
            case VibrationEffect.EFFECT_STRENGTH_MEDIUM -> Vibrator.VIBRATION_INTENSITY_MEDIUM;
            case VibrationEffect.EFFECT_STRENGTH_STRONG -> Vibrator.VIBRATION_INTENSITY_HIGH;
            default -> Vibrator.VIBRATION_INTENSITY_MEDIUM;
        };
    }

    /**
     * Maps a {@link Vibrator#VIBRATION_INTENSITY_LOW VIBRATION_INTENSITY_*} value to the
     * corresponding {@link VibrationEffect#EFFECT_STRENGTH_LIGHT EFFECT_STRENGTH_*}.
     * This is also used by VibrationScaler. If we have more such functions in the future, we should
     * consider putting them in a separate util file.
     */
    static int intensityToEffectStrength(int intensity) {
        return switch (intensity) {
            case Vibrator.VIBRATION_INTENSITY_LOW -> VibrationEffect.EFFECT_STRENGTH_LIGHT;
            case Vibrator.VIBRATION_INTENSITY_MEDIUM -> VibrationEffect.EFFECT_STRENGTH_MEDIUM;
            case Vibrator.VIBRATION_INTENSITY_HIGH -> VibrationEffect.EFFECT_STRENGTH_STRONG;
            default -> {
                Slog.w(TAG, "Got unexpected vibration intensity: " + intensity);
                yield VibrationEffect.EFFECT_STRENGTH_STRONG;
            }
        };
    }
}

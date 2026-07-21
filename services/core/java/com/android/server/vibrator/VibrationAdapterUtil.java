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

import android.os.Trace;
import android.os.VibrationEffect;
import android.os.vibrator.BasicPwleSegment;
import android.os.vibrator.Flags;
import android.os.vibrator.StepSegment;
import android.os.VibratorInfo;
import android.util.MathUtils;

import java.util.ArrayList;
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
                staircase.add(
                        new StepSegment(
                                // Round to 3 decimals
                                (float) (Math.rint(currentAmplitude * 1000f) / 1000f),
                                (int) duration));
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
}

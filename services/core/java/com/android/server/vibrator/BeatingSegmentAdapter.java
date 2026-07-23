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
import android.os.VibratorInfo;
import android.os.vibrator.BasicPwleSegment;
import android.os.vibrator.BeatingSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.PwleSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.util.Pair;
import android.util.Slog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Adapter that converts a continuous sequence of {@link BeatingSegment}s into a sequence of {@link
 * BasicPwleSegment}s or basic StepSegments depending on the hardware capabilities.
 *
 * <p>This transformation groups adjacent {@link BeatingSegment}s and replaces them with a series of
 * segments (PWLE or Step) that approximate the sinusoidal beating envelope. The algorithm applies
 * peak amplitude modulation tracking, Ramer-Douglas-Peucker (RDP) piecewise linear approximation,
 * sharpness shifting, and mechanical Q-factor adjustments.
 *
 * <p>Note that we choose to ask users to input amplitude scale and generate advanced PWLE segments,
 * in order to avoid intensity space. This is because in intensity space, when sharpness is small
 * (e.g. 0.3), the intensity range will be too limited and users could not feel a clear beating
 * vibration.
 */
final class BeatingSegmentAdapter implements VibrationSegmentsAdapter {

    private static final String TAG = "BeatingSegmentAdapter";

    private final VibrationSettings mSettings;

    BeatingSegmentAdapter(VibrationSettings settings) {
        mSettings = settings;
    }

    // Sample rate for modulating continuous sinusoids
    private static final int SAMPLE_RATE = 1000;
    // Maximum beats per second (half the sample rate) to avoid
    // generating unrealistic envelopes
    private static final float MAX_BEATS_PER_SEC = SAMPLE_RATE / 2.0f;
    // Just Noticeable Difference for generating amplitude boundaries (1.5 dB for amplitude mapping)
    private static final float INTENSITY_JND = 1.5f;
    // Lower bound duration cutoff for extracted tracking piecewise segments to prevent rapid jitter
    private static final float MIN_POINT_DURATION_S = 0.02f;
    // Minimum safety limit for extracted points per beat to prevent infinite looping
    private static final int MIN_POINTS_SAFETY_LIMIT = 1000;
    // Default resonant frequency fallback if device does not expose it
    private static final float DEFAULT_RESONANT_FREQUENCY = 150f;
    // Maximum number of samples for RDP to prevent OOM in system_server.
    // At SAMPLE_RATE=1000, this corresponds to ~16.7 minutes of beating effect.
    private static final int MAX_NUM_SAMPLES = 1_000_000;
    // Noise floor for dB calculation
    private static final double DB_NOISE_FLOOR = 1e-3;
    // Tolerance for floating point inaccuracies
    private static final float FP_TOLERANCE = 1e-6f;

    private static class ControlPoint {
        final float amplitude;
        final float timeSec; // in seconds

        ControlPoint(float amplitude, float timeSec) {
            this.amplitude = amplitude;
            this.timeSec = timeSec;
        }
    }

    @Override
    public int adaptToVibrator(
            VibratorInfo info,
            List<VibrationEffectSegment> segments,
            int repeatIndex,
            long repeatingDurationMillis) {
        Trace.traceBegin(Trace.TRACE_TAG_VIBRATOR, "BeatingSegmentAdapter.adaptToVibrator");
        try {
            if (!android.os.vibrator.Flags.beatingEffectApi()
                    || !android.os.vibrator.Flags.compositionApi()) {
                return repeatIndex;
            }

            VibrationFallbackTracker tracker =
                    VibrationFallbackTracker.forTag(TAG, segments, repeatIndex);
            tracker.recordState(segments, repeatIndex);

            int i = 0;
            while (i < segments.size()) {
                if (!(segments.get(i) instanceof BeatingSegment)) {
                    i++;
                    continue;
                }

                // Group contiguous BeatingSegments together since they represent a single beating
                // effect that might transition intensities over multiple segments.
                // A beating effect starts with a BeatingSegment with startTimeMillis >= 0,
                // and the following segments of the same effect have startTimeMillis < 0.
                int beatingStartIndex = i;
                int beatingEndIndex = i + 1;
                List<BeatingSegment> beatingSegments = new ArrayList<>();
                beatingSegments.add((BeatingSegment) segments.get(beatingStartIndex));
                while (beatingEndIndex < segments.size()
                        && segments.get(beatingEndIndex) instanceof BeatingSegment
                        && segments.get(beatingEndIndex).getStartTimeMillis() < 0) {
                    beatingSegments.add((BeatingSegment) segments.get(beatingEndIndex));
                    beatingEndIndex++;
                }

                List<? extends VibrationEffectSegment> adaptedSegments =
                        adaptBeatingGroup(info, beatingSegments, tracker, mSettings);

                repeatIndex =
                        updateRepeatIndex(
                                repeatIndex,
                                beatingStartIndex,
                                beatingEndIndex,
                                adaptedSegments.size());

                segments.subList(beatingStartIndex, beatingEndIndex).clear();
                segments.addAll(beatingStartIndex, adaptedSegments);

                i += adaptedSegments.size();
            }

            tracker.recordState(segments, repeatIndex);
            tracker.logIfFallbackApplied();

            return repeatIndex;
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
        }
    }

    private static int updateRepeatIndex(
            int repeatIndex, int beatingStartIndex, int beatingEndIndex, int numOfAddedSegments) {
        if (repeatIndex <= beatingStartIndex || repeatIndex == -1) {
            return repeatIndex;
        }
        if (repeatIndex >= beatingEndIndex) {
            int numOfRemovedSegments = beatingEndIndex - beatingStartIndex;
            return repeatIndex + numOfAddedSegments - numOfRemovedSegments;
        }
        Slog.w(
                TAG,
                "The repeat index "
                        + repeatIndex
                        + " does not point to the first segment of the beating effect. "
                        + "Setting repeat index to -1.");
        return -1;
    }

    private static List<? extends VibrationEffectSegment> adaptBeatingGroup(
            VibratorInfo info,
            List<BeatingSegment> beatingSegments,
            VibrationFallbackTracker tracker,
            VibrationSettings settings) {
        float beatsPerSec = beatingSegments.get(0).getBeatsPerSecond();
        beatsPerSec = Math.min(beatsPerSec, MAX_BEATS_PER_SEC);
        // Validate beatsPerSec to prevent division-by-zero and NaN propagation downstream
        // (e.g. in RDP sampling, On/Off phase calculation, and minPointDuration computation).
        if (beatsPerSec <= 0f) {
            Slog.w(TAG, "Invalid beatsPerSec=" + beatsPerSec + ", skipping beating adaptation");
            return List.of();
        }
        float sharpness = beatingSegments.get(0).getSharpness();
        long startTimeMillis = beatingSegments.get(0).getStartTimeMillis();
        long maxDurationMs = VibrationAdapterUtil.getOverallFallbackDurationLimitMs(info);

        // RDP is only needed for PWLE and amplitude-controlled fallbacks; the On/Off
        // fallback operates directly on the raw BeatingSegments, so we defer the
        // (potentially expensive) RDP call to only the branches that need it.
        if (VibrationAdapterUtil.isPWLESupported(info)) {
            List<ControlPoint> rdpPoints = runRdp(beatingSegments, beatsPerSec, maxDurationMs);
            tracker.addReason("converted Beating to advanced PWLE segments");
            return convertToAdvancedPwle(rdpPoints, info, beatsPerSec, sharpness, startTimeMillis);
        } else if (info.hasAmplitudeControl()) {
            tracker.addReason(
                    "device lacks envelope support or frequency profile (requires "
                            + "CAP_COMPOSE_PWLE_EFFECTS_V2, CAP_FREQUENCY_CONTROL, "
                            + "CAP_GET_RESONANT_FREQUENCY, and non-empty profile; "
                            + "converted Beating to StepSegments)");
            List<ControlPoint> rdpPoints = runRdp(beatingSegments, beatsPerSec, maxDurationMs);
            List<BasicPwleSegment> basicPwleSegments =
                    convertToBasicPwle(rdpPoints, sharpness, startTimeMillis);
            List<StepSegment> amplitudeWaveform =
                        convertToWaveformWithAmplitude(
                                basicPwleSegments, startTimeMillis, info, tracker);
            if (settings != null && settings.shouldFallbackToOnOffDirectly()) {
                tracker.addReason(
                        "OEM configuration requires Beating to fallback directly to On/Off");
                float maxAmplitude = getMaxAmplitude(amplitudeWaveform);
                return convertToWaveformOnOff(
                        beatingSegments,
                        beatsPerSec,
                        startTimeMillis,
                        maxDurationMs,
                        maxAmplitude > 0f ? maxAmplitude : 1f);
            }

            return amplitudeWaveform;
        } else {
            tracker.addReason(
                    "device lacks amplitude control (applied On/Off fallback for Beating)");
            return convertToWaveformOnOff(
                    beatingSegments,
                    beatsPerSec,
                    startTimeMillis,
                    maxDurationMs,
                    1f);
        }
    }

    // --- Conversions ---

    /**
     * Convert Beating to advanced PWLE segments for devices that support advanced envelope mapping,
     * which allows direct conversion of control points into PwleSegments by computing shifted
     * frequency limits using the mechanical capabilities (min and max frequencies) derived from the
     * VibratorInfo.
     */
    private static List<PwleSegment> convertToAdvancedPwle(
            List<ControlPoint> points,
            VibratorInfo info,
            float beatsPerSec,
            float sharpness,
            long startTimeMillis) {

        Pair<Float, Float> frequencyRangeHz =
                VibrationAdapterUtil.calculateFrequencyRangeHz(info.getFrequencyProfile());
        float fMin =
                frequencyRangeHz != null
                        ? frequencyRangeHz.first
                        : info.getFrequencyProfile().getMinFrequencyHz();
        float fMax =
                frequencyRangeHz != null
                        ? frequencyRangeHz.second
                        : info.getFrequencyProfile().getMaxFrequencyHz();
        float f0 = info.getResonantFrequencyHz();

        if (Float.isNaN(f0)) {
            Slog.w(
                    TAG,
                    "Device resonant frequency is NaN, using default: "
                            + DEFAULT_RESONANT_FREQUENCY);
            f0 = DEFAULT_RESONANT_FREQUENCY;
        }

        // Shift the sharpness to avoid generating a frequency that is too close to the resonant
        // frequency. This is because LRA nonlinear frequency response changes the ratio between
        // frequency component magnitudes. Beating requires a specific ratio between frequency
        // component magnitudes to achieve 0-amp at valley, but when F0 is within the 2 sideband
        // frequencies, the nonlinear frequency profile alters this ratio, and therefore the valley
        // amplitude cannot drop to 0 but will be some value higher.
        float sharpnessShifted = sharpness;
        float fInput =
                VibrationAdapterUtil.convertSharpnessToFrequencyHz(sharpness, fMin, fMax, f0);

        // We have VTS tests to validate fMin <= f0, fMax >= f0, so we only have to deal with the
        // cases where f0 is equal to fMin or fMax here.
        if (sharpness >= VibrationEffect.RESONANT_FREQUENCY_SHARPNESS
                && fInput - beatsPerSec < f0) {
            // Avoid division by zero.
            if (fMax == f0) {
                sharpnessShifted = VibrationEffect.RESONANT_FREQUENCY_SHARPNESS;
            } else {
                sharpnessShifted =
                        Math.min(
                                (beatsPerSec * (1f - VibrationEffect.RESONANT_FREQUENCY_SHARPNESS))
                                                / (fMax - f0)
                                        + VibrationEffect.RESONANT_FREQUENCY_SHARPNESS,
                                1f);
            }
        }

        if (sharpness < VibrationEffect.RESONANT_FREQUENCY_SHARPNESS && fInput + beatsPerSec > f0) {
            // Avoid division by zero.
            if (fMin == f0) {
                sharpnessShifted = VibrationEffect.RESONANT_FREQUENCY_SHARPNESS;
            } else {
                sharpnessShifted =
                        Math.max(
                                (f0 - beatsPerSec - fMin)
                                        * VibrationEffect.RESONANT_FREQUENCY_SHARPNESS
                                        / (f0 - fMin),
                                0f);
            }
        }

        float frequencyHz =
                VibrationAdapterUtil.convertSharpnessToFrequencyHz(
                        sharpnessShifted, fMin, fMax, f0);

        List<PwleSegment> pwleSegments = new ArrayList<>();
        for (int i = 1; i < points.size(); i++) {
            ControlPoint start = points.get(i - 1);
            ControlPoint end = points.get(i);

            long durationMs = (long) Math.rint((end.timeSec - start.timeSec) * 1000.0);
            if (durationMs > 0) {
                float startAmp = (float) start.amplitude;
                float endAmp = (i == points.size() - 1) ? 0f : (float) end.amplitude;
                pwleSegments.add(
                        new PwleSegment(
                                startAmp,
                                endAmp,
                                frequencyHz,
                                frequencyHz,
                                durationMs,
                                pwleSegments.isEmpty() ? startTimeMillis : -1));
            }
        }
        return pwleSegments;
    }

    /**
     * Fallback for devices without advanced envelope support (i.e. frequency control) but with
     * basic PWLE support (amplitude/sharpness control). Maps extracted control points into a list
     * of BasicPwleSegments by carrying the sharpness unchanged and mapping the amplitudes.
     */
    private static List<BasicPwleSegment> convertToBasicPwle(
            List<ControlPoint> points, float sharpness, long startTimeMillis) {

        List<BasicPwleSegment> pwleSegments = new ArrayList<>();
        for (int i = 1; i < points.size(); i++) {
            ControlPoint start = points.get(i - 1);
            ControlPoint end = points.get(i);

            long durationMs = (long) Math.rint((end.timeSec - start.timeSec) * 1000.0);
            if (durationMs > 0) {
                float startAmp = (float) start.amplitude;
                float endAmp = (i == points.size() - 1) ? 0f : (float) end.amplitude;
                pwleSegments.add(
                        new BasicPwleSegment(
                                startAmp,
                                endAmp,
                                sharpness,
                                sharpness,
                                durationMs,
                                pwleSegments.isEmpty() ? startTimeMillis : -1));
            }
        }
        return pwleSegments;
    }

    /**
     * Fallback for devices with amplitude control but without advanced envelope support. Converts a
     * series of piecewise linear envelope points into discrete StepSegments. Steps are emitted when
     * the required amplitude changes by an intensity JND (Just Noticeable Difference) and duration
     * shifts are snapped to the boundaries of those changes.
     */
    private static List<StepSegment> convertToWaveformWithAmplitude(
            List<BasicPwleSegment> basicPwleSegments,
            long startTimeMillis,
            VibratorInfo info,
            VibrationFallbackTracker tracker) {
        if (basicPwleSegments.isEmpty()) return new ArrayList<>();

        return VibrationAdapterUtil.adaptBasicPwleToStepWaveform(
                basicPwleSegments,
                1f, // Beating applies an ideal immediate envelope Q factor of 1f. This is because
                // Fallback algorithm uses a conservative heavy amplitude attenuation, makes the
                // beats weak. 1.0 Q factor helps to make the beats stronger.
                true, // hardware hasAmplitudeControl
                startTimeMillis,
                info,
                tracker);
    }

    private static float getMaxAmplitude(List<StepSegment> segments) {
        float maxAmplitude = 0f;
        for (StepSegment step : segments) {
            maxAmplitude = Math.max(maxAmplitude, step.getAmplitude());
        }
        return maxAmplitude;
    }

    /**
     * Fallback for devices without amplitude control or envelope effects. Converts a beating
     * pattern into a sequence of ON/OFF StepSegments (binary vibration). Calculates the required
     * continuous beating phases dynamically and overlays silence boundaries.
     */
    private static List<StepSegment> convertToWaveformOnOff(
            List<BeatingSegment> beatingSegments,
            float beatsPerSec,
            long startTimeMillis,
            long maxDurationMs,
            float onAmplitude) {

        // 1. Identify silent intervals based on consecutive 0-amplitude points
        List<float[]> silentIntervals = new ArrayList<>();
        float currentTime = 0f;
        for (int i = 0; i < beatingSegments.size(); i++) {
            BeatingSegment seg = beatingSegments.get(i);
            float duration = seg.getDuration();
            boolean reachedMaxDuration = currentTime + duration >= maxDurationMs;
            if (reachedMaxDuration) {
                duration = maxDurationMs - currentTime;
            }
            if (i > 0
                    && seg.getStartAmplitudeScale() == 0f
                    && seg.getEndAmplitudeScale() == 0f
                    && beatingSegments.get(i - 1).getEndAmplitudeScale() == 0f) {
                silentIntervals.add(new float[] {currentTime, currentTime + duration});
            }
            currentTime += duration;
            if (reachedMaxDuration) {
                break;
            }
        }

        float effectDuration = currentTime;
        List<StepSegment> stepSegments = new ArrayList<>();
        float cumTime = 0f;
        // numPhases = the number of beats * 2 = effectDuration/1000 * beatsPerSec * 2.
        int numPhases = (int) Math.ceil((beatsPerSec * effectDuration) / 500.0);

        // 2. Process each beating phase independently, applying boolean ON/OFF limits
        for (int i = 0; i < numPhases; i++) {
            float phaseEnd =
                    Math.min(
                            (int) Math.rint((i + 1) * (1000.0 / beatsPerSec / 2.0)),
                            effectDuration);
            float phaseAmp = (i % 2 == 0) ? onAmplitude : 0f;

            float cursor = cumTime;

            // 3. Inject explicit silent 0-amplitude spaces where boundaries align
            for (float[] s : silentIntervals) {
                float sStart = s[0];
                float sEnd = s[1];
                if (sEnd > cumTime && sStart < phaseEnd) {
                    if (sStart > cursor) {
                        int duration = (int) Math.rint(sStart - cursor);
                        if (duration > 0) {
                            stepSegments.add(
                                    new StepSegment(
                                            phaseAmp,
                                            duration,
                                            stepSegments.isEmpty() ? startTimeMillis : -1));
                        }
                    }
                    float actualSEnd = Math.min(sEnd, phaseEnd);
                    int duration2 = (int) Math.rint(actualSEnd - Math.max(sStart, cursor));
                    if (duration2 > 0) {
                        stepSegments.add(
                                new StepSegment(
                                        0f,
                                        duration2,
                                        stepSegments.isEmpty() ? startTimeMillis : -1));
                    }
                    cursor = actualSEnd;
                }
            }

            if (cursor < phaseEnd) {
                int duration = (int) Math.rint(phaseEnd - cursor);
                if (duration > 0) {
                    stepSegments.add(
                            new StepSegment(
                                    phaseAmp,
                                    duration,
                                    stepSegments.isEmpty() ? startTimeMillis : -1));
                }
            }
            cumTime = phaseEnd;
        }

        List<StepSegment> result = new ArrayList<>();
        for (StepSegment seg : stepSegments) {
            if (seg.getDuration() > 0) {
                result.add(seg);
            }
        }
        return result;
    }

    // --- Core RDP Math Logic ---

    private static double getTargetIntensity(List<BeatingSegment> segments, double timeMillis) {
        double accumulatedTime = 0.0;
        for (BeatingSegment seg : segments) {
            double segmentDuration = seg.getDuration();
            if (timeMillis <= accumulatedTime + segmentDuration) {
                // Guard against zero-duration segments to prevent division by zero.
                if (segmentDuration == 0) {
                    return seg.getStartAmplitudeScale();
                }
                double timeInSegment = timeMillis - accumulatedTime;
                return seg.getStartAmplitudeScale()
                        + (seg.getEndAmplitudeScale() - seg.getStartAmplitudeScale())
                                * (timeInSegment / segmentDuration);
            }
            accumulatedTime += segmentDuration;
        }
        return segments.get(segments.size() - 1).getEndAmplitudeScale();
    }

    /**
     * Computes the complete target amplitude array from the combined continuous sinusoidal beating
     * envelope, then extracts key control points from it utilizing the piecewise linear
     * approximation algorithm. The continuous envelope is modulated at (beatsPerSec / 2) because
     * auditory beating represents the absolute magnitude of the sine envelope.
     */
    private static List<ControlPoint> runRdp(
            List<BeatingSegment> beatingSegments, float beatsPerSec, long maxDurationMs) {
        long totalDurationMs = 0;
        for (BeatingSegment seg : beatingSegments) {
            totalDurationMs += seg.getDuration();
        }

        // Limit the total duration to prevent OutOfMemoryError and excessive execution time for
        // wildly long beating definitions, similar to fallback limiting logic.
        long maxBeatingDurationMs = Math.min(totalDurationMs, maxDurationMs);

        // We add +1 because discrete sampling requires inclusively framing both boundary points
        // (t=0 and t=end)
        // to prevent dropping the final millisecond evaluate from the envelope mapping.
        // Cap to prevent OOM in system_server.
        int numSamples =
                (int) Math.min(maxBeatingDurationMs * SAMPLE_RATE / 1000.0 + 1, MAX_NUM_SAMPLES);
        double[] t = new double[numSamples];
        double[] y = new double[numSamples];

        // 1. Step through every millisecond and generate the absolute sine magnitude tracking curve
        for (int k = 0; k < numSamples; k++) {
            double timeSec = (double) k / SAMPLE_RATE;
            t[k] = timeSec;
            double timeMillis = timeSec * 1000.0;
            double beatEnv = Math.sin(2.0 * Math.PI * (beatsPerSec / 2.0) * timeSec);
            double ampEnv = getTargetIntensity(beatingSegments, timeMillis);
            y[k] = Math.abs(beatEnv * ampEnv);
        }

        float minPointDuration = Math.min(MIN_POINT_DURATION_S, (float) (1.0 / beatsPerSec / 2.0));
        double beatDurationSamples = SAMPLE_RATE / (double) beatsPerSec;
        int numBeats = (int) Math.ceil((numSamples - 1) / beatDurationSamples);

        List<ControlPoint> allPoints = new ArrayList<>();

        // 2. Iterate through each independent half-cycle beat
        for (int b = 0; b < numBeats; b++) {
            int startIdx = (int) Math.rint(b * beatDurationSamples);
            int endIdx = (int) Math.rint((b + 1) * beatDurationSamples);

            if (startIdx < numSamples - 1
                    && numSamples - 1
                            < startIdx + (int) Math.rint(minPointDuration * SAMPLE_RATE)) {
                break;
            }

            if (startIdx >= numSamples) break;
            if (endIdx >= numSamples) endIdx = numSamples - 1;

            int segLen = endIdx - startIdx + 1;
            double[] tSeg = new double[segLen];
            double[] ySeg = new double[segLen];
            System.arraycopy(t, startIdx, tSeg, 0, segLen);
            System.arraycopy(y, startIdx, ySeg, 0, segLen);

            ySeg[0] = 0.0;
            ySeg[segLen - 1] = 0.0;

            android.util.IntArray keep = new android.util.IntArray();
            keep.add(0);
            keep.add(segLen - 1);

            List<ControlPoint> keepPoints = new ArrayList<>();
            keepPoints.add(new ControlPoint((float) ySeg[0], (float) tSeg[0]));
            keepPoints.add(new ControlPoint((float) ySeg[segLen - 1], (float) tSeg[segLen - 1]));

            // 3. Extract internal tracking segments iteratively to prevent deep recursion
            extractKeypointsIterative(tSeg, ySeg, beatsPerSec, 0, segLen - 1, keep, keepPoints);

            allPoints.addAll(keepPoints);
        }

        // 4. Join and filter duplicate trailing limits
        allPoints.sort(Comparator.comparingDouble(p -> p.timeSec));
        List<ControlPoint> finalPoints = new ArrayList<>();
        float lastTime = -1f;
        for (ControlPoint p : allPoints) {
            if (Math.abs(p.timeSec - lastTime) > FP_TOLERANCE) {
                finalPoints.add(p);
                lastTime = p.timeSec;
            }
        }

        return finalPoints;
    }

    /**
     * Absolute dB difference between two amplitudes. Uses 20*log10 because the curve represents
     * amplitude magnitudes.
     */
    private static double dbDiff(double a, double b) {
        double aEps = Math.max(Math.abs(a), DB_NOISE_FLOOR);
        double bEps = Math.max(Math.abs(b), DB_NOISE_FLOOR);
        return Math.abs(20.0 * Math.log10(aEps / bEps));
    }

    private static class SegmentMaxError {
        final double maxErr;
        final int argmaxIndex;

        SegmentMaxError(double maxErr, int argmaxIndex) {
            this.maxErr = maxErr;
            this.argmaxIndex = argmaxIndex;
        }
    }

    /**
     * Finds the point within the narrowed search segment [iNarrowed, jNarrowed] that has the
     * maximum dB difference relative to the straight line joining endpoints [i, j]. Returns the max
     * error and the index of the candidate.
     */
    private static SegmentMaxError segmentMaxDbError(
            double[] t, double[] y, int iNarrowed, int jNarrowed, int i, int j) {
        double ti = t[i];
        double tj = t[j];
        double yi = y[i];
        double yj = y[j];

        double maxErr = -1.0;
        // Initialize to iNarrowed but note it should always be updated in the following part of
        // this function.
        int localIdx = iNarrowed;

        if (tj == ti) {
            for (int k = iNarrowed; k <= jNarrowed; k++) {
                double err = dbDiff(y[k], yi);
                if (err > maxErr) {
                    maxErr = err;
                    localIdx = k;
                }
            }
        } else {
            double alpha = (yj - yi) / (tj - ti);
            for (int k = iNarrowed; k <= jNarrowed; k++) {
                double yHat = yi + alpha * (t[k] - ti);
                double err = dbDiff(y[k], yHat);
                if (err > maxErr) {
                    maxErr = err;
                    localIdx = k;
                }
            }
        }

        return new SegmentMaxError(maxErr, localIdx);
    }

    private static class Range {
        final int start;
        final int end;

        Range(int start, int end) {
            this.start = start;
            this.end = end;
        }
    }

    /**
     * Extracts keypoints from the waveform segment using a modified iterative Ramer-Douglas-Peucker
     * (RDP) algorithm constrained by an intensity dB error threshold and minimum point durations.
     * Uses an explicit stack to prevent StackOverflowError and strictly limits the total number of
     * points tracked to prevent complex envelopes from looping indefinitely.
     *
     * @param t Array of timestamps in seconds corresponding to each sampled point.
     * @param y Array of target amplitude magnitudes evaluated at each timestamp in {@code t}.
     * @param beatsPerSec The beating frequency in Hz, used to calculate minimum point duration
     *     constraints.
     * @param startIndex The starting index in the arrays bounding the current beat iteration.
     * @param endIndex The ending index in the arrays bounding the current beat iteration.
     * @param keep A mutable {@link android.util.IntArray} populated with the integer indices of the
     *     extracted keypoints.
     * @param keepPoints A mutable list populated with the extracted {@link ControlPoint} mappings.
     */
    private static void extractKeypointsIterative(
            double[] t,
            double[] y,
            float beatsPerSec,
            int startIndex,
            int endIndex,
            android.util.IntArray keep,
            List<ControlPoint> keepPoints) {

        double minPointDuration =
                Math.min(MIN_POINT_DURATION_S, Math.floor(1000.0 / beatsPerSec / 2.0) / 1000.0);

        int maxExpectedPoints = (int) Math.ceil((t[endIndex] - t[startIndex]) / minPointDuration);
        // Add a padding factor (e.g. 10x multiplier) to be extremely loose while still preventing
        // infinite loops. Note this limit is to pass the Android security test.
        int safetyLimit = Math.max(maxExpectedPoints * 10, MIN_POINTS_SAFETY_LIMIT);

        List<Range> stack = new ArrayList<>();
        stack.add(new Range(startIndex, endIndex));

        while (!stack.isEmpty()) {
            if (keepPoints.size() >= safetyLimit) { // Dynamic safety limit based on beat boundary
                break;
            }

            Range range = stack.remove(stack.size() - 1);
            int i = range.start;
            int j = range.end;

            if (j <= i + 1) {
                continue;
            }

            // 1. Identify point deviating furthest from boundary line
            SegmentMaxError res = segmentMaxDbError(t, y, i, j, i, j);
            double maxErr = res.maxErr;
            int candidate = res.argmaxIndex;

            if (candidate == i || candidate == j) {
                continue;
            }

            // 2. Stop if the tracked segment is already within JND difference limits
            if (maxErr <= INTENSITY_JND - FP_TOLERANCE) {
                continue;
            }

            // 3. Check minimal duration limits; limit search bound if candidate snaps too closely
            if (t[j] - t[i] < minPointDuration * 2 - FP_TOLERANCE) {
                continue;
            } else {
                int nSampleMinDuration = (int) Math.rint(minPointDuration * SAMPLE_RATE);
                int leftIdx = i + nSampleMinDuration;
                int rightIdx = j - nSampleMinDuration;
                if (candidate < leftIdx || candidate > rightIdx) {
                    SegmentMaxError narrowedRes = segmentMaxDbError(t, y, leftIdx, rightIdx, i, j);
                    maxErr = narrowedRes.maxErr;
                    candidate = narrowedRes.argmaxIndex;
                    if (maxErr <= INTENSITY_JND - FP_TOLERANCE) {
                        continue;
                    }
                }
            }

            keep.add(candidate);
            keepPoints.add(new ControlPoint((float) y[candidate], (float) t[candidate]));

            // Push right sub-segment then left sub-segment so left processes first
            stack.add(new Range(candidate, j));
            stack.add(new Range(i, candidate));
        }
    }
}

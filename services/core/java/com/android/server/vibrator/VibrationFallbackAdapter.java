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

import static android.os.Vibrator.VIBRATION_EFFECT_SUPPORT_YES;

import android.os.VibrationEffect;
import android.os.VibratorInfo;
import android.os.vibrator.BasicPwleSegment;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PresetSegment;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.PwleSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.os.Trace;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.List;

/** Adapter that provides fallbacks for unsupported vibration effect segments. */
@VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
final class VibrationFallbackAdapter implements VibrationSegmentsAdapter {
    private static final String TAG = "VibrationFallbackAdapter";
    private static final float RESONANT_SHARPNESS_RATIO = 0.7f;
    private static final float INV_RESONANT_SHARPNESS_RATIO = 1f / RESONANT_SHARPNESS_RATIO;
    private static final float STEP_JND = 1.5f;
    private static final float MIN_AMPLITUDE_CHANGE = (1f / 255f) - 1e-6f;
    private static final int MIN_STEP_DURATION_MS = 5;
    private static final int PWLE_FALLBACK_STEP_MS = 1;
    private static final int SHORT_ZERO_AMPLITUDE_DURATION_MS = 30;
    private static final float SMALL_AMPLITUDE = 1f / 255f;
    private static final float MIN_AMPLITUDE_FOR_DB_CALCULATION = 0.001f;
    private static final float DEFAULT_Q_FACTOR = 20f;
    private static final int FALLBACK_MAX_ENVELOPE_SIZE = 128;
    private static final int FALLBACK_MAX_ENVELOPE_CONTROL_POINT_DURATION_MILLIS = 16383;

    private final VibrationSettings mSettings;

    VibrationFallbackAdapter(VibrationSettings settings) {
        mSettings = settings;
    }

    @Override
    public int adaptToVibrator(
            VibratorInfo info,
            List<VibrationEffectSegment> segments,
            int repeatIndex,
            long repeatingDurationMillis) {
        Trace.traceBegin(Trace.TRACE_TAG_VIBRATOR, "VibrationFallbackAdapter.adaptToVibrator");
        try {
            VibrationFallbackTracker tracker =
                    VibrationFallbackTracker.forTag(TAG, segments, repeatIndex);
            // Pass 1: Recursively expand all Prebaked, Preset, and Primitive segments.
            // If an effect (like a Primitive) falls back to a PWLE sequence, this pass will inject
            // those PWLE segments into the list so they can be processed together in Pass 2.
            Trace.traceBegin(
                    Trace.TRACE_TAG_VIBRATOR,
                    "VibrationFallbackAdapter.resolvePreConfiguredSegments");
            try {
                int i = 0;
                while (i < segments.size()) {
                    VibrationEffectSegment segment = segments.get(i);

                    // Pass 1 only resolves pre-configured segments (Presets, Prebakeds, Primitives)
                    // that require recursive expansion into their fallbacks. We explicitly skip
                    // physical primitives like StepSegments and PWLE segments here to avoid
                    // redundant method calls and list allocations.
                    // Note: BasicPWLE-to-Waveform math requires processing contiguous Basic PWLE
                    // segments as a single grouped envelope in Pass 2; expanding them individually
                    // here would break JND tracking at segment boundaries.
                    if (!(segment instanceof PresetSegment
                            || segment instanceof PrebakedSegment
                            || segment instanceof PrimitiveSegment)) {
                        i++;
                        continue;
                    }

                    List<VibrationEffectSegment> resolvedSegments =
                            resolvePreConfiguredSegments(segment, info, tracker);
                    if (resolvedSegments.size() == 1 && resolvedSegments.get(0).equals(segment)) {
                        i++;
                        continue;
                    }
                    segments.remove(i);
                    segments.addAll(i, resolvedSegments);

                    if (repeatIndex > i) {
                        repeatIndex += resolvedSegments.size() - 1;
                    }
                    // We increment `i` to skip past the newly inserted fallback segments.
                    // Because `resolvePreConfiguredSegments` is fully recursive internally, the
                    // returned segments are already fully resolved and guaranteed to not need
                    // further non-PWLE expansion.
                    i += resolvedSegments.size();
                }
            } finally {
                Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
            }

            tracker.recordState(segments, repeatIndex);

            // Pass 2: Group and convert contiguous basic PWLE segments to waveforms if unsupported.
            // By scooping up all contiguous basic PWLE segments (both original and those generated
            // in Pass 1), we can apply the staircase approximation algorithm across the entire
            // continuous curve, ensuring perfectly smoothed durations and accurate JND tracking
            // across segment seams.
            if (!info.areEnvelopeEffectsSupported()) {
                int i = 0;
                boolean pwleToWaveformConverted = false;
                while (i < segments.size()) {
                    VibrationEffectSegment segment = segments.get(i);
                    if (segment instanceof BasicPwleSegment basicPwleSegment) {
                        List<BasicPwleSegment> basicPwleSegments = new ArrayList<>();
                        basicPwleSegments.add(basicPwleSegment);
                        int basicPwleStartIndex = i;
                        int basicPwleEndIndex = i + 1;
                        while (basicPwleEndIndex < segments.size()) {
                            VibrationEffectSegment nextSeg = segments.get(basicPwleEndIndex);
                            if (nextSeg instanceof BasicPwleSegment nextBasicPwleSeg
                                    && nextSeg.getStartTimeMillis() < 0) {
                                basicPwleSegments.add(nextBasicPwleSeg);
                                basicPwleEndIndex++;
                            } else {
                                break;
                            }
                        }

                        List<VibrationEffectSegment> fallbackSegments =
                                basicPwleToWaveformFallback(basicPwleSegments, info, tracker);
                        segments.subList(basicPwleStartIndex, basicPwleEndIndex).clear();
                        segments.addAll(basicPwleStartIndex, fallbackSegments);
                        pwleToWaveformConverted = true;

                        int numOfAddedSegments = fallbackSegments.size();
                        int numOfRemovedSegments = basicPwleEndIndex - basicPwleStartIndex;
                        if (repeatIndex > basicPwleStartIndex) {
                            if (repeatIndex >= basicPwleEndIndex) {
                                repeatIndex += numOfAddedSegments - numOfRemovedSegments;
                            } else {
                                Slog.w(
                                        TAG,
                                        "Repeat index points to intermediate PWLE segment being"
                                            + " converted. Mapping to the start of the resulting"
                                            + " staircase.");
                                repeatIndex = basicPwleStartIndex;
                            }
                        }

                        i += numOfAddedSegments;
                    } else {
                        i++;
                    }
                }
                if (pwleToWaveformConverted) {
                    tracker.addReason(
                            "device lacks envelope support (requires CAP_COMPOSE_PWLE_EFFECTS_V2, "
                                    + "CAP_FREQUENCY_CONTROL, and CAP_GET_RESONANT_FREQUENCY; "
                                    + "converted BasicPWLE to StepSegments)");
                }
            }

            tracker.recordState(segments, repeatIndex);

            // Pass 3: For devices without amplitude control, fill time gaps and apply On/Off
            // fallback.
            if (!info.hasAmplitudeControl()) {
                repeatIndex = applyOnOffFallbackAndMerge(segments, repeatIndex, tracker);
            }

            tracker.recordState(segments, repeatIndex);
            tracker.logIfFallbackApplied();

            return repeatIndex;
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
        }
    }

    /** Recursively resolves a single unsupported segment into a sequence of supported segments. */
    private List<VibrationEffectSegment> resolvePreConfiguredSegments(
            VibrationEffectSegment originalSegment, VibratorInfo info,
            VibrationFallbackTracker tracker) {

        if (isDirectlySupported(originalSegment, info)) {
            return List.of(originalSegment);
        }

        List<VibrationEffectSegment> fallbackSequence = new ArrayList<>();

        if (originalSegment instanceof PrebakedSegment prebaked) {
            int effectId = prebaked.getEffectId();
            if (prebaked.shouldFallback()) {
                // Predefined effect fallback, previously handled by PrebakedFallbackAdapter,
                // is now resolved here to allow recursive fallback on the resolved segments
                // (e.g. falling back PWLE to waveforms, and further to on/off if amplitude
                // control is not supported).
                VibrationEffect fallback = mSettings.getFallbackEffects().get(effectId);
                if (fallback instanceof VibrationEffect.Composed composedFallback) {
                    tracker.addReason("Prebaked effect "
                            + VibrationEffect.effectIdToString(effectId)
                            + " unsupported by hardware");
                    fallbackSequence.addAll(composedFallback.getSegments());
                    shiftStartTimes(fallbackSequence, originalSegment.getStartTimeMillis());
                }
            }
        } else if (originalSegment instanceof PrimitiveSegment primitive) {
            VibrationEffect pwleFallback =
                    mSettings.getPrimitivePwleFallbackEffects().get(primitive.getPrimitiveId());
            VibrationEffect waveformFallback =
                    mSettings.getPrimitiveWaveformFallbackEffects().get(primitive.getPrimitiveId());

            VibrationEffect chosenFallback = null;
            if (pwleFallback != null && info.areEnvelopeEffectsSupported()) {
                chosenFallback = pwleFallback;
            } else if (waveformFallback != null) {
                chosenFallback = waveformFallback;
            }

            // If chosenFallback is null (e.g. no fallback is configured), this block is skipped,
            // fallbackSequence remains empty, and the original segment is preserved at the end of
            // this method.
            if (chosenFallback instanceof VibrationEffect.Composed composedFallback) {
                tracker.addReason("Primitive "
                        + VibrationEffect.Composition.primitiveToString(primitive.getPrimitiveId())
                        + " unsupported by hardware");
                // We already mapped the primitive delay to a pause in the
                // PrimitiveDelayAdapter.
                if (primitive.getDelay() > 0) {
                    fallbackSequence.add(new StepSegment(0f, primitive.getDelay()));
                }
                for (VibrationEffectSegment s : composedFallback.getSegments()) {
                    fallbackSequence.add(s.scale(primitive.getScale()));
                }
                shiftStartTimes(fallbackSequence, originalSegment.getStartTimeMillis());
            }
        } else if (originalSegment instanceof PresetSegment preset) {
            VibrationEffect fallback =
                    mSettings.getPrimitiveWaveformFallbackEffects().get(preset.getPresetId());
            if (fallback instanceof VibrationEffect.Composed composedFallback) {
                tracker.addReason("Preset "
                        + VibrationEffect.Preset.presetToString(preset.getPresetId())
                        + " unsupported by hardware");
                for (VibrationEffectSegment s : composedFallback.getSegments()) {
                    fallbackSequence.add(s.scale(preset.getScale()));
                }
                shiftStartTimes(fallbackSequence, originalSegment.getStartTimeMillis());
            }
        }

        if (fallbackSequence.isEmpty()) {
            return List.of(originalSegment);
        }

        // Recursively resolve the fallback segments
        List<VibrationEffectSegment> resolvedSequence = new ArrayList<>();
        for (VibrationEffectSegment fallbackSeg : fallbackSequence) {
            if (fallbackSeg instanceof BasicPwleSegment || fallbackSeg instanceof PwleSegment) {
                resolvedSequence.add(fallbackSeg);
            } else {
                resolvedSequence.addAll(resolvePreConfiguredSegments(fallbackSeg, info, tracker));
            }
        }

        return resolvedSequence;
    }

    private static final class WaveformTransitionPoint {
        final long time;
        final float amplitude;

        WaveformTransitionPoint(long time, float amplitude) {
            this.time = time;
            this.amplitude = amplitude;
        }
    }

    private List<VibrationEffectSegment> basicPwleToWaveformFallback(
            List<BasicPwleSegment> basicPwleSegments, VibratorInfo info,
            VibrationFallbackTracker tracker) {
        Trace.traceBegin(Trace.TRACE_TAG_VIBRATOR, "VibrationFallbackAdapter.basicPwleToWaveform");
        try {
            // 1. Duration Truncation Setup: Limit the overall fallback duration to protect system
            // resources from excessively long calculations. The limit is based on the theoretical
            // maximum duration of a fully supported PWLE composition (max size * max duration).
            long maxDuration = getOverallFallbackDurationLimitMs(info);

            float q = info.getQFactor();
            if (Float.isNaN(q) || q <= 0f) {
                q = DEFAULT_Q_FACTOR;
            }
            float invQ = 1f / q;

            List<WaveformTransitionPoint> detectedSteps = new ArrayList<>();

            // 2. JND Step Detection: Detect JND (Just Noticeable Difference) transition points.
            // We start by adding the initial transition point at t=0 based on the first segment.
            BasicPwleSegment firstPwleSegment = basicPwleSegments.get(0);
            float initialAmplitude = generateAmplitude(
                    firstPwleSegment.getStartIntensity(),
                    firstPwleSegment.getStartSharpness(), invQ);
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

            if (truncated) {
                tracker.recordTruncation(originalTotalDuration, maxDuration);
            }

            // 3. JND Midpoint Shifting: Convert the detected transition points into a staircase
            // of StepSegments. We shift the step boundaries to the midpoints between consecutive
            // transition points to center the JND steps and ensure a smoother perceptual ramp.
            List<VibrationEffectSegment> staircase = new ArrayList<>();
            int stepCount = detectedSteps.size();
            if (stepCount <= 1) {
                return staircase;
            }

            long prevRoundedBoundary = detectedSteps.get(0).time;
            for (int stepIndex = 0; stepIndex < stepCount; stepIndex++) {
                float currentAmplitude = detectedSteps.get(stepIndex).amplitude;
                long currentPointTime = detectedSteps.get(stepIndex).time;
                long nextPointTime = (stepIndex == stepCount - 1)
                        ? currentPointTime
                        : detectedSteps.get(stepIndex + 1).time;
                long currentRoundedBoundary =
                        (long) Math.rint((currentPointTime + nextPointTime) / 2.0);
                long duration = currentRoundedBoundary - prevRoundedBoundary;
                staircase.add(
                        new StepSegment(
                                Math.round(currentAmplitude * 1000f) / 1000f, // Round to 3 decimals
                                (int) duration));
                prevRoundedBoundary = currentRoundedBoundary;
            }

            // 4. Append truncated silence: If the effect was truncated by the duration limit,
            // we append a silent (amplitude = 0) StepSegment for the remaining duration.
            // This preserves the original timeline and total duration of the effect.
            if (truncated) {
                long remainingDuration = originalTotalDuration - accumulatedDuration;
                if (remainingDuration > 0) {
                    int cappedRemainingDuration = (int) Math.min(
                            remainingDuration, (long) Integer.MAX_VALUE);
                    staircase.add(new StepSegment(0f, cappedRemainingDuration));
                }
            }

            // 5. Zero-Amplitude Hardware Fix: On devices with amplitude control, very short
            // zero-amplitude steps (pauses) can cause clicking or hardware latency. We replace
            // these short pauses (<= 30ms) with a tiny non-zero amplitude to keep the hardware
            // active.
            if (info.hasAmplitudeControl()) {
                for (int stepIndex = 0; stepIndex < staircase.size(); stepIndex++) {
                    if (stepIndex != 0 && stepIndex != staircase.size() - 1) {
                        StepSegment step = (StepSegment) staircase.get(stepIndex);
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
            long pwleStartTime = firstPwleSegment.getStartTimeMillis();
            if (pwleStartTime >= 0 && !staircase.isEmpty()) {
                VibrationEffectSegment firstStaircaseSegment = staircase.get(0);
                staircase.set(0, firstStaircaseSegment.applyStartTime(pwleStartTime));
            }

            return staircase;
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
        }
    }


    private static VibrationEffectSegment mapToOnOff(VibrationEffectSegment segment) {
        if (!(segment instanceof StepSegment)) return segment;
        StepSegment step = (StepSegment) segment;
        float amp = (step.getAmplitude() == 0f) ? 0f : VibrationEffect.DEFAULT_AMPLITUDE;
        if (amp == step.getAmplitude()) return segment;
        return new StepSegment(amp, (int) step.getDuration(), step.getStartTimeMillis());
    }

    // Returns the index of the repeat segment in the new list of segments, or -1 if there is no
    // repeat.
    private static int applyOnOffFallbackAndMerge(
            List<VibrationEffectSegment> segments, int repeatIndex,
            VibrationFallbackTracker tracker) {
        if (segments.isEmpty()) return repeatIndex;

        Trace.traceBegin(
                Trace.TRACE_TAG_VIBRATOR, "VibrationFallbackAdapter.applyOnOffFallbackAndMerge");
        try {
            List<VibrationEffectSegment> merged = new ArrayList<>();
            int newRepeatIndex = repeatIndex;
            boolean modified = false;

            VibrationEffectSegment lastSeg = mapToOnOff(segments.get(0));
            if (lastSeg != segments.get(0)) {
                modified = true;
            }

            // lastStepDuration and lastStepEndTime are only valid if the last segment is a
            // StepSegment.
            long lastStepDuration = lastSeg instanceof StepSegment
                    ? ((StepSegment) lastSeg).getDuration() : 0;
            long lastStepEndTime = Math.max(0, lastSeg.getStartTimeMillis()) + lastStepDuration;

            for (int currSegmentIdx = 1; currSegmentIdx < segments.size(); currSegmentIdx++) {
                VibrationEffectSegment originalCurrSeg = segments.get(currSegmentIdx);
                VibrationEffectSegment currSeg = mapToOnOff(originalCurrSeg);
                if (!modified && currSeg != originalCurrSeg) {
                    modified = true;
                }
                long currSegStartTime = currSeg.getStartTimeMillis();

                if (lastSeg instanceof StepSegment lastStep
                        && currSeg instanceof StepSegment currStep
                        && (currSegStartTime < 0 || currSegStartTime == lastStepEndTime)
                        && lastStep.getAmplitude() == currStep.getAmplitude()
                        && currSegmentIdx != repeatIndex) {
                    lastSeg = new StepSegment(lastStep.getAmplitude(),
                            (int) (lastStep.getDuration() + currStep.getDuration()),
                            lastStep.getStartTimeMillis());
                    modified = true;
                } else {
                    merged.add(lastSeg);
                    if (currSegmentIdx == repeatIndex) {
                        newRepeatIndex = merged.size();
                    }
                    lastSeg = currSeg;
                }

                if (currSeg instanceof StepSegment) {
                    lastStepEndTime = (currSegStartTime >= 0 ? currSegStartTime : lastStepEndTime)
                            + currSeg.getDuration();
                }
            }
            merged.add(lastSeg);

            if (modified) {
                tracker.addReason("device lacks amplitude control (applied On/Off fallback)");
                segments.clear();
                segments.addAll(merged);
            }

            return newRepeatIndex;
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
        }
    }

    /**
     * Shifts the start times of the given segments by a specified offset.
     *
     * <p>This is used when expanding a segment into a fallback sequence. The fallback segments
     * might have their own start times (relative to the beginning of the fallback sequence).
     * We need to shift these start times by the {@code originalStartTime} of the segment being
     * replaced so they align correctly in the global timeline.
     *
     * <p>For the first segment in the fallback sequence, we always apply the offset (making it
     * start at {@code originalStartTime} even if it had no explicit start time). For subsequent
     * segments, we only shift them if they have an explicit, non-negative start time; segments
     * with negative start times are meant to play sequentially and should remain relative.
     */
    private static void shiftStartTimes(
            List<VibrationEffectSegment> segments, long originalStartTime) {
        if (originalStartTime < 0 || segments.isEmpty()) return;
        for (int segmentIdx = 0; segmentIdx < segments.size(); segmentIdx++) {
            VibrationEffectSegment seg = segments.get(segmentIdx);
            long segStartTime = seg.getStartTimeMillis();
            if (segmentIdx != 0 && segStartTime < 0) {
                continue;
            }
            long newStartTime = originalStartTime;
            if (segStartTime >= 0) {
                newStartTime += segStartTime;
            }
            segments.set(segmentIdx, seg.applyStartTime(newStartTime));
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

        float dbDiff =
                Math.abs(
                        20f
                                * (float)
                                        Math.log10(
                                                Math.max(
                                                                amplitude,
                                                                MIN_AMPLITUDE_FOR_DB_CALCULATION)
                                                        / Math.max(
                                                                prevKeptAmplitude,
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

    private static float generateAmplitude(
            float intensity, float sharpness, float invQ) {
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

    private static boolean isDirectlySupported(VibrationEffectSegment segment, VibratorInfo info) {
        if (segment instanceof PrebakedSegment prebaked) {
            return info.isEffectSupported(prebaked.getEffectId()) == VIBRATION_EFFECT_SUPPORT_YES;
        }
        return segment.areVibrationFeaturesSupported(info);
    }

    private static long getOverallFallbackDurationLimitMs(VibratorInfo info) {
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
}

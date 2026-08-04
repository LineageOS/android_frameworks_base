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
import android.os.vibrator.Flags;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PresetSegment;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.PwleSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationConfig;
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
    private static final float DEFAULT_Q_FACTOR = 20f;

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
            if (!VibrationAdapterUtil.isPWLESupported(info)) {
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
                                new ArrayList<>(
                                        VibrationAdapterUtil.adaptBasicPwleToStepWaveform(
                                                basicPwleSegments,
                                                Float.isNaN(info.getQFactor())
                                                                || info.getQFactor() <= 0f
                                                        ? DEFAULT_Q_FACTOR
                                                        : info.getQFactor(),
                                                info.hasAmplitudeControl(),
                                                basicPwleSegments.get(0).getStartTimeMillis(),
                                                info,
                                                tracker));
                        if (info.hasAmplitudeControl()
                                && mSettings.shouldFallbackToOnOffDirectly()) {
                            // Pass -1 for repeatIndex because BasicPwleSegments in a Composed
                            // effect do not loop internally. The outer repeatIndex is updated
                            // below after inserting fallbackSegments into the main list.
                            applyOnOffFallbackAndMerge(
                                    fallbackSegments,
                                    /* repeatIndex= */ -1,
                                    /* useMaxAmplitude= */ true,
                                    tracker,
                                    "OEM configuration requires BasicPWLE to fallback directly to"
                                            + " On/Off");
                        }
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
                            "device lacks envelope support or frequency profile (requires "
                                    + "CAP_COMPOSE_PWLE_EFFECTS_V2, CAP_FREQUENCY_CONTROL, "
                                    + "CAP_GET_RESONANT_FREQUENCY, and non-empty profile; "
                                    + "converted BasicPWLE to StepSegments)");
                }
            }

            tracker.recordState(segments, repeatIndex);

            // Pass 3: For devices without amplitude control, fill time gaps and apply On/Off
            // fallback.
            if (!info.hasAmplitudeControl()) {
                repeatIndex =
                        applyOnOffFallbackAndMerge(
                                segments,
                                repeatIndex,
                                /* useMaxAmplitude= */ false,
                                tracker,
                                "device lacks amplitude control (applied On/Off fallback)");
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
            VibrationEffectSegment originalSegment,
            VibratorInfo info,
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
                    tracker.addReason(
                            "Prebaked effect "
                                    + VibrationEffect.effectIdToString(effectId)
                                    + " unsupported by hardware");
                    List<VibrationEffectSegment> fallbackSegments = composedFallback.getSegments();
                    int defaultAmplitude = mSettings.getDefaultVibrationAmplitude();
                    // Resolve default amplitudes and scale step segments in fallbackSegments by the
                    // vibration scale factor corresponding to the PrebakedSegment's effect
                    // strength.
                    // This ensures that fallback vibrations respect both the device default
                    // amplitude and the intended effect strength (e.g. LIGHT click vs STRONG
                    // click), avoiding full-power playback.
                    if (Flags.fixClickFallbackAmplitudeIssue()) {
                        float scaleFactor = getVibrationScaleFactor(prebaked.getEffectStrength());
                        List<VibrationEffectSegment> scaledSegments =
                                new ArrayList<>(fallbackSegments.size());
                        for (int j = 0; j < fallbackSegments.size(); j++) {
                            VibrationEffectSegment segment = fallbackSegments.get(j);
                            if (segment instanceof StepSegment step) {
                                segment = step.resolve(defaultAmplitude).scale(scaleFactor);
                            }
                            scaledSegments.add(segment);
                        }
                        fallbackSegments = scaledSegments;
                    }
                    fallbackSequence.addAll(fallbackSegments);
                    shiftStartTimes(fallbackSequence, originalSegment.getStartTimeMillis());
                }
            }
        } else if (originalSegment instanceof PrimitiveSegment primitive) {
            VibrationEffect pwleFallback =
                    mSettings.getPrimitivePwleFallbackEffects().get(primitive.getPrimitiveId());
            VibrationEffect waveformFallback =
                    mSettings.getPrimitiveWaveformFallbackEffects().get(primitive.getPrimitiveId());

            VibrationEffect chosenFallback = null;
            if (pwleFallback != null && VibrationAdapterUtil.isPWLESupported(info)) {
                chosenFallback = pwleFallback;
            } else if (waveformFallback != null) {
                chosenFallback = waveformFallback;
            }

            // If chosenFallback is null (e.g. no fallback is configured), this block is skipped,
            // fallbackSequence remains empty, and the original segment is preserved at the end of
            // this method.
            if (chosenFallback instanceof VibrationEffect.Composed composedFallback) {
                tracker.addReason(
                        "Primitive "
                                + VibrationEffect.Composition.primitiveToString(
                                        primitive.getPrimitiveId())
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
                tracker.addReason(
                        "Preset "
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

    private static VibrationEffectSegment mapToOnOff(
            VibrationEffectSegment segment, boolean useMaxAmplitude) {
        if (useMaxAmplitude || !(segment instanceof StepSegment)) {
            return segment;
        }
        StepSegment step = (StepSegment) segment;
        float amp = (step.getAmplitude() == 0f) ? 0f : VibrationEffect.DEFAULT_AMPLITUDE;
        if (amp == step.getAmplitude()) return segment;
        return new StepSegment(amp, (int) step.getDuration(), step.getStartTimeMillis());
    }

    // Returns the index of the repeat segment in the new list of segments, or -1 if there is no
    // repeat.
    private static int applyOnOffFallbackAndMerge(
            List<VibrationEffectSegment> segments,
            int repeatIndex,
            boolean useMaxAmplitude,
            VibrationFallbackTracker tracker,
            String reason) {
        if (segments.isEmpty()) return repeatIndex;

        Trace.traceBegin(
                Trace.TRACE_TAG_VIBRATOR, "VibrationFallbackAdapter.applyOnOffFallbackAndMerge");
        try {
            List<VibrationEffectSegment> merged = new ArrayList<>();
            int newRepeatIndex = repeatIndex;
            boolean modified = false;

            VibrationEffectSegment lastSeg = mapToOnOff(segments.get(0), useMaxAmplitude);
            if (lastSeg != segments.get(0)) {
                modified = true;
            }

            // lastStepDuration and lastStepEndTime are only valid if the last segment is a
            // StepSegment.
            long lastStepDuration =
                    lastSeg instanceof StepSegment ? ((StepSegment) lastSeg).getDuration() : 0;
            long lastStepEndTime = Math.max(0, lastSeg.getStartTimeMillis()) + lastStepDuration;

            for (int currSegmentIdx = 1; currSegmentIdx < segments.size(); currSegmentIdx++) {
                VibrationEffectSegment originalCurrSeg = segments.get(currSegmentIdx);
                VibrationEffectSegment currSeg = mapToOnOff(originalCurrSeg, useMaxAmplitude);
                if (!modified && currSeg != originalCurrSeg) {
                    modified = true;
                }
                long currSegStartTime = currSeg.getStartTimeMillis();

                if (lastSeg instanceof StepSegment lastStep
                        && currSeg instanceof StepSegment currStep
                        && (currSegStartTime < 0 || currSegStartTime == lastStepEndTime)
                        && (lastStep.getAmplitude() != 0f) == (currStep.getAmplitude() != 0f)
                        && currSegmentIdx != repeatIndex) {
                    float newAmp = useMaxAmplitude
                            ? Math.max(lastStep.getAmplitude(), currStep.getAmplitude())
                            : lastStep.getAmplitude();
                    lastSeg =
                            new StepSegment(
                                    newAmp,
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
                    lastStepEndTime =
                            (currSegStartTime >= 0 ? currSegStartTime : lastStepEndTime)
                                    + currSeg.getDuration();
                }
            }
            merged.add(lastSeg);

            if (modified) {
                tracker.addReason(reason);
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
     * might have their own start times (relative to the beginning of the fallback sequence). We
     * need to shift these start times by the {@code originalStartTime} of the segment being
     * replaced so they align correctly in the global timeline.
     *
     * <p>For the first segment in the fallback sequence, we always apply the offset (making it
     * start at {@code originalStartTime} even if it had no explicit start time). For subsequent
     * segments, we only shift them if they have an explicit, non-negative start time; segments with
     * negative start times are meant to play sequentially and should remain relative.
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

    private static boolean isDirectlySupported(VibrationEffectSegment segment, VibratorInfo info) {
        if (segment instanceof PrebakedSegment prebaked) {
            return info.isEffectSupported(prebaked.getEffectId()) == VIBRATION_EFFECT_SUPPORT_YES;
        }
        return segment.areVibrationFeaturesSupported(info);
    }

    private float getVibrationScaleFactor(int effectStrength) {
        VibrationConfig config = mSettings.getVibrationConfig();
        if (config == null) {
            return 1.0f;
        }
        int intensity = VibrationAdapterUtil.effectStrengthToIntensity(effectStrength);
        return config.getVibrationScaleFactor(intensity, 1.0f);
    }
}

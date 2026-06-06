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

import android.hardware.vibrator.IVibrator;
import android.os.VibratorInfo;
import android.os.vibrator.Flags;
import android.os.vibrator.PwleSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.util.MathUtils;
import android.util.Slog;

import java.util.ArrayList;
import java.util.List;

/**
 * Adapter that splits Pwle segments with longer duration or larger size than the device
 * capabilities.
 *
 * <p>The duration transformation replaces large {@link android.os.vibrator.PwleSegment} entries
 * by a sequence of smaller segments that starts and ends at the same amplitudes/frequencies,
 * interpolating the intermediate values.
 *
 * <p>The size transformation identifies sequences of {@link android.os.vibrator.PwleSegment} that
 * exceed the vibrator's maximum envelope effect size and forces a break by anchoring segments
 * to their calculated relative start times.
 *
 * <p>The segments will not be changed if the device doesn't have
 * {@link IVibrator#CAP_COMPOSE_PWLE_EFFECTS_V2}.
 */
final class SplitPwleSegmentsAdapter implements VibrationSegmentsAdapter {

    @Override
    public int adaptToVibrator(VibratorInfo info, List<VibrationEffectSegment> segments,
            int repeatIndex, long repeatingDurationMillis) {
        if (!Flags.normalizedPwleEffects()
                || !info.hasCapability(IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2)) {
            // The vibrator does not have PWLE v2 capability, so keep the segments unchanged.
            return repeatIndex;
        }

        if (info.getMaxEnvelopeEffectControlPointDurationMillis() > 0) {
            repeatIndex = splitByControlPointDuration(
                    /* durationLimit= */ info.getMaxEnvelopeEffectControlPointDurationMillis(),
                    segments, repeatIndex);
        }

        if (Flags.compositionApi()) {
            splitByEnvelopeSize(
                    /* sizeLimit= */ info.getMaxEnvelopeEffectSize(), segments);
        }

        return repeatIndex;
    }

    private int splitByControlPointDuration(
            long durationLimit, List<VibrationEffectSegment> segments, int repeatIndex) {
        if (durationLimit <= 0) {
            // No limit set to PWLE primitive duration.
            return repeatIndex;
        }

        int segmentCount = segments.size();
        for (int i = 0; i < segmentCount; i++) {
            if (!(segments.get(i) instanceof PwleSegment pwleSegment)) {
                continue;
            }
            int splits = (int) ((pwleSegment.getDuration() + durationLimit - 1) / durationLimit);
            if (splits <= 1) {
                continue;
            }
            segments.remove(i);
            segments.addAll(i, splitPwleSegment(pwleSegment, splits));
            int addedSegments = splits - 1;
            if (repeatIndex > i) {
                repeatIndex += addedSegments;
            }
            i += addedSegments;
            segmentCount += addedSegments;
        }

        return repeatIndex;
    }

    private void splitByEnvelopeSize(int sizeLimit, List<VibrationEffectSegment> segments) {
        if (sizeLimit < 2 || segments.isEmpty()) {
            return;
        }

        int pointsInSequence = 0;
        float bestBreakAmplitude = 1;
        int bestBreakSegmentIndex = -1;

        for (int segmentIndex = 0; segmentIndex < segments.size(); segmentIndex++) {
            VibrationEffectSegment segment = segments.get(segmentIndex);
            if (segment instanceof PwleSegment pwleSegment) {
                if (segmentIndex == 0 || segment.getStartTimeMillis() >= 0
                        || !(segments.get(segmentIndex - 1) instanceof PwleSegment)) {
                    pointsInSequence = 2; // First segment has 2 points (start and end)
                    bestBreakAmplitude = 1;
                    bestBreakSegmentIndex = -1;
                } else {
                    pointsInSequence++; // Each subsequent contiguous segment adds 1 point
                }

                if (pointsInSequence > sizeLimit) {
                    // Ensure the effect is timeline-anchored if we are going to split it. If not,
                    // which means this is a legacy PWLE effect constructed directly by legacy
                    // envelope builder, then convert it to a timeline-anchored effect by setting
                    // its start time to 0.
                    if (segments.get(0).getStartTimeMillis() < 0) {
                        segments.set(0, segments.get(0).applyStartTime(0));
                    }

                    // Must break. Use the best break position found so far.
                    int breakSegmentIndex = (bestBreakSegmentIndex != -1)
                            ? bestBreakSegmentIndex : segmentIndex;

                    Slog.w(VibrationThread.TAG, "PWLE size " + pointsInSequence
                            + " exceeds limit " + sizeLimit
                            + ", breaking at segment index " + breakSegmentIndex);

                    // Anchor the segment at breakSegmentIndex to force a break in
                    // timeline-anchored mode. This is the key contract between this method
                    // and ComposePwleV2VibratorStep: during playback, the step will stop
                    // accumulating PWLEs when it encounters a timeline-anchored segment,
                    // effectively splitting the effect into multiple steps.
                    long breakTime = getStartTime(segments, breakSegmentIndex);
                    segments.set(breakSegmentIndex,
                            segments.get(breakSegmentIndex).applyStartTime(breakTime));

                    // Make sure the next for-loop iteration restarts from the break position.
                    segmentIndex = breakSegmentIndex - 1;
                    continue;
                }

                if (isBetterBreakPosition(pointsInSequence, pwleSegment.getEndAmplitude(),
                        bestBreakAmplitude, sizeLimit)) {
                    bestBreakAmplitude = pwleSegment.getEndAmplitude();
                    // Break after this segment because we are checking the end amplitude of the
                    // current segment, i.e. the start amplitude of the next segment is the one
                    // that would be used for breaking.
                    bestBreakSegmentIndex = segmentIndex + 1;
                }
            } else {
                pointsInSequence = 0;
            }
        }
    }

    /**
     * Returns true if the current segment position represents a better break position for a PWLE,
     * given the current amplitude being used for breaking it at a smaller size and the size limit.
     *
     * <p>If this position is chosen as the break, the sequence is split after the current segment
     * (the one that ends at {@code breakAmplitudeCandidate}). The subsequent segment will then
     * become the first segment of the 2nd PWLE after breaking.
     *
     * @param pointCount the number of points evaluated in the sequence so far, it should be less
     *     than or equal to {@code sizeLimit}.
     * @param breakAmplitudeCandidate the end amplitude of the segment currently being evaluated.
     * @param currentBestBreakAmplitude the end amplitude of the best break position found so far.
     * @param sizeLimit the maximum allowed size (number of points) for the envelope effect.
     */
    private static boolean isBetterBreakPosition(
            int pointCount,
            float breakAmplitudeCandidate,
            float currentBestBreakAmplitude,
            int sizeLimit) {
        if (breakAmplitudeCandidate == 0) {
            // Breaking at amplitude zero at any position is always preferable.
            return true;
        }
        if (pointCount < sizeLimit / 2) {
            // Avoid breaking at the first half of the allowed maximum size, even if amplitudes are
            // lower, to avoid creating PWLEs that are too small unless it's to break at zero.
            return false;
        }
        // Prefer lower amplitudes at a later position for breaking the PWLE in a more subtle way.
        return breakAmplitudeCandidate <= currentBestBreakAmplitude;
    }

    /**
     * Calculates the start time of a segment within the composition.
     *
     * <p>A segment's start time is either:
     * <ol>
     *     <li>Its own {@link VibrationEffectSegment#getStartTimeMillis()}, if anchored (>= 0).
     *     <li>The sum of its preceding segment's start time and duration.
     * </ol>
     */
    private static long getStartTime(List<VibrationEffectSegment> segments, int index) {
        long startTime = segments.get(index).getStartTimeMillis();
        if (startTime >= 0) {
            return startTime;
        }

        // If the segment is not anchored, it starts immediately after the previous segment.
        // We recursively (via loop) find the nearest anchored segment and sum durations.
        long durationOffset = 0;
        for (int i = index - 1; i >= 0; i--) {
            VibrationEffectSegment segment = segments.get(i);
            durationOffset += segment.getDuration();
            if (segment.getStartTimeMillis() >= 0) {
                return segment.getStartTimeMillis() + durationOffset;
            }
        }

        // Default to starting at 0 if no anchor is found.
        // This is safe because splitBySize explicitly anchors the first segment of the effect,
        // ensuring at least one anchor exists in any list being processed.
        return durationOffset;
    }

    private static List<PwleSegment> splitPwleSegment(PwleSegment pwleSegment,
            int splits) {
        List<PwleSegment> pwleSegments = new ArrayList<>(splits);
        float startFrequencyHz = pwleSegment.getStartFrequencyHz();
        float endFrequencyHz = pwleSegment.getEndFrequencyHz();
        long splitDuration = pwleSegment.getDuration() / splits;
        float previousAmplitude = pwleSegment.getStartAmplitude();
        float previousFrequencyHz = startFrequencyHz;
        long startTimeMillis = pwleSegment.getStartTimeMillis();
        long accumulatedDuration = 0;

        for (int i = 1; i < splits; i++) {
            accumulatedDuration += splitDuration;
            float durationRatio = (float) accumulatedDuration / pwleSegment.getDuration();
            float interpolatedFrequency =
                    MathUtils.lerp(startFrequencyHz, endFrequencyHz, durationRatio);
            float interpolatedAmplitude = MathUtils.lerp(pwleSegment.getStartAmplitude(),
                    pwleSegment.getEndAmplitude(), durationRatio);
            PwleSegment pwleSplit = new PwleSegment(
                    previousAmplitude, interpolatedAmplitude,
                    previousFrequencyHz, interpolatedFrequency,
                    (int) splitDuration,
                    i == 1 ? startTimeMillis : -1);
            pwleSegments.add(pwleSplit);
            previousAmplitude = pwleSplit.getEndAmplitude();
            previousFrequencyHz = pwleSplit.getEndFrequencyHz();
        }

        pwleSegments.add(
                new PwleSegment(previousAmplitude, pwleSegment.getEndAmplitude(),
                        previousFrequencyHz, endFrequencyHz,
                        (int) (pwleSegment.getDuration() - accumulatedDuration),
                        splits == 1 ? startTimeMillis : -1));

        return pwleSegments;
    }
}

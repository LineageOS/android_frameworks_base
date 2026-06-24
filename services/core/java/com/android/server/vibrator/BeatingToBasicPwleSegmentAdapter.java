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

import android.os.VibratorInfo;
import android.os.vibrator.BasicPwleSegment;
import android.os.vibrator.BeatingSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.util.Slog;

import java.util.ArrayList;
import java.util.List;

/**
 * Adapter that converts a continuous sequence of {@link BeatingSegment}s into a sequence of
 * {@link BasicPwleSegment}s.
 *
 * <p>This transformation groups adjacent {@link BeatingSegment}s and replaces them with a series
 * of basic PWLE segments that approximate the sinusoidal beating envelope. The amplitude
 * transitions from 0 to peak and back to 0 at a rate determined by the beating frequency.
 */
final class BeatingToBasicPwleSegmentAdapter implements VibrationSegmentsAdapter {

    private static final String TAG = "BeatingToBasicPwleSegmentAdapter";

    @Override
    public int adaptToVibrator(VibratorInfo info, List<VibrationEffectSegment> segments,
            int repeatIndex, long repeatingDurationMillis) {
        if (!android.os.vibrator.Flags.beatingEffectApi() ||
            !android.os.vibrator.Flags.compositionApi()) {
            return repeatIndex;
        }

        int i = 0;
        while (i < segments.size()) {
            if (!(segments.get(i) instanceof BeatingSegment)) {
                i++;
                continue;
            }

            // Group contiguous BeatingSegments together since they represent a single beating
            // effect that might transition amplitude scales over multiple segments.
            // A beating effect starts with a BeatingSegment with startTimeMillis >= 0,
            // and the following segments of the same effect have startTimeMillis < 0.
            int beatingStartIndex = i;
            int beatingEndIndex = i + 1;
            while (beatingEndIndex < segments.size()
                    && segments.get(beatingEndIndex) instanceof BeatingSegment
                    && ((BeatingSegment) segments.get(beatingEndIndex)).getStartTimeMillis() < 0) {
                beatingEndIndex++;
            }

            List<BeatingSegment> beatingSegments = new ArrayList<>();
            for (int j = beatingStartIndex; j < beatingEndIndex; j++) {
                beatingSegments.add((BeatingSegment) segments.get(j));
            }

            List<BasicPwleSegment> pwleSegments = convertBeatingSegments(beatingSegments);

            repeatIndex = updateRepeatIndex(repeatIndex, beatingStartIndex, beatingEndIndex,
                    pwleSegments.size());

            segments.subList(beatingStartIndex, beatingEndIndex).clear();
            segments.addAll(beatingStartIndex, pwleSegments);

            i = beatingStartIndex + pwleSegments.size();
        }

        return repeatIndex;
    }

    /**
     * Calculates the new repeat index after replacing a group of segments.
     *
     * @param repeatIndex        The original repeat index.
     * @param beatingStartIndex  The start index of the replaced segment group.
     * @param beatingEndIndex    The end index of the replaced segment group (exclusive).
     * @param numOfAddedSegments The number of basic PWLE segments added.
     * @return The updated repeat index.
     */
    private static int updateRepeatIndex(int repeatIndex, int beatingStartIndex,
            int beatingEndIndex, int numOfAddedSegments) {
        // If the repeat index is before the group, or, if it points to the first segment of the
        // beating effect, or, if there is no repeating effect, it remains unchanged.
        if (repeatIndex <= beatingStartIndex || repeatIndex == -1) {
            return repeatIndex;
        }

        // If the repeat index is after the group, then the new repeat index is the original repeat
        // index plus the number of added segments minus the number of removed segments, which is
        // the difference between the end and start indices of the group.
        if (repeatIndex >= beatingEndIndex) {
            int numOfRemovedSegments = beatingEndIndex - beatingStartIndex;
            return repeatIndex + numOfAddedSegments - numOfRemovedSegments;
        }

        // The repeatIndex points to a BeatingSegment within the group.
        Slog.w(TAG, "The repeat index " + repeatIndex
                + " does not point to the first segment of the beating effect. "
                + "Setting repeat index to -1.");
        return -1;
    }

    /**
     * Converts a continuous group of {@link BeatingSegment}s into a sequence of
     * {@link BasicPwleSegment}s.
     */
    private static List<BasicPwleSegment> convertBeatingSegments(
            List<BeatingSegment> beatingSegments) {
        long totalDuration = 0;
        for (BeatingSegment seg : beatingSegments) {
            totalDuration += seg.getDuration();
        }

        // Assume the first segment defines the beating frequency and sharpness for the whole group.
        // bp = single beating period in milliseconds, i.e. the time it takes for one full beat
        // cycle.
        float bp = 1000f / beatingSegments.get(0).getBeatsPerSecond();
        float halfBp = bp / 2f;
        float sharpness = beatingSegments.get(0).getSharpness();
        long startTimeMillis = beatingSegments.get(0).getStartTimeMillis();

        List<BasicPwleSegment> pwleSegments = new ArrayList<>();
        long currentTime = 0;
        float currentAmplitudeScale = 0f;
        float currentSharpness = 0f;

        // Iteratively create basic PWLE segments for each beat cycle until the total duration
        // is reached. Each beat has a peak at `k * bp + bp/2` and ends at `(k + 1) * bp`.
        int k = 0;
        while (true) {
            long peakTime = (long) (k * bp + halfBp);
            long beatEndTime = (long) ((k + 1) * bp);

            if (peakTime >= totalDuration) {
                break;
            }

            float peakAmplitudeScale = getTargetAmplitudeScale(beatingSegments, peakTime);
            pwleSegments.add(new BasicPwleSegment(
                    currentAmplitudeScale, peakAmplitudeScale,
                    currentSharpness, sharpness,
                    peakTime - currentTime,
                    currentTime == 0 ? startTimeMillis : -1));

            currentTime = peakTime;
            currentAmplitudeScale = peakAmplitudeScale;
            currentSharpness = sharpness;

            if (beatEndTime >= totalDuration) {
                break;
            }

            pwleSegments.add(new BasicPwleSegment(
                    currentAmplitudeScale, 0f,
                    currentSharpness, sharpness,
                    beatEndTime - currentTime,
                    -1));

            currentTime = beatEndTime;
            currentAmplitudeScale = 0f;

            k++;
        }

        if (currentTime < totalDuration) {
            pwleSegments.add(new BasicPwleSegment(
                    currentAmplitudeScale, 0f,
                    currentSharpness, 0f,
                    totalDuration - currentTime,
                    currentTime == 0 ? startTimeMillis : -1));
        } else if (!pwleSegments.isEmpty()) {
            // If currentTime == totalDuration, we must ensure the last segment ends with
            // 0 sharpness and 0 amplitude scale.
            BasicPwleSegment last = pwleSegments.remove(pwleSegments.size() - 1);
            pwleSegments.add(new BasicPwleSegment(
                    last.getStartIntensity(), 0f,
                    last.getStartSharpness(), 0f,
                    last.getDuration(), last.getStartTimeMillis()));
        }

        return pwleSegments;
    }

    /**
     * Finds the peak amplitude scale of the beating envelope at the given time by interpolating
     * the amplitude scales defined in the grouped {@link BeatingSegment}s.
     */
    private static float getTargetAmplitudeScale(List<BeatingSegment> segments, long time) {
        long accumulatedTime = 0;
        for (BeatingSegment seg : segments) {
            long segmentDuration = seg.getDuration();
            if (time <= accumulatedTime + segmentDuration) {
                long timeInSegment = time - accumulatedTime;
                return seg.getStartAmplitudeScale()
                        + (seg.getEndAmplitudeScale() - seg.getStartAmplitudeScale())
                                * ((float) timeInSegment / segmentDuration);
            }
            accumulatedTime += segmentDuration;
        }
        return segments.get(segments.size() - 1).getEndAmplitudeScale();
    }
}

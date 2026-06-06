/*
 * Copyright (C) 2021 The Android Open Source Project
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
import android.os.vibrator.Flags;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationEffectSegment;

import java.util.ArrayList;
import java.util.List;

/**
 * Adapter that applies the ramp down duration config to bring down the vibrator amplitude smoothly.
 *
 * <p>This prevents the device from ringing when it cannot handle abrupt changes between ON and OFF
 * states. This will not change other types of abrupt amplitude changes in the original effect. The
 * effect overall duration is preserved by this transformation.
 *
 * <p>Waveforms with ON/OFF segments are handled gracefully by the ramp down changes. Each OFF
 * segment preceded by an ON segment will be shortened, and a step down will be added to the
 * transition between ON and OFF. The ramps/steps can be shorter than the configured duration in
 * order to preserve the waveform  timings, but they will still soften the ringing effect.
 *
 * <p>If the segment preceding an OFF segment is a {@link StepSegment} then a sequence of steps will
 * be used to bring the amplitude down to zero. This ensures that the transition from the last
 * amplitude to zero will be handled by the same vibrate method.
 */
final class RampDownAdapter implements VibrationSegmentsAdapter {

    private static final int STEP_DURATION_IN_MILLIS = 5;

    private final int mRampDownDuration;

    RampDownAdapter(int rampDownDuration) {
        mRampDownDuration = rampDownDuration;
    }

    @Override
    public int adaptToVibrator(VibratorInfo info, List<VibrationEffectSegment> segments,
            int repeatIndex, long repeatingDurationMillis) {
        if (mRampDownDuration <= 0) {
            // Nothing to do, no ramp down duration configured.
            return repeatIndex;
        }
        repeatIndex = addRampDownToZeroAmplitudeSegments(segments, repeatIndex);
        repeatIndex = addRampDownToLoop(segments, repeatIndex, repeatingDurationMillis);
        return repeatIndex;
    }

    private static long computeGapBeforeSegment(
            List<VibrationEffectSegment> segments, int index) {
        long gapMillis = 0;
        if (index < 0 || index >= segments.size()) {
            return -1;
        }
        if (index == 0) {
            if (segments.get(0).getStartTimeMillis() > 0) {
                gapMillis = segments.get(0).getStartTimeMillis();
            }
        } else {
            long currentStartTimeMillis = segments.get(index).getStartTimeMillis();
            long previousEndTimeMillis = getAbsoluteEndTime(segments, index - 1);
            gapMillis = currentStartTimeMillis - previousEndTimeMillis;
        }
        return gapMillis;
    }

    /**
     * This will add steps down to zero as follows:
     *
     * <ol>
     *     <li>Remove the OFF segment that follows a segment of non-zero amplitude;
     *     <li>Add a list of {@link StepSegment} starting at the
     *         previous segment's amplitude, with min between the configured ramp down
     *         duration or the removed segment's duration;
     *     <li>Add a zero amplitude segment following the steps, if necessary, to fill the remaining
     *         duration;
     * </ol>
     */
    private int addRampDownToZeroAmplitudeSegments(List<VibrationEffectSegment> segments,
            int repeatIndex) {
        int segmentCount = segments.size();
        for (int i = 1; i < segmentCount; i++) {
            float previousAmplitude = getStepAmplitudeOrZero(segments.get(i - 1));

            if (Flags.compositionApi() && Float.compare(previousAmplitude, 0) != 0) {
                long gapMillis = computeGapBeforeSegment(segments, i);
                if (gapMillis > 0) {
                    // Gap detected after a non-zero amplitude segment.
                    // Insert an off segment to fill it, so it can be used for ramp down.
                    segments.add(i,
                            new StepSegment(
                                    /* amplitude= */ 0,
                                    /* duration= */ (int) Math.min(
                                            gapMillis, (long) mRampDownDuration),
                                    /* startTimeMillis= */ getAbsoluteEndTime(segments, i - 1)));
                    segmentCount++;
                    if (repeatIndex >= i) {
                        repeatIndex++;
                    }
                }
            }

            if (!isOffStepSegment(segments.get(i)) || Float.compare(previousAmplitude, 0) == 0) {
                continue;
            }

            long offDuration = segments.get(i).getDuration();
            List<VibrationEffectSegment> replacementSegments = createStepsDown(previousAmplitude,
                    offDuration);

            if (replacementSegments.isEmpty()) {
                continue;
            }

            long startTimeMillis = segments.get(i).getStartTimeMillis();
            if (startTimeMillis >= 0 && !replacementSegments.isEmpty()) {
                replacementSegments.set(
                        0, replacementSegments.get(0).applyStartTime(startTimeMillis));
            }

            int segmentsAdded = replacementSegments.size() - 1;

            VibrationEffectSegment originalOffSegment = segments.remove(i);
            segments.addAll(i, replacementSegments);

            if (repeatIndex >= i) {
                if (repeatIndex == i && (!Flags.compositionApi() || i == segmentCount - 1)) {
                    // This effect is repeating to the removed off segment.
                    // The legacy behavior is to add it back at the end of the vibration so the
                    // loop timings are preserved, and skip it.
                    // When composition API is enabled, we skip this move-to-end for intermediate
                    // segments because addRampDownToLoop handles loop boundaries more accurately
                    // (e.g. including implicit gaps) by looking at the transition from the
                    // absolute end of the effect back to the repeat index.
                    segments.add(originalOffSegment);
                    repeatIndex++;
                    segmentCount++;
                }
                repeatIndex += segmentsAdded;
            }
            i += segmentsAdded;
            segmentCount += segmentsAdded;
        }
        return repeatIndex;
    }

    /**
     * This will ramp down to zero at the repeating index of the given effect, if set, only if
     * the last segment ends at a non-zero amplitude and the repeating segment has zero amplitude.
     *
     * <p>When {@link Flags#compositionApi()} is enabled, the update is described as:
     * <ol>
     *     <li>Add a sequence of steps down to zero following the last segment, with the duration
     *         calculated based on the configured ramp down duration and available gap between
     *         loops (if any);
     *     <li>Skip the zero-amplitude segment at the start of the loop by incrementing the repeat
     *         index, splitting it if necessary to skip the correct amount and preserve waveform
     *         timings;
     * </ol>
     *
     * <p>When {@link Flags#compositionApi()} is disabled, the previous behavior is kept:
     * <ol>
     *     <li>Add a sequence of steps down to zero following the last segment, with the min
     *         between the removed segment duration and the configured ramp down duration;
     *     <li>Skip the zero-amplitude segment by incrementing the repeat index, splitting it if
     *         necessary to skip the correct amount;
     * </ol>
     */
    private int addRampDownToLoop(List<VibrationEffectSegment> segments, int repeatIndex,
            long repeatingDurationMillis) {
        if (repeatIndex < 0) {
            // Nothing to do, no ramp down duration configured or effect is not repeating.
            return repeatIndex;
        }

        float lastAmplitude = getStepAmplitudeOrZero(segments.get(segments.size() - 1));

        if (Float.compare(lastAmplitude, 0) == 0
                || !isOffStepSegment(segments.get(repeatIndex))) {
            // Nothing to do, not going back from a positive amplitude to a off segment.
            return repeatIndex;
        }

        VibrationEffectSegment offSegment = segments.get(repeatIndex);
        // The first repeating segment is the off segment at the start of the loop, plus any gap
        // after it that can be used for ramp down.
        long firstRepeatingSegmentDuration = offSegment.getDuration();
        long repeatingStartOffDuration = firstRepeatingSegmentDuration;
        if (repeatIndex < segments.size() - 1) {
            // If there is a segment after the first repeating segment, there might be an implicit
            // gap between the end of this segment and the start of the next segment. This gap can
            // be used for ramp down as well.
            long gapAfterFirstRepeatingSegment = computeGapBeforeSegment(segments, repeatIndex + 1);
            if (gapAfterFirstRepeatingSegment > 0) {
                repeatingStartOffDuration += gapAfterFirstRepeatingSegment;
            }
        }

        if (!Flags.compositionApi() || offSegment.getStartTimeMillis() < 0) {
            if (repeatingStartOffDuration > mRampDownDuration) {
                // Split the zero amplitude segment and start repeating from the second half, to
                // preserve waveform timings. This will update the waveform as follows:
                //  R              R+1
                //  |   ____        |  ____
                // _|__/       => __|_/    \
                segments.set(repeatIndex,
                        updateStepDuration(
                                offSegment, repeatingStartOffDuration - mRampDownDuration));
                segments.add(repeatIndex, updateStepDuration(offSegment, mRampDownDuration));
            }

            // Skip the zero amplitude segment and append ramp/steps down at the end.
            repeatIndex++;
            segments.addAll(
                    createStepsDown(lastAmplitude,
                            Math.min(mRampDownDuration, repeatingStartOffDuration)));
        } else {
            // Case: Composition API enabled and repeat index is anchored to an absolute time.
            // When repeating, there might be an implicit gap between the absolute end of the
            // repeating part and the next start of the repeat (defined by repeatingDurationMillis).
            long iterationGapMillis = 0;
            if (repeatingDurationMillis > 0) {
                long repeatingSegmentsDuration = getAbsoluteEndTime(segments, segments.size() - 1)
                        - getAbsoluteStartTime(segments, repeatIndex);
                iterationGapMillis = Math.max(0,
                        repeatingDurationMillis - repeatingSegmentsDuration);
            }

            // The ramp down can happen during the implicit gap and/or by shortening the off segment
            // at the start of the loop.
            long availableOffDuration = repeatingStartOffDuration + iterationGapMillis;
            long actualRampDownDuration = Math.min(mRampDownDuration, availableOffDuration);

            // Calculate how much of the ramp down duration must be taken from the first repeating
            // segment and the gap after (if any).
            // We prioritize using the implicit iteration gap to 'absorb' the ramp down duration.
            // If the gap is large enough to fit the entire ramp down, we don't need to shorten
            // the first repeating segment at all (i.e. no split needed, repeat index stays the
            // same).
            if (actualRampDownDuration > iterationGapMillis) {
                long rampDownDurationFromRepeatingStart =
                        actualRampDownDuration - iterationGapMillis;
                if (firstRepeatingSegmentDuration > rampDownDurationFromRepeatingStart) {
                    // Split the zero-amplitude segment: the first part is consumed by the ramp down
                    // and moves to the preamble (outside the loop), and the second part remains
                    // at the start of the loop.
                    // This preserves waveform timings as follows:
                    //  R              R+1
                    //  |   ____        |  ____
                    // _|__/       => __|_/    \
                    long remainingDuration =
                            firstRepeatingSegmentDuration - rampDownDurationFromRepeatingStart;

                    segments.set(
                            repeatIndex,
                            updateStepDuration(offSegment, rampDownDurationFromRepeatingStart));

                    VibrationEffectSegment secondPart = updateStepDuration(offSegment,
                            remainingDuration);
                    if (offSegment.getStartTimeMillis() >= 0) {
                        secondPart = secondPart.applyStartTime(offSegment.getStartTimeMillis()
                                + rampDownDurationFromRepeatingStart);
                    }
                    segments.add(repeatIndex + 1, secondPart);
                    repeatIndex++;
                } else {
                    // Duration of the first repeating segment (i.e. offSegment) is shorter than or
                    // exactly equal to the ramp down duration, thus it is entirely consumed by the
                    // ramp down. The original offSegment stays in the list as a preamble before
                    // the loop, and the loop repeat index moves past them.
                    if (offSegment.getStartTimeMillis() >= 0) {
                        // If the original off segment has an absolute start time, and its following
                        // segment has not, then we need to apply the correct start time to the
                        // following segment to preserve waveform timings.
                        if (repeatIndex < segments.size() - 1) {
                            VibrationEffectSegment nextSegment = segments.get(repeatIndex + 1);
                            if (nextSegment.getStartTimeMillis() < 0) {
                                segments.set(repeatIndex + 1,
                                    nextSegment.applyStartTime(
                                            getAbsoluteEndTime(segments, repeatIndex)));
                            }
                        }
                    }
                    repeatIndex++;
                }
            }

            // Skip the zero amplitude segment and append ramp/steps down at the end.
            segments.addAll(createStepsDown(lastAmplitude, actualRampDownDuration));
        }

        return repeatIndex;
    }

    private List<VibrationEffectSegment> createStepsDown(float amplitude, long duration) {
        // Step down for at most the configured ramp duration.
        int stepCount = (int) Math.min(duration, mRampDownDuration) / STEP_DURATION_IN_MILLIS;
        if (stepCount <= 0) {
            return new ArrayList<>();
        }
        float amplitudeStep = amplitude / stepCount;
        List<VibrationEffectSegment> steps = new ArrayList<>();
        for (int i = 1; i < stepCount; i++) {
            steps.add(new StepSegment(amplitude - i * amplitudeStep,
                    STEP_DURATION_IN_MILLIS));
        }
        int remainingDuration = (int) duration - STEP_DURATION_IN_MILLIS * (stepCount - 1);
        steps.add(new StepSegment(0, remainingDuration));
        return steps;
    }

    private static long getAbsoluteStartTime(List<VibrationEffectSegment> segments, int index) {
        if (index <= 0) {
            return Math.max(0, segments.get(0).getStartTimeMillis());
        }
        long st = segments.get(index).getStartTimeMillis();
        if (st >= 0) {
            return st;
        }
        return getAbsoluteEndTime(segments, index - 1);
    }

    private static long getAbsoluteEndTime(List<VibrationEffectSegment> segments, int index) {
        return getAbsoluteStartTime(segments, index) + segments.get(index).getDuration();
    }

    /** Returns the amplitude of the segment if it's a StepSegment, otherwise returns 0. */
    private static float getStepAmplitudeOrZero(VibrationEffectSegment segment) {
        if (segment instanceof StepSegment step) {
            return step.getAmplitude();
        }
        return 0;
    }

    private static VibrationEffectSegment updateStepDuration(VibrationEffectSegment segment,
            long newDuration) {
        if (segment instanceof StepSegment step) {
            return new StepSegment(step.getAmplitude(), (int) newDuration,
                    step.getStartTimeMillis());
        }
        return segment;
    }

    /** Returns true if the segment is a step that starts and ends at zero amplitude. */
    private static boolean isOffStepSegment(VibrationEffectSegment segment) {
        if (segment instanceof StepSegment step) {
            return step.getAmplitude() == 0;
        }
        return false;
    }

    /** Returns true if the segment is a step that ends at a non-zero amplitude. */
    private static boolean endsWithNonZeroAmplitude(VibrationEffectSegment segment) {
        if (segment instanceof StepSegment) {
            return ((StepSegment) segment).getAmplitude() != 0;
        }
        return false;
    }
}

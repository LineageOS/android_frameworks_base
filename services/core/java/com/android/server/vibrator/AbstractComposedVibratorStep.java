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

import android.os.VibrationEffect;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationEffectSegment;

import java.util.List;

/**
 * Represent a step on a single vibrator that plays one or more segments from a
 * {@link VibrationEffect.Composed} effect.
 */
abstract class AbstractComposedVibratorStep extends AbstractVibratorStep {
    /**
     * The repeating waveform keeps the vibrator ON all the time. Use a minimum duration to
     * prevent short patterns from turning the vibrator ON too frequently.
     */
    static final int REPEATING_EFFECT_ON_DURATION = 5000; // 5s

    public final VibrationEffect.Composed effect;
    public final int segmentIndex;
    public final int repeatIteration;

    AbstractComposedVibratorStep(VibrationStepConductor conductor, long scheduledStartTime,
            long intendedStartTime, HalVibrator vibrator, VibrationEffect.Composed effect,
            int index, int repeatIteration, long pendingVibratorOffDeadline) {
        super(conductor, scheduledStartTime, intendedStartTime, vibrator,
                pendingVibratorOffDeadline);
        this.effect = effect;
        this.segmentIndex = index;
        this.repeatIteration = repeatIteration;
    }

    /**
     * Return next steps for skipping the current segment.
     *
     * <p>The next segment will be scheduled to start at the time this segment was scheduled to.
     */
    protected List<Step> skipStep() {
        return skipStep(getStartTime());
    }

    /**
     * Return the {@link VibrationStepConductor#nextVibrateStep} to start at given time, skipping
     * the current segment from the effect.
     */
    protected List<Step> skipStep(long nextScheduledStartTime) {
        return nextSteps(nextScheduledStartTime, /* segmentsPlayed= */ 1,
                /* isWaveformAlreadyOn= */ false);
    }

    /**
     * Return the {@link VibrationStepConductor#nextVibrateStep} with start and off timings
     * calculated from {@link #getVibratorOnDuration()} based on the current
     * {@link SystemClock#uptimeMillis()} and jumping all played segments from the effect.
     *
     * <p>This should be used when the vibrator result is responsible for the step execution timing,
     * and it will cancel the playback if the HAL result is unsupported or failure.
     */
    protected List<Step> vibratorOnNextSteps(int segmentsPlayed) {
        if (mVibratorOnResult > 0) {
            // Vibrator was turned on by this step, with mVibratorOnResult as the duration.
            // Schedule next steps for right after the vibration finishes.
            long nextScheduledStartTime = conductor.clock.uptimeMillis() + mVibratorOnResult;
            return nextSteps(nextScheduledStartTime, segmentsPlayed);
        } else {
            // Step unsupported or failed, cancel the vibration on this vibrator.
            return cancelStep();
        }
    }

    /**
     * Return the {@link VibrationStepConductor#nextVibrateStep} with given start time,
     * which might be calculated independently, and jumping all played segments from the effect.
     *
     * <p>This should be used when the vibrator on/off state is not responsible for the step
     * execution timing, e.g. while playing the vibrator amplitudes.
     */
    protected List<Step> nextSteps(long nextScheduledStartTime, int segmentsPlayed) {
        return nextSteps(nextScheduledStartTime, segmentsPlayed, /* isWaveformAlreadyOn= */ false);
    }

    /**
     * Return the {@link VibrationStepConductor#nextVibrateStep} with given start time,
     * which might be calculated independently, and jumping all played segments from the effect.
     *
     * <p>This should be used when the vibrator on/off state is not responsible for the step
     * execution timing, e.g. while playing the vibrator amplitudes.
     *
     * @param isWaveformAlreadyOn whether the vibrator is already ON for a waveform sequence
     *                               from the current step and can potentially skip re-activating
     *                               the vibrator.
     */
    protected List<Step> nextSteps(long nextScheduledStartTime, int segmentsPlayed,
            boolean isWaveformAlreadyOn) {
        int nextSegmentIndex = segmentIndex + segmentsPlayed;
        int nextRepeatIteration = repeatIteration;
        int effectSize = effect.getSegments().size();
        int repeatIndex = effect.getRepeatIndex();
        if (nextSegmentIndex >= effectSize && repeatIndex >= 0) {
            // Count the loops that were played.
            int loopSize = effectSize - repeatIndex;
            int loopSegmentsPlayed = nextSegmentIndex - repeatIndex;
            // Calculate how many full loops were completed since the repeat index.
            int iterationIncrement = loopSegmentsPlayed / loopSize;
            getVibration().stats.reportRepetition(iterationIncrement);

            // Wrap the segment index back into the repeating part of the effect and update
            // repeatIteration.
            nextSegmentIndex = repeatIndex + ((nextSegmentIndex - effectSize) % loopSize);
            nextRepeatIteration += iterationIncrement;
        }
        Step nextStep = conductor.nextVibrateStep(nextScheduledStartTime, vibrator, effect,
                nextSegmentIndex, nextRepeatIteration, mPendingVibratorOffDeadline,
                isWaveformAlreadyOn);
        return List.of(nextStep);
    }

    /** Return next steps for cancelling the vibration playback. */
    protected List<Step> cancelStep() {
        return List.of(new CompleteEffectVibratorStep(conductor, conductor.clock.uptimeMillis(),
                /* cancelled= */ true, vibrator, /* pendingVibratorOffDeadline= */ 0));
    }

    /**
     * Turn the vibrator ON for given duration and update the conductor's callback step id.
     *
     * @return The result of {@link HalVibrator#on(long, long, long)}
     */
    protected long turnVibratorOn(long onDuration) {
        int stepId = conductor.nextVibratorCallbackStepId(getVibratorId());
        long result = vibrator.on(getVibration().id, stepId, onDuration);
        handleVibratorOnResult(result);
        getVibration().stats.reportVibratorOn(result);
        return result;
    }

    /**
     * Returns the duration the vibrator should be turned ON to play a sequence of {@link
     * StepSegment}s starting at {@code startIndex} until the next non-step segment or a segment
     * with zero amplitude.
     *
     * Note that since step segments with zero duration have already been filtered out by the
     * ZeroDurationSegmentsAdapter, this method won't return a zero duration if the starting
     * segment is a step segment with amplitude > 0.
     */
    protected long getVibratorOnDurationForWaveform(VibrationEffect.Composed effect,
            int startIndex) {
        List<VibrationEffectSegment> segments = effect.getSegments();
        int segmentCount = segments.size();
        int repeatIndex = effect.getRepeatIndex();
        int i = startIndex;
        long onDuration = 0;
        long nextExpectedStartTime = segments.get(startIndex).getStartTimeMillis();
        while (i < segmentCount) {
            VibrationEffectSegment segment = segments.get(i);
            if (!(segment instanceof StepSegment step) || step.getAmplitude() == 0) {
                break;
            }
            if (nextExpectedStartTime >= 0 && conductor.isTimelineAnchored) {
                if (segment.getStartTimeMillis() != nextExpectedStartTime) {
                    // There is a gap between step segments, stop here. If there is no gap, the
                    // waveform is considered to be continuous, and we will keep going.
                    break;
                }
                nextExpectedStartTime += segment.getDuration();
            }
            onDuration += segment.getDuration();
            i++;
            if (i == segmentCount && repeatIndex >= 0) {
                i = repeatIndex;
                // prevent infinite loop
                repeatIndex = -1;
            }
            if (i == startIndex) {
                onDuration = Math.max(onDuration, REPEATING_EFFECT_ON_DURATION);
                break;
            }
        }

        if (i == segmentCount && effect.getRepeatIndex() < 0) {
            // Vibration ending at non-zero amplitude, add extra timings to ramp down after
            // vibration is complete.
            onDuration += conductor.vibrationSettings.getRampDownDuration();
        }

        return onDuration;
    }
}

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
import android.os.Trace;
import android.os.VibrationEffect;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.util.Slog;

import java.util.List;

/**
 * Represents a silent step in a waveform sequence.
 *
 * <p>This step handles segments with zero amplitude. It is responsible for turning off the
 * vibrator hardware if it was previously ON and waiting for the segment duration before
 * moving to the next step.
 */
final class TurnOffWaveformVibratorStep extends AbstractComposedVibratorStep {
    /**
     * Whether the vibrator is already ON for a waveform sequence from the previous step,
     * and can potentially skip re-activating the hardware.
     */
    public final boolean isWaveformAlreadyOn;

    /**
     * Whether there is a silent gap before the next segment to be processed.
     * If true, this step will turn off the vibrator and then continue the timeline
     * without consuming any segments.
     */
    public final boolean hasGapAfterWaveform;

    TurnOffWaveformVibratorStep(VibrationStepConductor conductor, long scheduledStartTime,
            long intendedStartTime, HalVibrator vibrator, VibrationEffect.Composed effect,
            int index, int repeatIteration, long pendingVibratorOffDeadline,
            boolean isWaveformAlreadyOn) {
        this(conductor, scheduledStartTime, intendedStartTime, vibrator, effect, index,
                repeatIteration, pendingVibratorOffDeadline, isWaveformAlreadyOn, false);
    }

    /**
     * @param hasGapAfterWaveform Whether there is a silent gap before the next segment to be
     *                            processed. If true, this step will turn off the vibrator and then
     *                            continue the timeline without consuming any segments.
     */
    TurnOffWaveformVibratorStep(
            VibrationStepConductor conductor,
            long scheduledStartTime,
            long intendedStartTime,
            HalVibrator vibrator,
            VibrationEffect.Composed effect,
            int index,
            int repeatIteration,
            long pendingVibratorOffDeadline,
            boolean isWaveformAlreadyOn,
            boolean hasGapAfterWaveform) {
        // This step handles silent segments in a waveform sequence or gaps between effects.
        // It has a fixed startTime coming from the timings of the waveform it's playing.
        super(conductor, scheduledStartTime, intendedStartTime, vibrator, effect, index,
                repeatIteration, pendingVibratorOffDeadline);
        this.isWaveformAlreadyOn = isWaveformAlreadyOn;
        this.hasGapAfterWaveform = hasGapAfterWaveform;
    }

    @NonNull
    @Override
    public List<Step> play() {
        Trace.traceBegin(Trace.TRACE_TAG_VIBRATOR, "TurnOffWaveformVibratorStep");
        try {
            if (isWaveformAlreadyOn) {
                // Vibrator is still potentially ON, so turn it off for this silent gap.
                if (VibrationThread.DEBUG) {
                    Slog.d(
                            VibrationThread.TAG,
                            "TurnOffWaveformVibratorStep: turning off vibrator " + getVibratorId());
                }
                stopVibrating();
            }

            if (hasGapAfterWaveform) {
                return nextSteps(getStartTime(), /* segmentsPlayed= */ 0,
                        /* isWaveformAlreadyOn= */ false);
            }

            VibrationEffectSegment segment = effect.getSegments().get(segmentIndex);
            if (!(segment instanceof StepSegment stepSegment)) {
                Slog.w(VibrationThread.TAG,
                        "Ignoring wrong segment for a TurnOffWaveformVibratorStep: " + segment);
                return skipStep(getStartTime());
            }

            long nextScheduledStartTime = getStartTime() + stepSegment.getDuration();
            return nextSteps(nextScheduledStartTime, /* segmentsPlayed= */ 1,
                    /* isWaveformAlreadyOn= */ false);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
        }
    }
}

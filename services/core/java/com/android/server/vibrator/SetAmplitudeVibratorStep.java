/*
 * Copyright (C) 2022 The Android Open Source Project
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
 * Represents a step to change the vibrator amplitude for a waveform sequence.
 *
 * <p>This step handles active segments (amplitude > 0) following the initial
 * {@link TurnOnWaveformVibratorStep} in a waveform.
 *
 * <p>This class is also responsible for re-activating the vibrator hardware if it turned off
 * prematurely (e.g. initial on-duration expired or unexpected completion callback).
 */
final class SetAmplitudeVibratorStep extends AbstractComposedVibratorStep {

    SetAmplitudeVibratorStep(VibrationStepConductor conductor, long scheduledStartTime,
            long intendedStartTime, HalVibrator vibrator, VibrationEffect.Composed effect,
            int index, int repeatIteration, long pendingVibratorOffDeadline) {
        // This step handles active segments in a waveform sequence.
        // It has a fixed startTime coming from the timings of the waveform it's playing.
        super(conductor, scheduledStartTime, intendedStartTime, vibrator, effect, index,
                repeatIteration, pendingVibratorOffDeadline);
    }

    @NonNull
    @Override
    public List<Step> play() {
        Trace.traceBegin(Trace.TRACE_TAG_VIBRATOR, "SetAmplitudeVibratorStep");
        VibrationEffectSegment segment = effect.getSegments().get(segmentIndex);
        if (!(segment instanceof StepSegment stepSegment)) {
            Slog.w(VibrationThread.TAG,
                    "Ignoring wrong segment for a SetAmplitudeVibratorStep: " + segment);
            return skipStep(getStartTime());
        }

        try {
            long now = conductor.clock.uptimeMillis();
            long latency = now - getStartTime();
            if (VibrationThread.DEBUG) {
                Slog.d(VibrationThread.TAG,
                        "Running amplitude step with " + latency + "ms latency.");
            }

            if (mVibratorCompleteCallbackReceived && latency < 0) {
                return attemptVibratorRecovery(/* remainingDuration= */ -latency);
            }
            return playStep(stepSegment);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
        }
    }

    private List<Step> attemptVibratorRecovery(long remainingDuration) {
        // The vibrator turned off unexpectedly and this step is not due yet.
        // Turn it back on immediately and wait until its intended startTime.
        long onDuration = getVibratorOnDurationForWaveform(effect, segmentIndex);

        // Restore the amplitude that was active before the callback.
        float amplitudeToRestore = vibrator.getCurrentAmplitude();

        if (VibrationThread.DEBUG) {
            Slog.i(VibrationThread.TAG, "Turning on vibrator " + getVibratorId()
                    + " for " + (onDuration + remainingDuration) + "ms (recovery)");
        }
        long vibratorOnResult = turnVibratorOn(onDuration + remainingDuration);
        if (vibratorOnResult <= 0) {
            return cancelStep();
        }

        changeAmplitude(amplitudeToRestore);

        // Return this same step to be played at the correct time.
        return List.of(new SetAmplitudeVibratorStep(conductor, getStartTime(), mIntendedStartTime,
                vibrator, effect, segmentIndex, repeatIteration, mPendingVibratorOffDeadline));
    }

    private List<Step> playStep(StepSegment stepSegment) {
        float amplitude = stepSegment.getAmplitude();

        // This step has non-zero amplitude, so make sure the vibrator is ON.
        if (getStartTime() >= mPendingVibratorOffDeadline || mVibratorCompleteCallbackReceived) {
            // Vibrator is OFF, either because the previous on() duration has expired
            // or because a completion callback was received.
            // Turn vibrator back on for the duration of the next waveform sequence
            // before setting the amplitude.
            long onDuration = getVibratorOnDurationForWaveform(effect, segmentIndex);
            long vibratorOnResult = turnVibratorOn(onDuration);
            if (vibratorOnResult <= 0) {
                return cancelStep();
            }
        }
        changeAmplitude(amplitude);

        return nextSteps(
                getStartTime() + stepSegment.getDuration(),
                /* segmentsPlayed= */ 1,
                /* isWaveformAlreadyOn= */ true);
    }
}

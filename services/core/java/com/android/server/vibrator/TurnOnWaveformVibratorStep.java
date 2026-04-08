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
 * Represents the first step of a waveform sequence.
 *
 * <p>This step is responsible for the initial activation of the vibrator hardware for a sequence
 * of {@link StepSegment}s. Subsequent segments in the same waveform are handled by
 * {@link SetAmplitudeVibratorStep}, which also manages re-activating the vibrator after any
 * silent gaps.
 */
final class TurnOnWaveformVibratorStep extends AbstractComposedVibratorStep {

    TurnOnWaveformVibratorStep(VibrationStepConductor conductor, long startTime,
            HalVibrator vibrator, VibrationEffect.Composed effect, int index,
            long pendingVibratorOffDeadline) {
        // This step should wait for the last vibration to finish (with the timeout) and for the
        // intended step start time (to respect the effect delays).
        super(conductor, Math.max(startTime, pendingVibratorOffDeadline),
                vibrator, effect, index, pendingVibratorOffDeadline);
    }

    @NonNull
    @Override
    public List<Step> play() {
        Trace.traceBegin(Trace.TRACE_TAG_VIBRATOR, "TurnOnWaveformVibratorStep");
        try {
            VibrationEffectSegment segment = effect.getSegments().get(segmentIndex);
            if (!(segment instanceof StepSegment stepSegment)) {
                Slog.w(VibrationThread.TAG,
                        "Ignoring wrong segment for a TurnOnWaveformVibratorStep: " + segment);
                return skipStep(startTime);
            }

            float amplitude = stepSegment.getAmplitude();
            long onDuration = getVibratorOnDurationForWaveform(effect, segmentIndex);
            if (VibrationThread.DEBUG) {
                Slog.d(VibrationThread.TAG, "Turning on vibrator " + getVibratorId() + " for "
                        + onDuration + "ms");
            }
            long vibratorOnResult = turnVibratorOn(onDuration);
            if (vibratorOnResult <= 0) {
                // Error turning vibrator ON, cancel the waveform playback.
                return cancelStep();
            }

            changeAmplitude(amplitude);

            return nextSteps(startTime + stepSegment.getDuration(), 1,
                    /* isWaveformAlreadyOn= */ true);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
        }
    }
}

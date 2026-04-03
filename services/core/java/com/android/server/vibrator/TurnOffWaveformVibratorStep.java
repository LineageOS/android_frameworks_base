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
import android.os.SystemClock;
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

    TurnOffWaveformVibratorStep(VibrationStepConductor conductor, long startTime,
            HalVibrator vibrator, VibrationEffect.Composed effect, int index,
            long pendingVibratorOffDeadline, boolean isWaveformAlreadyOn) {
        super(conductor, startTime, vibrator, effect, index, pendingVibratorOffDeadline);
        this.isWaveformAlreadyOn = isWaveformAlreadyOn;
    }

    @NonNull
    @Override
    public List<Step> play() {
        Trace.traceBegin(Trace.TRACE_TAG_VIBRATOR, "TurnOffWaveformVibratorStep");
        try {
            VibrationEffectSegment segment = effect.getSegments().get(segmentIndex);
            if (!(segment instanceof StepSegment stepSegment)) {
                Slog.w(VibrationThread.TAG,
                        "Ignoring wrong segment for a TurnOffWaveformVibratorStep: " + segment);
                return skipStep(startTime);
            }

            if (isWaveformAlreadyOn) {
                // Vibrator is still potentially ON, so turn it off for this silent gap.
                stopVibrating();
            }

            long nextStartTime = startTime + stepSegment.getDuration();
            return nextSteps(nextStartTime, /* segmentsPlayed= */ 1,
                    /* isWaveformAlreadyOn= */ false);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
        }
    }
}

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
import android.os.vibrator.PresetSegment;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.util.Slog;

import java.util.List;

/**
 * Represents a step to turn the vibrator on using a preset converted to a primitive.
 */
final class ComposePresetsVibratorStep extends AbstractComposedVibratorStep {

    ComposePresetsVibratorStep(VibrationStepConductor conductor, long scheduledStartTime,
            long intendedStartTime, HalVibrator vibrator, VibrationEffect.Composed effect,
            int index, int repeatIteration, long pendingVibratorOffDeadline) {
        super(conductor, Math.max(scheduledStartTime, pendingVibratorOffDeadline),
                intendedStartTime, vibrator, effect, index, repeatIteration,
                pendingVibratorOffDeadline);
    }

    @NonNull
    @Override
    public List<Step> play() {
        Trace.traceBegin(Trace.TRACE_TAG_VIBRATOR, "ComposePresetsStep");
        try {
            VibrationEffectSegment segment = effect.getSegments().get(segmentIndex);
            if (!(segment instanceof PresetSegment)) {
                Slog.w(VibrationThread.TAG, "Ignoring wrong segment for a ComposePresetsStep: "
                        + segment);
                return skipStep();
            }

            PresetSegment preset = (PresetSegment) segment;
            // PresetSegment is a newer representation for predefined haptic effects that are
            // currently intended to be implemented as haptic primitives on the device.
            // We already validated the preset is a primitive and supported, so we can convert it
            // to a primitive segment with 0 delay to reuse the existing HAL and infrastructure
            // paths for composing primitives.
            PrimitiveSegment primitive = new PrimitiveSegment(preset.getPresetId(),
                    preset.getScale(), 0);
            PrimitiveSegment[] primitivesArray = new PrimitiveSegment[]{primitive};

            if (VibrationThread.DEBUG) {
                Slog.d(
                        VibrationThread.TAG,
                        "Compose " + preset + " preset on vibrator " + getVibratorId());
            }

            int stepId = conductor.nextVibratorCallbackStepId(getVibratorId());
            long vibratorOnResult = vibrator.on(getVibration().id, stepId, primitivesArray);
            // TODO: Consider consolidating now used in handleVibratorOnResult and
            // vibratorOnNextSteps.
            handleVibratorOnResult(vibratorOnResult);
            getVibration().stats.reportComposePrimitives(vibratorOnResult, primitivesArray);
            return vibratorOnNextSteps(/* segmentsPlayed= */ 1);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
        }
    }
}

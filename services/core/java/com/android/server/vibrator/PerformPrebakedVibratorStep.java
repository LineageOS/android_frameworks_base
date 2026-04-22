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
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.util.Slog;

import java.util.ArrayList;
import java.util.List;

/** Represents a step to turn the vibrator on with a single prebaked effect. */
final class PerformPrebakedVibratorStep extends AbstractComposedVibratorStep {

    PerformPrebakedVibratorStep(VibrationStepConductor conductor, long startTime,
            HalVibrator vibrator, VibrationEffect.Composed effect, int index,
            long pendingVibratorOffDeadline) {
        // This step should wait for the last vibration to finish (with the timeout) and for the
        // intended step start time (to respect the effect delays).
        super(conductor, Math.max(startTime, pendingVibratorOffDeadline), vibrator, effect,
                index, pendingVibratorOffDeadline);
    }

    @NonNull
    @Override
    public List<Step> play() {
        Trace.traceBegin(Trace.TRACE_TAG_VIBRATOR, "PerformPrebakedVibratorStep");
        try {
            VibrationEffectSegment segment = effect.getSegments().get(segmentIndex);
            if (!(segment instanceof PrebakedSegment)) {
                Slog.w(VibrationThread.TAG, "Ignoring wrong segment for a "
                        + "PerformPrebakedVibratorStep: " + segment);
                return skipStep();
            }

            PrebakedSegment prebaked = (PrebakedSegment) segment;
            if (VibrationThread.DEBUG) {
                Slog.d(VibrationThread.TAG, "Perform " + VibrationEffect.effectIdToString(
                        prebaked.getEffectId()) + " on vibrator "
                        + vibrator.getInfo().getId());
            }

            int stepId = conductor.nextVibratorCallbackStepId(getVibratorId());
            long vibratorOnResult = vibrator.on(getVibration().id, stepId, prebaked);
            handleVibratorOnResult(vibratorOnResult);
            getVibration().stats.reportPerformEffect(vibratorOnResult, prebaked);
            return vibratorOnNextSteps(/* segmentsPlayed= */ 1);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
        }
    }

    /**
     * Replace segment at {@link #segmentIndex} in {@link #effect} with given fallback segments.
     *
     * @return a copy of {@link #effect} with replaced segment.
     */
    private VibrationEffect.Composed replaceCurrentSegment(VibrationEffect.Composed fallback) {
        List<VibrationEffectSegment> newSegments = new ArrayList<>(effect.getSegments());
        int newRepeatIndex = effect.getRepeatIndex();
        newSegments.remove(segmentIndex);
        newSegments.addAll(segmentIndex, fallback.getSegments());
        if (segmentIndex < effect.getRepeatIndex()) {
            newRepeatIndex += fallback.getSegments().size() - 1;
        }
        return new VibrationEffect.Composed(newSegments, newRepeatIndex);
    }
}

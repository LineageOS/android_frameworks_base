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

import java.util.ArrayList;
import java.util.List;

/**
 * Represents a step to turn the vibrator on using a composition of presets.
 *
 * <p>This step will batch the maximum supported number of consecutive segments of type
 * {@link PresetSegment} starting at the current index into a single HAL command.
 *
 * <p>All {@link PresetSegment}s in the composition are assumed to have a non-negative
 * start time (i.e., {@code startTime >= 0}).
 */
final class ComposePresetsVibratorStep extends AbstractComposedVibratorStep {
    /**
     * Default limit to the number of presets in a composition, if none is defined by the HAL.
     * This prevents abnormally large compositions from causing memory issues or Binder
     * transaction failures, and acts as a safeguard if repeating effects are expanded
     * across boundaries in the future.
     */
    private static final int DEFAULT_COMPOSITION_SIZE_LIMIT = 100;

    /**
     * Maximum delay in milliseconds between consecutive segments to allow compression.
     * Gaps larger than this will be played as separate steps to save power and respect
     * typical hardware limits.
     */
    private static final long MAX_COMPOSITION_DELAY_MILLIS = 150;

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
            int sizeLimit = vibrator.getInfo().getCompositionSizeMax();
            int maxCompositionSize = sizeLimit > 0 ? sizeLimit : DEFAULT_COMPOSITION_SIZE_LIMIT;

            int delayLimit = vibrator.getInfo().getPrimitiveDelayMax();
            long maxCompositionDelay = delayLimit > 0 ? delayLimit : MAX_COMPOSITION_DELAY_MILLIS;

            int segmentCount = effect.getSegments().size();

            List<PrimitiveSegment> primitives = new ArrayList<>();

            // 1. Handle the first segment (must be a PresetSegment with startTime >= 0)
            VibrationEffectSegment firstSegment = effect.getSegments().get(segmentIndex);
            if (!(firstSegment instanceof PresetSegment firstPreset)) {
                Slog.w(VibrationThread.TAG, "Ignoring wrong segment for a ComposePresetsStep: "
                        + firstSegment);
                return skipStep();
            }

            int firstPresetDuration = getDuration(firstPreset);
            if (firstPresetDuration <= 0) {
                Slog.w(VibrationThread.TAG,
                        "Ignoring segment with unknown duration: " + firstPreset);
                return skipStep();
            }

            if (firstPreset.getStartTimeMillis() < 0) {
                Slog.w(VibrationThread.TAG, "Ignoring preset with negative start time: "
                        + firstPreset);
                return skipStep();
            }

            primitives.add(new PrimitiveSegment(firstPreset.getPresetId(),
                    firstPreset.getScale(), /* delay= */ 0));

            long previousPresetStartTime = conductor.clock.uptimeMillis();
            long previousPresetDuration = firstPresetDuration;

            // 2. Loop to collect and calculate delays for subsequent segments
            for (int i = segmentIndex + 1;
                    i < segmentCount && primitives.size() < maxCompositionSize; i++) {
                VibrationEffectSegment segment = effect.getSegments().get(i);
                if (!(segment instanceof PresetSegment currentPreset)) {
                    break; // Stop at the first non-preset segment
                }

                int currentPresetDuration = getDuration(currentPreset);
                if (currentPreset.getStartTimeMillis() < 0 || currentPresetDuration <= 0) {
                    // Stop compressing. We will handle (and log/skip) this invalid segment
                    // in the next step.
                    break;
                }

                // Calculate delay for the current segment
                long currentPresetIntendedStartTime =
                        mIntendedStartTime + currentPreset.getStartTimeMillis()
                                - firstPreset.getStartTimeMillis();
                long previousPresetEndTime = previousPresetStartTime + previousPresetDuration;

                // Note: delay can be negative if segments overlap. The playback logic
                // handles this by clamping the delay to 0, playing them back-to-back.
                long delayMs =
                        Math.max(0L, currentPresetIntendedStartTime - previousPresetEndTime);
                if (delayMs > maxCompositionDelay) {
                    break; // Delay exceeds the safety limit for compression.
                }

                int delay = (int) delayMs;
                primitives.add(
                        new PrimitiveSegment(currentPreset.getPresetId(),
                                currentPreset.getScale(), delay));

                // Update state for the next iteration
                previousPresetStartTime = previousPresetEndTime + delay;
                previousPresetDuration = currentPresetDuration;
            }

            if (VibrationThread.DEBUG) {
                Slog.d(VibrationThread.TAG, "Compose " + primitives.size() + " presets on vibrator "
                        + getVibratorId());
            }

            int stepId = conductor.nextVibratorCallbackStepId(getVibratorId());
            PrimitiveSegment[] primitivesArray = primitives.toArray(new PrimitiveSegment[0]);
            long vibratorOnResult = vibrator.on(getVibration().id, stepId, primitivesArray);
            handleVibratorOnResult(vibratorOnResult);
            getVibration().stats.reportComposePrimitives(vibratorOnResult, primitivesArray);
            return vibratorOnNextSteps(primitives.size());
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_VIBRATOR);
        }
    }

    private int getDuration(PresetSegment preset) {
        int duration = (int) preset.getDuration(vibrator.getInfo());
        if (duration <= 0) {
            int presetId = preset.getPresetId();
            Slog.w(
                    VibrationThread.TAG,
                    "Primitive duration not reported by HAL for "
                            + presetId
                            + "; falling back to estimate.");
            duration = (int) VibrationEffect.getEstimatedPrimitiveDuration(presetId);
        }
        return duration;
    }
}

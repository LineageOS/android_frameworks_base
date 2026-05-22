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
import android.hardware.vibrator.VibrationMetadata;
import android.os.CombinedVibration;
import android.os.VibrationEffect;
import android.os.VibrationAttributes;
import android.util.Slog;

import java.util.List;

/**
 * Step to set vibration metadata on the HAL before playback.
 */
final class SetVibrationMetadataStep extends Step {
    private static final String TAG = "SetVibrationMetadataStep";
    private static final boolean DEBUG = VibrationThread.DEBUG;

    private final Step mNextStep;

    SetVibrationMetadataStep(VibrationStepConductor conductor, long startTime, Step nextStep) {
        super(conductor, startTime);
        this.mNextStep = nextStep;
    }

    @NonNull
    @Override
    public List<Step> play() {
        if (DEBUG) {
            Slog.d(TAG, "Playing SetVibrationMetadataStep");
        }

        CombinedVibration effect = conductor.getVibration().getEffectToPlay();
        byte usage = mapUsage(conductor.getVibration().callerInfo.attrs.getUsage());
        VibrationMetadata[] metadataArray;

        if (effect instanceof CombinedVibration.Stereo stereo) {
            android.util.SparseArray<VibrationEffect> effects = stereo.getEffects();
            metadataArray = new VibrationMetadata[effects.size()];
            for (int i = 0; i < effects.size(); i++) {
                int vibratorId = effects.keyAt(i);
                VibrationMetadata m = new VibrationMetadata();
                m.vibratorMask = 1 << vibratorId;
                m.usage = usage;
                metadataArray[i] = m;
            }
        } else {
            // Mono playbacks (and other non-stereo fallback effects) do not contain any inherent
            // physical vibrator routing mappings inside the effect structure. We set vibratorMask
            // to 0 (the defined VINTF wildcard value) to instruct the HAL to apply this metadata
            // context globally to all active vibrators in the session.
            VibrationMetadata m = new VibrationMetadata();
            m.vibratorMask = 0;
            m.usage = usage;
            metadataArray = new VibrationMetadata[]{m};
        }

        boolean success = conductor.vibratorManagerHooks.setVibrationMetadata(metadataArray);

        if (!success) {
            // We only log and proceed to the next step rather than cancelling the vibration.
            // Following AOSP's haptic philosophy of graceful degradation, playing raw haptic
            // feedback without context-aware tuning is highly preferred over silencing the
            // device completely, preventing users from missing critical notifications.
            Slog.e(TAG, "Failed to set vibration metadata, proceeding to next step");
        }

        return List.of(mNextStep);
    }

    @NonNull
    @Override
    public List<Step> cancel() {
        return VibrationStepConductor.EMPTY_STEP_LIST;
    }

    @Override
    public void cancelImmediately() {
    }

    private byte mapUsage(int usage) {
        return switch (usage) {
            case VibrationAttributes.USAGE_ALARM -> android.hardware.vibrator.VibrationUsage.ALARM;
            case VibrationAttributes.USAGE_RINGTONE ->
                    android.hardware.vibrator.VibrationUsage.RINGTONE;
            case VibrationAttributes.USAGE_NOTIFICATION ->
                    android.hardware.vibrator.VibrationUsage.NOTIFICATION;
            case VibrationAttributes.USAGE_COMMUNICATION_REQUEST ->
                    android.hardware.vibrator.VibrationUsage.COMMUNICATION_REQUEST;
            case VibrationAttributes.USAGE_TOUCH -> android.hardware.vibrator.VibrationUsage.TOUCH;
            case VibrationAttributes.USAGE_PHYSICAL_EMULATION ->
                    android.hardware.vibrator.VibrationUsage.PHYSICAL_EMULATION;
            case VibrationAttributes.USAGE_HARDWARE_FEEDBACK ->
                    android.hardware.vibrator.VibrationUsage.HARDWARE_FEEDBACK;
            case VibrationAttributes.USAGE_ACCESSIBILITY ->
                    android.hardware.vibrator.VibrationUsage.ACCESSIBILITY;
            case VibrationAttributes.USAGE_IME_FEEDBACK ->
                    android.hardware.vibrator.VibrationUsage.IME_FEEDBACK;
            case VibrationAttributes.USAGE_GESTURE_INPUT ->
                    android.hardware.vibrator.VibrationUsage.GESTURE_INPUT;
            case VibrationAttributes.USAGE_MEDIA -> android.hardware.vibrator.VibrationUsage.MEDIA;
            default -> android.hardware.vibrator.VibrationUsage.UNKNOWN;
        };
    }
}

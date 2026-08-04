/*
 * Copyright (C) 2023 The Android Open Source Project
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
import android.os.Build;
import android.os.CombinedVibration;
import android.os.VibrationEffect;
import android.os.VibratorInfo;
import android.os.vibrator.VibrationEffectSegment;
import android.util.SparseArray;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Adapts a {@link CombinedVibration} to a device by transforming each {@link VibrationEffect} to
 * the device vibrator capabilities defined by {@link VibratorInfo}.
 */
final class DeviceAdapter implements CombinedVibration.VibratorAdapter {
    private static final String TAG = "DeviceAdapter";

    // Repeating haptic loops shouldn't run indefinitely in the composition API
    private static final long MAX_REPEATING_DURATION_MILLIS = 60 * 60 * 1000L; // 60 minutes

    /**
     * The HalVibrator.getInfo might trigger HAL binder calls, so just keep a reference to
     * the system vibrators until the adaptor is triggered by the VibrationThread.
     */
    private final VibrationSettings mSettings;
    private final SparseArray<HalVibrator> mAvailableVibrators;
    private final int[] mAvailableVibratorIds;

    /**
     * The actual adapters that can replace VibrationEffectSegment entries from a list based on the
     * VibratorInfo. They can be applied in a chain to a mutable list before a new VibrationEffect
     * instance is created with the final segment list.
     */
    private final List<VibrationSegmentsAdapter> mNewSegmentAdapters;
    private final List<VibrationSegmentsAdapter> mLegacySegmentAdapters;
    /**
     * The vibration segment validators that can validate VibrationEffectSegments entries based on
     * the VibratorInfo.
     */
    private final List<VibrationSegmentsValidator> mSegmentsValidators;

    DeviceAdapter(VibrationSettings settings, SparseArray<HalVibrator> vibrators) {
        mLegacySegmentAdapters = Arrays.asList(
                // Replace unsupported prebaked effects with fallback
                new PrebakedFallbackAdapter(settings.getFallbackEffects(),
                        settings.getVibrationConfig()),
                // Remove zero-duration step segments
                new ZeroDurationSegmentsAdapter(),
                // Updates primitive delays to hardware supported pauses
                new PrimitiveDelayAdapter(),
                // Add extra ramp down segments as needed
                new RampDownAdapter(settings.getRampDownDuration()),
                // Convert BeatingSegments to advanced PwleSegments, or fallback to
                // StepSegments.
                new BeatingSegmentAdapter(settings),
                // Convert BasicPwleSegments to PwleSegments based on device capabilities
                new BasicToPwleSegmentAdapter(),
                // Split Pwle segments based on their duration and device supported limits
                new SplitPwleSegmentsAdapter()
        );
        mNewSegmentAdapters = Arrays.asList(
                // Convert BeatingSegments to advanced PwleSegments, or fallback to
                // StepSegments.
                new BeatingSegmentAdapter(settings),
                // Updates primitive delays to hardware supported pauses.
                // It should be before VibrationFallbackAdapter to convert relative delays to
                // absolute pause first before applying fallback.
                new PrimitiveDelayAdapter(),
                // Replace unsupported vibration segments with fallback, the results might be
                // BasicPwleSegments, StepSegments or PrimitiveSegments.
                new VibrationFallbackAdapter(settings),
                // Convert BasicPwleSegments to PwleSegments based on device capabilities.
                // It should be after VibrationFallbackAdapter to ensure that all
                // BasicPwleSegments are converted to PwleSegments based on the final state
                // after fallback.
                new BasicToPwleSegmentAdapter(),
                // Split Pwle segments based on their duration and device supported limits.
                // It should be after BasicToPwleSegmentAdapter to ensure that all
                // BasicPwleSegments are converted to PwleSegments first.
                new SplitPwleSegmentsAdapter(),
                // Remove zero-duration step segments.
                // It should be after VibrationFallbackAdapter to ensure that segments are
                // converted to StepSegments first.
                new ZeroDurationSegmentsAdapter(),
                // Add extra ramp down segments as needed.
                // It should be after ZeroDurationSegmentsAdapter to ensure that all
                // zero-duration segments are removed before adding extra ramp down segments.
                new RampDownAdapter(settings.getRampDownDuration())
        );
        mSegmentsValidators = List.of(
                // Validate Pwle segments base on the vibrators frequency range
                new PwleSegmentsValidator(),
                // Validate primitive segments based on device support
                new PrimitiveSegmentsValidator(),
                // Validate prebaked segments based on device support
                new PrebakedSegmentsValidator(),
                // Validate preset segments based on device support
                new PresetSegmentsValidator()
        );

        mSettings = settings;
        mAvailableVibrators = vibrators;
        mAvailableVibratorIds = new int[vibrators.size()];
        for (int i = 0; i < vibrators.size(); i++) {
            mAvailableVibratorIds[i] = vibrators.keyAt(i);
        }
    }

    SparseArray<HalVibrator> getAvailableVibrators() {
        return mAvailableVibrators;
    }

    /**
     * Returns the list of all vibrator IDs available on the device.
     */
    @Override
    public int[] getAvailableVibratorIds() {
        return mAvailableVibratorIds;
    }

    /**
     * Returns the list of target vibrator IDs for default single-vibrator haptics.
     * Restricts to the primary vibrator ID when primary routing is active, falling back to all
     * available vibrators if unconfigured.
     *
     * <p>This zero-argument method is called for system-level queries (such as
     * {@link VibratorManagerService#getTargetVibratorIds()}) when no specific vibration effect
     * instance exists.
     */
    public int[] getTargetVibratorIds() {
        int primaryId = mSettings.getPrimaryVibratorId();
        if (primaryId >= 0) {
            if (mAvailableVibrators.indexOfKey(primaryId) >= 0) {
                return new int[] { primaryId };
            }
            android.util.Slog.w(TAG, "Configured primary vibrator ID " + primaryId
                    + " is not available on this device. Falling back to all vibrators.");
        }
        return mAvailableVibratorIds;
    }

    /**
     * Returns the list of target vibrator IDs for a given combined vibration instance.
     *
     * <p>This method implements {@link
     * CombinedVibration.VibratorAdapter#getTargetVibratorIds(CombinedVibration)} and evaluates
     * dynamic vibration routing during dispatch: default mono vibrations return the default target
     * vibrators from {@link #getTargetVibratorIds()}, while parallel vibrations return all
     * available vibrators from {@link #getAvailableVibratorIds()}.
     */
    @Override
    public int[] getTargetVibratorIds(CombinedVibration vibration) {
        if ((vibration instanceof CombinedVibration.Mono mono)
                && mono.isDefaultVibratorTarget()) {
            return getTargetVibratorIds();
        }
        return getAvailableVibratorIds();
    }

    @Override
    public VibrationEffect adaptToVibrator(int vibratorId, @NonNull VibrationEffect effect) {
        if (!(effect instanceof VibrationEffect.Composed composed)) {
            // Segments adapters can only apply to Composed effects.
            return effect;
        }

        HalVibrator vibrator = mAvailableVibrators.get(vibratorId);
        if (vibrator == null) {
            // Effect mapped to nonexistent vibrator, skip adapter.
            return effect;
        }

        VibratorInfo info = vibrator.getInfo();
        List<VibrationEffectSegment> newSegments = new ArrayList<>(composed.getSegments());
        int newRepeatIndex = composed.getRepeatIndex();
        long repeatingDuration = composed.getRepeatingDurationMillis();
        if (android.os.vibrator.Flags.compositionApi()
                && repeatingDuration > MAX_REPEATING_DURATION_MILLIS) {
            android.util.Slog.w(TAG, "Repeating duration truncated from " + repeatingDuration
                    + " ms to " + (MAX_REPEATING_DURATION_MILLIS / (60 * 1000)) + " minutes");
            repeatingDuration = MAX_REPEATING_DURATION_MILLIS;
        }


        boolean enableHapticsFallback =
                android.os.vibrator.Flags.hapticsFallbackSupport() && effect.isTimelineAnchored();
        List<VibrationSegmentsAdapter> adapters = enableHapticsFallback
                ? mNewSegmentAdapters : mLegacySegmentAdapters;

        int adapterCount = adapters.size();
        for (int i = 0; i < adapterCount; i++) {
            newRepeatIndex = adapters.get(i).adaptToVibrator(info, newSegments,
                    newRepeatIndex, repeatingDuration);
        }

        // Validate the vibration segments. If a segment is not supported, ignore the entire
        // vibration effect.
        for (int i = 0; i < mSegmentsValidators.size(); i++) {
            if (!mSegmentsValidators.get(i).hasValidSegments(info, newSegments)) {
                return null;
            }
        }

        return new VibrationEffect.Composed(newSegments, newRepeatIndex, repeatingDuration);
    }
}

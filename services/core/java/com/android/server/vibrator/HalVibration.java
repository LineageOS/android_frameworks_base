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
import android.annotation.Nullable;
import android.os.CombinedVibration;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.VibratorInfo;
import android.os.vibrator.Flags;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.util.SparseArray;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.function.IntFunction;

/**
 * Represents a vibration defined by a {@link CombinedVibration} that will be performed by
 * the IVibrator HAL.
 */
final class HalVibration extends Vibration {

    /** A {@link CountDownLatch} to enable waiting for completion. */
    private final CountDownLatch mCompletionLatch = new CountDownLatch(1);

    /** The original effect that was requested, for debugging purposes. */
    @NonNull
    private final CombinedVibration mOriginalEffect;

    /**
     * The scaled and adapted effect to be played. This should only be updated from a single thread,
     * but can be read from different ones for debugging purposes.
     */
    @NonNull
    private volatile CombinedVibration mEffectToPlay;

    // TODO(b/356600863): remove scale level once scale v2 flag is removed
    private int mScaleLevel;
    /** Reported scale factor applied to the effect (e.g. waveform amplitude, primitive scale). */
    private float mScaleFactor;
    /** Reported adaptive scale factor applied on top of the scale factor to the effect. */
    private float mAdaptiveScale;

    HalVibration(@NonNull VibrationSession.CallerInfo callerInfo,
            @NonNull CombinedVibration effect) {
        this(callerInfo, effect, new VibrationClock.Default());
    }

    HalVibration(@NonNull VibrationSession.CallerInfo callerInfo,
            @NonNull CombinedVibration effect, VibrationClock clock) {
        super(callerInfo, clock);
        mOriginalEffect = effect;
        mEffectToPlay = effect;
        mScaleLevel = VibrationScaler.SCALE_NONE;
        mScaleFactor = VibrationScaler.SCALE_FACTOR_NONE;
        mAdaptiveScale = VibrationScaler.ADAPTIVE_SCALE_NONE;
    }

    @Override
    public void end(EndInfo endInfo) {
        super.end(endInfo);
        mCompletionLatch.countDown();
    }

    /** Waits indefinitely until another thread calls {@link #end} on this vibration. */
    public void waitForEnd() throws InterruptedException {
        mCompletionLatch.await();
    }

    /**
     * Scales the {@link #getEffectToPlay()} and each fallback effect based on the vibration usage.
     */
    public void scaleEffects(VibrationScaler scaler) {
        int vibrationUsage = callerInfo.attrs.getUsage();

        // Save scale values for debugging purposes.
        mScaleLevel = scaler.getScaleLevel(vibrationUsage);
        mScaleFactor = scaler.getScaleFactor(vibrationUsage, /* isExternalVibration= */ false);
        mAdaptiveScale = scaler.getAdaptiveHapticsScale(vibrationUsage);
        stats.reportAdaptiveScale(mAdaptiveScale);

        // Scale all VibrationEffect instances in given CombinedVibration.
        CombinedVibration newEffect = mEffectToPlay.transform(scaler::scale, vibrationUsage);
        if (!Objects.equals(mEffectToPlay, newEffect)) {
            mEffectToPlay = newEffect;
        }
    }

    /**
     * Adapts the {@link #getEffectToPlay()} to the device using given vibrator adapter.
     *
     * @param deviceAdapter A {@link CombinedVibration.VibratorAdapter} that transforms vibration
     *                      effects to device vibrators based on its capabilities.
     */
    public boolean adaptToDevice(CombinedVibration.VibratorAdapter deviceAdapter) {
        CombinedVibration adaptedEffect = mEffectToPlay.adapt(deviceAdapter);
        if (adaptedEffect == null) {
            return false;
        }

        if (!mEffectToPlay.equals(adaptedEffect)) {
            if (Flags.fixClickFallbackAmplitudeIssue()) {
                reportPrebakedFallbacks(mEffectToPlay, adaptedEffect);
            }
            mEffectToPlay = adaptedEffect;
        }
        // No need to update fallback effects, they are already configured per device.

        return true;
    }

    /**
     * Reports perform attempts for prebaked effects that were replaced by offline fallback adapters
     * during device adaptation.
     *
     * <p>When a {@link PrebakedSegment} is not supported natively by the vibrator HAL, the {@link
     * CombinedVibration.VibratorAdapter} replaces it offline with fallback step/waveform segments.
     * As a result, {@link PerformPrebakedVibratorStep} will never be instantiated during vibration
     * execution and cannot report the HAL perform attempt.
     *
     * <p>We only log prebaked segments present in {@code before} that are <b>absent</b> from {@code
     * after}:
     *
     * <ul>
     *   <li>If a segment is absent from {@code after}, it was replaced offline by a fallback
     *       adapter. Reporting it here with {@code halResult = 0} increments {@code
     *       halPerformCount} and registers the effect as unsupported in {@code VibrationStats}.
     *   <li>If a segment remains in {@code after}, it is natively supported by HAL and will be
     *       performed at runtime by {@link PerformPrebakedVibratorStep}, which will report its own
     *       result. Logging it here as well would cause double-counting.
     * </ul>
     *
     * <p>Note on collection choice and matching:
     * <ul>
     *   <li>We use {@link List} instead of {@link java.util.Set} to avoid deduplicating identical
     *       segments in repeating sequences (e.g. multiple consecutive CLICKs). This ensures every
     *       attempted fallback in the sequence is counted in {@code VibrationStats}.
     *   <li>In {@link DeviceAdapter}, HAL support is evaluated per effect ID via {@code
     *       isEffectSupported(effectId)}. Therefore, all identical segments of a given effect ID
     *       are either preserved together or replaced together (all-or-nothing), making {@code
     *       contains()} sufficient to determine if an effect fell back.
     * </ul>
     */
    private void reportPrebakedFallbacks(CombinedVibration before, CombinedVibration after) {
        List<PrebakedSegment> prebakedInBefore = getPrebakedSegments(before);
        if (prebakedInBefore.isEmpty()) {
            return;
        }
        List<PrebakedSegment> prebakedInAfter = getPrebakedSegments(after);
        for (int i = 0; i < prebakedInBefore.size(); i++) {
            PrebakedSegment segment = prebakedInBefore.get(i);
            // Only report segments that were replaced (absent in after) to prevent double-logging
            // segments that remain in after and will be reported by PerformPrebakedVibratorStep
            // later. Because DeviceAdapter adapts effects per effect ID, all identical segments
            // are either preserved or replaced together.
            if (!prebakedInAfter.contains(segment)) {
                stats.reportPerformEffect(/* halResult= */ 0, segment);
            }
        }
    }

    private static List<PrebakedSegment> getPrebakedSegments(CombinedVibration vibration) {
        List<PrebakedSegment> result = new ArrayList<>();
        if (vibration instanceof CombinedVibration.Mono mono) {
            VibrationEffect effect = mono.getEffect();
            if (effect instanceof VibrationEffect.Composed composed) {
                for (VibrationEffectSegment segment : composed.getSegments()) {
                    if (segment instanceof PrebakedSegment prebaked) {
                        result.add(prebaked);
                    }
                }
            }
        } else if (vibration instanceof CombinedVibration.Stereo stereo) {
            SparseArray<VibrationEffect> effects = stereo.getEffects();
            for (int i = 0; i < effects.size(); i++) {
                if (effects.valueAt(i) instanceof VibrationEffect.Composed composed) {
                    for (VibrationEffectSegment segment : composed.getSegments()) {
                        if (segment instanceof PrebakedSegment prebaked) {
                            result.add(prebaked);
                        }
                    }
                }
            }
        }
        return result;
    }

    /** Return the original effect that was requested. */
    @NonNull
    CombinedVibration getOriginalEffect() {
        return mOriginalEffect;
    }

    /** Return the effect that should be played by this vibration. */
    public CombinedVibration getEffectToPlay() {
        return mEffectToPlay;
    }

    @Override
    public VibrationSession.DebugInfo getDebugInfo() {
        // Clear the original effect if it's the same as the effect that was played, for simplicity
        CombinedVibration originalEffect =
                Objects.equals(mOriginalEffect, mEffectToPlay) ? null : mOriginalEffect;
        return new Vibration.DebugInfoImpl(getStatus(), callerInfo,
                VibrationStats.StatsInfo.findVibrationType(mEffectToPlay), stats, mEffectToPlay,
                originalEffect, mScaleLevel, mScaleFactor, mAdaptiveScale);
    }

    /** Returns true if this vibration can pipeline with the specified one. */
    public boolean canPipelineWith(HalVibration vib,
            @Nullable SparseArray<VibratorInfo> vibratorInfos, int durationThresholdMs) {
        long effectDuration = vibratorInfos != null
                ? mEffectToPlay.getDuration(vibratorInfos)
                : mEffectToPlay.getDuration();
        if (effectDuration == Long.MAX_VALUE) {
            // Repeating vibrations can't pipeline with following vibrations, because the cancel()
            // call to stop the repetition will cancel a pending vibration too. This can be changed
            // if we have a use-case, requiring changes to how pipelined vibrations are cancelled.
            return false;
        }
        if (effectDuration > 0 && effectDuration < durationThresholdMs) {
            // Duration is known and it's less than the pipeline threshold, so allow it.
            // No need to check UID, as we want to avoid cancelling any short effect and let the
            // vibrator hardware gracefully finish the vibration.
            return true;
        }
        // Check the same app is requesting multiple vibrations with the pipeline flag,
        // independently of the effect durations.
        return callerInfo.uid == vib.callerInfo.uid
                && callerInfo.attrs.isFlagSet(VibrationAttributes.FLAG_PIPELINED_EFFECT)
                && vib.callerInfo.attrs.isFlagSet(VibrationAttributes.FLAG_PIPELINED_EFFECT);
    }
}

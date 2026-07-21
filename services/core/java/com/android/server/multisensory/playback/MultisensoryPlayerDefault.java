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
package com.android.server.multisensory.playback;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Binder;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.multisensory.MultisensoryManager;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.SparseIntArray;

import com.android.server.LocalServices;
import com.android.server.multisensory.MultisensoryServiceScope;
import com.android.server.multisensory.repository.MultisensoryRepository;
import com.android.server.vibrator.VibratorManagerInternal;

/**
 * A default haptic and audio player to be used in the Multisensory Design System.
 *
 * <p>The player is specifically designed to deliver haptics without the need of the VIBRATE
 * permission, and its usage is strictly restricted to the {@link
 * com.android.server.multisensory.MultisensoryService}. Audio playback is handled via a pre-loaded
 * {@link SoundPool}.
 */
@Hide
public final class MultisensoryPlayerDefault {
    private static final String TAG = "MultisensoryPlayerDefault";
    private static final int MAX_SOUND_STREAMS = 1;

    private final int mVibratorId;
    private final VibratorManagerInternal mLocalService;

    private final @NonNull AudioAttributes mAudioAttributes;
    private final SoundPool mSoundPool;
    private final SparseIntArray mTokenSoundIds = new SparseIntArray();
    private int mCurrentSoundId = -1;

    private final Binder mBinderToken = new Binder();

    public MultisensoryPlayerDefault(int vibratorId, @NonNull AudioAttributes audioAttributes) {
        mVibratorId = vibratorId;
        mAudioAttributes = audioAttributes;
        mLocalService = LocalServices.getService(VibratorManagerInternal.class);
        mSoundPool =
                new SoundPool.Builder()
                        .setMaxStreams(MAX_SOUND_STREAMS)
                        .setAudioAttributes(mAudioAttributes)
                        .build();
    }

    /** Pre-load all sound resources defined in the repository into the SoundPool. */
    public void loadAudioResources(@NonNull MultisensoryRepository repository) {
        int[] tokens = MultisensoryManager.getMultisensoryTokens();
        for (int token : tokens) {
            String soundUri = repository.getSoundEffect(token);
            if (soundUri != null) {
                try {
                    int soundId = mSoundPool.load(soundUri, 1);
                    if (soundId != 0) {
                        mTokenSoundIds.put(token, soundId);
                    }
                } catch (Exception e) {
                    Slog.e(TAG, "Failed to load SoundPool resource for token " + token, e);
                }
            }
        }
    }

    /**
     * Vibrates the device given multisensory token without performing permission checks.
     */
    public void playHapticsOnly(
            @MultisensoryManager.Token int tokenConstant,
            @NonNull VibrationEffect effect,
            @NonNull VibrationAttributes attributes) {
        if (mLocalService != null) {
            final long identity = Binder.clearCallingIdentity();
            try {
                String reason = "haptic effect for multisensory token " + tokenConstant;
                mLocalService.vibrateWithoutPermissionCheck(
                        mVibratorId, effect, attributes, reason, mBinderToken);

            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        } else {
            Slog.d(TAG, "Unable to play haptics-only effect for " + tokenConstant);
        }
    }

    /**
     * Vibrates the device and plays audio for a given multisensory token without performing
     * permission checks. This method is not thread safe and should be synchronized by the caller.
     */
    public void play(
            @MultisensoryManager.Token int tokenConstant,
            @NonNull VibrationEffect effect,
            @NonNull VibrationAttributes attributes) {
        if (mLocalService != null) {
            final long identity = Binder.clearCallingIdentity();
            try {
                // Haptics
                String reason = "haptic effect for multisensory token " + tokenConstant;
                mLocalService.vibrateWithoutPermissionCheck(
                        mVibratorId, effect, attributes, reason, mBinderToken);

                // Audio
                int soundId = mTokenSoundIds.get(tokenConstant, -1);
                if (soundId != -1) {
                    mSoundPool.play(
                            soundId,
                            /* leftVolume= */ 1.0f,
                            /* rightVolume= */ 1.0f,
                            /* priority= */ 1,
                            /* loop= */ 0,
                            /* rate= */ 1.0f);
                    mCurrentSoundId = soundId;
                }
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        } else {
            Slog.d(TAG, "Unable to play effect for " + tokenConstant);
        }
    }

    /**
     * Cancel ongoing vibrations with the usage filter from vibration attributes used in the {@link
     * MultisensoryServiceScope}.
     */
    public void cancel() {
        int usageFilter = getMultisensoryVibrationUsageFilter();
        if (mLocalService != null) {
            final long identity = Binder.clearCallingIdentity();
            try {
                mLocalService.cancelVibrateWithoutPermissionCheck(usageFilter, mBinderToken);
                if (mCurrentSoundId != -1) {
                    mSoundPool.stop(mCurrentSoundId);
                }
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        } else {
            Slog.d(TAG, "Unable to cancel vibrations with usage filter" + usageFilter);
        }
    }

    private int getMultisensoryVibrationUsageFilter() {
        int filter = 0;
        for (int usage : MultisensoryServiceScope.sVibrationUsagesAllowed) {
            filter = filter | usage;
        }
        return filter;
    }

    /** Dump player state. */
    public void dump(IndentingPrintWriter ipw) {
        ipw.println("Default Player:");
        ipw.increaseIndent();
        ipw.println("Target Vibrator ID: " + mVibratorId);
        ipw.println("Loaded SoundPool sound count: " + mTokenSoundIds.size());
        ipw.println("Audio attributes for audio playback: " + mAudioAttributes);
        ipw.decreaseIndent();
    }
}

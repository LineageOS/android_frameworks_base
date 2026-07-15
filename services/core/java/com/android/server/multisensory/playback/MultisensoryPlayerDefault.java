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
import android.annotation.Nullable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Binder;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.multisensory.MultisensoryManager;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.SparseArray;

import com.android.server.LocalServices;
import com.android.server.multisensory.MultisensoryServiceScope;
import com.android.server.vibrator.VibratorManagerInternal;

/**
 * A default haptic player to be used in the Multisensory Design System.
 *
 * <p>The player is specifically designed to deliver haptics without the need of the VIBRATE
 * permission, and its usage is strictly restricted to the {@link
 * com.android.server.multisensory.MultisensoryService}.
 */
@Hide
public final class MultisensoryPlayerDefault {
    private static final String TAG = "MultisensoryPlayerDefault";
    private final int mVibratorId;
    private final VibratorManagerInternal mLocalService;

    private final @NonNull AudioAttributes mAudioAttributes;
    private final SparseArray<MediaPlayer> mTokenMediaPlayers = new SparseArray<>();
    private MediaPlayer mCurrentPlayer;

    private final Binder mBinderToken = new Binder();

    public MultisensoryPlayerDefault(int vibratorId, @NonNull AudioAttributes audioAttributes) {
        mVibratorId = vibratorId;
        mAudioAttributes = audioAttributes;
        mLocalService = LocalServices.getService(VibratorManagerInternal.class);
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
            @NonNull VibrationAttributes attributes,
            @Nullable String audioUri) {
        if (mLocalService != null) {
            final long identity = Binder.clearCallingIdentity();
            try {
                // Haptics
                String reason = "haptic effect for multisensory token " + tokenConstant;
                mLocalService.vibrateWithoutPermissionCheck(
                        mVibratorId, effect, attributes, reason, mBinderToken);

                // Audio
                if (audioUri != null) {
                    MediaPlayer player = mTokenMediaPlayers.get(tokenConstant);
                    if (player == null) {
                        try {
                            player = new MediaPlayer();
                            player.setAudioAttributes(mAudioAttributes);
                            player.setDataSource(audioUri);
                            player.prepare();
                            mTokenMediaPlayers.put(tokenConstant, player);
                            if (mCurrentPlayer != null && mCurrentPlayer.isPlaying()) {
                                mCurrentPlayer.pause();
                            }
                            player.seekTo(0);
                            player.start();
                            mCurrentPlayer = player;
                        } catch (Exception e) {
                            Slog.e(
                                    TAG,
                                    "Failed to prepare MediaPlayer for token " + tokenConstant,
                                    e);
                        }
                    } else {
                        if (mCurrentPlayer != null && mCurrentPlayer.isPlaying()) {
                            mCurrentPlayer.pause();
                        }
                        player.seekTo(0);
                        player.start();
                        mCurrentPlayer = player;
                    }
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
                if (mCurrentPlayer != null) {
                    mCurrentPlayer.pause();
                    mCurrentPlayer.seekTo(0);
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
        ipw.println("Prepared MediaPlayer count: " + mTokenMediaPlayers.size());
        ipw.println("Audio attributes for audio playback: " + mAudioAttributes);
        ipw.decreaseIndent();
    }
}

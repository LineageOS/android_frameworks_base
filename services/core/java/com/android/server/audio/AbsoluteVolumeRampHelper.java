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

package com.android.server.audio;

import static com.android.media.audio.Flags.absoluteVolumeRampOnStreamSwitch;

import android.media.AudioDeviceAttributes;
import android.media.AudioSystem;
import android.os.SystemProperties;
import android.util.Pair;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.io.PrintWriter;


/**
 * Manager class to abstract the logic of ramping the absolute volume.
 * We gradually increase the volume (positive slew rate) to avoid audio shocks
 * when suddenly increasing the volume. We immediately decrease the volume (large
 * negative slew rate) to ensure safety and quick responsiveness.
 */
public class AbsoluteVolumeRampHelper {
    private static final String TAG = "AudioSvc.AbsVolRamp";
    private static final boolean DEBUG_VOL = AudioService.DEBUG_VOL;

    @VisibleForTesting
    /*package*/static final int VSS_INDEX_SPACE_MULTIPLIER = 10;
    private static final int DEFAULT_SLEW_RATE = 2 * VSS_INDEX_SPACE_MULTIPLIER; // 2 steps
    private static final int DEFAULT_NEGATIVE_SLEW_RATE = 1000;

    private static final int DEFAULT_RAMP_FREQUENCY_MS = 150;

    private final AudioService mAudioService;
    private final int mPositiveSlewRate;
    private final int mNegativeSlewRate;
    private final int mRampFrequencyMs;


    @GuardedBy("this")
    private AbsoluteVolumeRamp mActiveRamp = null;

    @GuardedBy("this")
    private int mLastSentAbsVolIndex = -1;
    @GuardedBy("this")
    private int mLastSentAbsVolStreamType = AudioSystem.STREAM_DEFAULT;
    @GuardedBy("this")
    private AudioDeviceAttributes mLastAbsVolumeDevice = null;

    public AbsoluteVolumeRampHelper(AudioService audioService) {
        this(audioService,
                SystemProperties.getInt("persist.audio.abs_vol_slew_rate",
                        DEFAULT_SLEW_RATE),
                SystemProperties.getInt("persist.audio.abs_vol_negative_slew_rate",
                        DEFAULT_NEGATIVE_SLEW_RATE),
                SystemProperties.getInt("persist.audio.abs_vol_ramp_frequency_ms",
                        DEFAULT_RAMP_FREQUENCY_MS));
    }

    public AbsoluteVolumeRampHelper(AudioService audioService, int slewRate,
            int negativeSlewRate, int frequencyMs) {
        mAudioService = audioService;
        mPositiveSlewRate = slewRate != 0 ? slewRate : DEFAULT_SLEW_RATE;
        mNegativeSlewRate = negativeSlewRate != 0 ? negativeSlewRate : DEFAULT_NEGATIVE_SLEW_RATE;
        mRampFrequencyMs = frequencyMs != 0 ? frequencyMs : DEFAULT_RAMP_FREQUENCY_MS;
    }

    /**
     * Triggers absolute volume ramp if needed.
     * <p>In case streamType has a different alias, pass the alias for correct absolute volume
     * handling.
     * @return true if ramp was started, false otherwise.
     */
    public boolean triggerRamp(int streamType, AudioDeviceAttributes device, boolean muted) {
        if (DEBUG_VOL) {
            Slog.d(TAG, "triggerRamp: streamType=" + streamType + " device=" + device
                    + " muted=" + muted);
        }
        if (!absoluteVolumeRampOnStreamSwitch()) {
            if (DEBUG_VOL) {
                Slog.d(TAG, "triggerRamp: skipping ramp, flag disabled");
            }
            return false;
        }

        int lastSentAbsVolIndex;
        int lastSentAbsVolStreamType;
        synchronized (this) {
            if (mLastAbsVolumeDevice == null || !mLastAbsVolumeDevice.equals(device)) {
                mLastSentAbsVolIndex = -1;
                mLastAbsVolumeDevice = device;
            }
            lastSentAbsVolIndex = mLastSentAbsVolIndex;
            lastSentAbsVolStreamType = mLastSentAbsVolStreamType;
        }

        if (lastSentAbsVolIndex == -1
                || lastSentAbsVolStreamType == AudioSystem.STREAM_DEFAULT) {
            if (DEBUG_VOL) {
                Slog.d(TAG, "triggerRamp: skipping ramp, no last sent volume");
            }
            return false;
        }

        // Rescale old index to new stream type
        int oldVal = mAudioService.rescaleIndex(lastSentAbsVolIndex,
                lastSentAbsVolStreamType, streamType);
        // Fetch volume index from AudioService outside lock
        int targetVal = getVolumeIndex(streamType, device);

        if (DEBUG_VOL) {
            Slog.d(TAG, "triggerRamp: rescaled from mLastSentAbsVolIndex="
                    + lastSentAbsVolIndex
                    + " from stream type=" + lastSentAbsVolStreamType
                    + " to stream type=" + streamType
                    + " result (oldVal)=" + oldVal
                    + "; targetVal=" + targetVal);
        }

        if (targetVal == oldVal) {
            if (DEBUG_VOL) {
                Slog.d(TAG, "triggerRamp: skipping ramp, targetVal " + targetVal + " == oldVal "
                        + oldVal);
            }
            return false;
        }

        if (DEBUG_VOL) {
            Slog.d(TAG, "Starting absolute volume ramp from " + oldVal + " to "
                        + targetVal + " for stream " + streamType
                        + " on device " + device
                        + " frequency " + mRampFrequencyMs + "ms");
        }
        AbsoluteVolumeRamp rampToRun;
        synchronized (this) {
            cancelRamp();
            mActiveRamp = new AbsoluteVolumeRamp(device, streamType, oldVal,
                    targetVal, muted);
            rampToRun = mActiveRamp;
        }
        rampToRun.run(); // Call run outside lock
        return true;
    }

    /**
     * Intercepts absolute volume commands to update active ramp target if needed.
     * @return true if command was intercepted and is being handled by the ramp.
     */
    public boolean onAbsoluteVolumeCommand(int streamType,
            AudioDeviceAttributes device, int targetIndex) {
        if (!absoluteVolumeRampOnStreamSwitch()) {
            return false;
        }

        AbsoluteVolumeRamp rampToRun = null;

        synchronized (this) {
            if (mActiveRamp == null) {
                return false;
            }

            if (!mActiveRamp.mDevice.equals(device)
                    || mActiveRamp.mStreamType != streamType) {
                if (DEBUG_VOL) {
                    Slog.d(TAG, "onAbsoluteVolumeCommand: device/stream mismatch. "
                            + "ActiveRamp device: " + mActiveRamp.mDevice
                            + ", command device: " + device
                            + "; ActiveRamp stream: " + mActiveRamp.mStreamType
                            + ", command stream: " + streamType
                            + ", device: " + device
                            + ", target: " + targetIndex);
                }
                mAudioService.removeCallbacksOnAudioHandler(mActiveRamp);
                mActiveRamp.updateDeviceStreamAndTarget(device, streamType, targetIndex);
                rampToRun = mActiveRamp;
            } else {
                int currentVal = mActiveRamp.mCurrentVal;
                int oldTarget = mActiveRamp.mTargetVal;
                if (targetIndex != oldTarget) {
                    if (DEBUG_VOL) {
                        Slog.d(TAG, "onAbsoluteVolumeCommand: updating ramp target from "
                                + oldTarget + " to " + targetIndex);
                    }
                    mActiveRamp.updateTarget(targetIndex);
                    if (targetIndex < currentVal) {
                        // Volume down: run immediately to avoid delay
                        mAudioService.removeCallbacksOnAudioHandler(mActiveRamp);
                        rampToRun = mActiveRamp;
                    }
                }
            }
        }

        if (rampToRun != null) {
            rampToRun.run(); // Call run outside lock
        }
        return true;
    }

    private synchronized void cancelRamp() {
        if (mActiveRamp != null) {
            if (DEBUG_VOL) {
                Slog.d(TAG, "cancelRamp: cancelling active ramp");
            }
            mAudioService.removeCallbacksOnAudioHandler(mActiveRamp);
            mActiveRamp = null;
        }
    }

    private synchronized void finishRamp() {
        if (DEBUG_VOL) {
            Slog.d(TAG, "finishRamp: ramp finished");
        }
        mActiveRamp = null;
    }

    /**
     * Updates the last sent volume information.
     */
    public synchronized void updateLastSentVolume(int newIndex, int streamType,
            AudioDeviceAttributes device) {
        if (!absoluteVolumeRampOnStreamSwitch()) {
            return;
        }
        mLastSentAbsVolIndex = newIndex;
        mLastSentAbsVolStreamType = streamType;
        mLastAbsVolumeDevice = device;
    }

    /**
     * Returns the last sent absolute volume index.
     * @return the last sent index, or -1 if none.
     */
    @VisibleForTesting
    public synchronized int getLastSentAbsVolIndex() {
        return mLastSentAbsVolIndex;
    }

    /**
     * Returns whether an absolute volume ramp is currently active.
     * @return true if ramping, false otherwise.
     */
    @VisibleForTesting
    public boolean isRampingAbsVolume() {
        synchronized (this) {
            return mActiveRamp != null;
        }
    }

    private int getVolumeIndex(int streamType, AudioDeviceAttributes device) {
        final Pair<Integer, Boolean> volumePair = mAudioService.getVolumeForDevice(
                streamType, device.getInternalType());
        if (volumePair.second) { // muted
            return mAudioService.getVssForStreamOrDefault(streamType).getMinIndex();
        }
        return volumePair.first;
    }

    /**
     * Dumps the state of the helper.
     * @param pw the writer to print to
     * @param prefix the prefix to prepend to each line
     */
    public void dump(PrintWriter pw, String prefix) {
        pw.println(prefix + "AbsoluteVolumeRampHelperState:");
        pw.println(prefix + "  mPositiveSlewRate: " + mPositiveSlewRate);
        pw.println(prefix + "  mNegativeSlewRate: " + mNegativeSlewRate);
        pw.println(prefix + "  mRampFrequencyMs: " + mRampFrequencyMs);
        synchronized (this) {
            pw.println(prefix + "  mLastSentAbsVolIndex: " + mLastSentAbsVolIndex);
            pw.println(prefix + "  mLastSentAbsVolStreamType: " + mLastSentAbsVolStreamType);
            pw.println(prefix + "  mLastAbsVolumeDevice: " + mLastAbsVolumeDevice);
            boolean isActive = mActiveRamp != null;
            pw.println(prefix + "  Ramp Active: " + isActive);
            if (isActive) {
                mActiveRamp.dump(pw, prefix + "    ");
            }
        }
    }

    private class AbsoluteVolumeRamp implements Runnable {
        private AudioDeviceAttributes mDevice;
        private int mStreamType;
        private final int mStartVal;
        private int mCurrentVal; // multiplied by VSS_INDEX_SPACE_MULTIPLIER
        private int mTargetVal; // multiplied by VSS_INDEX_SPACE_MULTIPLIER
        private final boolean mMuted;

        AbsoluteVolumeRamp(AudioDeviceAttributes device, int streamType,
                int startVal, int targetVal, boolean muted) {
            mDevice = device;
            mStreamType = streamType;
            mStartVal = startVal;
            mCurrentVal = startVal;
            mTargetVal = targetVal;
            mMuted = muted;
        }

        synchronized void updateDeviceStreamAndTarget(AudioDeviceAttributes device,
                int streamType, int newTarget) {
            if (mStreamType != streamType) {
                // Rescale current value to new stream range.
                // Both mCurrentVal and rescaleIndex work in the scaled domain
                // (multiplied by VSS_INDEX_SPACE_MULTIPLIER).
                int rescaledCurrent = mAudioService.rescaleIndex(mCurrentVal,
                        mStreamType, streamType);
                if (DEBUG_VOL) {
                    Slog.d(TAG, "updateDeviceStreamAndTarget: Ramp stream mismatch: "
                            + "rescaling currentVal from " + mCurrentVal + " (stream "
                            + mStreamType + ") to " + rescaledCurrent + " (stream "
                            + streamType + ")");
                }
                mCurrentVal = rescaledCurrent;
                mStreamType = streamType;
            }
            mDevice = device;
            mTargetVal = newTarget;
        }

        synchronized void updateTarget(int newTarget) {
            mTargetVal = newTarget;
        }

        /**
         * Executes another iteration fo the ramp.
         * When calling into AudioService to apply the new volume make sure to release the
         * AbsoluteVolumeRampHelper lock to avoid deadlocks.
         */
        @Override
        public void run() {
            int currentVal;
            AudioDeviceAttributes device;
            int streamType;
            boolean isLastStep = false;
            synchronized (AbsoluteVolumeRampHelper.this) {
                if (mActiveRamp != this) {
                    Slog.w(TAG, "AbsoluteVolumeRamp.run: Active ramp is stale");
                    return;
                }
                int oldVal = mCurrentVal;
                int step = (mTargetVal > mCurrentVal) ? mPositiveSlewRate : -mNegativeSlewRate;
                if (mCurrentVal != mTargetVal) {
                    if (step > 0) {
                        mCurrentVal = Math.min(mCurrentVal + step, mTargetVal);
                    } else {
                        mCurrentVal = Math.max(mCurrentVal + step, mTargetVal);
                    }
                }
                if (mCurrentVal == mTargetVal) {
                    isLastStep = true;
                }
                if (DEBUG_VOL) {
                    Slog.d(TAG, "AbsoluteVolumeRamp.run: old=" + oldVal
                            + " step=" + step + " current=" + mCurrentVal
                            + " target=" + mTargetVal + " isLast=" + isLastStep);
                }
                currentVal = mCurrentVal;
                device = mDevice;
                streamType = mStreamType;
            }

            // Call AudioService outside lock to avoid deadlock
            mAudioService.handleAbsoluteVolume(streamType, streamType, device,
                    currentVal, mMuted, /*flags=*/0, /*hasModifyAudioSettings=*/true,
                    /*isRampStep=*/true);

            synchronized (AbsoluteVolumeRampHelper.this) {
                if (mActiveRamp != this) {
                    Slog.w(TAG, "AbsoluteVolumeRamp.run: Active ramp is stale");
                    return;
                }
                if (!isLastStep) {
                    mAudioService.postDelayedOnAudioHandler(this, mRampFrequencyMs);
                } else {
                    finishRamp();
                }
            }
        }

        synchronized void dump(PrintWriter pw, String prefix) {
            pw.println(prefix + "StreamType: " + mStreamType);
            pw.println(prefix + "Device: " + mDevice);
            pw.println(prefix + "StartVal: " + mStartVal);
            pw.println(prefix + "TargetVal: " + mTargetVal);
            pw.println(prefix + "CurrentVal: " + mCurrentVal);
            pw.println(prefix + "Muted: " + mMuted);
        }
    }
}

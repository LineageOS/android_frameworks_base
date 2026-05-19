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
import android.util.Slog;

import java.util.Arrays;
import java.util.List;

/** Represent a step on a single vibrator that plays a command on {@link HalVibrator}. */
abstract class AbstractVibratorStep extends Step {
    public final HalVibrator vibrator;

    long mVibratorOnResult;
    long mPendingVibratorOffDeadline;
    boolean mVibratorCompleteCallbackReceived;

    /**
     * The original uptime in milliseconds when this step was intended to start.
     *
     * <p>For timeline-anchored vibrations, this corresponds to the fixed anchor point specified in
     * the composition API. Note that if the sequential start time (when the hardware is actually
     * ready) passes this anchor point (i.e. mIntendedStartTime), the vibration is shifted to the
     * next available slot rather than being skipped, as part of a "best-effort" execution strategy.
     *
     * <p>For non-anchored (legacy) vibrations, this is 0.
     */
    protected final long mIntendedStartTime;

    /**
     * @param conductor          The VibrationStepConductor for these steps.
     * @param scheduledStartTime The absolute uptime in milliseconds to schedule this step in the
     *                           {@link VibrationStepConductor}'s priority queue. This usually
     *                           includes a safety wait (pendingVibratorOffDeadline).
     * @param intendedStartTime  The original uptime in milliseconds when this step was intended to
     *                           start, as defined by {@link #mIntendedStartTime}.
     *                           This is used for timeline-anchored vibrations to "revert" back to
     *                           the correct schedule once the hardware is free.
     * @param vibrator           The vibrator that is playing the effect.
     * @param pendingVibratorOffDeadline The safety deadline for the previous vibration command.
     */
    AbstractVibratorStep(VibrationStepConductor conductor, long scheduledStartTime,
            long intendedStartTime, HalVibrator vibrator, long pendingVibratorOffDeadline) {
        super(conductor, scheduledStartTime);
        this.vibrator = vibrator;
        this.mIntendedStartTime = intendedStartTime;
        mPendingVibratorOffDeadline = pendingVibratorOffDeadline;
    }

    public int getVibratorId() {
        return vibrator.getInfo().getId();
    }

    @Override
    public long getVibratorOnDuration() {
        return mVibratorOnResult;
    }

    @Override
    public boolean acceptVibratorCompleteCallback(int vibratorId) {
        if (getVibratorId() != vibratorId) {
            return false;
        }

        // Only activate this step if a timeout was set to wait for the vibration to complete,
        // otherwise we are waiting for the correct time to play the next step.
        long now = conductor.clock.uptimeMillis();
        boolean shouldAcceptCallback = mPendingVibratorOffDeadline > now;

        if (conductor.isTimelineAnchored) {
            // For anchored vibrations, we want to play as close to the intended time as possible,
            // but NEVER before the previous vibration has finished (the callback guarantees this).
            // By updating startTime to Math.max(intendedStartTime, now), we ensure:
            // 1. If it's already past the intended time, we play "now" (best effort).
            // 2. If the callback arrived early, we play at the intended time (precise anchor).
            setStartTime(Math.max(mIntendedStartTime, now));
        }

        // The callback indicates this vibrator has stopped, reset the timeout.
        mPendingVibratorOffDeadline = 0;
        mVibratorCompleteCallbackReceived = true;
        return shouldAcceptCallback;
    }

    @NonNull
    @Override
    public List<Step> cancel() {
        return Arrays.asList(new CompleteEffectVibratorStep(conductor,
                conductor.clock.uptimeMillis(),
                /* cancelled= */ true, vibrator, mPendingVibratorOffDeadline));
    }

    @Override
    public void cancelImmediately() {
        if (mPendingVibratorOffDeadline > conductor.clock.uptimeMillis()) {
            // Vibrator might be running from previous steps, so turn it off while canceling.
            stopVibrating();
        }
    }

    protected long handleVibratorOnResult(long vibratorOnResult) {
        mVibratorOnResult = vibratorOnResult;
        if (VibrationThread.DEBUG) {
            Slog.d(VibrationThread.TAG,
                    "Turned on vibrator " + getVibratorId() + ", result = " + mVibratorOnResult);
        }
        if (mVibratorOnResult > 0) {
            // Vibrator was turned on by this step, with vibratorOnResult as the duration.
            // Set an extra timeout to wait for the vibrator completion callback.
            mPendingVibratorOffDeadline = conductor.clock.uptimeMillis() + mVibratorOnResult
                    + VibrationStepConductor.CALLBACKS_EXTRA_TIMEOUT;
        } else {
            // Vibrator does not support the request or failed to turn on, reset callback deadline.
            mPendingVibratorOffDeadline = 0;
        }
        return mVibratorOnResult;
    }

    protected void stopVibrating() {
        if (conductor.isInSession) {
            if (VibrationThread.DEBUG) {
                Slog.d(VibrationThread.TAG,
                        "Vibration in session, skipping request to turn off vibrator "
                                + getVibratorId());
            }
            return;
        }
        if (VibrationThread.DEBUG) {
            Slog.d(VibrationThread.TAG,
                    "Turning off vibrator " + getVibratorId());
        }
        // Make sure we ignore any pending callback from old vibration commands.
        conductor.nextVibratorCallbackStepId(getVibratorId());
        vibrator.off();
        getVibration().stats.reportVibratorOff();
        mPendingVibratorOffDeadline = 0;
    }

    protected void changeAmplitude(float amplitude) {
        if (VibrationThread.DEBUG) {
            Slog.d(VibrationThread.TAG,
                    "Amplitude changed on vibrator " + getVibratorId() + " to " + amplitude);
        }
        vibrator.setAmplitude(amplitude);
        getVibration().stats.reportSetAmplitude();
    }
}

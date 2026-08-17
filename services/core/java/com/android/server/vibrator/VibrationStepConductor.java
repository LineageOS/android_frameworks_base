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
import android.annotation.Nullable;
import android.annotation.UptimeMillisLong;
import android.os.Build;
import android.os.CombinedVibration;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.vibrator.Flags;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PresetSegment;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.PwleSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.util.IntArray;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseIntArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.vibrator.VibrationSession.Status;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Creates and manages a queue of steps for performing a VibrationEffect, as well as coordinating
 * dispatch of callbacks.
 *
 * <p>In general, methods in this class are intended to be called only by a single instance of
 * VibrationThread. The only thread-safe methods for calling from other threads are the "notify"
 * methods (which should never be used from the VibrationThread thread).
 */
final class VibrationStepConductor {
    private static final boolean DEBUG = VibrationThread.DEBUG;
    private static final String TAG = VibrationThread.TAG;

    /**
     * Extra timeout added to the end of each vibration step to ensure it finishes even when
     * vibrator callbacks are lost.
     */
    static final long CALLBACKS_EXTRA_TIMEOUT = 1_000;
    /** Threshold to prevent the ramp off steps from trying to set extremely low amplitudes. */
    static final float RAMP_OFF_AMPLITUDE_MIN = 1e-3f;
    static final List<Step> EMPTY_STEP_LIST = new ArrayList<>();

    // Used within steps.
    public final VibrationSettings vibrationSettings;
    public final VibrationThread.VibratorManagerHooks vibratorManagerHooks;
    public final boolean isInSession;
    public final VibrationClock clock;
    public final boolean isTimelineAnchored;
    private final boolean mIsContextAwareVibrationFlagEnabled;

    private final DeviceAdapter mDeviceAdapter;
    private final VibrationScaler mVibrationScaler;
    private final VibratorFrameworkStatsLogger mStatsLogger;

    // Not guarded by lock because it's mostly used to read immutable fields by this conductor.
    // This is only modified here at the prepareToStart method which always runs at the vibration
    // thread, to update the adapted effect and report start time.
    private final HalVibration mVibration;
    private final PriorityQueue<Step> mNextSteps = new PriorityQueue<>();
    private final Queue<Step> mPendingOnVibratorCompleteSteps = new LinkedList<>();

    @Nullable
    private final CompletableFuture<Void> mRequestVibrationParamsFuture;

    // Signalling fields.
    // Note that vibrator callback signals may happen inside vibrator HAL calls made by the
    // VibrationThread, or on an external executor, so this lock should not be held for anything
    // other than updating signalling state - particularly not during HAL calls or when invoking
    // other callbacks that may trigger calls into the thread.
    private final Object mLock = new Object();
    @GuardedBy("mLock")
    private final IntArray mSignalVibratorsComplete;
    @GuardedBy("mLock")
    private final SparseIntArray mSignalVibratorStepIds;
    @Nullable
    @GuardedBy("mLock")
    private Vibration.EndInfo mSignalCancel = null;
    @GuardedBy("mLock")
    private boolean mSignalCancelImmediate = false;

    @Nullable
    private Vibration.EndInfo mCancelledVibrationEndInfo = null;
    private boolean mCancelledImmediately = false;  // hard stop
    private int mPendingVibrateSteps;
    private int mSuccessfulVibratorOnSteps;
    private int mFailedVibratorOnSteps;

    VibrationStepConductor(HalVibration vib, boolean isInSession,
            VibrationSettings vibrationSettings, DeviceAdapter deviceAdapter,
            VibrationScaler vibrationScaler, VibratorFrameworkStatsLogger statsLogger,
            CompletableFuture<Void> requestVibrationParamsFuture,
            VibrationThread.VibratorManagerHooks vibratorManagerHooks) {
        this(vib, isInSession, vibrationSettings, deviceAdapter, vibrationScaler, statsLogger,
                requestVibrationParamsFuture, vibratorManagerHooks, new VibrationClock.Default());
    }

    VibrationStepConductor(HalVibration vib, boolean isInSession,
            VibrationSettings vibrationSettings, DeviceAdapter deviceAdapter,
            VibrationScaler vibrationScaler, VibratorFrameworkStatsLogger statsLogger,
            CompletableFuture<Void> requestVibrationParamsFuture,
            VibrationThread.VibratorManagerHooks vibratorManagerHooks, VibrationClock clock) {
        this.mVibration = vib;
        this.isInSession = isInSession;
        this.vibrationSettings = vibrationSettings;
        this.mDeviceAdapter = deviceAdapter;
        this.mVibrationScaler = vibrationScaler;
        this.mStatsLogger = statsLogger;
        this.mRequestVibrationParamsFuture = requestVibrationParamsFuture;
        this.vibratorManagerHooks = vibratorManagerHooks;
        this.clock = clock;
        this.mSignalVibratorsComplete =
                new IntArray(mDeviceAdapter.getAvailableVibratorIds().length);
        this.mSignalVibratorStepIds =
                new SparseIntArray(mDeviceAdapter.getAvailableVibratorIds().length);
        this.isTimelineAnchored =
                Flags.compositionApi() && vib.getEffectToPlay().isTimelineAnchored();
        this.mIsContextAwareVibrationFlagEnabled = Flags.contextAwareVibration();
    }

    /**
     * Returns the start step for a specific vibrator and effect, starting from the vibration
     * beginning.
     */
    @Nullable
    AbstractVibratorStep vibrationStartStep(HalVibrator vibrator, VibrationEffect effect) {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }
        long now = clock.uptimeMillis();
        if (effect instanceof VibrationEffect.VendorEffect vendorEffect) {
            return new PerformVendorEffectVibratorStep(this, now, /* intendedStartTime= */ 0,
                    vibrator, vendorEffect, /* pendingVibratorOffDeadline= */ 0);
        }
        if (effect instanceof VibrationEffect.Composed composed) {
            return nextVibrateStep(now, vibrator, composed, /* segmentIndex= */ 0,
                    /* repeatIteration= */ 0, /* pendingVibratorOffDeadline= */ 0,
                    /* isWaveformAlreadyOn= */ false);
        }
        Slog.wtf(TAG, "Unable to create next step for unexpected effect: " + effect);
        return null;
    }

    @NonNull
    AbstractVibratorStep nextVibrateStep(long scheduledStartTime,
            HalVibrator vibrator, VibrationEffect.Composed effect, int segmentIndex,
            int repeatIteration, long pendingVibratorOffDeadline, boolean isWaveformAlreadyOn) {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }
        int effectSegmentCount = effect.getSegments().size();

        if (segmentIndex >= effectSegmentCount) {
            segmentIndex = effect.getRepeatIndex(); // the repeat index might be -1.
        }

        if (segmentIndex < 0) {
            // No more segments to play, last step is to complete the vibration on this vibrator.
            return new CompleteEffectVibratorStep(this, scheduledStartTime,
                    /* cancelled= */ false, vibrator, pendingVibratorOffDeadline);
        }

        long vibrationStartTime = mVibration.stats.getStartUptimeMillis();
        StepTimeline nextStepTimeline;
        if (isTimelineAnchored) {
            nextStepTimeline = calculateNextStepTimelineToPlay(vibrationStartTime,
                    effect, segmentIndex, repeatIteration, scheduledStartTime);
        } else {
            nextStepTimeline = new StepTimeline(scheduledStartTime, /* intendedStartTime= */ 0);
        }

        // If the vibrator is still ON from a previous waveform segment, and there is a silent
        // gap before the next scheduled segment, we need to explicitly turn off the vibrator
        // during the gap.
        if (isWaveformAlreadyOn && nextStepTimeline.scheduledStartTime > scheduledStartTime) {
            // We pass hasGapAfterWaveform = true to indicate that it should just turn off and
            // wait for the gap duration without consuming the next segment.
            return new TurnOffWaveformVibratorStep(this, scheduledStartTime,
                    scheduledStartTime, vibrator, effect, segmentIndex, repeatIteration,
                    pendingVibratorOffDeadline, /* isWaveformAlreadyOn= */ true,
                    /* hasGapAfterWaveform= */ true);
        }

        VibrationEffectSegment segment = effect.getSegments().get(segmentIndex);
        if (segment instanceof PrebakedSegment) {
            return new PerformPrebakedVibratorStep(this, nextStepTimeline.scheduledStartTime,
                    nextStepTimeline.intendedStartTime, vibrator, effect, segmentIndex,
                    repeatIteration, pendingVibratorOffDeadline);
        }
        if (segment instanceof PrimitiveSegment) {
            return new ComposePrimitivesVibratorStep(this, nextStepTimeline.scheduledStartTime,
                    nextStepTimeline.intendedStartTime, vibrator, effect, segmentIndex,
                    repeatIteration, pendingVibratorOffDeadline);
        }
        if (segment instanceof PresetSegment) {
            return new ComposePresetsVibratorStep(this, nextStepTimeline.scheduledStartTime,
                    nextStepTimeline.intendedStartTime, vibrator, effect, segmentIndex,
                    repeatIteration, pendingVibratorOffDeadline);
        }
        if (segment instanceof PwleSegment) {
            return new ComposePwleV2VibratorStep(this, nextStepTimeline.scheduledStartTime,
                    nextStepTimeline.intendedStartTime, vibrator, effect, segmentIndex,
                    repeatIteration, pendingVibratorOffDeadline);
        }

        if (segment instanceof StepSegment stepSegment) {
            return createStepForStepSegment(nextStepTimeline.scheduledStartTime,
                    nextStepTimeline.intendedStartTime, vibrator, effect, segmentIndex,
                    repeatIteration, pendingVibratorOffDeadline, stepSegment, isWaveformAlreadyOn);
        }

        Slog.w(TAG, "Ignoring unexpected segment type for vibrator " + vibrator.getInfo().getId()
                + ": " + segment);
        return new CompleteEffectVibratorStep(this, nextStepTimeline.scheduledStartTime,
                /* cancelled= */ false, vibrator, pendingVibratorOffDeadline);
    }

    /**
     * Calculates the start time and the next segment to play for timeline-anchored vibrations.
     *
     * <p>This method resolves the absolute timeline based on the vibration's start uptime. It
     * applies a best-effort execution strategy: if a segment is delayed, it shifts it to the next
     * available slot instead of skipping it.
     *
     * @param vibrationStartTime The uptime in milliseconds when the vibration started.
     * @param effect The composed vibration effect being played.
     * @param segmentIndex The index of the next intended segment in the effect, it should be within
     *     the range of [0, effect.getSegments().size()).
     * @param repeatIteration The current iteration of a repeating effect.
     * @param scheduledStartTime The time when the previous vibration segment finished, representing
     *     the earliest possible time the next vibration can start.
     * @return A {@link StepTimeline} containing the resolved scheduled start time and intended
     *     start time.
     */
    private StepTimeline calculateNextStepTimelineToPlay(
            @UptimeMillisLong long vibrationStartTime,
            VibrationEffect.Composed effect,
            int segmentIndex,
            int repeatIteration,
            long scheduledStartTime) {
        if (effect.getSegments().get(segmentIndex).getStartTimeMillis() < 0) {
            // Segment is not anchored, so we play it immediately.
            return new StepTimeline(scheduledStartTime, /* intendedStartTime= */ 0);
        }

        long repeatingDuration = effect.getRepeatingDurationMillis();
        if (effect.getRepeatIndex() >= 0) {
            if (repeatingDuration <= 0) {
                Slog.wtf(TAG, "Repeating anchored effect has non-positive repeating duration: "
                        + repeatingDuration);
                return new StepTimeline(scheduledStartTime, /* intendedStartTime= */ 0);
            }
            if (effect.getSegments().get(effect.getRepeatIndex()).getStartTimeMillis() < 0) {
                Slog.wtf(TAG, "Repeating anchored effect has non-anchored repeat index: "
                        + effect.getRepeatIndex());
                return new StepTimeline(scheduledStartTime, /* intendedStartTime= */ 0);
            }
        }

        VibrationEffectSegment segment = effect.getSegments().get(segmentIndex);
        long relSegmentStartTime = segment.getStartTimeMillis();
        // Calculate the absolute time when this segment is intended to start.
        long intendedStartTime =
                vibrationStartTime + (repeatIteration * repeatingDuration) + relSegmentStartTime;

        // Apply best-effort execution strategy: if the segment is delayed (expected start time
        // is in the past relative to scheduled start time), shift it to the next available
        // slot (scheduledStartTime) instead of skipping it.
        return new StepTimeline(
                Math.max(scheduledStartTime, intendedStartTime),
                intendedStartTime);
    }

    private AbstractVibratorStep createStepForStepSegment(
            long scheduledStartTime, long intendedStartTime,
            HalVibrator vibrator, VibrationEffect.Composed effect, int segmentIndex,
            int repeatIteration, long pendingVibratorOffDeadline, StepSegment stepSegment,
            boolean isWaveformAlreadyOn) {
        if (stepSegment.getAmplitude() == 0) {
            return new TurnOffWaveformVibratorStep(
                    this, scheduledStartTime, intendedStartTime, vibrator,
                    effect, segmentIndex, repeatIteration, pendingVibratorOffDeadline,
                    isWaveformAlreadyOn);
        }
        if (!isWaveformAlreadyOn) {
            // This is the start of a waveform sequence, so turn it ON.
            // Using TurnOnWaveformVibratorStep to initiate all new waveform sequences
            // fixes b/494136806.
            return new TurnOnWaveformVibratorStep(
                    this, scheduledStartTime, intendedStartTime, vibrator,
                    effect, segmentIndex, repeatIteration, pendingVibratorOffDeadline);
        }

        return new SetAmplitudeVibratorStep(this, scheduledStartTime, intendedStartTime, vibrator,
                effect, segmentIndex, repeatIteration, pendingVibratorOffDeadline);
    }

    /**
     * Called when this conductor is going to be started running by the VibrationThread.
     *
     * @return True if the vibration effect can be played, false otherwise.
     */
    public boolean prepareToStart() {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }

        waitForVibrationParamsIfRequired();

        // Scale resolves the default amplitudes from the effect before scaling them.
        mVibration.scaleEffects(mVibrationScaler);

        if (isTimelineAnchored) {
            mVibration.stats.recordOriginalEffectsStats(
                    mVibration.getOriginalEffect(), mDeviceAdapter);
        }

        if (!mVibration.adaptToDevice(mDeviceAdapter)) {
            // Unable to adapt vibration effect for playback. This likely indicates the presence
            // of unsupported segments. The original effect will be ignored.
            return false;
        }

        // Check if the context-aware vibration feature is gated by the feature flag and supported
        // by the physical hardware/HAL manager capabilities.
        boolean isContextAwareVibrationCapabilitySupported =
                vibratorManagerHooks.hasManagerCapability(
                        android.hardware.vibrator.IVibratorManager.CAP_CONTEXT_AWARE_VIBRATION);

        Step startStep = new StartCombinedVibrationStep(this, mVibration.getEffectToPlay());
        if (mIsContextAwareVibrationFlagEnabled && isContextAwareVibrationCapabilitySupported) {
            // Queue the metadata setup step to run BEFORE playing the haptic effect.
            // This synchronous blocking step sets context metadata on the HAL, allowing the haptic
            // engine to apply context-aware tuning to the upcoming playback.
            if (DEBUG) {
                Slog.d(TAG, "Queueing SetVibrationMetadataStep");
            }
            mNextSteps.offer(new SetVibrationMetadataStep(this, clock.uptimeMillis(), startStep));
        } else {
            if (DEBUG) {
                Slog.d(TAG, "Queueing StartCombinedVibrationStep directly");
            }
            mNextSteps.offer(startStep);
        }
        mPendingVibrateSteps++;
        // Vibration will start playing in the Vibrator, following the effect timings and delays.
        // Report current time as the vibration start time, for debugging.
        mVibration.stats.reportStarted();

        return true;
    }

    public HalVibration getVibration() {
        // No thread assertion: immutable
        return mVibration;
    }

    SparseArray<HalVibrator> getAvailableVibrators() {
        // No thread assertion: immutable
        return mDeviceAdapter.getAvailableVibrators();
    }

    /**
     * Returns the list of all vibrator IDs available on the device.
     */
    int[] getAvailableVibratorIds() {
        // No thread assertion: immutable
        return mDeviceAdapter.getAvailableVibratorIds();
    }

    /**
     * Returns the list of target vibrator IDs that are active for routing the specified vibration.
     *
     * <p>For default vibrations, returns the default target vibrators (such as the primary
     * vibrator when primary routing is active). For parallel vibrations, returns all
     * available vibrators.
     */
    int[] getTargetVibratorIds(CombinedVibration vibration) {
        // No thread assertion: immutable
        return mDeviceAdapter.getTargetVibratorIds(vibration);
    }

    public boolean isFinished() {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }
        if (mCancelledImmediately) {
            return true;  // Terminate.
        }

        // No need to check for vibration complete callbacks - if there were any, they would
        // have no steps to notify anyway.
        return mPendingOnVibratorCompleteSteps.isEmpty() && mNextSteps.isEmpty();
    }

    /**
     * Calculate the {@link Vibration.EndInfo} based on the current queue state and the expected
     * number of steps to be played.
     */
    @Nullable
    public Vibration.EndInfo calculateVibrationEndInfo() {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }

        if (mCancelledVibrationEndInfo != null) {
            return mCancelledVibrationEndInfo;
        }
        if (mPendingVibrateSteps > 0) {
            // Vibration still running.
            return null;
        }
        if (mFailedVibratorOnSteps > 0) {
            // Some steps failed to dispatch vibration to the vibrator HAL.
            return new Vibration.EndInfo(Status.IGNORED_ERROR_DISPATCHING);
        }
        if (mSuccessfulVibratorOnSteps > 0) {
            // Some steps played successfully, and there was no failure.
            return new Vibration.EndInfo(Status.FINISHED);
        }
        // No step was successful or failed, nothing played.
        return new Vibration.EndInfo(Status.IGNORED_UNSUPPORTED);
    }

    /**
     * Blocks until the next step is due to run. The wait here may be interrupted by calling
     * one of the "notify" methods.
     *
     * <p>This method returns true if the next step is ready to run now. If the method returns
     * false, then some waiting was done, but may have been interrupted by a wakeUp, and the
     * status and isFinished of the vibration should be re-checked before calling this method again.
     *
     * @return true if the next step can be run now or the vibration is finished, or false if this
     *   method waited and the conductor state may have changed asynchronously, in which case this
     *   method needs to be run again.
     */
    public boolean waitUntilNextStepIsDue() {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }

        processAllNotifySignals();
        if (mCancelledImmediately) {
            // Don't try to run a step for immediate cancel, although there should be none left.
            // Non-immediate cancellation may have cleanup steps, so it continues processing.
            return false;
        }
        if (!mPendingOnVibratorCompleteSteps.isEmpty()) {
            return true;  // Resumed step ready.
        }
        Step nextStep = mNextSteps.peek();
        if (nextStep == null) {
            return true;  // Finished
        }
        if (isInSession) {
            return true;  // Don't wait to play session vibration steps
        }
        long waitMillis = nextStep.calculateWaitTime();
        if (waitMillis <= 0) {
            return true;  // Regular step ready
        }
        synchronized (mLock) {
            // Double check for signals before sleeping, as their notify wouldn't interrupt a fresh
            // wait.
            if (hasPendingNotifySignalLocked()) {
                // Don't run the next step, it will loop back to this method and process them.
                return false;
            }
            try {
                mLock.wait(waitMillis);
            } catch (InterruptedException e) {
            }
            return false;  // Caller needs to check isFinished and maybe wait again.
        }
    }

    @Nullable
    private Step pollNext() {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }

        // Prioritize the steps resumed by a vibrator complete callback, irrespective of their
        // "next run time".
        if (!mPendingOnVibratorCompleteSteps.isEmpty()) {
            return mPendingOnVibratorCompleteSteps.poll();
        }
        return mNextSteps.poll();
    }

    /**
     * Play and remove the step at the top of this queue, and also adds the next steps generated
     * to be played next.
     */
    public void runNextStep() {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }
        // In theory a completion callback could have come in between the wait finishing and
        // this method starting, but that only means the step is due now anyway, so it's reasonable
        // to run it before processing callbacks as the window is tiny.
        Step nextStep = pollNext();
        if (nextStep != null) {
            if (DEBUG) {
                Slog.d(TAG, "Playing vibration id " + getVibration().id
                        + ((nextStep instanceof AbstractVibratorStep)
                        ? " on vibrator " + ((AbstractVibratorStep) nextStep).getVibratorId() : "")
                        + " " + nextStep.getClass().getSimpleName()
                        + (nextStep.isCleanUp() ? " (cleanup)" : ""));
            }

            List<Step> nextSteps = nextStep.play();
            if (nextStep.getVibratorOnDuration() > 0) {
                mSuccessfulVibratorOnSteps++;
            } else if (nextStep.getVibratorOnDuration() < 0) {
                mFailedVibratorOnSteps++;
            }
            if (!nextStep.isCleanUp()) {
                mPendingVibrateSteps--;
            }
            for (int i = 0; i < nextSteps.size(); i++) {
                mPendingVibrateSteps += nextSteps.get(i).isCleanUp() ? 0 : 1;
            }
            mNextSteps.addAll(nextSteps);
        }
    }

    /**
     * Notify the execution that cancellation is requested. This will be acted upon
     * asynchronously in the VibrationThread.
     *
     * <p>Only the first cancel signal will be used to end a cancelled vibration, but subsequent
     * calls with {@code immediate} flag set to true can still force the first cancel signal to
     * take effect urgently.
     *
     * @param immediate indicates whether cancellation should abort urgently and skip cleanup steps.
     */
    public void notifyCancelled(@NonNull Vibration.EndInfo cancelInfo, boolean immediate) {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(false);
        }
        if (DEBUG) {
            Slog.d(TAG, "Vibration cancel requested with signal=" + cancelInfo
                    + ", immediate=" + immediate);
        }
        if ((cancelInfo == null) || !cancelInfo.status.name().startsWith("CANCEL")) {
            Slog.w(TAG, "Vibration cancel requested with bad signal=" + cancelInfo
                    + ", using CANCELLED_UNKNOWN_REASON to ensure cancellation.");
            cancelInfo = new Vibration.EndInfo(Status.CANCELLED_BY_UNKNOWN_REASON);
        }
        synchronized (mLock) {
            if ((immediate && mSignalCancelImmediate) || (mSignalCancel != null)) {
                if (DEBUG) {
                    Slog.d(TAG, "Vibration cancel request ignored as the vibration "
                            + mVibration.id + "is already being cancelled with signal="
                            + mSignalCancel + ", immediate=" + mSignalCancelImmediate);
                }
                return;
            }
            mSignalCancelImmediate |= immediate;
            if (mSignalCancel == null) {
                mSignalCancel = cancelInfo;
            } else {
                if (DEBUG) {
                    Slog.d(TAG, "Vibration cancel request new signal=" + cancelInfo
                            + " ignored as the vibration was already cancelled with signal="
                            + mSignalCancel + ", but immediate flag was updated to "
                            + mSignalCancelImmediate);
                }
            }
            if (mRequestVibrationParamsFuture != null) {
                mRequestVibrationParamsFuture.cancel(/* mayInterruptIfRunning= */true);
            }
            mLock.notify();
        }
    }

    /**
     * Notify the conductor that a vibrator has completed its work.
     *
     * <p>This is a lightweight method intended to be called directly via native callbacks.
     * The state update is recorded for processing on the main execution thread (VibrationThread).
     */
    public void notifyVibratorComplete(int vibratorId, long stepId) {
        // HAL callbacks may be triggered directly within HAL calls, so these notifications
        // could be on the VibrationThread as it calls the HAL, or some other executor later.
        // Therefore no thread assertion is made here.

        if (DEBUG) {
            Slog.d(TAG, "Vibration complete reported by vibrator " + vibratorId);
        }

        synchronized (mLock) {
            if (mSignalVibratorStepIds.get(vibratorId) != stepId) {
                if (DEBUG) {
                    Slog.d(TAG, "Vibrator " + vibratorId + " callback for step=" + stepId
                            + " ignored, current step=" + mSignalVibratorStepIds.get(vibratorId));
                }
                return;
            }
            mSignalVibratorsComplete.add(vibratorId);
            mLock.notify();
        }
    }

    /**
     * Notify that a VibratorManager sync operation has completed.
     *
     * <p>This is a lightweight method intended to be called directly via native callbacks.
     * The state update is recorded for processing on the main execution thread
     * (VibrationThread).
     */
    public void notifySyncedVibrationComplete() {
        // HAL callbacks may be triggered directly within HAL calls, so these notifications
        // could be on the VibrationThread as it calls the HAL, or some other executor later.
        // Therefore no thread assertion is made here.

        if (DEBUG) {
            Slog.d(TAG, "Synced vibration complete reported by vibrator manager");
        }

        synchronized (mLock) {
            for (int vibratorId : mDeviceAdapter.getAvailableVibratorIds()) {
                mSignalVibratorsComplete.add(vibratorId);
            }
            mLock.notify();
        }
    }

    /**
     * Notify that the VibrationThread has completed the vibration effect playback.
     *
     * <p>This is a lightweight method intended to be called by the vibration thread directly. The
     * VibrationThread may still be continuing with cleanup tasks, and should not be given new work
     * until it notifies the manager that it has been released.</p>
     */
    public void notifyVibrationComplete(@NonNull Vibration.EndInfo endInfo) {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }
        if (DEBUG) {
            Slog.d(TAG, "Vibration " + mVibration.id + " finished with " + endInfo);
        }
        mVibration.end(endInfo);
    }

    /** Returns true if a cancellation signal was sent via {@link #notifyCancelled}. */
    public boolean wasNotifiedToCancel() {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(false);
        }
        synchronized (mLock) {
            return mSignalCancel != null;
        }
    }

    /**
     * Blocks until the vibration params future is complete.
     *
     * This should be called by the VibrationThread and may be interrupted by calling
     * `notifyCancelled` from outside it.
     */
    private void waitForVibrationParamsIfRequired() {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }

        if (mRequestVibrationParamsFuture == null) {
            return;
        }

        try {
            mRequestVibrationParamsFuture.get(
                    vibrationSettings.getRequestVibrationParamsTimeoutMs(),
                    TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            if (DEBUG) {
                Slog.d(TAG, "Request for vibration params timed out", e);
            }
            mStatsLogger.logVibrationParamRequestTimeout(mVibration.callerInfo.uid);
        } catch (CancellationException e) {
            if (DEBUG) {
                Slog.d(TAG, "Request for vibration params cancelled, maybe superseded or the"
                        + " vibrator controller service unregistered. Skipping params...", e);
            }
        } catch (Throwable e) {
            Slog.w(TAG, "Failed to retrieve vibration params.", e);
        }
    }

    @GuardedBy("mLock")
    private boolean hasPendingNotifySignalLocked() {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);  // Reads VibrationThread variables as well as signals.
        }
        return (mSignalCancel != null && mCancelledVibrationEndInfo == null)
                || (mSignalCancelImmediate && !mCancelledImmediately)
                || (mSignalVibratorsComplete.size() > 0);
    }

    /**
     * Process any notified cross-thread signals, applying the necessary VibrationThread state
     * changes.
     */
    private void processAllNotifySignals() {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }

        int[] vibratorsToProcess = null;
        Vibration.EndInfo doCancelInfo = null;
        boolean doCancelImmediate = false;
        // Collect signals to process, but don't keep the lock while processing them.
        synchronized (mLock) {
            if (mSignalCancelImmediate) {
                if (mCancelledImmediately) {
                    Slog.wtf(TAG, "Immediate cancellation signal processed twice");
                }
                // This should only happen once.
                doCancelImmediate = true;
                doCancelInfo = mSignalCancel;
            }
            if ((mSignalCancel != null) && (mCancelledVibrationEndInfo == null)) {
                doCancelInfo = mSignalCancel;
            }
            if (!doCancelImmediate && mSignalVibratorsComplete.size() > 0) {
                // Swap out the queue of completions to process.
                vibratorsToProcess = mSignalVibratorsComplete.toArray();  // makes a copy
                mSignalVibratorsComplete.clear();
            }
        }

        // Force cancellation means stop everything and clear all steps, so the execution loop
        // shouldn't come back to this method. To observe explicitly: this drops vibrator
        // completion signals that were collected in this call, but we won't process them
        // anyway as all steps are cancelled.
        if (doCancelImmediate) {
            processCancelImmediately(doCancelInfo);
            return;
        }
        if (doCancelInfo != null) {
            processCancel(doCancelInfo);
        }
        if (vibratorsToProcess != null) {
            processVibratorsComplete(vibratorsToProcess);
        }
    }

    /**
     * Cancel the current queue, replacing all remaining steps with respective clean-up steps.
     *
     * <p>This will remove all steps and replace them with respective results of
     * {@link Step#cancel()}.
     */
    public void processCancel(Vibration.EndInfo cancelInfo) {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }

        mCancelledVibrationEndInfo = cancelInfo;
        // Vibrator callbacks should wait until all steps from the queue are properly cancelled
        // and clean up steps are added back to the queue, so they can handle the callback.
        List<Step> cleanUpSteps = new ArrayList<>();
        Step step;
        while ((step = pollNext()) != null) {
            cleanUpSteps.addAll(step.cancel());
        }
        // All steps generated by Step.cancel() should be clean-up steps.
        mPendingVibrateSteps = 0;
        mNextSteps.addAll(cleanUpSteps);
    }

    /**
     * Cancel the current queue immediately, clearing all remaining steps and skipping clean-up.
     *
     * <p>This will remove and trigger {@link Step#cancelImmediately()} in all steps, in order.
     */
    public void processCancelImmediately(Vibration.EndInfo cancelInfo) {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }

        mCancelledImmediately = true;
        mCancelledVibrationEndInfo = cancelInfo;
        Step step;
        while ((step = pollNext()) != null) {
            step.cancelImmediately();
        }
        mPendingVibrateSteps = 0;
    }

    /**
     * Processes the vibrators that have sent their complete callbacks. A step is found that will
     * accept the completion callback, and this step is brought forward for execution in the next
     * run.
     *
     * <p>This assumes only one of the next steps is waiting on this given vibrator, so the
     * first step found will be resumed by this method, in no particular order.
     */
    private void processVibratorsComplete(@NonNull int[] vibratorsToProcess) {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }

        for (int vibratorId : vibratorsToProcess) {
            Iterator<Step> it = mNextSteps.iterator();
            while (it.hasNext()) {
                Step step = it.next();
                if (step.acceptVibratorCompleteCallback(vibratorId)) {
                    it.remove();
                    if (isTimelineAnchored && step.getStartTime() > clock.uptimeMillis()) {
                        // The step accepted the callback but it's not ready to run yet
                        // because it's part of an anchored vibration and the absolute
                        // scheduled time is still in the future.
                        // Re-add it to the priority queue with its updated startTime
                        // (which was set inside acceptVibratorCompleteCallback).
                        mNextSteps.add(step);
                    } else {
                        mPendingOnVibratorCompleteSteps.offer(step);
                    }
                    break;
                }
            }
        }
    }

    /**
     * Updates and returns the next step id value to be used in vibrator commands.
     *
     * <p>This new step id will be kept by this conductor to filter out old callbacks that might be
     * triggered too late by the HAL, preventing them from affecting the ongoing vibration playback.
     */
    public int nextVibratorCallbackStepId(int vibratorId) {
        if (Build.IS_DEBUGGABLE) {
            expectIsVibrationThread(true);
        }
        synchronized (mLock) {
            int stepId = mSignalVibratorStepIds.get(vibratorId) + 1;
            mSignalVibratorStepIds.put(vibratorId, stepId);
            return stepId;
        }
    }

    @VisibleForTesting
    Object getLock() {
        return mLock;
    }

    /**
     * This check is used for debugging and documentation to indicate the thread that's expected
     * to invoke a given public method on this class. Most methods are only invoked by
     * VibrationThread, which is where all the steps and HAL calls should be made. Other threads
     * should only signal to the execution flow being run by VibrationThread.
     */
    private static void expectIsVibrationThread(boolean isVibrationThread) {
        if ((Thread.currentThread() instanceof VibrationThread) != isVibrationThread) {
            Slog.wtfStack("VibrationStepConductor",
                    "Thread caller assertion failed, expected isVibrationThread="
                            + isVibrationThread);
        }
    }

    /**
     * Data class for timeline state, containing the resolved scheduled and intended start times.
     */
    private static final class StepTimeline {
        final long scheduledStartTime;
        final long intendedStartTime;

        StepTimeline(long scheduledStartTime, long intendedStartTime) {
            this.scheduledStartTime = scheduledStartTime;
            this.intendedStartTime = intendedStartTime;
        }
    }
}

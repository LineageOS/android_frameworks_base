/*
 * Copyright (C) 2016 The Android Open Source Project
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

package com.android.server.devicepolicy;

import static java.util.concurrent.TimeUnit.NANOSECONDS;

import android.app.AlarmManager;
import android.app.AlarmManager.OnAlarmListener;
import android.app.admin.DeviceAdminReceiver;
import android.app.admin.NetworkEvent;
import android.app.admin.flags.Flags;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.util.LongSparseArray;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.Preconditions;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A Handler class for managing network logging on a background thread.
 *
 * <p>All internal state mutations and queries are confined to the handler thread (Looper), ensuring
 * thread-safety without explicit synchronization locks.
 */
final class NetworkLoggingHandler extends Handler {

    private static final String TAG = NetworkLoggingHandler.class.getSimpleName();

    static final String NETWORK_EVENT_KEY = "network_event";

    // If this value changes, update DevicePolicyManager#retrieveNetworkLogs() javadoc
    private static final int MAX_EVENTS_PER_BATCH = 1200;

    /**
     * Maximum number of batches to store in memory. If more batches are generated and the admin
     * doesn't fetch them, we will discard the oldest one.
     */
    private static final int MAX_BATCHES = 5;

    private static final long BATCH_FINALIZATION_TIMEOUT_MS = 90 * 60 * 1000; // 1.5h
    private static final long BATCH_FINALIZATION_TIMEOUT_ALARM_INTERVAL_MS = 30 * 60 * 1000; // 30m

    private static final String NETWORK_LOGGING_TIMEOUT_ALARM_TAG_PREFIX =
            "NetworkLogging.batchTimeout";

    /** Delay after which older batches get discarded after a retrieval. */
    private static final long RETRIEVED_BATCH_DISCARD_DELAY_MS = 5 * 60 * 1000; // 5m

    /** Throttle batch finalization to 10 seconds. */
    private static final long FORCE_FETCH_THROTTLE_NS = TimeUnit.SECONDS.toNanos(10);

    /** Timeout for synchronous handler operations dispatched via runWithScissors. */
    private static final long HANDLER_SYNC_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(5);

    /** Timestamp of the last call to finalise a batch. Used for throttling forced finalization. */
    private long mLastFinalizationNanos = -1;

    /** Do not call into mDpm with locks held */
    private final DevicePolicyManagerService mDpm;

    private final AlarmManager mAlarmManager;

    private long mId;
    private int mTargetUserId;

    private final OnAlarmListener mBatchTimeoutAlarmListener =
            new OnAlarmListener() {
                @Override
                public void onAlarm() {
                    checkHandlerThread();
                    Slog.d(
                            TAG,
                            "Received a batch finalization timeout alarm, finalizing "
                                    + mNetworkEvents.size()
                                    + " pending events.");
                    final Bundle notificationExtras = finalizeBatchAndBuildAdminMessage();
                    if (notificationExtras != null) {
                        notifyDeviceManagementApp(notificationExtras);
                    }
                }
            };

    @VisibleForTesting static final int LOG_NETWORK_EVENT_MSG = 1;

    /** Network events accumulated so far to be finalized into a batch at some point. */
    private ArrayList<NetworkEvent> mNetworkEvents = new ArrayList<>();

    /**
     * Up to {@code MAX_BATCHES} finalized batches of logs ready to be retrieved by the admin.
     * Already retrieved batches are discarded after {@code RETRIEVED_BATCH_DISCARD_DELAY_MS}.
     */
    private final LongSparseArray<ArrayList<NetworkEvent>> mBatches =
            new LongSparseArray<>(MAX_BATCHES);

    private boolean mPaused = false;

    // each full batch is represented by its token, which the DPC has to provide back to retrieve it
    private long mCurrentBatchToken;

    private long mLastRetrievedBatchToken;

    NetworkLoggingHandler(Looper looper, DevicePolicyManagerService dpm, int targetUserId) {
        this(looper, dpm, 0 /* event id */, targetUserId);
    }

    @VisibleForTesting
    NetworkLoggingHandler(
            Looper looper, DevicePolicyManagerService dpm, long id, int targetUserId) {
        super(looper);
        this.mDpm = dpm;
        this.mAlarmManager = mDpm.mInjector.getAlarmManager();
        this.mId = id;
        this.mTargetUserId = targetUserId;
    }

    private void checkHandlerThread() {
        Preconditions.checkState(
                getLooper().isCurrentThread(), "Must be called on the handler thread");
    }

    @Override
    public void handleMessage(Message msg) {
        checkHandlerThread();
        switch (msg.what) {
            case LOG_NETWORK_EVENT_MSG: {
                final NetworkEvent networkEvent =
                        msg.getData()
                                .getParcelable(
                                        NETWORK_EVENT_KEY,
                                        android.app.admin.NetworkEvent.class);
                if (networkEvent != null) {
                    mNetworkEvents.add(networkEvent);
                    if (mNetworkEvents.size() >= MAX_EVENTS_PER_BATCH) {
                        final Bundle notificationExtras = finalizeBatchAndBuildAdminMessage();
                        if (notificationExtras != null) {
                            notifyDeviceManagementApp(notificationExtras);
                        }
                    }
                }
                break;
            }
            default: {
                Slog.d(TAG, "NetworkLoggingHandler received an unknown message: " + msg.what);
                break;
            }
        }
    }

    void scheduleBatchFinalization() {
        post(this::scheduleBatchFinalizationOnHandlerThread);
    }

    private void scheduleBatchFinalizationOnHandlerThread() {
        checkHandlerThread();
        final long when = SystemClock.elapsedRealtime() + BATCH_FINALIZATION_TIMEOUT_MS;
        // We use alarm manager and not just postDelayed here to ensure the batch gets finalized
        // even if the device goes to sleep.
        String alarmTag =
                Flags.multiUserManagementReporting()
                        ? NETWORK_LOGGING_TIMEOUT_ALARM_TAG_PREFIX + "_" + mTargetUserId
                        : NETWORK_LOGGING_TIMEOUT_ALARM_TAG_PREFIX; // Reuse prefix for old flow.
        mAlarmManager.setWindow(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                when,
                BATCH_FINALIZATION_TIMEOUT_ALARM_INTERVAL_MS,
                alarmTag,
                mBatchTimeoutAlarmListener,
                this);
        Slog.d(
                TAG,
                "Scheduled a new batch finalization alarm "
                        + BATCH_FINALIZATION_TIMEOUT_MS
                        + "ms from now for "
                        + mTargetUserId);
    }

    /**
     * Forces batch finalisation. Throttled to 10 seconds per batch finalisation.
     *
     * @return the number of milliseconds to wait until batch finalisation can be forced.
     */
    long forceBatchFinalization() {
        final AtomicLong waitMillis = new AtomicLong();
        final AtomicReference<Bundle> notificationExtras = new AtomicReference<>();
        final boolean success =
                runWithScissors(
                        () -> {
                            waitMillis.set(
                                    forceBatchFinalizationOnHandlerThread(notificationExtras));
                        },
                        HANDLER_SYNC_TIMEOUT_MS);
        if (!success) {
            Slog.w(TAG, "Timed out waiting for handler thread to force batch finalization.");
        }
        if (notificationExtras.get() != null) {
            post(() -> notifyDeviceManagementApp(notificationExtras.get()));
        }
        return waitMillis.get();
    }

    private long forceBatchFinalizationOnHandlerThread(
            AtomicReference<Bundle> notificationExtrasOut) {
        checkHandlerThread();
        final long toWaitNanos =
                mLastFinalizationNanos + FORCE_FETCH_THROTTLE_NS - System.nanoTime();
        if (toWaitNanos > 0) {
            return NANOSECONDS.toMillis(toWaitNanos) + 1; // Round up.
        }
        notificationExtrasOut.set(finalizeBatchAndBuildAdminMessage());
        return 0;
    }

    void pause() {
        post(this::pauseOnHandlerThread);
    }

    private void pauseOnHandlerThread() {
        checkHandlerThread();
        Slog.d(TAG, "Paused network logging");
        mPaused = true;
    }

    void resume() {
        post(this::resumeOnHandlerThread);
    }

    private void resumeOnHandlerThread() {
        checkHandlerThread();
        if (!mPaused) {
            Slog.d(TAG, "Attempted to resume network logging, but logging is not paused.");
            return;
        }

        Slog.d(
                TAG,
                "Resumed network logging. Current batch="
                        + mCurrentBatchToken
                        + ", LastRetrievedBatch="
                        + mLastRetrievedBatchToken);
        mPaused = false;

        // If there is a batch ready that the device management app hasn't been
        // notified about, do it now.
        if (mBatches.size() > 0 && mLastRetrievedBatchToken != mCurrentBatchToken) {
            scheduleBatchFinalizationOnHandlerThread();
            final Bundle notificationExtras = buildAdminMessage();
            if (notificationExtras != null) {
                notifyDeviceManagementApp(notificationExtras);
            }
        }
    }

    void discardLogs() {
        post(this::discardLogsOnHandlerThread);
    }

    private void discardLogsOnHandlerThread() {
        checkHandlerThread();
        mBatches.clear();
        mNetworkEvents.clear();
        Slog.d(TAG, "Discarded all network logs");
    }

    void stop() {
        post(this::stopOnHandlerThread);
    }

    private void stopOnHandlerThread() {
        checkHandlerThread();
        mAlarmManager.cancel(mBatchTimeoutAlarmListener);
        Slog.d(TAG, "Stopped network logging handler and canceled alarm");
    }

    /**
     * @return extras if a message should be sent to the device management app
     */
    private Bundle finalizeBatchAndBuildAdminMessage() {
        checkHandlerThread();
        mLastFinalizationNanos = System.nanoTime();
        Bundle notificationExtras = null;
        if (mNetworkEvents.size() > 0) {
            // Assign ids to the events.
            for (NetworkEvent event : mNetworkEvents) {
                event.setId(mId);
                if (mId == Long.MAX_VALUE) {
                    Slog.i(TAG, "Reached maximum id value; wrapping around ." + mCurrentBatchToken);
                    mId = 0;
                } else {
                    mId++;
                }
            }
            // Finalize the batch and start a new one from scratch.
            if (mBatches.size() >= MAX_BATCHES) {
                // Remove the oldest batch if we hit the limit.
                mBatches.removeAt(0);
            }
            mCurrentBatchToken++;
            mBatches.append(mCurrentBatchToken, mNetworkEvents);
            mNetworkEvents = new ArrayList<>();
            if (!mPaused) {
                notificationExtras = buildAdminMessage();
            }
        } else {
            // Don't notify the admin, since there are no events; DPC can still retrieve
            // the last full batch if not paused.
            Slog.d(
                    TAG,
                    "Was about to finalize the batch, but there were no events to send to"
                            + " the DPC, the batchToken of last available batch: "
                            + mCurrentBatchToken);
        }
        // Regardless of whether the batch was non-empty schedule a new finalization after timeout.
        scheduleBatchFinalizationOnHandlerThread();
        return notificationExtras;
    }

    /**
     * Build extras notification to the device management app. Should only be called when there is a
     * batch available.
     */
    private Bundle buildAdminMessage() {
        checkHandlerThread();
        final Bundle extras = new Bundle();
        final int lastBatchSize = mBatches.valueAt(mBatches.size() - 1).size();
        extras.putLong(DeviceAdminReceiver.EXTRA_NETWORK_LOGS_TOKEN, mCurrentBatchToken);
        extras.putInt(DeviceAdminReceiver.EXTRA_NETWORK_LOGS_COUNT, lastBatchSize);
        return extras;
    }

    /** Sends a notification to the device management app. */
    private void notifyDeviceManagementApp(Bundle extras) {
        checkHandlerThread();
        Slog.d(
                TAG,
                "Sending network logging batch broadcast to device management app, "
                        + "batchToken: "
                        + extras.getLong(DeviceAdminReceiver.EXTRA_NETWORK_LOGS_TOKEN, -1)
                        + " for userId: "
                        + mTargetUserId);
        mDpm.sendDeviceManagementAppCommand(
                DeviceAdminReceiver.ACTION_NETWORK_LOGS_AVAILABLE, extras, mTargetUserId);
    }

    List<NetworkEvent> retrieveFullLogBatch(final long batchToken) {
        final AtomicReference<List<NetworkEvent>> result = new AtomicReference<>();
        runWithScissors(
                () -> {
                    result.set(getBatchOnHandlerThread(batchToken));
                },
                HANDLER_SYNC_TIMEOUT_MS);
        if (result.get() == null) {
            Slog.w(TAG, "Failed to retrieve full log batch for token " + batchToken);
            return null;
        }
        post(() -> markBatchAsRetrieved(batchToken));
        return result.get();
    }

    private List<NetworkEvent> getBatchOnHandlerThread(final long batchToken) {
        checkHandlerThread();
        final int index = mBatches.indexOfKey(batchToken);
        if (index < 0) {
            Slog.w(
                    TAG,
                    "Failed to retrieve batch for token "
                            + batchToken
                            + ": batch not found or already discarded.");
            return null;
        }
        return mBatches.valueAt(index);
    }

    private void markBatchAsRetrieved(final long batchToken) {
        checkHandlerThread();
        mLastRetrievedBatchToken = batchToken;
        // Schedule this and older batches to be discarded after a delay to lessen memory load
        // without interfering with the admin's ability to collect logs out-of-order.
        // It isn't critical and we allow it to be delayed further if the phone sleeps, so we
        // don't use the alarm manager here.
        postDelayed(
                () -> discardRetrievedBatchesOnHandlerThread(batchToken),
                RETRIEVED_BATCH_DISCARD_DELAY_MS);
    }

    private void discardRetrievedBatchesOnHandlerThread(final long batchToken) {
        checkHandlerThread();
        while (mBatches.size() > 0 && mBatches.keyAt(0) <= batchToken) {
            mBatches.removeAt(0);
        }
    }
}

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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.AlarmManager;
import android.app.AlarmManager.OnAlarmListener;
import android.app.admin.DeviceAdminReceiver;
import android.app.admin.INetworkLogEventsCallback;
import android.app.admin.NetworkEvent;
import android.app.admin.flags.Flags;
import android.content.pm.ParceledListSlice;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.LongSparseArray;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.Preconditions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A Handler class for managing network logging on a background thread.
 *
 * <p>Operates in two distinct modes based on whether streaming observers are registered:
 *
 * <ul>
 *   <li><b>Legacy Batching Mode:</b> Default mode when no streaming callbacks are registered.
 *       Events are accumulated into full batches of {@link #MAX_EVENTS_PER_BATCH} (or finalized on
 *       timeout) and delivered via {@link DeviceAdminReceiver#ACTION_NETWORK_LOGS_AVAILABLE}
 *       broadcast.
 *   <li><b>Streaming Mode:</b> Active when one or more {@link INetworkLogEventsCallback}s are
 *       registered. Events are accumulated into a mini-batch and dispatched to callbacks every 1
 *       minute via {@link #MSG_DISPATCH_STREAMING_EVENTS}. Legacy batch availability broadcasts are
 *       suppressed.
 * </ul>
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

    /**
     * Do not call into mDpm synchronously from inside a runWithScissors block or with locks held to
     * avoid deadlocks.
     */
    private final DevicePolicyManagerService mDpm;

    private final AlarmManager mAlarmManager;

    private long mId;
    private int mTargetUserId;

    @VisibleForTesting static final int LOG_NETWORK_EVENT_MSG = 1;
    @VisibleForTesting static final int MSG_DISPATCH_STREAMING_EVENTS = 2;

    private static final long STREAMING_DISPATCH_INTERVAL_MS = TimeUnit.MINUTES.toMillis(1);

    private final SparseArray<INetworkLogEventsCallback> mNetworkLogEventsCallbacks =
            new SparseArray<>();

    private boolean mPaused = false;

    private ModeHandler mCurrentModeHandler = new BatchMessageHandler();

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

    /**
     * Interface defining the operations supported by the active network logging mode handler (e.g.
     * {@link BatchMessageHandler} or {@link StreamingMessageHandler}).
     */
    private interface ModeHandler {
        /** Adds a network event to the active buffer. */
        void addEvent(NetworkEvent event);

        /** Pauses event logging timers or operations for the active mode. */
        void pause();

        /** Resumes event logging operations. */
        void resume();

        /** Discards pending events in the active mode buffer. */
        void discardLogs();

        /** Stops timers or alarms associated with the active mode. */
        void stop();

        /** Retrieves pending events to be handed over during mode transitions. */
        @NonNull
        List<NetworkEvent> getPendingEvents();
    }

    /**
     * Sets or clears the streaming callback for the specified UID.
     *
     * <p>The presence of registered callbacks determines whether the handler operates in Streaming
     * Mode (when {@code mNetworkLogEventsCallbacks.size() > 0}) or Legacy Batching Mode (when
     * empty).
     *
     * @param uid The UID of the caller.
     * @param callback The callback to receive network events, or {@code null} to remove the
     *     callback for the specified UID.
     */
    void setNetworkLogEventsCallback(int uid, @Nullable INetworkLogEventsCallback callback) {
        post(
                () -> {
                    storeOrRemoveCallback(uid, callback);
                    maybeSwitchStreamingMode();
                });
    }

    private void storeOrRemoveCallback(int uid, @Nullable INetworkLogEventsCallback callback) {
        checkHandlerThread();
        if (callback == null) {
            mNetworkLogEventsCallbacks.remove(uid);
            Slog.d(TAG, "Cleared network log callback for UID " + uid);
        } else {
            mNetworkLogEventsCallbacks.put(uid, callback);
            Slog.d(TAG, "Set network log callback for UID " + uid);
        }
    }

    private boolean isStreamingModeEnabled() {
        checkHandlerThread();
        return mNetworkLogEventsCallbacks.size() > 0;
    }

    private void maybeSwitchStreamingMode() {
        checkHandlerThread();
        final boolean hasCallbacks = isStreamingModeEnabled();
        if (hasCallbacks && (mCurrentModeHandler instanceof BatchMessageHandler)) {
            // First callback registered -> switch from batch mode to streaming mode
            List<NetworkEvent> pending = mCurrentModeHandler.getPendingEvents();
            mCurrentModeHandler.stop();
            mCurrentModeHandler = new StreamingMessageHandler(pending);
        } else if (!hasCallbacks && (mCurrentModeHandler instanceof StreamingMessageHandler)) {
            // Last callback removed -> switch from streaming mode to batch mode
            List<NetworkEvent> pending = mCurrentModeHandler.getPendingEvents();
            mCurrentModeHandler.stop();
            BatchMessageHandler batchHandler = new BatchMessageHandler(pending);
            mCurrentModeHandler = batchHandler;
            batchHandler.checkBatchFull();
        }
    }

    private void addNetworkEvent(NetworkEvent networkEvent) {
        checkHandlerThread();
        mCurrentModeHandler.addEvent(networkEvent);
    }

    @Override
    public void handleMessage(Message msg) {
        checkHandlerThread();
        switch (msg.what) {
            case LOG_NETWORK_EVENT_MSG:
                final NetworkEvent networkEvent =
                        msg.getData()
                                .getParcelable(
                                        NETWORK_EVENT_KEY, android.app.admin.NetworkEvent.class);
                if (networkEvent != null) {
                    addNetworkEvent(networkEvent);
                }
                break;
            case MSG_DISPATCH_STREAMING_EVENTS:
                if (mCurrentModeHandler instanceof StreamingMessageHandler streamingHandler) {
                    streamingHandler.dispatchMiniBatch();
                }
                break;
            default:
                Slog.d(TAG, "NetworkLoggingHandler received an unknown message: " + msg.what);
                break;
        }
    }

    /**
     * Forces batch finalisation. Throttled to 10 seconds per batch finalisation.
     *
     * @return the number of milliseconds to wait until batch finalisation can be forced.
     */
    long forceBatchFinalization() {
        final AtomicLong waitMillis = new AtomicLong();
        final boolean success =
                runWithScissors(
                        () -> {
                            if (mCurrentModeHandler instanceof BatchMessageHandler batchHandler) {
                                waitMillis.set(batchHandler.forceBatchFinalization());
                            }
                        },
                        HANDLER_SYNC_TIMEOUT_MS);
        if (!success) {
            Slog.w(TAG, "Timed out waiting for handler thread to force batch finalization.");
        }
        return waitMillis.get();
    }

    void scheduleBatchFinalization() {
        post(
                () -> {
                    if (mCurrentModeHandler instanceof BatchMessageHandler batchHandler) {
                        batchHandler.scheduleBatchFinalization();
                    }
                });
    }

    void pause() {
        post(
                () -> {
                    Slog.d(TAG, "Paused network logging");
                    mPaused = true;
                    mCurrentModeHandler.pause();
                });
    }

    void resume() {
        post(
                () -> {
                    if (!mPaused) {
                        Slog.d(
                                TAG,
                                "Attempted to resume network logging, but logging is not paused.");
                        return;
                    }
                    Slog.d(TAG, "Resumed network logging.");
                    mPaused = false;
                    mCurrentModeHandler.resume();
                });
    }

    void discardLogs() {
        post(
                () -> {
                    mCurrentModeHandler.discardLogs();
                    Slog.d(TAG, "Discarded all network logs");
                });
    }

    void stop() {
        post(
                () -> {
                    mCurrentModeHandler.stop();
                    Slog.d(TAG, "Stopped network logging handler and canceled alarm");
                });
    }

    private void assignIds(List<NetworkEvent> events) {
        checkHandlerThread();
        for (NetworkEvent event : events) {
            event.setId(mId);
            if (mId == Long.MAX_VALUE) {
                Slog.i(TAG, "Reached maximum id value; wrapping around.");
                mId = 0;
            } else {
                mId++;
            }
        }
    }

    /**
     * Sends a broadcast to the device management app notifying that a batch of network logs is
     * available.
     *
     * <p>Always dispatched asynchronously via {@link #post} to avoid calling into {@link #mDpm}
     * while holding locks or from within a synchronous {@link #runWithScissors} block.
     */
    private void notifyDeviceManagementApp(Bundle extras) {
        post(
                () -> {
                    Slog.d(
                            TAG,
                            "Sending network logging batch broadcast to device management app, "
                                    + "batchToken: "
                                    + extras.getLong(
                                            DeviceAdminReceiver.EXTRA_NETWORK_LOGS_TOKEN, -1)
                                    + " for userId: "
                                    + mTargetUserId);
                    mDpm.sendDeviceManagementAppCommand(
                            DeviceAdminReceiver.ACTION_NETWORK_LOGS_AVAILABLE,
                            extras,
                            mTargetUserId);
                });
    }

    List<NetworkEvent> retrieveFullLogBatch(final long batchToken) {
        final AtomicReference<List<NetworkEvent>> result = new AtomicReference<>();
        final boolean success =
                runWithScissors(
                        () -> {
                            if (mCurrentModeHandler instanceof BatchMessageHandler batchHandler) {
                                result.set(batchHandler.getBatch(batchToken));
                            }
                        },
                        HANDLER_SYNC_TIMEOUT_MS);
        if (!success || result.get() == null) {
            Slog.w(TAG, "Failed to retrieve full log batch for token " + batchToken);
            return null;
        }
        post(
                () -> {
                    if (mCurrentModeHandler instanceof BatchMessageHandler batchHandler) {
                        batchHandler.markBatchAsRetrieved(batchToken);
                    }
                });
        return result.get();
    }

    /** Helper class managing the state and operations for Legacy Batching Mode. */
    private final class BatchMessageHandler implements ModeHandler {
        private ArrayList<NetworkEvent> mNetworkEvents;
        private final LongSparseArray<ArrayList<NetworkEvent>> mBatches =
                new LongSparseArray<>(MAX_BATCHES);
        private long mCurrentBatchToken;
        private long mLastRetrievedBatchToken;
        private long mLastFinalizationNanos = -1;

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
                        if (mCurrentModeHandler == BatchMessageHandler.this) {
                            finalizeBatchAndNotify();
                        }
                    }
                };

        BatchMessageHandler() {
            this(new ArrayList<>());
        }

        BatchMessageHandler(List<NetworkEvent> initialEvents) {
            mNetworkEvents = new ArrayList<>(initialEvents);
        }

        @Override
        public void addEvent(NetworkEvent event) {
            checkHandlerThread();
            mNetworkEvents.add(event);
            checkBatchFull();
        }

        void checkBatchFull() {
            checkHandlerThread();
            if (mNetworkEvents.size() >= MAX_EVENTS_PER_BATCH) {
                finalizeBatchAndNotify();
            }
        }

        void scheduleBatchFinalization() {
            checkHandlerThread();
            final long when = SystemClock.elapsedRealtime() + BATCH_FINALIZATION_TIMEOUT_MS;
            String alarmTag =
                    Flags.multiUserManagementReporting()
                            ? NETWORK_LOGGING_TIMEOUT_ALARM_TAG_PREFIX + "_" + mTargetUserId
                            : NETWORK_LOGGING_TIMEOUT_ALARM_TAG_PREFIX;
            mAlarmManager.setWindow(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    when,
                    BATCH_FINALIZATION_TIMEOUT_ALARM_INTERVAL_MS,
                    alarmTag,
                    mBatchTimeoutAlarmListener,
                    NetworkLoggingHandler.this);
            Slog.d(
                    TAG,
                    "Scheduled a new batch finalization alarm "
                            + BATCH_FINALIZATION_TIMEOUT_MS
                            + "ms from now for "
                            + mTargetUserId);
        }

        long forceBatchFinalization() {
            checkHandlerThread();
            final long toWaitNanos =
                    mLastFinalizationNanos + FORCE_FETCH_THROTTLE_NS - System.nanoTime();
            if (toWaitNanos > 0) {
                return NANOSECONDS.toMillis(toWaitNanos) + 1; // Round up.
            }
            finalizeBatchAndNotify();
            return 0;
        }

        @Override
        public void pause() {
            checkHandlerThread();
            // When paused, we continue collecting events into batches, but notification broadcasts
            // are suppressed until resume() is called.
        }

        @Override
        public void resume() {
            checkHandlerThread();
            if (mBatches.size() > 0 && mLastRetrievedBatchToken != mCurrentBatchToken) {
                scheduleBatchFinalization();
                notifyDeviceManagementApp(buildAdminMessage());
            }
        }

        @Override
        public void discardLogs() {
            checkHandlerThread();
            mBatches.clear();
            mNetworkEvents.clear();
        }

        @Override
        public void stop() {
            checkHandlerThread();
            mAlarmManager.cancel(mBatchTimeoutAlarmListener);
        }

        @Override
        public List<NetworkEvent> getPendingEvents() {
            checkHandlerThread();
            return new ArrayList<>(mNetworkEvents);
        }

        Bundle finalizeBatch() {
            checkHandlerThread();
            mLastFinalizationNanos = System.nanoTime();
            Bundle adminMessage = null;
            if (mNetworkEvents.size() > 0) {
                assignIds(mNetworkEvents);
                if (mBatches.size() >= MAX_BATCHES) {
                    mBatches.removeAt(0);
                }
                mCurrentBatchToken++;
                mBatches.append(mCurrentBatchToken, mNetworkEvents);
                mNetworkEvents = new ArrayList<>();
                if (!mPaused) {
                    adminMessage = buildAdminMessage();
                }
            } else {
                Slog.d(
                        TAG,
                        "Was about to finalize the batch, but there were no events to send to"
                                + " the DPC, the batchToken of last available batch: "
                                + mCurrentBatchToken);
            }
            scheduleBatchFinalization();
            return adminMessage;
        }

        void finalizeBatchAndNotify() {
            checkHandlerThread();
            Bundle adminMessage = finalizeBatch();
            if (adminMessage != null) {
                notifyDeviceManagementApp(adminMessage);
            }
        }

        private Bundle buildAdminMessage() {
            checkHandlerThread();
            final Bundle extras = new Bundle();
            final int lastBatchSize = mBatches.valueAt(mBatches.size() - 1).size();
            extras.putLong(DeviceAdminReceiver.EXTRA_NETWORK_LOGS_TOKEN, mCurrentBatchToken);
            extras.putInt(DeviceAdminReceiver.EXTRA_NETWORK_LOGS_COUNT, lastBatchSize);
            return extras;
        }

        List<NetworkEvent> getBatch(final long batchToken) {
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

        void markBatchAsRetrieved(final long batchToken) {
            checkHandlerThread();
            mLastRetrievedBatchToken = batchToken;
            // Schedule this and older batches to be discarded after a delay to lessen memory load
            // without interfering with the admin's ability to collect logs out-of-order.
            // It isn't critical and we allow it to be delayed further if the phone sleeps, so we
            // don't use the alarm manager here.
            postDelayed(
                    () -> discardRetrievedBatches(batchToken), RETRIEVED_BATCH_DISCARD_DELAY_MS);
        }

        private void discardRetrievedBatches(final long batchToken) {
            checkHandlerThread();
            if (mCurrentModeHandler == BatchMessageHandler.this) {
                while (mBatches.size() > 0 && mBatches.keyAt(0) <= batchToken) {
                    mBatches.removeAt(0);
                }
            }
        }
    }

    /** Helper class managing the state and operations for Streaming Mode. */
    private final class StreamingMessageHandler implements ModeHandler {
        private final ArrayList<NetworkEvent> mUnsentEvents;

        StreamingMessageHandler() {
            this(new ArrayList<>());
        }

        StreamingMessageHandler(List<NetworkEvent> initialEvents) {
            mUnsentEvents = new ArrayList<>(initialEvents);
            scheduleStreamingTimer();
        }

        @Override
        public void addEvent(NetworkEvent event) {
            checkHandlerThread();
            mUnsentEvents.add(event);
        }

        void scheduleStreamingTimer() {
            checkHandlerThread();
            if (!mPaused && !hasMessages(MSG_DISPATCH_STREAMING_EVENTS)) {
                sendEmptyMessageDelayed(
                        MSG_DISPATCH_STREAMING_EVENTS, STREAMING_DISPATCH_INTERVAL_MS);
                Slog.d(TAG, "Scheduled 1-minute timer for network log streaming");
            }
        }

        void cancelStreamingTimer() {
            checkHandlerThread();
            removeMessages(MSG_DISPATCH_STREAMING_EVENTS);
        }

        @Override
        public void pause() {
            checkHandlerThread();
            cancelStreamingTimer();
        }

        @Override
        public void resume() {
            checkHandlerThread();
            scheduleStreamingTimer();
        }

        @Override
        public void discardLogs() {
            checkHandlerThread();
            mUnsentEvents.clear();
        }

        @Override
        public void stop() {
            checkHandlerThread();
            cancelStreamingTimer();
        }

        @Override
        public List<NetworkEvent> getPendingEvents() {
            checkHandlerThread();
            return new ArrayList<>(mUnsentEvents);
        }

        void dispatchMiniBatch() {
            checkHandlerThread();
            if (!mUnsentEvents.isEmpty()) {
                ParceledListSlice<NetworkEvent> slice = createNetworkEvents(mUnsentEvents);
                mUnsentEvents.clear();
                invokeAllCallbacks(slice);
            }
            scheduleStreamingTimer();
        }

        private ParceledListSlice<NetworkEvent> createNetworkEvents(List<NetworkEvent> events) {
            checkHandlerThread();
            events.sort(Comparator.comparingLong(NetworkEvent::getTimestamp));
            assignIds(events);
            return new ParceledListSlice<>(new ArrayList<>(events));
        }

        private void invokeAllCallbacks(ParceledListSlice<NetworkEvent> slice) {
            checkHandlerThread();
            for (int i = mNetworkLogEventsCallbacks.size() - 1; i >= 0; i--) {
                int uid = mNetworkLogEventsCallbacks.keyAt(i);
                INetworkLogEventsCallback cb = mNetworkLogEventsCallbacks.valueAt(i);
                try {
                    cb.onNewNetworkLogEvents(slice);
                } catch (RemoteException e) {
                    Slog.e(
                            TAG,
                            "Failed to invoke network log callback for UID "
                                    + uid
                                    + ", removing callback",
                            e);
                    mNetworkLogEventsCallbacks.removeAt(i);
                }
            }
        }
    }
}

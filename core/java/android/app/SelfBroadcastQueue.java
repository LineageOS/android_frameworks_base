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

package android.app;

import android.annotation.Hide;
import android.annotation.MainThread;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.ReceiverFinishController;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.Trace;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.ArrayUtils;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Manages client-side execution of self-broadcasts.
 *
 * <p><strong>Thread Safety:</strong> All state mutations, queue processing, and receiver
 * dispatches are strictly confined to the main thread Looper (via {@link #mHandler}). This
 * eliminates the need for internal synchronization (except for the singleton instance lock)
 * and guarantees race-free execution.
 */
@Hide
public final class SelfBroadcastQueue {
    private static final String TAG = "SelfBroadcastQueue";
    private static final boolean DEBUG = ActivityThread.DEBUG_BROADCAST;

    /**
     * Name of the custom trace track used to visualize the execution of self-broadcasts
     * (running all their receivers) on the client side.
     */
    public static final String TRACE_TRACK_EXECUTION = "self_broadcast_execution";

    private static SelfBroadcastQueue sInstance;

    private static final ReceiverFinishController NO_OP_FINISH_CONTROLLER =
            res -> {
                // Do nothing
            };

    private final Handler mHandler;
    private final ArrayDeque<SelfBroadcastData> mQueue = new ArrayDeque<>();

    @Nullable
    private SelfBroadcastData mActiveBroadcast;
    private int mActiveReceiverIndex = -1;

    /**
     * Get the singleton instance of {@link SelfBroadcastQueue}.
     */
    public static synchronized @NonNull SelfBroadcastQueue getInstance() {
        if (sInstance == null) {
            sInstance = new SelfBroadcastQueue();
        }
        return sInstance;
    }

    private SelfBroadcastQueue() {
        mHandler = new Handler(Looper.getMainLooper());
    }

    /**
     * Enqueue a self-broadcast to be processed locally.
     */
    public void enqueue(@NonNull SelfBroadcastData data) {
        mHandler.post(() -> {
            mQueue.add(data);
            if (mActiveBroadcast == null) {
                processNextBroadcast();
            }
        });
    }

    private static boolean isAssumedDelivered(@NonNull SelfBroadcastData broadcast,
            @NonNull ReceiverInfo r) {
        // A receiver is assumed delivered (fire-and-forget) if:
        // 1. The broadcast is unordered
        // 2. There is no final resultTo callback to deliver
        // 3. The receiver is a registered receiver
        return !broadcast.ordered && broadcast.resultTo == null && r.registered;
    }

    private static boolean isNoAbort(@NonNull Intent intent) {
        return (intent.getFlags() & Intent.FLAG_RECEIVER_NO_ABORT) != 0;
    }

    @MainThread
    private void processNextBroadcast() {
        while (!mQueue.isEmpty()) {
            mActiveBroadcast = mQueue.removeFirst();
            if (DEBUG) {
                Slog.i(TAG, "Processing next self-broadcast: " + mActiveBroadcast.intent);
            }

            traceActiveBroadcastExecutionBegin();

            final List<ReceiverInfo> receivers = mActiveBroadcast.receivers;
            if (!ArrayUtils.isEmpty(receivers)) {
                mActiveReceiverIndex = 0;
                if (dispatchNextReceiver()) {
                    // Paused waiting for an async receiver! Early return and let the callback
                    // resume us.
                    return;
                }
                finishActiveBroadcast();
            } else {
                finishActiveBroadcast();
            }
        }
        mActiveBroadcast = null;
    }

    @MainThread
    private void finishActiveBroadcast() {
        traceActiveBroadcastExecutionEnd();
        checkAndDeliverResultTo();
    }

    /**
     * Dispatches receivers for the active broadcast.
     *
     * @return true if the queue is paused waiting for an async receiver to finish,
     *         false if the active broadcast has completed all its receivers.
     */
    @MainThread
    private boolean dispatchNextReceiver() {
        if (mActiveBroadcast == null) return false;

        final List<ReceiverInfo> receivers = mActiveBroadcast.receivers;
        while (mActiveReceiverIndex < receivers.size()) {
            final ReceiverInfo r = receivers.get(mActiveReceiverIndex);
            final boolean assumedDelivered = isAssumedDelivered(mActiveBroadcast, r);

            traceReceiverDispatchBegin(r);

            if (DEBUG) {
                Slog.i(TAG, "Dispatching receiver " + mActiveReceiverIndex + " (assumedDelivered="
                        + assumedDelivered + ") for " + mActiveBroadcast.intent);
            }

            if (assumedDelivered) {
                // Fire-and-forget: dispatch with no-op controller and immediately continue to next
                dispatchReceiver(r, NO_OP_FINISH_CONTROLLER, /* assumedDelivered */ true);
                traceReceiverDispatchEnd();
                mActiveReceiverIndex++;
            } else {
                // Tracked: dispatch with finish controller and STOP loop (wait for callback)
                final SelfBroadcastFinishController fc =
                        new SelfBroadcastFinishController(mActiveBroadcast);
                dispatchReceiver(r, fc, /* assumedDelivered */ false);
                return true;
            }
        }

        if (DEBUG) {
            Slog.i(TAG, "Finished all receivers for self-broadcast: "
                    + mActiveBroadcast.intent);
        }
        return false;
    }

    @MainThread
    private void dispatchReceiver(@NonNull ReceiverInfo r, @NonNull ReceiverFinishController fc,
            boolean assumedDelivered) {
        final ActivityThread activityThread = ActivityThread.currentActivityThread();
        try {
            if (r.registered) {
                activityThread.scheduleRegisteredReceiver(r.receiver, r.intent,
                        mActiveBroadcast.resultCode,
                        mActiveBroadcast.resultData,
                        mActiveBroadcast.resultExtras,
                        mActiveBroadcast.ordered, r.sticky, assumedDelivered, r.sendingUser,
                        ActivityManager.PROCESS_STATE_UNKNOWN,
                        r.sendingUid, r.sendingPackage, fc);
            } else {
                activityThread.scheduleReceiver(r.intent, r.activityInfo, r.compatInfo,
                        mActiveBroadcast.resultCode,
                        mActiveBroadcast.resultData,
                        mActiveBroadcast.resultExtras,
                        mActiveBroadcast.ordered, assumedDelivered, r.sendingUser,
                        ActivityManager.PROCESS_STATE_UNKNOWN,
                        r.sendingUid, r.sendingPackage, fc);
            }
        } catch (Exception e) {
            Slog.e(TAG, "Error dispatching receiver (registered=" + r.registered + ")", e);
            final IBinder token = ((IApplicationThread) activityThread.getApplicationThread())
                    .asBinder();
            final int type = r.registered ? BroadcastReceiver.PendingResult.TYPE_REGISTERED
                                          : BroadcastReceiver.PendingResult.TYPE_COMPONENT;
            fc.finishReceiver(new BroadcastReceiver.PendingResult(
                    mActiveBroadcast.resultCode,
                    mActiveBroadcast.resultData,
                    mActiveBroadcast.resultExtras,
                    type, mActiveBroadcast.ordered, r.sticky, assumedDelivered,
                    token, r.sendingUser,
                    r.intent != null ? r.intent.getFlags() : 0,
                    r.sendingUid, r.sendingPackage));
        }
    }

    @MainThread
    private void handleReceiverFinished(@NonNull BroadcastReceiver.PendingResult res) {
        if (DEBUG) {
            Slog.i(TAG, "Receiver finished: " + res);
        }

        traceReceiverDispatchEnd();

        if (mActiveBroadcast.ordered) {
            // Propagate the modified results back to the active broadcast
            mActiveBroadcast.resultCode = res.getResultCode();
            mActiveBroadcast.resultData = res.getResultData();
            mActiveBroadcast.resultExtras = res.getResultExtras(false);

            if (res.getAbortBroadcast() && !isNoAbort(mActiveBroadcast.intent)) {
                if (DEBUG) {
                    Slog.i(TAG, "Broadcast aborted by receiver " + mActiveReceiverIndex);
                }
                mActiveReceiverIndex = mActiveBroadcast.receivers.size();
            } else {
                mActiveReceiverIndex++;
            }
        } else {
            mActiveReceiverIndex++;
        }

        // Resume dispatching the remaining receivers of the active broadcast.
        // If dispatchNextReceiver returns false, it means the active broadcast has finished!
        if (!dispatchNextReceiver()) {
            finishActiveBroadcast();
            processNextBroadcast(); // Process the next broadcast in the queue!
        }
    }

    @MainThread
    private void checkAndDeliverResultTo() {
        if (mActiveBroadcast == null || mActiveBroadcast.resultTo == null) {
            return;
        }
        if (DEBUG) {
            Slog.i(TAG, "Delivering final result to sender for: " + mActiveBroadcast.intent);
        }
        try {
            final ActivityThread activityThread = ActivityThread.currentActivityThread();
            // Dispatch using scheduleRegisteredReceiver with a no-op finish controller to prevent
            // sending a finishReceiver IPC back to the system server and avoid WTFs.
            activityThread.scheduleRegisteredReceiver(
                    mActiveBroadcast.resultTo,
                    mActiveBroadcast.intent,
                    mActiveBroadcast.resultCode,
                    mActiveBroadcast.resultData,
                    mActiveBroadcast.resultExtras,
                    /* ordered */ false,
                    /* sticky */ false,
                    /* assumeDelivered */ true,
                    mActiveBroadcast.userId,
                    ActivityManager.PROCESS_STATE_UNKNOWN,
                    Process.myUid(),
                    activityThread.currentPackageName(),
                    NO_OP_FINISH_CONTROLLER);
        } catch (Exception e) {
            Slog.e(TAG, "Error delivering final result to sender", e);
        }
    }

    /**
     * Resets the queue, active broadcast, receiver index, and handler state for testing.
     *
     * <p><strong>Note:</strong> This method is strictly intended for unit testing purposes only and
     * must never be invoked in production code.
     */
    @VisibleForTesting
    public void resetStateForTesting(long timeoutMillis) {
        mHandler.removeCallbacksAndMessages(null);
        // Using runWithScissors here is dangerous in production code as it can cause deadlocks
        // if locks are held or if the target thread looper exits. However, this method is strictly
        // meant for testing only. In this controlled test cleanup context, no locks are held,
        // making it safe to synchronously block until queue state cleanup finishes on the main
        // thread looper to guarantee thread-safe state reset before subsequent tests.
        final boolean success = mHandler.runWithScissors(() -> {
            mQueue.clear();
            mActiveBroadcast = null;
            mActiveReceiverIndex = -1;
        }, timeoutMillis);
        if (!success) {
            throw new IllegalStateException("Failed to reset SelfBroadcastQueue state for testing"
                    + " via runWithScissors within " + timeoutMillis + "ms");
        }
    }

    /**
     * A single-use finish controller that binds a receiver completion to a specific broadcast,
     * protecting the queue from duplicate or late-comer completions.
     */
    private final class SelfBroadcastFinishController implements ReceiverFinishController {
        private final SelfBroadcastData mBroadcast;
        private boolean mReleased = false;

        SelfBroadcastFinishController(@NonNull SelfBroadcastData broadcast) {
            mBroadcast = broadcast;
        }

        @Override
        public void finishReceiver(@NonNull BroadcastReceiver.PendingResult res) {
            mHandler.post(() -> {
                if (mReleased || mActiveBroadcast != mBroadcast) {
                    Slog.w(TAG, "Ignoring late/duplicate completion for receiver of "
                            + mBroadcast.intent);
                    return;
                }
                mReleased = true;
                handleReceiverFinished(res);
            });
        }
    }

    private void traceActiveBroadcastExecutionBegin() {
        if (mActiveBroadcast == null) return;
        final String action = mActiveBroadcast.intent.getAction();
        final String sliceName = mActiveBroadcast.traceCookie + ":"
                + (action != null ? action : "null");
        Trace.asyncTraceForTrackBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                TRACE_TRACK_EXECUTION, sliceName,
                mActiveBroadcast.traceCookie);
    }

    private void traceActiveBroadcastExecutionEnd() {
        if (mActiveBroadcast == null) return;
        Trace.asyncTraceForTrackEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                TRACE_TRACK_EXECUTION, mActiveBroadcast.traceCookie);
    }

    private void traceReceiverDispatchBegin(ReceiverInfo r) {
        if (mActiveBroadcast == null) return;
        Trace.asyncTraceForTrackBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                TRACE_TRACK_EXECUTION, getReceiverName(r),
                mActiveBroadcast.traceCookie);
    }

    private void traceReceiverDispatchEnd() {
        if (mActiveBroadcast == null) return;
        Trace.asyncTraceForTrackEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                TRACE_TRACK_EXECUTION, mActiveBroadcast.traceCookie);
    }

    private static String getReceiverName(ReceiverInfo r) {
        if (r.registered) {
            if (r.receiver instanceof LoadedApk.ReceiverDispatcher.InnerReceiver) {
                final LoadedApk.ReceiverDispatcher.InnerReceiver inner =
                        (LoadedApk.ReceiverDispatcher.InnerReceiver) r.receiver;
                final LoadedApk.ReceiverDispatcher rd = inner.mDispatcher.get();
                if (rd != null && rd.mReceiver != null) {
                    return AppOpsManager.toReceiverId(rd.mReceiver);
                }
            }
            return "registered";
        } else if (r.activityInfo != null) {
            return r.activityInfo.name;
        }
        return "unknown";
    }
}

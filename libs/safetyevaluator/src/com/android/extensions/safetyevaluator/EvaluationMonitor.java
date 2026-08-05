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

package com.android.extensions.safetyevaluator;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.os.RemoteException;
import android.os.Trace;
import android.util.Log;

import com.android.extensions.safetyevaluator.events.SafetyEvent;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Monitor of a {@link SafetyEvent}'s evaluation which wraps callbacks and handles */
class EvaluationMonitor
        implements OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException> {

    private static final String TAG = "EvaluationMonitor";

    private final CancellationSignal mSignal = new CancellationSignal();
    private final Runnable mOnCleanup;
    private final SafetyEvent mEvent;
    private final String mEventId;
    private final int mCookie;
    private final ISafetyEvaluatorCallback mCallback;

    private final AtomicBoolean mCallbackDispatched = new AtomicBoolean(false);
    private final AtomicBoolean mResourcesCleaned = new AtomicBoolean(false);

    EvaluationMonitor(
            @NonNull Runnable onCleanup,
            @NonNull SafetyEvent event,
            @NonNull String eventId,
            int cookie,
            @NonNull ISafetyEvaluatorCallback callback) {
        mOnCleanup = Objects.requireNonNull(onCleanup);
        mEvent = Objects.requireNonNull(event);
        mEventId = Objects.requireNonNull(eventId);
        mCookie = cookie;
        mCallback = Objects.requireNonNull(callback);
    }

    /** Returns the {@link CancellationSignal} associated with this evaluation. */
    @NonNull
    CancellationSignal getCancellationSignal() {
        return mSignal;
    }

    /** Returns {@code true} if this evaluation has been cancelled. */
    boolean isCanceled() {
        return mSignal.isCanceled();
    }

    /** Cancels the evaluation and immediately unblocks system_server. */
    void cancel() {
        mSignal.cancel();
        if (mCallbackDispatched.compareAndSet(false, true)) {
            sendError(mCallback, SafetyEvaluatorException.ERROR_CANCELLED);
        }
    }

    /** Handles immediate abort when the scope is closed or monitor cancelled prior to dispatch. */
    void abortBeforeDispatch(int errorCode, @NonNull String reason) {
        Log.w(TAG, "Evaluation aborted before dispatch (eventId=" + mEventId + "): " + reason);
        if (mCallbackDispatched.compareAndSet(false, true)) {
            sendError(mCallback, errorCode);
        }
        cleanupResources();
    }

    @Override
    public void onResult(@NonNull SafetyEvaluationResult result) {
        try {
            if (mCallbackDispatched.compareAndSet(false, true)) {
                if (result != null) {
                    sendResult(mCallback, result);
                } else {
                    Log.e(
                            TAG,
                            "OutcomeReceiver.onResult called with null result for eventId="
                                    + mEventId
                                    + ", dispatching ERROR_INTERNAL");
                    sendError(mCallback, SafetyEvaluatorException.ERROR_INTERNAL);
                }
            }
        } finally {
            cleanupResources();
        }
    }

    @Override
    public void onError(@NonNull SafetyEvaluatorException error) {
        try {
            if (mCallbackDispatched.compareAndSet(false, true)) {
                sendError(
                        mCallback,
                        error != null
                                ? error.getErrorCode()
                                : SafetyEvaluatorException.ERROR_INTERNAL);
            }
        } finally {
            cleanupResources();
        }
    }

    /** Handles uncaught synchronous exceptions thrown from onEvaluateEvent. */
    void onDispatchException() {
        try {
            if (mCallbackDispatched.compareAndSet(false, true)) {
                sendError(mCallback, SafetyEvaluatorException.ERROR_INTERNAL);
            }
        } finally {
            cleanupResources();
        }
    }

    /** Idempotently releases the wrapped event and completes the trace span. */
    void cleanupResources() {
        if (mResourcesCleaned.compareAndSet(false, true)) {
            mOnCleanup.run();
            closeEvent(mEvent);
            Trace.asyncTraceEnd(
                    Trace.TRACE_TAG_APP, "SafetyEvaluatorHost:Evaluate:" + mEventId, mCookie);
        }
    }

    private static void closeEvent(@Nullable SafetyEvent event) {
        if (event != null) {
            try {
                event.close();
            } catch (Exception e) {
                Log.e(TAG, "Failed to close event", e);
            }
        }
    }

    private static void sendResult(
            @NonNull ISafetyEvaluatorCallback callback, @NonNull SafetyEvaluationResult result) {
        try {
            callback.onEvaluationResult(result);
        } catch (RemoteException e) {
            Log.e(TAG, "RemoteException delivering evaluation result", e);
        }
    }

    private static void sendError(@NonNull ISafetyEvaluatorCallback callback, int errorCode) {
        try {
            callback.onEvaluationError(errorCode);
        } catch (RemoteException e) {
            Log.e(TAG, "RemoteException delivering evaluation error", e);
        }
    }
}

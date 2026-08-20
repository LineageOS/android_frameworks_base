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

import android.annotation.CallbackExecutor;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.os.RemoteException;
import android.os.Trace;
import android.util.Log;

import com.android.extensions.safetyevaluator.events.SafetyEvent;
import com.android.internal.annotations.GuardedBy;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * An active, client-side safety evaluation scope tracking streaming session lifecycle.
 *
 * <p>Serves as an {@link AutoCloseable} handle wrapping the underlying {@link
 * ISafetyEvaluationScope} Binder interface.
 */
public final class SafetyEvaluationScope implements AutoCloseable {

    private static final String TAG = "SafetyEvaluationScope";
    private final ISafetyEvaluationScope mService;
    private final String mScopeId;
    private final int mScopeCookie;
    private final Object mScopeLock = new Object();

    @GuardedBy("mScopeLock")
    private boolean mClosed = false;

    /**
     * Constructs a client-side {@link SafetyEvaluationScope} instance wrapping system server IPC
     * handles.
     *
     * @param service Proxy interface to the system server evaluation scope.
     */
    SafetyEvaluationScope(@NonNull ISafetyEvaluationScope service) {
        this.mService = Objects.requireNonNull(service);
        this.mScopeCookie = System.identityHashCode(this);
        this.mScopeId = Integer.toHexString(this.mScopeCookie);

        Trace.asyncTraceBegin(Trace.TRACE_TAG_APP, "ClientScope:" + mScopeId, mScopeCookie);
    }

    /**
     * Evaluates a strongly-typed {@link SafetyEvent} asynchronously against this active scope.
     *
     * <p>This call is non-blocking and non-destructive: the caller retains ownership of the input
     * {@link SafetyEvent} and any enclosed buffers.
     *
     * @param event The strongly-typed {@link SafetyEvent} subclass payload to evaluate.
     * @param cancellationSignal An optional {@link CancellationSignal} to cancel in-flight
     *     evaluation.
     * @param executor The {@link Executor} on which to invoke the callback.
     * @param callback The {@link OutcomeReceiver} receiving the final {@link
     *     SafetyEvaluationResult} or {@link SafetyEvaluatorException}.
     */
    public void evaluateEvent(
            @NonNull SafetyEvent event,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException> callback) {
        Objects.requireNonNull(event, "event cannot be null");
        Objects.requireNonNull(executor, "executor cannot be null");
        Objects.requireNonNull(callback, "callback cannot be null");

        String eventId = event.getEventId();
        int cookie = eventId.hashCode();
        Trace.asyncTraceBegin(Trace.TRACE_TAG_APP, "SafetyEvaluation:" + eventId, cookie);

        CallbackWrapper wrapper =
                new CallbackWrapper(eventId, cookie, cancellationSignal, executor, callback);

        if (cancellationSignal != null && cancellationSignal.isCanceled()) {
            wrapper.dispatchError(
                    new SafetyEvaluatorException(
                            SafetyEvaluatorException.ERROR_CANCELLED,
                            "Evaluation was cancelled prior to dispatch"));
            return;
        }

        synchronized (mScopeLock) {
            if (mClosed) {
                wrapper.dispatchError(
                        new SafetyEvaluatorException(
                                SafetyEvaluatorException.ERROR_INTERNAL,
                                "Cannot evaluate event on a closed SafetyEvaluationScope"));
                return;
            }
        }

        if (cancellationSignal != null) {
            cancellationSignal.setOnCancelListener(
                    () -> {
                        try {
                            mService.cancelEvent(eventId);
                        } catch (RemoteException e) {
                            Log.e(
                                    TAG,
                                    "Remote error during event cancellation in scope: " + mScopeId,
                                    e);
                        }
                    });
        }

        try {
            mService.evaluateEvent(event, wrapper);
        } catch (RemoteException e) {
            wrapper.dispatchError(
                    new SafetyEvaluatorException(
                            SafetyEvaluatorException.ERROR_INTERNAL,
                            "Failed to dispatch the event to the evaluator service.",
                            e));
        }
    }

    /**
     * Terminates this evaluation scope, releases server-side state, and closes active tracing
     * spans.
     */
    @Override
    public void close() {
        Trace.traceBegin(Trace.TRACE_TAG_APP, "SafetyEvaluator:CloseScope");
        try {
            synchronized (mScopeLock) {
                if (mClosed) {
                    return;
                }
                mClosed = true;
            }

            Trace.asyncTraceEnd(Trace.TRACE_TAG_APP, "ClientScope:" + mScopeId, mScopeCookie);

            try {
                mService.close();
            } catch (RemoteException ignored) {
                // Ignore RemoteException on close during process teardown
            }
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_APP);
        }
    }

    /**
     * Bridges AIDL callbacks to the client OutcomeReceiver, managing ATrace spans,
     * CancellationSignal listener unhooking, and executor dispatch.
     */
    private static final class CallbackWrapper extends ISafetyEvaluatorCallback.Stub {
        private final String mEventId;
        private final int mCookie;
        @Nullable private final CancellationSignal mCancellationSignal;
        private final Executor mExecutor;
        private final OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException> mCallback;
        private final AtomicBoolean mCompleted = new AtomicBoolean(false);

        CallbackWrapper(
                @NonNull String eventId,
                int cookie,
                @Nullable CancellationSignal cancellationSignal,
                @NonNull Executor executor,
                @NonNull
                        OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException>
                                callback) {
            mEventId = eventId;
            mCookie = cookie;
            mCancellationSignal = cancellationSignal;
            mExecutor = executor;
            mCallback = callback;
        }

        @Override
        public void onEvaluationResult(@NonNull SafetyEvaluationResult result) {
            if (!mCompleted.compareAndSet(false, true)) {
                return;
            }
            cleanup();
            mExecutor.execute(() -> mCallback.onResult(result));
        }

        @Override
        public void onEvaluationError(int errorCode) {
            if (!mCompleted.compareAndSet(false, true)) {
                return;
            }
            cleanup();
            mExecutor.execute(
                    () ->
                            mCallback.onError(
                                    new SafetyEvaluatorException(
                                            errorCode, "Evaluation error code: " + errorCode)));
        }

        void dispatchError(@NonNull SafetyEvaluatorException error) {
            if (!mCompleted.compareAndSet(false, true)) {
                return;
            }
            cleanup();
            mExecutor.execute(() -> mCallback.onError(error));
        }

        private void cleanup() {
            if (mCancellationSignal != null) {
                mCancellationSignal.setOnCancelListener(null);
            }
            Trace.asyncTraceEnd(Trace.TRACE_TAG_APP, "SafetyEvaluation:" + mEventId, mCookie);
        }
    }
}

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

package com.android.server.safetyevaluator;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.CancellationSignal;
import android.os.IBinder;
import android.os.OutcomeReceiver;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.Trace;
import android.util.Log;
import android.util.Slog;

import com.android.extensions.safetyevaluator.ISafetyEvaluationScope;
import com.android.extensions.safetyevaluator.ISafetyEvaluatorCallback;
import com.android.extensions.safetyevaluator.ISafetyEvaluatorService;
import com.android.extensions.safetyevaluator.SafetyEvaluationResult;
import com.android.extensions.safetyevaluator.SafetyEvaluatorException;
import com.android.extensions.safetyevaluator.events.SafetyEvent;
import com.android.internal.infra.ServiceConnector;
import com.android.server.safetyevaluator.SafetyEvaluatorManagerInternal.SafetyEvaluationScopeInternal;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Concrete evaluation scope proxy inside system_server.
 *
 * <p>Implements both {@link ISafetyEvaluationScope} (for remote IPC callers) and {@link
 * SafetyEvaluationScopeInternal} (for local in-process callers). Enforces collision protection,
 * monitors client process death via {@link IBinder.DeathRecipient}, and dispatches events to the
 * evaluator host using primitive session IDs.
 */
final class SafetyEvaluationScopeImpl extends ISafetyEvaluationScope.Stub
        implements SafetyEvaluationScopeInternal, IBinder.DeathRecipient {

    private static final String TAG = "SafetyEvaluatorManager";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    /** Monotonically increasing 64-bit generator for session scope IDs. */
    private static final AtomicLong NEXT_SCOPE_ID = new AtomicLong(1);

    /** Monotonically increasing cookie generator for async trace events. */
    private static final AtomicInteger NEXT_TRACE_COOKIE = new AtomicInteger(1);

    /** Callback interface notifying the parent manager when scope lifecycle transitions occur. */
    interface ScopeLifecycleListener {
        /** Invoked when an evaluation scope session is successfully initialized. */
        void onScopeOpened(int userId, long scopeId);

        /** Invoked when an evaluation scope session is closed. */
        void onScopeClosed(int userId, long scopeId);
    }

    private final int mCallingUid;
    private final int mUserId;
    private final IBinder mClientToken;
    private final long mScopeId = NEXT_SCOPE_ID.getAndIncrement();

    // Collapses 64-bit mScopeId (Long.hashCode) into a 32-bit int cookie for
    // Trace.asyncTraceBegin/End
    private final int mScopeCookie = (int) (mScopeId ^ (mScopeId >>> 32));
    private final String mScopeIdStr = Long.toHexString(mScopeId);
    @Nullable private final ServiceConnector<ISafetyEvaluatorService> mConnector;
    private final ScopeLifecycleListener mLifecycleListener;
    private final Map<String, PendingEvent> mPendingEvents = new ConcurrentHashMap<>();
    private boolean mClosed = false;

    /**
     * Constructs a new {@link SafetyEvaluationScopeImpl} instance.
     *
     * @param callingUid Process UID of the calling client.
     * @param userId Target Android user ID.
     * @param clientToken Client process Binder token used for linkToDeath, or {@code null} for
     *     internal calls.
     * @param connector Active per-user {@link ServiceConnector}.
     * @param lifecycleListener Listener receiving scope creation/closure events.
     */
    SafetyEvaluationScopeImpl(
            int callingUid,
            int userId,
            @Nullable IBinder clientToken,
            @Nullable ServiceConnector<ISafetyEvaluatorService> connector,
            @NonNull ScopeLifecycleListener lifecycleListener) {
        this.mCallingUid = callingUid;
        this.mUserId = userId;
        this.mClientToken = clientToken;
        this.mConnector = connector;
        this.mLifecycleListener = Objects.requireNonNull(lifecycleListener);
    }

    /**
     * Initializes tracing, registers active scope count, sets up client death monitoring, and
     * notifies backend host.
     */
    void initialize() {
        Trace.asyncTraceBegin(
                Trace.TRACE_TAG_SYSTEM_SERVER,
                "SafetyEvaluationScope:" + mScopeIdStr,
                mScopeCookie);

        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "SafetyEvaluatorManager:InitializeScope");
        try {
            if (DEBUG) {
                Slog.d(
                        TAG,
                        "[Scope: "
                                + mScopeIdStr
                                + "] Initialized scope for callingUid="
                                + mCallingUid);
            }

            mLifecycleListener.onScopeOpened(mUserId, mScopeId);

            if (mClientToken != null) {
                try {
                    mClientToken.linkToDeath(this, 0);
                } catch (RemoteException e) {
                    Slog.w(
                            TAG,
                            "[Scope: "
                                    + mScopeIdStr
                                    + "] Client died prior to scope initialization");
                    close();
                    return;
                }
            }

            if (mConnector != null) {
                try {
                    mConnector
                            .post(service -> service.notifyScopeOpened(mScopeId))
                            .exceptionally(
                                    err -> {
                                        Slog.w(
                                                TAG,
                                                "[Scope: "
                                                        + mScopeIdStr
                                                        + "] Failed to deliver"
                                                        + " notifyScopeOpened to service connector",
                                                err);
                                        return null;
                                    });
                } catch (Exception e) {
                    Slog.w(
                            TAG,
                            "[Scope: "
                                    + mScopeIdStr
                                    + "] Failed to post notifyScopeOpened to service connector",
                            e);
                }
            }
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    /** DeathRecipient callback triggered when the client process crashes or dies unexpectedly. */
    @Override
    public void binderDied() {
        Slog.w(
                TAG,
                "[Scope: "
                        + mScopeIdStr
                        + "] Client process died (uid="
                        + mCallingUid
                        + "), closing scope");
        close();
    }

    /** Cleans up the local file descriptor handle if this event was unparceled across Binder. */
    private void cleanTransientFd(@Nullable SafetyEvent event) {
        if (event != null && mClientToken != null) {
            try {
                event.close();
            } catch (Exception e) {
                Slog.w(
                        TAG,
                        "[Scope: "
                                + mScopeIdStr
                                + " | Event: "
                                + event.getEventId()
                                + "] Failed to close transient event fd",
                        e);
            }
        }
    }

    /** AIDL entry point called by remote client processes to evaluate a safety event. */
    @Override
    public void evaluateEvent(SafetyEvent event, ISafetyEvaluatorCallback callback) {
        if (callback == null) {
            Slog.w(TAG, "evaluateEvent rejected: callback cannot be null");
            cleanTransientFd(event);
            return;
        }
        if (event == null) {
            try {
                callback.onEvaluationError(SafetyEvaluatorException.ERROR_INTERNAL);
            } catch (RemoteException e) {
                Slog.w(
                        TAG,
                        "[Scope: "
                                + mScopeIdStr
                                + "] Failed to notify callback of evaluation error for null event",
                        e);
            }
            return;
        }
        AtomicBoolean completed = new AtomicBoolean(false);
        evaluateEventInternal(
                event,
                null,
                Runnable::run,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(@NonNull SafetyEvaluationResult result) {
                        if (completed.compareAndSet(false, true)) {
                            try {
                                callback.onEvaluationResult(result);
                            } catch (RemoteException e) {
                                Slog.w(
                                        TAG,
                                        "[Scope: "
                                                + mScopeIdStr
                                                + " | Event: "
                                                + event.getEventId()
                                                + "] Failed to deliver evaluation result to client",
                                        e);
                            }
                        }
                    }

                    @Override
                    public void onError(@NonNull SafetyEvaluatorException error) {
                        if (completed.compareAndSet(false, true)) {
                            try {
                                callback.onEvaluationError(error.getErrorCode());
                            } catch (RemoteException e) {
                                Slog.w(
                                        TAG,
                                        "[Scope: "
                                                + mScopeIdStr
                                                + " | Event: "
                                                + event.getEventId()
                                                + "] Failed to deliver evaluation error to client",
                                        e);
                            }
                        }
                    }
                });
    }

    /** In-process entry point implementing {@link SafetyEvaluationScopeInternal}. */
    @Override
    public void evaluateEvent(
            @NonNull SafetyEvent event,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull Executor executor,
            @NonNull OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException> callback) {
        if (callback == null) {
            Slog.w(TAG, "evaluateEvent(internal) ignored: callback is null");
            return;
        }
        if (executor == null) {
            callback.onError(
                    new SafetyEvaluatorException(
                            SafetyEvaluatorException.ERROR_INTERNAL, "executor cannot be null"));
            return;
        }
        if (event == null) {
            executor.execute(
                    () ->
                            callback.onError(
                                    new SafetyEvaluatorException(
                                            SafetyEvaluatorException.ERROR_INTERNAL,
                                            "event cannot be null")));
            return;
        }
        evaluateEventInternal(event, cancellationSignal, executor, callback);
    }

    /** AIDL entry point called by remote client processes to cancel an in-flight evaluation. */
    @Override
    public void cancelEvent(String eventId) {
        cancelEventInternal(eventId);
    }

    void cancelEventInternal(String eventId) {
        if (eventId == null) {
            return;
        }
        Trace.traceBegin(
                Trace.TRACE_TAG_SYSTEM_SERVER, "SafetyEvaluatorManager:CancelEvent:" + eventId);
        try {
            PendingEvent pending = mPendingEvents.remove(eventId);
            if (pending == null) {
                if (DEBUG) {
                    Slog.d(
                            TAG,
                            "[Scope: "
                                    + mScopeIdStr
                                    + " | Event: "
                                    + eventId
                                    + "] cancelEvent ignored: event not pending or already"
                                    + " resolved");
                }
                return;
            }
            if (DEBUG) {
                Slog.d(
                        TAG,
                        "[Scope: "
                                + mScopeIdStr
                                + " | Event: "
                                + eventId
                                + "] Cancelling in-flight evaluation");
            }
            cleanTransientFd(pending.event);
            if (mConnector != null) {
                try {
                    mConnector
                            .post(service -> service.cancelEvent(mScopeId, eventId))
                            .exceptionally(
                                    err -> {
                                        Slog.w(
                                                TAG,
                                                "[Scope: "
                                                        + mScopeIdStr
                                                        + " | Event: "
                                                        + eventId
                                                        + "] Failed to deliver"
                                                        + " cancelEvent to service connector",
                                                err);
                                        return null;
                                    });
                } catch (Exception e) {
                    Slog.w(
                            TAG,
                            "[Scope: "
                                    + mScopeIdStr
                                    + " | Event: "
                                    + eventId
                                    + "] Failed to post cancelEvent to connector",
                            e);
                }
            }
            pending.callback.onError(
                    new SafetyEvaluatorException(
                            SafetyEvaluatorException.ERROR_CANCELLED,
                            "Safety event evaluation was cancelled"));
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    /**
     * Core ingress pipeline for evaluating events (used by both remote AIDL and local internal
     * callers).
     *
     * <p>Enforces duplicate ID collision protection, handles transient file descriptor cleanup, and
     * forwards event payloads to the evaluator host over AIDL.
     */
    void evaluateEventInternal(
            @NonNull SafetyEvent event,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull Executor executor,
            @NonNull OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException> callback) {
        Objects.requireNonNull(event);
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);

        String eventId = event.getEventId();
        int eventType = event.getEventType();
        int cookie = NEXT_TRACE_COOKIE.getAndIncrement();

        Trace.asyncTraceBegin(
                Trace.TRACE_TAG_SYSTEM_SERVER, "SafetyEvaluatorManager:Relay:" + eventId, cookie);

        if (DEBUG) {
            Slog.d(
                    TAG,
                    "[Scope: "
                            + mScopeIdStr
                            + " | Event: "
                            + eventId
                            + "] Ingress event type="
                            + eventType
                            + " from uid="
                            + mCallingUid);
        }

        if (cancellationSignal != null && cancellationSignal.isCanceled()) {
            Trace.asyncTraceEnd(
                    Trace.TRACE_TAG_SYSTEM_SERVER,
                    "SafetyEvaluatorManager:Relay:" + eventId,
                    cookie);
            cleanTransientFd(event);
            executor.execute(
                    () ->
                            callback.onError(
                                    new SafetyEvaluatorException(
                                            SafetyEvaluatorException.ERROR_CANCELLED,
                                            "Evaluation was cancelled prior to dispatch")));
            return;
        }

        PendingEvent pendingEvent = new PendingEvent(event, callback);

        synchronized (this) {
            if (mClosed) {
                Trace.asyncTraceEnd(
                        Trace.TRACE_TAG_SYSTEM_SERVER,
                        "SafetyEvaluatorManager:Relay:" + eventId,
                        cookie);
                Slog.w(
                        TAG,
                        "[Scope: "
                                + mScopeIdStr
                                + " | Event: "
                                + eventId
                                + "] Rejected event: scope is closed");
                cleanTransientFd(event);
                executor.execute(
                        () ->
                                callback.onError(
                                        new SafetyEvaluatorException(
                                                SafetyEvaluatorException.ERROR_INTERNAL,
                                                "Evaluation scope is closed")));
                return;
            }

            // Collision Prevention under lock
            boolean collision = mPendingEvents.putIfAbsent(eventId, pendingEvent) != null;
            if (collision) {
                Trace.asyncTraceEnd(
                        Trace.TRACE_TAG_SYSTEM_SERVER,
                        "SafetyEvaluatorManager:Relay:" + eventId,
                        cookie);
                Slog.e(
                        TAG,
                        "[Scope: "
                                + mScopeIdStr
                                + " | Event: "
                                + eventId
                                + "] Rejected event: duplicate event ID collision");
                cleanTransientFd(event);
                executor.execute(
                        () ->
                                callback.onError(
                                        new SafetyEvaluatorException(
                                                SafetyEvaluatorException.ERROR_INTERNAL,
                                                "Duplicate event ID within evaluation scope: "
                                                        + eventId)));
                return;
            }
        }

        if (cancellationSignal != null) {
            cancellationSignal.setOnCancelListener(() -> cancelEventInternal(eventId));
        }

        long startTime = SystemClock.elapsedRealtime();

        OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException> wrappedCallback =
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(@NonNull SafetyEvaluationResult result) {
                        if (cancellationSignal != null) {
                            cancellationSignal.setOnCancelListener(null);
                        }
                        long durationMs = SystemClock.elapsedRealtime() - startTime;
                        if (mPendingEvents.remove(eventId) == null) {
                            return;
                        }
                        // Cleanup transient fd if this was a remote caller
                        Trace.traceBegin(
                                Trace.TRACE_TAG_SYSTEM_SERVER,
                                "SafetyEvaluatorManager:Cleanup:" + eventId);
                        try {
                            cleanTransientFd(event);
                        } finally {
                            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
                        }

                        Trace.asyncTraceEnd(
                                Trace.TRACE_TAG_SYSTEM_SERVER,
                                "SafetyEvaluatorManager:Relay:" + eventId,
                                cookie);
                        if (DEBUG) {
                            Slog.d(
                                    TAG,
                                    "[Scope: "
                                            + mScopeIdStr
                                            + " | Event: "
                                            + eventId
                                            + "] Evaluator verdict: "
                                            + decisionToString(result.getDecisionCode())
                                            + " in "
                                            + durationMs
                                            + "ms");
                        }
                        executor.execute(() -> callback.onResult(result));
                    }

                    @Override
                    public void onError(@NonNull SafetyEvaluatorException error) {
                        if (cancellationSignal != null) {
                            cancellationSignal.setOnCancelListener(null);
                        }
                        long durationMs = SystemClock.elapsedRealtime() - startTime;
                        if (mPendingEvents.remove(eventId) == null) {
                            return;
                        }
                        Trace.traceBegin(
                                Trace.TRACE_TAG_SYSTEM_SERVER,
                                "SafetyEvaluatorManager:TransientCleanup:" + eventId);
                        try {
                            cleanTransientFd(event);
                        } finally {
                            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
                        }

                        Trace.asyncTraceEnd(
                                Trace.TRACE_TAG_SYSTEM_SERVER,
                                "SafetyEvaluatorManager:Relay:" + eventId,
                                cookie);
                        Slog.e(
                                TAG,
                                "[Scope: "
                                        + mScopeIdStr
                                        + " | Event: "
                                        + eventId
                                        + "] Evaluator error: code="
                                        + error.getErrorCode()
                                        + " msg="
                                        + error.getMessage()
                                        + " in "
                                        + durationMs
                                        + "ms");
                        executor.execute(() -> callback.onError(error));
                    }
                };

        // If there is no evaluator service configured, return that specific exception back to the
        // caller.
        if (mConnector == null) {
            Trace.asyncTraceEnd(
                    Trace.TRACE_TAG_SYSTEM_SERVER,
                    "SafetyEvaluatorManager:Relay:" + eventId,
                    cookie);
            Slog.w(
                    TAG,
                    "[Scope: "
                            + mScopeIdStr
                            + " | Event: "
                            + eventId
                            + "] No evaluator service configured, failing event");
            wrappedCallback.onError(
                    new SafetyEvaluatorException(
                            SafetyEvaluatorException.ERROR_EVALUATOR_UNAVAILABLE,
                            "Safety Evaluator host is unavailable"));
            return;
        }

        if (DEBUG) {
            Slog.d(
                    TAG,
                    "[Scope: "
                            + mScopeIdStr
                            + " | Event: "
                            + eventId
                            + "] Forwarding event to evaluator service connector");
        }
        try {
            mConnector
                    .post(
                            service -> {
                                service.evaluateEvent(
                                        mScopeId,
                                        event,
                                        new ISafetyEvaluatorCallback.Stub() {
                                            @Override
                                            public void onEvaluationResult(
                                                    SafetyEvaluationResult result) {
                                                wrappedCallback.onResult(result);
                                            }

                                            @Override
                                            public void onEvaluationError(int errorCode) {
                                                wrappedCallback.onError(
                                                        new SafetyEvaluatorException(
                                                                errorCode,
                                                                "Evaluation error from host"));
                                            }
                                        });
                            })
                    .exceptionally(
                            err -> {
                                Trace.asyncTraceEnd(
                                        Trace.TRACE_TAG_SYSTEM_SERVER,
                                        "SafetyEvaluatorManager:Relay:" + eventId,
                                        cookie);
                                Slog.e(
                                        TAG,
                                        "[Scope: "
                                                + mScopeIdStr
                                                + " | Event: "
                                                + eventId
                                                + "] Failure dispatching evaluateEvent to"
                                                + " service connector",
                                        err);
                                wrappedCallback.onError(
                                        new SafetyEvaluatorException(
                                                SafetyEvaluatorException
                                                        .ERROR_EVALUATOR_UNAVAILABLE,
                                                "Failed to dispatch event to evaluator host: "
                                                        + err.getMessage(),
                                                err));
                                return null;
                            });
        } catch (Exception e) {
            Trace.asyncTraceEnd(
                    Trace.TRACE_TAG_SYSTEM_SERVER,
                    "SafetyEvaluatorManager:Relay:" + eventId,
                    cookie);
            Slog.e(
                    TAG,
                    "[Scope: "
                            + mScopeIdStr
                            + " | Event: "
                            + eventId
                            + "] Failure posting evaluateEvent to service connector",
                    e);
            wrappedCallback.onError(
                    new SafetyEvaluatorException(
                            SafetyEvaluatorException.ERROR_INTERNAL,
                            "Failure dispatching to evaluator host: " + e.getMessage(),
                            e));
        }
    }

    /**
     * Closes this scope, unregisters active scope count, notifies evaluator host, and fails pending
     * callbacks.
     */
    @Override
    public synchronized void close() {
        if (mClosed) {
            return;
        }
        mClosed = true;

        Trace.asyncTraceEnd(
                Trace.TRACE_TAG_SYSTEM_SERVER,
                "SafetyEvaluationScope:" + mScopeIdStr,
                mScopeCookie);

        if (DEBUG) {
            Slog.d(
                    TAG,
                    "[Scope: "
                            + mScopeIdStr
                            + "] Closing scope (pending="
                            + mPendingEvents.size()
                            + ")");
        }

        mLifecycleListener.onScopeClosed(mUserId, mScopeId);

        if (mConnector != null) {
            try {
                mConnector
                        .post(service -> service.notifyScopeClosed(mScopeId))
                        .exceptionally(
                                err -> {
                                    Slog.w(
                                            TAG,
                                            "[Scope: "
                                                    + mScopeIdStr
                                                    + "] Failed to deliver"
                                                    + " notifyScopeClosed to service connector",
                                            err);
                                    return null;
                                });
            } catch (Exception e) {
                Slog.w(
                        TAG,
                        "[Scope: "
                                + mScopeIdStr
                                + "] Failed to post notifyScopeClosed to service connector",
                        e);
            }
        }

        mPendingEvents
                .values()
                .forEach(
                        pending -> {
                            cleanTransientFd(pending.event);
                            pending.callback.onError(
                                    new SafetyEvaluatorException(
                                            SafetyEvaluatorException.ERROR_INTERNAL,
                                            "Evaluation scope was closed"));
                        });
        mPendingEvents.clear();

        if (mClientToken != null) {
            try {
                mClientToken.unlinkToDeath(this, 0);
            } catch (Exception e) {
                Slog.w(
                        TAG,
                        "[Scope: "
                                + mScopeIdStr
                                + "] Failed to unlink death recipient from client token",
                        e);
            }
        }
    }

    /** Converts numeric decision codes into human-readable strings for logging. */
    private static String decisionToString(int decisionCode) {
        return switch (decisionCode) {
            case SafetyEvaluationResult.DECISION_ALLOW -> "ALLOW";
            case SafetyEvaluationResult.DECISION_DENY -> "DENY";
            case SafetyEvaluationResult.DECISION_ASK_USER -> "ASK_USER";
            default -> "UNSPECIFIED(" + decisionCode + ")";
        };
    }

    /** Helper record representing an in-flight safety event awaiting an evaluator decision. */
    private record PendingEvent(
            @NonNull SafetyEvent event,
            @NonNull OutcomeReceiver<SafetyEvaluationResult, SafetyEvaluatorException> callback) {}
}

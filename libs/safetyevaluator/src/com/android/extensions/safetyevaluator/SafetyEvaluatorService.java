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

import android.annotation.CallSuper;
import android.annotation.MainThread;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SdkConstant;
import android.annotation.SdkConstant.SdkConstantType;
import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Trace;
import android.util.ArrayMap;
import android.util.Log;
import android.util.LongSparseArray;

import com.android.extensions.safetyevaluator.events.SafetyEvent;
import com.android.internal.annotations.GuardedBy;

import java.util.Objects;

/**
 * Base service class implemented by the system-configured safety evaluator provider (e.g. an OEM
 * system package, or a test stub).
 *
 * <p>Remains the single service bound to {@code system_server}, automatically managing in-process
 * mapping between primitive monotonically increasing scope identifiers ({@code scopeId}) and
 * developer-provided {@link SafetyEvaluatorScope} instances.
 *
 * <h3>Lifecycle & Scope Delegation</h3>
 *
 * <p>When {@code system_server} opens a new evaluation scope, this base service invokes {@link
 * #onOpenScope()} on the main thread to instantiate a developer-defined {@link
 * SafetyEvaluatorScope}. Incoming IPC events and teardown notifications are automatically
 * dispatched on the main thread to the corresponding scope instance. When {@code system_server}
 * unbinds or the service is destroyed, all active scopes are automatically torn down via {@link
 * SafetyEvaluatorScope#onClose()}.
 */
public abstract class SafetyEvaluatorService extends Service {

    private static final String TAG = "SafetyEvaluatorService";

    /** The {@link Intent} action that must be declared in the service's intent-filter. */
    @SdkConstant(SdkConstantType.SERVICE_ACTION)
    public static final String SERVICE_INTERFACE =
            "com.android.extensions.safetyevaluator.SafetyEvaluatorService";

    /**
     * Permission required to bind to this service, ensuring only {@code system_server} can bind.
     */
    public static final String BIND_PERMISSION = "android.permission.BIND_SAFETY_EVALUATOR_SERVICE";

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final SafetyEvaluatorServiceBinder mBinder =
            new SafetyEvaluatorServiceBinder(this, mMainHandler);

    /**
     * Binds the service to {@code system_server}. Finalized to ensure security and protocol
     * integrity.
     */
    @Nullable
    @Override
    public final IBinder onBind(@Nullable Intent intent) {
        if (intent != null && SERVICE_INTERFACE.equals(intent.getAction())) {
            Log.i(TAG, "Binding SafetyEvaluatorService for action: " + intent.getAction());
            return mBinder;
        }
        Log.w(
                TAG,
                "Unrecognized bind intent action: "
                        + (intent != null ? intent.getAction() : "null"));
        return null;
    }

    /**
     * Called when system_server unbinds from the service. Automatically triggers an idempotent
     * teardown sweep of all active scopes.
     */
    @CallSuper
    @Override
    public boolean onUnbind(@Nullable Intent intent) {
        Log.i(TAG, "onUnbind received: tearing down all active evaluation scopes");
        mBinder.closeAllActiveScopes();
        return super.onUnbind(intent);
    }

    /**
     * Called when the service is being destroyed by the system. Ensures any remaining active scopes
     * are closed cleanly.
     */
    @CallSuper
    @Override
    public void onDestroy() {
        Log.i(TAG, "onDestroy received: tearing down all active evaluation scopes");
        mBinder.closeAllActiveScopes();
        super.onDestroy();
    }

    /**
     * Factory method invoked on the main thread when a new client evaluation scope is opened.
     *
     * <p>Implementors should return a new concrete instance of {@link SafetyEvaluatorScope}
     * initialized with any scope-specific state, ML model contexts, or rule engines.
     *
     * @return A non-null {@link SafetyEvaluatorScope} instance to handle incoming events for the
     *     scope.
     */
    @MainThread
    @NonNull
    public abstract SafetyEvaluatorScope onOpenScope();

    /**
     * Private static Binder implementation coordinating IPC transport between system_server and the
     * host service.
     */
    private static final class SafetyEvaluatorServiceBinder extends ISafetyEvaluatorService.Stub {

        private final SafetyEvaluatorService mService;
        private final Handler mMainHandler;
        private final Object mActiveScopesLock = new Object();
        private final Object mPendingMonitorsLock = new Object();

        @GuardedBy("mActiveScopesLock")
        private final LongSparseArray<SafetyEvaluatorScope> mActiveScopes = new LongSparseArray<>();

        @GuardedBy("mPendingMonitorsLock")
        private final LongSparseArray<ArrayMap<String, EvaluationMonitor>> mPendingMonitors =
                new LongSparseArray<>();

        SafetyEvaluatorServiceBinder(
                @NonNull SafetyEvaluatorService service, @NonNull Handler mainHandler) {
            mService = Objects.requireNonNull(service);
            mMainHandler = Objects.requireNonNull(mainHandler);
        }

        @Override
        public void notifyScopeOpened(long scopeId) {
            int scopeCookie = (int) (scopeId ^ (scopeId >>> 32));
            Trace.asyncTraceBegin(Trace.TRACE_TAG_APP, "HostScope:" + scopeId, scopeCookie);
            Log.i(TAG, "notifyScopeOpened received: scopeId=" + scopeId);

            Runnable r =
                    () -> {
                        SafetyEvaluatorScope scope = null;
                        try {
                            scope = mService.onOpenScope();
                        } catch (Throwable t) {
                            Log.e(
                                    TAG,
                                    "Uncaught exception in onOpenScope for scopeId=" + scopeId,
                                    t);
                        }
                        if (scope != null) {
                            synchronized (mActiveScopesLock) {
                                mActiveScopes.put(scopeId, scope);
                            }
                            try {
                                scope.onOpen();
                            } catch (Throwable t) {
                                Log.e(
                                        TAG,
                                        "Uncaught exception in onOpen for scopeId=" + scopeId,
                                        t);
                            }
                        } else {
                            Log.w(TAG, "onOpenScope() returned null for scopeId=" + scopeId);
                            Trace.asyncTraceEnd(
                                    Trace.TRACE_TAG_APP, "HostScope:" + scopeId, scopeCookie);
                        }
                    };

            // Force to the main thread if not already on the main thread.
            if (Looper.myLooper() == Looper.getMainLooper()) {
                r.run();
            } else {
                mMainHandler.post(r);
            }
        }

        @Override
        public void evaluateEvent(
                long scopeId, SafetyEvent event, ISafetyEvaluatorCallback callback) {

            String eventId = event.getEventId();
            int cookie = eventId.hashCode();
            Trace.asyncTraceBegin(
                    Trace.TRACE_TAG_APP, "SafetyEvaluatorHost:Evaluate:" + eventId, cookie);
            Log.i(TAG, "evaluateEvent received: scopeId=" + scopeId + " eventId=" + eventId);

            EvaluationMonitor monitor =
                    new EvaluationMonitor(
                            () -> unregisterPendingMonitor(scopeId, eventId),
                            event,
                            eventId,
                            cookie,
                            callback);

            registerPendingMonitor(scopeId, eventId, monitor);

            Runnable r =
                    () -> {
                        SafetyEvaluatorScope scope;
                        synchronized (mActiveScopesLock) {
                            scope = mActiveScopes.get(scopeId);
                        }

                        if (scope == null || scope.isClosed()) {
                            monitor.abortBeforeDispatch(
                                    SafetyEvaluatorException.ERROR_INTERNAL,
                                    "Scope missing or closed for scopeId=" + scopeId);
                            return;
                        }

                        if (monitor.isCanceled()) {
                            monitor.abortBeforeDispatch(
                                    SafetyEvaluatorException.ERROR_CANCELLED,
                                    "Evaluation cancelled before dispatch");
                            return;
                        }

                        try {
                            scope.onEvaluateEvent(event, monitor.getCancellationSignal(), monitor);
                        } catch (Throwable t) {
                            Log.e(
                                    TAG,
                                    "Uncaught exception in onEvaluateEvent for eventId=" + eventId,
                                    t);
                            monitor.onDispatchException();
                        }
                    };
            if (Looper.myLooper() == Looper.getMainLooper()) {
                r.run();
            } else {
                mMainHandler.post(r);
            }
        }

        @Override
        public void cancelEvent(long scopeId, String eventId) {
            Log.i(TAG, "cancelEvent received: scopeId=" + scopeId + " eventId=" + eventId);
            EvaluationMonitor monitor = unregisterPendingMonitor(scopeId, eventId);
            if (monitor != null) {
                monitor.cancel();
            } else {
                Log.w(
                        TAG,
                        "cancelEvent received for untracked or already completed event: scopeId="
                                + scopeId
                                + " eventId="
                                + eventId);
            }
        }

        @Override
        public void notifyScopeClosed(long scopeId) {
            Log.i(TAG, "notifyScopeClosed received: scopeId=" + scopeId);
            if (Looper.myLooper() == Looper.getMainLooper()) {
                removeAndCloseScope(scopeId);
            } else {
                mMainHandler.post(() -> removeAndCloseScope(scopeId));
            }
        }

        private void registerPendingMonitor(
                long scopeId, @NonNull String eventId, @NonNull EvaluationMonitor monitor) {
            synchronized (mPendingMonitorsLock) {
                ArrayMap<String, EvaluationMonitor> map = mPendingMonitors.get(scopeId);
                if (map == null) {
                    map = new ArrayMap<>();
                    mPendingMonitors.put(scopeId, map);
                }
                map.put(eventId, monitor);
            }
        }

        @Nullable
        private EvaluationMonitor unregisterPendingMonitor(long scopeId, @NonNull String eventId) {
            synchronized (mPendingMonitorsLock) {
                ArrayMap<String, EvaluationMonitor> map = mPendingMonitors.get(scopeId);
                if (map != null) {
                    EvaluationMonitor monitor = map.remove(eventId);
                    if (map.isEmpty()) {
                        mPendingMonitors.remove(scopeId);
                    }
                    return monitor;
                }
                return null;
            }
        }

        /**
         * Atomically removes an active evaluation scope associated with the given ID and triggers
         * its teardown via {@link SafetyEvaluatorScope#close()}.
         */
        private void removeAndCloseScope(long scopeId) {
            int scopeCookie = (int) (scopeId ^ (scopeId >>> 32));
            SafetyEvaluatorScope scope;
            synchronized (mActiveScopesLock) {
                scope = mActiveScopes.get(scopeId);
                if (scope != null) {
                    mActiveScopes.remove(scopeId);
                }
            }
            ArrayMap<String, EvaluationMonitor> pendingMonitors;
            synchronized (mPendingMonitorsLock) {
                pendingMonitors = mPendingMonitors.get(scopeId);
                if (pendingMonitors != null) {
                    mPendingMonitors.remove(scopeId);
                }
            }
            if (pendingMonitors != null) {
                for (int i = 0; i < pendingMonitors.size(); i++) {
                    EvaluationMonitor monitor = pendingMonitors.valueAt(i);
                    if (monitor != null) {
                        monitor.cancel();
                    }
                }
            }
            if (scope != null) {
                try {
                    scope.close();
                } finally {
                    Trace.asyncTraceEnd(Trace.TRACE_TAG_APP, "HostScope:" + scopeId, scopeCookie);
                }
            }
        }

        /**
         * Idempotently tears down all active evaluation scopes when the host service unbinds or is
         * destroyed, ensuring in-flight signals are cancelled and per-scope resources are released.
         */
        void closeAllActiveScopes() {
            LongSparseArray<SafetyEvaluatorScope> scopesCopy;
            synchronized (mActiveScopesLock) {
                scopesCopy = mActiveScopes.clone();
                mActiveScopes.clear();
            }
            LongSparseArray<ArrayMap<String, EvaluationMonitor>> monitorsCopy;
            synchronized (mPendingMonitorsLock) {
                monitorsCopy = mPendingMonitors.clone();
                mPendingMonitors.clear();
            }

            for (int i = 0; i < monitorsCopy.size(); i++) {
                ArrayMap<String, EvaluationMonitor> map = monitorsCopy.valueAt(i);
                if (map != null) {
                    for (int j = 0; j < map.size(); j++) {
                        EvaluationMonitor monitor = map.valueAt(j);
                        if (monitor != null) {
                            monitor.cancel();
                        }
                    }
                }
            }

            Log.i(TAG, "Tearing down " + scopesCopy.size() + " active evaluation scope(s)");
            for (int i = 0; i < scopesCopy.size(); i++) {
                long scopeId = scopesCopy.keyAt(i);
                SafetyEvaluatorScope scope = scopesCopy.valueAt(i);
                int scopeCookie = (int) (scopeId ^ (scopeId >>> 32));
                if (scope != null) {
                    try {
                        scope.close();
                    } catch (Exception e) {
                        Log.e(TAG, "Error closing scope for scopeId=" + scopeId, e);
                    } finally {
                        Trace.asyncTraceEnd(
                                Trace.TRACE_TAG_APP, "HostScope:" + scopeId, scopeCookie);
                    }
                }
            }
        }
    }
}

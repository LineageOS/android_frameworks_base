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

package com.android.server.appinteraction;

import static com.android.extensions.safetyevaluator.SafetyEvaluationResult.DECISION_ALLOW;
import static com.android.extensions.safetyevaluator.SafetyEvaluationResult.DECISION_DENY;

import android.Manifest;
import android.annotation.EnforcePermission;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.app.AppInteractionException;
import android.app.AppInteractionManagerInternal;
import android.app.AppInteractionSession;
import android.app.IAppInteractionLifecycleListener;
import android.app.IAppInteractionSession;
import android.app.IAppInteractionSessionCreateCallback;
import android.app.IAppInteractionSessionUpdateCallback;
import android.content.Context;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.ArraySet;
import android.util.Slog;

import com.android.extensions.safetyevaluator.SafetyEvaluationResult;
import com.android.extensions.safetyevaluator.events.AppInteractionSessionCreateSafetyEvent;
import com.android.extensions.safetyevaluator.events.AppInteractionSessionUpdateSafetyEvent;
import com.android.extensions.safetyevaluator.events.SafetyEvent;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.infra.AndroidFuture;
import com.android.server.FgThread;
import com.android.server.appinteraction.safety.FutureSafetyEvaluationScope;
import com.android.server.appinteraction.safety.SafetyEvaluationExtensionsUtils;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

public final class AppInteractionSessionServer extends IAppInteractionSession.Stub {
    private static final String TAG = "AppInteractionSessionServer";
    private static final boolean DEBUG = Build.TYPE.equals("eng");

    private static final int CLOSED_REASON_UNSET = -1;

    private final Context mContext;
    private final int mTargetUserId;
    private final int mCallingUid;
    private final String mCallingPackageName;
    private final int mDisplayId;

    private final Object mAllowThisTimePackageNamesLock = new Object();
    @GuardedBy("mAllowThisTimePackageNamesLock")
    private final ArrayList<String> mAllowThisTimePackageNames;

    private final AtomicInteger mClosedReason = new AtomicInteger(CLOSED_REASON_UNSET);

    private final RemoteCallbackList<IAppInteractionLifecycleListener> mLifecycleListeners =
            new RemoteCallbackList<>();

    private final DeathRecipient mDeathRecipient = new SessionDeathRecipient(this);

    private final IBinder mCallerBinder;

    private final ServiceConfig mServiceConfig;

    @NonNull private final AppInteractionManagerInternal mAppInteractionManagerInternal;

    @Nullable private volatile FutureSafetyEvaluationScope mSafetyScope;

    private final Handler mHandler;
    private final Runnable mTimeoutRunnable =
            () -> closeSessionInternal(AppInteractionSession.CLOSE_REASON_TIMEOUT);

    private AppInteractionSessionServer(
            @NonNull Context context,
            int targetUserId,
            int callingUid,
            @NonNull String callingPackageName,
            int displayId,
            @NonNull ArrayList<String> allowThisTimePackageNames,
            @NonNull IBinder callerBinder,
            @NonNull ServiceConfig serviceConfig,
            @NonNull AppInteractionManagerInternal appInteractionManagerInternal) {
        mContext = Objects.requireNonNull(context);
        mTargetUserId = targetUserId;
        mCallingUid = callingUid;
        mCallingPackageName = Objects.requireNonNull(callingPackageName);
        mDisplayId = displayId;
        mAllowThisTimePackageNames = Objects.requireNonNull(allowThisTimePackageNames);
        mCallerBinder = Objects.requireNonNull(callerBinder);
        mServiceConfig = Objects.requireNonNull(serviceConfig);
        mAppInteractionManagerInternal = Objects.requireNonNull(appInteractionManagerInternal);
        mHandler = FgThread.getHandler();
    }

    private void startTimeout() {
        mHandler.postDelayed(mTimeoutRunnable, mServiceConfig.getSessionTimeoutMillis());
    }

    @Override
    @RequiresNoPermission
    public void close() {
        closeSessionInternal(AppInteractionSession.CLOSE_REASON_CALLER_INITIATED);
    }

    private void closeSessionInternal(int reason) {
        if (!mClosedReason.compareAndSet(CLOSED_REASON_UNSET, reason)) {
            return;
        }
        FutureSafetyEvaluationScope scope = mSafetyScope;
        if (scope != null) {
            mSafetyScope = null;
            // Close the safety evaluation scope to release resources when the session is closed.
            scope.close();
        }
        mHandler.removeCallbacks(mTimeoutRunnable);
        try {
            mCallerBinder.unlinkToDeath(mDeathRecipient, 0);
        } catch (NoSuchElementException e) {
            Slog.w(TAG, "Failed to unlink to death", e);
        }
        mLifecycleListeners.broadcast(
                listener -> {
                    try {
                        listener.onClosed(reason);
                    } catch (RemoteException e) {
                        Slog.w(TAG, "Failed to report session closed", e);
                    }
                });
        mLifecycleListeners.kill();
    }

    @Override
    @RequiresNoPermission
    public void addLifecycleListener(@NonNull IAppInteractionLifecycleListener listener) {
        int closedReason = mClosedReason.get();
        if (closedReason != CLOSED_REASON_UNSET) {
            try {
                // If the session is already closed, report the session closed immediately.
                listener.onClosed(closedReason);
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to report session closed", e);
            }
            return;
        }

        if (!mLifecycleListeners.register(listener)) {
            try {
                listener.onClosed(AppInteractionSession.CLOSE_REASON_UNKNOWN);
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to report session closed", e);
            }
        }
    }

    @Override
    @RequiresNoPermission
    public void removeLifecycleListener(@NonNull IAppInteractionLifecycleListener listener) {
        mLifecycleListeners.unregister(listener);
    }

    @Override
    @RequiresNoPermission
    public void update(
            @NonNull List<String> additionalTargetPackages,
            @NonNull Bundle extras,
            @NonNull IAppInteractionSessionUpdateCallback callback) {
        Objects.requireNonNull(additionalTargetPackages);
        Objects.requireNonNull(extras);
        Objects.requireNonNull(callback);

        if (mClosedReason.get() != CLOSED_REASON_UNSET) {
            try {
                callback.onError(
                        AppInteractionException.ERROR_UNKNOWN,
                        "Session is already closed. Failed to update session.");
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to send update callback", e);
            }
            return;
        }

        int callingUid = Binder.getCallingUid();
        if (callingUid != mCallingUid) {
            try {
                callback.onError(
                        AppInteractionException.ERROR_UNKNOWN,
                        "Caller uid "
                                + callingUid
                                + " does not match the session caller uid "
                                + mCallingUid);
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to send update callback", e);
            }
            return;
        }

        FutureSafetyEvaluationScope scope = mSafetyScope;
        if (scope != null) {
            AppInteractionSessionUpdateSafetyEvent event =
                    new AppInteractionSessionUpdateSafetyEvent.Builder(
                                    mCallingPackageName, additionalTargetPackages)
                            .setExtras(extras)
                            .build();
            scope.evaluateEvent(event)
                    .whenComplete(
                            (result, ex) -> {
                                if (ex != null) {
                                    Slog.w(
                                            TAG,
                                            "Safety evaluation on session update failed;"
                                                    + " failing open",
                                            ex);
                                    performUpdate(additionalTargetPackages, callback);
                                    return;
                                }
                                if (result != null && result.getDecisionCode() == DECISION_ALLOW) {
                                    performUpdate(additionalTargetPackages, callback);
                                } else {
                                    int decisionCode =
                                            result != null
                                                    ? result.getDecisionCode()
                                                    : DECISION_DENY;
                                    String reason =
                                            result != null ? result.getReason() : "Unknown";
                                    try {
                                        callback.onError(
                                                AppInteractionException.ERROR_UNKNOWN,
                                                "Session update is blocked by safety policy."
                                                        + " Decision code: "
                                                        + decisionCode
                                                        + (reason.isEmpty()
                                                                ? ""
                                                                : ". Reason: " + reason));
                                    } catch (RemoteException re) {
                                        Slog.w(TAG, "Failed to send update callback", re);
                                    }
                                }
                            });
        } else {
            performUpdate(additionalTargetPackages, callback);
        }
    }

    private void performUpdate(
            @NonNull List<String> additionalTargetPackages,
            @NonNull IAppInteractionSessionUpdateCallback callback) {
        if (mClosedReason.get() != CLOSED_REASON_UNSET) {
            try {
                callback.onError(
                        AppInteractionException.ERROR_UNKNOWN,
                        "Session is already closed. Failed to update session.");
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to send update callback", e);
            }
            return;
        }
        ArraySet<String> curAllowThisTimePackageNames = new ArraySet<>();
        synchronized (mAllowThisTimePackageNamesLock) {
            curAllowThisTimePackageNames.addAll(mAllowThisTimePackageNames);
        }
        ArrayList<String> requestableAdditionalTargetPackages = new ArrayList<>();
        for (int i = 0; i < additionalTargetPackages.size(); i++) {
            String targetPackageName = additionalTargetPackages.get(i);
            if (!curAllowThisTimePackageNames.contains(targetPackageName)) {
                requestableAdditionalTargetPackages.add(targetPackageName);
            }
        }

        final long token = Binder.clearCallingIdentity();
        try {
            AppInteractionAccessRequestHelper.checkAccessAndRequestIfNeeded(
                    mAppInteractionManagerInternal,
                    mCallingPackageName,
                    requestableAdditionalTargetPackages,
                    mTargetUserId,
                    mDisplayId,
                    AppInteractionExecutors.THREAD_POOL_EXECUTOR,
                    new AppInteractionAccessRequestHelper.AccessRequestCallback() {
                        @Override
                        public void onSuccess(@NonNull List<String> allowThisTimePackageNames) {
                            synchronized (mAllowThisTimePackageNamesLock) {
                                mAllowThisTimePackageNames.addAll(allowThisTimePackageNames);
                            }
                            try {
                                callback.onUpdated();
                            } catch (RemoteException e) {
                                Slog.w(TAG, "Failed to send update callback", e);
                            }
                        }

                        @Override
                        public void onPending(@NonNull IntentSender intentSender) {
                            try {
                                callback.onUpdatePending(intentSender);
                            } catch (RemoteException e) {
                                Slog.w(TAG, "Failed to send pending callback", e);
                            }
                        }

                        @Override
                        public void onError(int errorCode, @NonNull String errorMessage) {
                            try {
                                callback.onError(errorCode, errorMessage);
                            } catch (RemoteException e) {
                                Slog.w(TAG, "Failed to send error callback", e);
                            }
                        }
                    });
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @Override
    @EnforcePermission(Manifest.permission.MANAGE_APP_INTERACTION_ACCESS)
    public boolean checkAccess(
            @NonNull String interactorPackageName, @NonNull String targetPackageName, int userId) {
        checkAccess_enforcePermission();
        validateInteractorPackage(interactorPackageName);
        if (!mAppInteractionManagerInternal.isAppInteractionUserControlSupported()) {
            if (DEBUG) {
                Slog.d(TAG, "App Interaction user control is not supported on this device. "
                        + "Fail open.");
            }
            return true;
        }
        if (interactorPackageName.equals(targetPackageName)) {
            return true;
        }
        int accessState =
                mAppInteractionManagerInternal.checkAccess(
                        interactorPackageName, targetPackageName, userId,
                        /* allowCompatGranted= */ true);
        boolean allowedThisTime;
        synchronized (mAllowThisTimePackageNamesLock) {
            allowedThisTime = mAllowThisTimePackageNames.contains(targetPackageName);
        }
        if (allowedThisTime) {
            if (accessState == AppInteractionManagerInternal.ACCESS_DENIED) {
                // The access has been overridden by user even when they originally allowed the
                // access for this session.
                return false;
            }
            return true;
        }

        if (accessState == mAppInteractionManagerInternal.ACCESS_ALLOWED) {
            return true;
        } else if (accessState == mAppInteractionManagerInternal.ACCESS_REQUESTABLE
                || accessState == mAppInteractionManagerInternal.ACCESS_DENIED) {
            return false;
        } else {
            Slog.w(TAG, "Unknown access state: " + accessState);
            return false;
        }
    }

    private void validateInteractorPackage(@NonNull String interactorPackageName) {
        final long token = Binder.clearCallingIdentity();
        try {
            UserHandle selfUserHandle = UserHandle.getUserHandleForUid(mCallingUid);
            Context selfUserContext =
                    mContext.createContextAsUser(selfUserHandle, /* flags= */ 0);
            int interactorUid = getPackageUid(selfUserContext, interactorPackageName);
            if (interactorUid != mCallingUid) {
                throw new SecurityException(
                        "Interactor package [" + interactorPackageName + "] does not match the"
                                + " session owner uid "
                                + mCallingUid);
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    /**
     * Evaluates a safety event within this session's safety evaluation scope.
     *
     * @param event The safety event to evaluate.
     * @param cancellationSignal A signal to cancel the safety evaluation, or {@code null}.
     * @return An {@link AndroidFuture} containing the {@link SafetyEvaluationResult},
     *         or {@code null} if safety evaluation is not active on this session (e.g.
     *         disabled or optional extension library not installed).
     */
    @Nullable
    public AndroidFuture<SafetyEvaluationResult> evaluateSafetyEvent(
            @NonNull SafetyEvent event,
            @Nullable CancellationSignal cancellationSignal) {
        FutureSafetyEvaluationScope scope = mSafetyScope;
        if (scope == null) {
            return null;
        }
        return scope.evaluateEvent(event, cancellationSignal);
    }

    /**
     * Evaluates a safety event on this session's safety scope.
     *
     * @param event The safety event to evaluate.
     * @return Future with evaluation result, or {@code null} if evaluation is not possible (e.g.
     *         disabled or optional extension library not installed).
     */
    @Nullable
    public AndroidFuture<SafetyEvaluationResult> evaluateSafetyEvent(
            @NonNull SafetyEvent event) {
        return evaluateSafetyEvent(event, /* cancellationSignal= */ null);
    }

    private int getPackageUid(@NonNull Context context, @NonNull String packageName) {
        try {
            return context.getPackageManager().getPackageUid(packageName, /* flags= */ 0);
        } catch (PackageManager.NameNotFoundException e) {
            return Process.INVALID_UID;
        }
    }

    /**
     * Starts an app interaction session server.
     *
     * @param context The context.
     * @param targetUserId The user id of the target.
     * @param callingUid The uid of the caller.
     * @param callingPackageName The package name of the caller.
     * @param displayId The display id.
     * @param targetPackages The list of target packages for this session.
     * @param allowThisTimePackageNames The package names that are allowed this time.
     * @param callerBinder The binder of the caller.
     * @param serviceConfig The service config.
     * @param appInteractionManagerInternal The app interaction manager internal.
     * @param extras Optional extras bundle.
     * @param callback The callback to notify when the session is created or an error occurs.
     */
    public static void startSession(
            @NonNull Context context,
            int targetUserId,
            int callingUid,
            @NonNull String callingPackageName,
            int displayId,
            @NonNull List<String> targetPackages,
            @NonNull ArrayList<String> allowThisTimePackageNames,
            @NonNull IBinder callerBinder,
            @NonNull ServiceConfig serviceConfig,
            @NonNull AppInteractionManagerInternal appInteractionManagerInternal,
            @NonNull Bundle extras,
            @NonNull IAppInteractionSessionCreateCallback callback) {
        AppInteractionSessionServer session =
                new AppInteractionSessionServer(
                        context,
                        targetUserId,
                        callingUid,
                        callingPackageName,
                        displayId,
                        allowThisTimePackageNames,
                        callerBinder,
                        serviceConfig,
                        appInteractionManagerInternal);
        try {
            callerBinder.linkToDeath(session.mDeathRecipient, 0);
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to link to death", e);
            try {
                callback.onError(AppInteractionException.ERROR_UNKNOWN, "Failed to link to death");
            } catch (RemoteException re) {
                Slog.w(TAG, "Failed to send error callback", re);
            }
            return;
        }

        if (!SafetyEvaluationExtensionsUtils.isSafetyEvaluatorEnabled(context)) {
            session.finishSessionStart(callback);
            return;
        }

        AppInteractionSessionCreateSafetyEvent event =
                new AppInteractionSessionCreateSafetyEvent.Builder(
                                callingPackageName, targetPackages)
                        .setExtras(extras)
                        .build();

        FutureSafetyEvaluationScope.openScope(context, FgThread.getExecutor())
                .thenCompose(
                        scope -> {
                            session.mSafetyScope = scope;
                            // Check if the caller died while openScope was in-flight (which
                            // triggers SessionDeathRecipient.binderDied -> closeSessionInternal).
                            if (session.mClosedReason.get() != CLOSED_REASON_UNSET) {
                                session.mSafetyScope = null;
                                if (scope != null) {
                                    scope.close();
                                }
                                AndroidFuture<SafetyEvaluationResult> future =
                                        new AndroidFuture<>();
                                future.completeExceptionally(
                                        new IllegalStateException("Session is already closed"));
                                return future;
                            }
                            return scope.evaluateEvent(event);
                        })
                .whenComplete(
                        (result, ex) -> {
                            // Check if the caller died while evaluation was in-flight (which
                            // triggers SessionDeathRecipient.binderDied -> closeSessionInternal).
                            if (session.mClosedReason.get() != CLOSED_REASON_UNSET) {
                                try {
                                    callback.onError(
                                            AppInteractionException.ERROR_UNKNOWN,
                                            "Session is already closed. Failed to create session.");
                                } catch (RemoteException re) {
                                    Slog.w(TAG, "Failed to send error callback", re);
                                }
                                return;
                            }
                            if (ex != null) {
                                Slog.w(
                                        TAG,
                                        "Safety evaluation on session create failed;"
                                                + " failing open",
                                        ex);
                                session.finishSessionStart(callback);
                                return;
                            }
                            if (result != null && result.getDecisionCode() == DECISION_ALLOW) {
                                session.finishSessionStart(callback);
                            } else {
                                session.closeSessionInternal(
                                        AppInteractionSession.CLOSE_REASON_UNKNOWN);
                                int decisionCode =
                                        result != null
                                                ? result.getDecisionCode()
                                                : DECISION_DENY;
                                String reason =
                                        result != null ? result.getReason() : "Unknown";
                                try {
                                    callback.onError(
                                            AppInteractionException.ERROR_UNKNOWN,
                                            "Session creation is blocked by safety policy."
                                                    + " Decision code: "
                                                    + decisionCode
                                                    + (reason.isEmpty()
                                                            ? ""
                                                            : ". Reason: " + reason));
                                } catch (RemoteException re) {
                                    Slog.w(TAG, "Failed to send error callback", re);
                                }
                            }
                        });
    }

    private void finishSessionStart(@NonNull IAppInteractionSessionCreateCallback callback) {
        startTimeout();
        try {
            callback.onSessionCreated(this);
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to send session callback", e);
            closeSessionInternal(AppInteractionSession.CLOSE_REASON_UNKNOWN);
        }
    }

    private static final class SessionDeathRecipient implements DeathRecipient {
        // Using a weak reference inside a static class to avoid memory leak when developer doesn't
        // call close().
        private final WeakReference<AppInteractionSessionServer> mSessionWeakRef;

        SessionDeathRecipient(AppInteractionSessionServer session) {
            mSessionWeakRef = new WeakReference<>(session);
        }

        @Override
        public void binderDied() {
            AppInteractionSessionServer session = mSessionWeakRef.get();
            if (session != null) {
                session.closeSessionInternal(AppInteractionSession.CLOSE_REASON_UNKNOWN);
            }
        }
    }
}

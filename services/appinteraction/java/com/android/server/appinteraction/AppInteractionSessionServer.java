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

import android.Manifest;
import android.annotation.EnforcePermission;
import android.app.AppInteractionException;
import android.app.AppInteractionManagerInternal;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.app.AppInteractionSession;
import android.app.IAppInteractionSession;
import android.app.IAppInteractionSessionUpdateCallback;
import android.app.IAppInteractionLifecycleListener;
import android.content.Context;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.ArraySet;
import android.util.Slog;
import com.android.internal.annotations.GuardedBy;
import com.android.server.FgThread;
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
            @NonNull IAppInteractionSessionUpdateCallback callback) {
        Objects.requireNonNull(additionalTargetPackages);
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
     * @param targetUserId The user id of the target.
     * @param callingUid The uid of the caller.
     * @param allowThisTimePackageNames The package names that are allowed this time.
     * @param callerBinder The binder of the caller.
     * @param serviceConfig The service config.
     * @param appInteractionManagerInternal The app interaction manager internal.
     * @return The app interaction session if successful, null otherwise.
     */
    @Nullable
    public static AppInteractionSessionServer startSession(
            @NonNull Context context,
            int targetUserId,
            int callingUid,
            @NonNull String callingPackageName,
            int displayId,
            @NonNull ArrayList<String> allowThisTimePackageNames,
            @NonNull IBinder callerBinder,
            @NonNull ServiceConfig serviceConfig,
            @NonNull AppInteractionManagerInternal appInteractionManagerInternal) {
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
            return null;
        }
        session.startTimeout();
        return session;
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

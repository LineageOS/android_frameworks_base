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

package com.android.server.appfunctions.session;

import static android.app.appfunctions.AppFunctionException.ERROR_FUNCTION_NOT_FOUND;
import static android.app.appfunctions.AppFunctionException.ERROR_SYSTEM_ERROR;
import static com.android.server.appfunctions.AppFunctionExecutors.THREAD_POOL_EXECUTOR;
import static com.android.server.appfunctions.CallerValidator.CAN_EXECUTE_APP_FUNCTIONS_DENIED;
import static com.android.server.appfunctions.CallerValidator.CAN_EXECUTE_APP_FUNCTIONS_DENIED_NOT_ALLOWLISTED;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.annotation.WorkerThread;
import android.app.IUriGrantsManager;
import android.app.appfunctions.AppFunctionActivityId;
import android.app.appfunctions.AppFunctionException;
import android.app.appfunctions.AppFunctionManagerHelper.AppFunctionNotFoundException;
import android.app.appfunctions.AppFunctionMetadata;
import android.app.appfunctions.AppFunctionName;
import android.app.appfunctions.AppFunctionStaticMetadataHelper;
import android.app.appfunctions.AppFunctionUriGrant;
import android.app.appfunctions.ExecuteAppFunctionAidlRequest;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.app.appfunctions.IAppFunctionService;
import android.app.appfunctions.IAppFunctionSession;
import android.app.appfunctions.IAppFunctionSessionLifecycleCallback;
import android.app.appfunctions.ICancellationCallback;
import android.app.appfunctions.IExecuteAppFunctionCallback;
import android.app.appfunctions.SafeOneTimeExecuteAppFunctionCallback;
import android.app.appsearch.AppSearchManager;
import android.app.appsearch.AppSearchManager.SearchContext;
import android.app.appsearch.AppSearchResult;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.SigningInfo;
import android.os.Binder;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.IBinder;
import android.os.IBinder.DeathRecipient;
import android.os.ICancellationSignal;
import android.os.Handler;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.SparseArray;
import android.util.Slog;

import com.android.internal.infra.AndroidFuture;
import com.android.server.FgThread;
import com.android.server.IoThread;
import com.android.server.appfunctions.AppFunctionRequestResponseLogger;
import com.android.server.appfunctions.AppFunctionsLoggerWrapper;
import com.android.server.appfunctions.AppSearchException;
import com.android.server.appfunctions.CallerValidator;
import com.android.server.appfunctions.FutureAppSearchSession;
import com.android.server.appfunctions.FutureAppSearchSessionImpl;
import com.android.server.appfunctions.FutureGlobalSearchSession;
import com.android.server.appfunctions.RemoteServiceCaller;
import com.android.server.appfunctions.RunAppFunctionServiceCallback;
import com.android.server.appfunctions.ServiceConfig;
import com.android.server.appfunctions.ServiceHelper;
import com.android.server.appfunctions.dynamic.MultiUserDynamicAppFunctionRegistry;
import com.android.server.appfunctions.dynamic.RegistrationScopeId;
import com.android.server.appfunctions.reader.AppFunctionMetadataReader;
import com.android.server.appinteraction.AppInteractionService;
import com.android.server.appfunctions.ExecuteAppFunctionHelper;

import java.lang.ref.WeakReference;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Implementation of the remote AppFunctionSession. */
public final class AppFunctionSessionImpl extends IAppFunctionSession.Stub {
    private static final String TAG = "AppFunctionSessionImpl";

    private final SessionIdentity mSessionIdentity;
    private final IAppFunctionSessionLifecycleCallback mLifecycleCallback;

    private AtomicBoolean mClosed = new AtomicBoolean(false);

    private final DeathRecipient mDeathRecipient = new SessionDeathRecipient(this);

    private final Context mContext;
    private final CallerValidator mCallerValidator;
    private final AppFunctionsLoggerWrapper mLoggerWrapper;
    private final MultiUserDynamicAppFunctionRegistry mDynamicAppFunctionRegistry;
    private final AppFunctionMetadataReader mAppFunctionMetadataReader;
    private final AppFunctionRequestResponseLogger mRequestResponseLogger;
    private final ExecuteAppFunctionHelper mExecutionHelper;

    private final Handler mHandler;
    private final Runnable mTimeoutRunnable = this::close;

    public AppFunctionSessionImpl(
            @NonNull SessionIdentity sessionIdentity,
            @NonNull Context context,
            @NonNull CallerValidator callerValidator,
            @NonNull AppFunctionsLoggerWrapper loggerWrapper,
            @NonNull MultiUserDynamicAppFunctionRegistry dynamicAppFunctionRegistry,
            @NonNull AppFunctionMetadataReader appFunctionMetadataReader,
            @Nullable AppFunctionRequestResponseLogger requestResponseLogger,
            @NonNull ExecuteAppFunctionHelper executionHelper,
            @NonNull ServiceConfig serviceConfig,
            @NonNull IAppFunctionSessionLifecycleCallback lifecycleCallback) {
        mSessionIdentity = Objects.requireNonNull(sessionIdentity);
        mLifecycleCallback = Objects.requireNonNull(lifecycleCallback);
        mContext = Objects.requireNonNull(context);
        mCallerValidator = Objects.requireNonNull(callerValidator);
        mLoggerWrapper = Objects.requireNonNull(loggerWrapper);
        mDynamicAppFunctionRegistry = Objects.requireNonNull(dynamicAppFunctionRegistry);
        mAppFunctionMetadataReader = Objects.requireNonNull(appFunctionMetadataReader);
        mRequestResponseLogger = requestResponseLogger;
        mExecutionHelper = Objects.requireNonNull(executionHelper);

        mHandler = FgThread.getHandler();
        mHandler.postDelayed(mTimeoutRunnable, serviceConfig.getSessionTimeoutMillis());

        try {
            mLifecycleCallback.asBinder().linkToDeath(mDeathRecipient, 0);
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to link to death", e);
        }
    }

    @PermissionManuallyEnforced
    @Override
    public ICancellationSignal executeAppFunction(
            @NonNull ExecuteAppFunctionAidlRequest requestInternal,
            @NonNull IExecuteAppFunctionCallback executeAppFunctionCallback) {
        if (!android.permission.flags.Flags.appInteractionAccessControlEnabled()) {
            try {
                executeAppFunctionCallback.onError(
                        new AppFunctionException(
                                AppFunctionException.ERROR_SYSTEM_ERROR, "API is not enabled."));
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to call executeAppFunctionCallback.onError", e);
            }
            return CancellationSignal.createTransport();
        }
        Objects.requireNonNull(requestInternal);
        Objects.requireNonNull(executeAppFunctionCallback);

        if (mClosed.get()) {
            try {
                executeAppFunctionCallback.onError(
                        new AppFunctionException(
                                AppFunctionException.ERROR_SYSTEM_ERROR, "Session is closed."));
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to call executeAppFunctionCallback.onError", e);
            }
            return null;
        }

        int callingUid = Binder.getCallingUid();
        int callingPid = Binder.getCallingPid();

        final SafeOneTimeExecuteAppFunctionCallback safeExecuteAppFunctionCallback =
                initializeSafeExecuteAppFunctionCallback(
                        requestInternal, executeAppFunctionCallback, callingUid);

        String validatedCallingPackage;
        try {
            validatedCallingPackage =
                    mCallerValidator.validateCallingPackage(requestInternal.getCallingPackage());
            mCallerValidator.verifyTargetUserHandle(
                    requestInternal.getUserHandle(), validatedCallingPackage);
        } catch (SecurityException exception) {
            safeExecuteAppFunctionCallback.onError(
                    new AppFunctionException(
                            AppFunctionException.ERROR_DENIED, exception.getMessage()));
            return null;
        }

        SessionIdentity callingSessionIdentity =
                new SessionIdentity(
                        requestInternal.getCallingPackage(),
                        callingUid,
                        requestInternal.getUserHandle().getIdentifier());
        if (!callingSessionIdentity.equals(mSessionIdentity)) {
            safeExecuteAppFunctionCallback.onError(
                    new AppFunctionException(
                            AppFunctionException.ERROR_DENIED,
                            "Caller identify does not match the session identity. Expect: "
                                    + mSessionIdentity
                                    + " but got: "
                                    + callingSessionIdentity));
            return null;
        }

        ICancellationSignal localCancelTransport = CancellationSignal.createTransport();

        THREAD_POOL_EXECUTOR.execute(
                () -> {
                    try {
                        executeAppFunctionInternal(
                                requestInternal,
                                callingUid,
                                callingPid,
                                localCancelTransport,
                                safeExecuteAppFunctionCallback,
                                executeAppFunctionCallback.asBinder());
                    } catch (Exception e) {
                        safeExecuteAppFunctionCallback.onError(
                                ExecuteAppFunctionHelper.mapExceptionToExecuteAppFunctionResponse(
                                        e));
                    }
                });
        return localCancelTransport;
    }

    @WorkerThread
    private void executeAppFunctionInternal(
            @NonNull ExecuteAppFunctionAidlRequest requestInternal,
            int callingUid,
            int callingPid,
            @NonNull ICancellationSignal localCancelTransport,
            @NonNull SafeOneTimeExecuteAppFunctionCallback safeExecuteAppFunctionCallback,
            @NonNull IBinder callerBinder) {
        UserHandle targetUser = requestInternal.getUserHandle();
        UserHandle callingUser = UserHandle.getUserHandleForUid(callingUid);
        if (!mCallerValidator.verifyEnterprisePolicyIsAllowed(callingUser, targetUser)) {
            safeExecuteAppFunctionCallback.onError(
                    new AppFunctionException(
                            AppFunctionException.ERROR_ENTERPRISE_POLICY_DISALLOWED,
                            "Cannot run on a user with a restricted enterprise policy"));
            return;
        }
        String targetPackageName = requestInternal.getClientRequest().getTargetPackageName();
        if (TextUtils.isEmpty(targetPackageName)) {
            safeExecuteAppFunctionCallback.onError(
                    new AppFunctionException(
                            AppFunctionException.ERROR_INVALID_ARGUMENT,
                            "Target package name cannot be empty."));
            return;
        }

        mCallerValidator
                .verifyCallerCanExecuteAppFunction(
                        callingUid,
                        callingPid,
                        targetUser,
                        requestInternal.getCallingPackage(),
                        targetPackageName,
                        requestInternal.getClientRequest().getFunctionIdentifier())
                .thenCompose(
                        canExecuteResult -> {
                            if (canExecuteResult == CAN_EXECUTE_APP_FUNCTIONS_DENIED) {
                                return AndroidFuture.failedFuture(
                                        new SecurityException(
                                                "Caller does not have permission to execute the"
                                                        + " appfunction"));
                            }
                            if (canExecuteResult
                                    == CAN_EXECUTE_APP_FUNCTIONS_DENIED_NOT_ALLOWLISTED) {
                                return AndroidFuture.failedFuture(
                                        new SecurityException(
                                                "Caller "
                                                        + requestInternal.getCallingPackage()
                                                        + " is not allowed to call "
                                                        + targetPackageName));
                            }
                            // TODO(b/526928327): Check the per-app control state.

                            mExecutionHelper.validateExecuteAppFunctionRequestTargetScope(
                                    requestInternal.getClientRequest(),
                                    targetPackageName,
                                    targetUser);

                            return isAppFunctionEnabledInternal(
                                            requestInternal
                                                    .getClientRequest()
                                                    .getFunctionIdentifier(),
                                            requestInternal
                                                    .getClientRequest()
                                                    .getTargetPackageName(),
                                            getAppSearchManagerAsUser(
                                                    requestInternal.getUserHandle()),
                                            targetUser.getIdentifier())
                                    .thenApply(
                                            isEnabled -> {
                                                if (!isEnabled) {
                                                    throw new ExecuteAppFunctionHelper
                                                            .DisabledAppFunctionException(
                                                            "The app function is disabled");
                                                }
                                                return canExecuteResult;
                                            });
                        })
                .thenAccept(
                        canExecuteResult -> {
                            if (mAppFunctionMetadataReader.isDynamicFunction(
                                    targetPackageName,
                                    requestInternal.getClientRequest().getFunctionIdentifier(),
                                    targetUser)) {
                                mExecutionHelper.maybeGrantImplicitAccess(
                                        callingUid,
                                        /* causingIntent= */ null,
                                        targetUser,
                                        targetPackageName);
                                mDynamicAppFunctionRegistry.executeAppFunction(
                                        requestInternal,
                                        safeExecuteAppFunctionCallback,
                                        localCancelTransport);
                            } else {
                                mExecutionHelper.executeMultiServiceAppFunctionInternal(
                                        requestInternal,
                                        callingUid,
                                        localCancelTransport,
                                        safeExecuteAppFunctionCallback,
                                        callerBinder,
                                        canExecuteResult,
                                        targetPackageName);
                            }
                        })
                .exceptionally(
                        ex -> {
                            safeExecuteAppFunctionCallback.onError(
                                    ExecuteAppFunctionHelper
                                            .mapExceptionToExecuteAppFunctionResponse(ex));
                            return null;
                        });
    }

    private CompletableFuture<Boolean> isAppFunctionEnabledInternal(
            @NonNull String functionIdentifier,
            @NonNull String targetPackage,
            @NonNull AppSearchManager appSearchManager,
            int userId) {
        FutureGlobalSearchSession futureSession =
                new FutureGlobalSearchSession(appSearchManager, Runnable::run);
        return mAppFunctionMetadataReader
                .getAppFunctionEnabledState(
                        futureSession,
                        new AppFunctionName(targetPackage, functionIdentifier),
                        userId)
                .thenApply(AppFunctionMetadataReader.AppFunctionEnabledState::isEffectivelyEnabled)
                .whenComplete(
                        (isEnabled, exception) -> {
                            futureSession.close();
                        });
    }

    private AppSearchManager getAppSearchManagerAsUser(@NonNull UserHandle userHandle) {
        return mContext.createContextAsUser(userHandle, /* flags= */ 0)
                .getSystemService(AppSearchManager.class);
    }

    private SafeOneTimeExecuteAppFunctionCallback initializeSafeExecuteAppFunctionCallback(
            @NonNull ExecuteAppFunctionAidlRequest requestInternal,
            @NonNull IExecuteAppFunctionCallback executeAppFunctionCallback,
            int callingUid) {
        final @AppFunctionMetadata.AppFunctionType int appFunctionType =
                mAppFunctionMetadataReader.getAppFunctionType(
                        requestInternal.getClientRequest().getTargetPackageName(),
                        requestInternal.getClientRequest().getFunctionIdentifier(),
                        requestInternal.getUserHandle());

        return new SafeOneTimeExecuteAppFunctionCallback(
                executeAppFunctionCallback,
                new SafeOneTimeExecuteAppFunctionCallback.BeforeCompletionCallback() {
                    @Override
                    public void beforeOnSuccess(@NonNull ExecuteAppFunctionResponse result) {
                        mExecutionHelper.grantTemporaryUriPermissions(
                                requestInternal, result, callingUid);
                    }
                },
                new SafeOneTimeExecuteAppFunctionCallback.CompletionCallback() {
                    @Override
                    public void finalizeOnSuccess(
                            @NonNull ExecuteAppFunctionResponse result,
                            long executionStartTimeMillis) {
                        logRequestResponse(requestInternal, result, /* exception= */ null);
                        mLoggerWrapper.logAppFunctionSuccess(
                                requestInternal,
                                result,
                                callingUid,
                                executionStartTimeMillis,
                                appFunctionType);
                        mExecutionHelper.recordAppFunctionInteraction(requestInternal);
                    }

                    @Override
                    public void finalizeOnError(
                            @NonNull AppFunctionException error, long executionStartTimeMillis) {
                        logRequestResponse(requestInternal, /* response= */ null, error);
                        mLoggerWrapper.logAppFunctionError(
                                requestInternal,
                                error.getErrorCode(),
                                callingUid,
                                executionStartTimeMillis,
                                appFunctionType);
                        mExecutionHelper.recordAppFunctionInteraction(requestInternal);
                    }
                });
    }

    private void logRequestResponse(
            @NonNull ExecuteAppFunctionAidlRequest request,
            @Nullable ExecuteAppFunctionResponse response,
            @Nullable AppFunctionException exception) {
        if (!Build.isDebuggable()) {
            return;
        }
        if (mRequestResponseLogger != null) {
            IoThread.getExecutor()
                    .execute(
                            () ->
                                    mRequestResponseLogger.log(
                                            request.getClientRequest(), response, exception));
        }
    }

    @RequiresNoPermission
    @Override
    public void close() {
        if (!android.permission.flags.Flags.appInteractionAccessControlEnabled()) {
            return;
        }
        if (mClosed.getAndSet(true)) {
            return;
        }
        if (mHandler != null) {
            mHandler.removeCallbacks(mTimeoutRunnable);
        }
        try {
            mLifecycleCallback.asBinder().unlinkToDeath(mDeathRecipient, 0);
        } catch (NoSuchElementException e) {
            Slog.w(TAG, "Failed to unlink to death", e);
        }
        try {
            mLifecycleCallback.onSessionClosed();
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to report session closed", e);
        }
    }

    @RequiresNoPermission
    @Override
    protected void finalize() throws Throwable {
        try {
            // Handle the case when the instance is GCed to prevent DeathRecipient memory leak.
            close();
        } finally {
            super.finalize();
        }
    }

    public static final class SessionIdentity {
        private final String callingPackage;
        private final int callingUid;
        private final int targetUserId;

        public SessionIdentity(@NonNull String callingPackage, int callingUid, int targetUserId) {
            this.callingPackage = Objects.requireNonNull(callingPackage);
            this.callingUid = callingUid;
            this.targetUserId = targetUserId;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            SessionIdentity that = (SessionIdentity) o;
            return callingUid == that.callingUid
                    && targetUserId == that.targetUserId
                    && Objects.equals(callingPackage, that.callingPackage);
        }

        @Override
        public int hashCode() {
            return Objects.hash(callingPackage, callingUid, targetUserId);
        }

        @Override
        public String toString() {
            return "SessionIdentity{"
                    + "callingPackage='"
                    + callingPackage
                    + '\''
                    + ", callingUid="
                    + callingUid
                    + ", targetUserId="
                    + targetUserId
                    + '}';
        }
    }

    private static final class SessionDeathRecipient implements DeathRecipient {
        // Using a weak reference inside a static class to avoid memory leak when developer doesn't
        // call close().
        private final WeakReference<AppFunctionSessionImpl> mSessionWeakRef;

        SessionDeathRecipient(AppFunctionSessionImpl session) {
            mSessionWeakRef = new WeakReference<>(session);
        }

        @Override
        public void binderDied() {
            AppFunctionSessionImpl session = mSessionWeakRef.get();
            if (session != null) {
                session.close();
            }
        }
    }
}

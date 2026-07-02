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

package com.android.server.appfunctions;

import static android.app.appfunctions.AppFunctionException.ERROR_FUNCTION_NOT_FOUND;
import static android.app.appfunctions.AppFunctionException.ERROR_SYSTEM_ERROR;

import android.annotation.NonNull;
import android.annotation.Nullable;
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
import android.app.appfunctions.ICancellationCallback;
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
import android.os.CancellationSignal;
import android.os.IBinder;
import android.os.ICancellationSignal;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Slog;

import com.android.server.appfunctions.dynamic.MultiUserDynamicAppFunctionRegistry;
import com.android.server.appfunctions.dynamic.RegistrationScopeId;
import com.android.server.appfunctions.reader.AppFunctionMetadataReader;
import com.android.server.appinteraction.AppInteractionService;
import com.android.server.uri.UriGrantsManagerInternal;

import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Helper class to consolidate the low risk shared execution logic between {@link
 * AppFunctionManagerServiceImpl} and {@link
 * com.android.server.appfunctions.session.AppFunctionSessionImpl}.
 */
public class ExecuteAppFunctionHelper {
    private static final String TAG = ExecuteAppFunctionHelper.class.getSimpleName();

    private final Context mContext;
    private final PackageManagerInternal mPackageManagerInternal;
    private final IUriGrantsManager mUriGrantsManager;
    private final IBinder mPermissionOwner;
    @Nullable private final AppInteractionService mAppInteractionService;
    private final RemoteServiceCaller<IAppFunctionService> mRemoteServiceCaller;
    private final ServiceConfig mServiceConfig;
    private final AppFunctionMetadataReader mAppFunctionMetadataReader;
    private final ServiceHelper mInternalServiceHelper;
    private final MultiUserDynamicAppFunctionRegistry mDynamicAppFunctionRegistry;
    private final Executor mExecutor;

    public ExecuteAppFunctionHelper(
            @NonNull Context context,
            @NonNull PackageManagerInternal packageManagerInternal,
            @NonNull IUriGrantsManager uriGrantsManager,
            @NonNull UriGrantsManagerInternal uriGrantsManagerInternal,
            @Nullable AppInteractionService appInteractionService,
            @NonNull RemoteServiceCaller<IAppFunctionService> remoteServiceCaller,
            @NonNull ServiceConfig serviceConfig,
            @NonNull AppFunctionMetadataReader appFunctionMetadataReader,
            @NonNull ServiceHelper internalServiceHelper,
            @NonNull MultiUserDynamicAppFunctionRegistry dynamicAppFunctionRegistry,
            @NonNull Executor executor) {
        mContext = Objects.requireNonNull(context);
        mPackageManagerInternal = Objects.requireNonNull(packageManagerInternal);
        mUriGrantsManager = Objects.requireNonNull(uriGrantsManager);
        mPermissionOwner =
                Objects.requireNonNull(
                        uriGrantsManagerInternal.newUriPermissionOwner("appfunctions"));
        mAppInteractionService = appInteractionService;
        mRemoteServiceCaller = Objects.requireNonNull(remoteServiceCaller);
        mServiceConfig = Objects.requireNonNull(serviceConfig);
        mAppFunctionMetadataReader = Objects.requireNonNull(appFunctionMetadataReader);
        mInternalServiceHelper = Objects.requireNonNull(internalServiceHelper);
        mDynamicAppFunctionRegistry = Objects.requireNonNull(dynamicAppFunctionRegistry);
        mExecutor = Objects.requireNonNull(executor);
    }

    /**
     * Maps an exception to an {@link AppFunctionException}.
     *
     * @param e The exception to map.
     * @return The mapped {@link AppFunctionException}.
     */
    public static AppFunctionException mapExceptionToExecuteAppFunctionResponse(Throwable e) {
        if (e instanceof java.util.concurrent.CompletionException) {
            e = e.getCause();
        }
        int resultCode = ERROR_SYSTEM_ERROR;
        if (e instanceof AppFunctionNotFoundException) {
            resultCode = ERROR_FUNCTION_NOT_FOUND;
        } else if (e instanceof AppSearchException appSearchException) {
            resultCode =
                    mapAppSearchResultFailureCodeToExecuteAppFunctionResponse(
                            appSearchException.getResultCode());
        } else if (e instanceof SecurityException) {
            resultCode = AppFunctionException.ERROR_DENIED;
        } else if (e instanceof DisabledAppFunctionException) {
            resultCode = AppFunctionException.ERROR_DISABLED;
        }
        return new AppFunctionException(resultCode, e.getMessage());
    }

    /**
     * Maps an AppSearch result code to an AppFunctionException result code.
     *
     * @param resultCode The AppSearch result code.
     * @return The mapped AppFunctionException result code.
     * @throws IllegalArgumentException if the result code is {@link AppSearchResult#RESULT_OK}.
     */
    public static int mapAppSearchResultFailureCodeToExecuteAppFunctionResponse(int resultCode) {
        if (resultCode == AppSearchResult.RESULT_OK) {
            throw new IllegalArgumentException(
                    "This method can only be used to convert failure result codes.");
        }

        switch (resultCode) {
            case AppSearchResult.RESULT_NOT_FOUND:
                return AppFunctionException.ERROR_FUNCTION_NOT_FOUND;
            case AppSearchResult.RESULT_INVALID_ARGUMENT:
            case AppSearchResult.RESULT_INTERNAL_ERROR:
            case AppSearchResult.RESULT_SECURITY_ERROR:
                // fall-through
        }
        return ERROR_SYSTEM_ERROR;
    }

    /**
     * Records the execution of an AppFunction.
     *
     * @param aidlRequest The request containing execution context.
     */
    public void recordAppFunctionInteraction(@NonNull ExecuteAppFunctionAidlRequest aidlRequest) {
        if (!android.app.appfunctions.flags.Flags.enableAppInteractionApi()) return;
        if (mAppInteractionService == null) return;

        final long accessTime = aidlRequest.getRequestWallTime();
        mAppInteractionService.noteAppInteraction(
                aidlRequest.getCallingPackage(),
                aidlRequest.getClientRequest().getTargetPackageName(),
                aidlRequest.getClientRequest().getAttribution(),
                accessTime,
                aidlRequest.getUserHandle().getIdentifier());
    }

    /**
     * Grants temporary URI permissions from the target package to the calling package.
     *
     * @param requestInternal The internal request.
     * @param response The response containing the URIs to grant access to.
     * @param callingUid The UID of the caller.
     */
    public void grantTemporaryUriPermissions(
            @NonNull ExecuteAppFunctionAidlRequest requestInternal,
            @NonNull ExecuteAppFunctionResponse response,
            int callingUid) {
        final int uriReceiverUserId = UserHandle.getUserId(callingUid);
        final int targetUserId = requestInternal.getUserHandle().getIdentifier();
        final String uriOwnerPackageName =
                requestInternal.getClientRequest().getTargetPackageName();
        final int uriOwnerUid =
                mPackageManagerInternal.getPackageUid(
                        uriOwnerPackageName, /* flags= */ 0, /* userId= */ targetUserId);

        final long ident = Binder.clearCallingIdentity();
        try {
            final int uriGrantsSize = response.getUriGrants().size();
            for (int i = 0; i < uriGrantsSize; i++) {
                final AppFunctionUriGrant uriGrant = response.getUriGrants().get(i);
                if (!ContentResolver.SCHEME_CONTENT.equals(uriGrant.getUri().getScheme())) continue;

                final String uriReceiverPackageName = requestInternal.getCallingPackage();
                final int uriOwnerUserid =
                        ContentProvider.getUserIdFromUri(
                                uriGrant.getUri(), UserHandle.getUserId(uriOwnerUid));

                mUriGrantsManager.grantUriPermissionFromOwner(
                        mPermissionOwner,
                        uriOwnerUid,
                        uriReceiverPackageName,
                        ContentProvider.getUriWithoutUserId(uriGrant.getUri()),
                        uriGrant.getModeFlags(),
                        uriOwnerUserid,
                        uriReceiverUserId);
            }
        } catch (RemoteException e) {
            Slog.e(TAG, "Granting URI permissions failed", e);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    /**
     * Grants implicit visibility to the target package for the caller, if the caller requires it.
     *
     * @param callingUid The caller UID.
     * @param causingIntent The intent causing the implicit grant, or null.
     * @param targetUser The target user handle.
     * @param targetPackageName The target package name.
     */
    public void maybeGrantImplicitAccess(
            int callingUid,
            @Nullable Intent causingIntent,
            @NonNull UserHandle targetUser,
            @NonNull String targetPackageName) {
        // Grant target app implicit visibility to the caller
        final int grantRecipientUserId = targetUser.getIdentifier();
        final int grantRecipientAppId =
                UserHandle.getAppId(
                        mPackageManagerInternal.getPackageUid(
                                targetPackageName,
                                /* flags= */ 0,
                                /* userId= */ grantRecipientUserId));
        if (grantRecipientAppId > 0) {
            mPackageManagerInternal.grantImplicitAccess(
                    grantRecipientUserId,
                    causingIntent,
                    grantRecipientAppId,
                    callingUid,
                    /* direct= */ true);
        }
    }

    /**
     * Validates the execution request's target scope against the function's metadata type.
     *
     * @param executeRequest The request to validate.
     * @param targetPackageName The package receiving the request.
     * @param targetUser The target user handle.
     * @throws AppFunctionNotFoundException If the target scope is not valid.
     */
    public void validateExecuteAppFunctionRequestTargetScope(
            @NonNull ExecuteAppFunctionRequest executeRequest,
            @NonNull String targetPackageName,
            @NonNull UserHandle targetUser)
            throws AppFunctionNotFoundException {
        final String functionIdentifier = executeRequest.getFunctionIdentifier();
        final AppFunctionActivityId activityId = executeRequest.getActivityId();

        final @AppFunctionMetadata.AppFunctionType int appFunctionType =
                mAppFunctionMetadataReader.getAppFunctionType(
                        targetPackageName, functionIdentifier, targetUser);

        switch (appFunctionType) {
            case AppFunctionMetadata.APP_FUNCTION_TYPE_STATIC:
            case AppFunctionMetadata.APP_FUNCTION_TYPE_DYNAMIC_GLOBAL:
                if (activityId != null) {
                    throw new AppFunctionNotFoundException(
                            "SCOPE_GLOBAL functions cannot have an AppFunctionActivityId.");
                }
                break;
            case AppFunctionMetadata.APP_FUNCTION_TYPE_DYNAMIC_ACTIVITY:
                if (activityId == null) {
                    throw new AppFunctionNotFoundException(
                            "SCOPE_ACTIVITY functions must be targeted with an"
                                    + " AppFunctionActivityId");
                }
                final RegistrationScopeId scopeId = new RegistrationScopeId(activityId);
                if (!mDynamicAppFunctionRegistry.isRegistered(
                        targetPackageName, functionIdentifier, targetUser, scopeId)) {
                    throw new AppFunctionNotFoundException(
                            "Function is not registered for the given AppFunctionActivityId.");
                }
                break;
            default:
                Slog.w(TAG, "Unknown AppFunctionType: " + appFunctionType);
                break;
        }
    }

    /**
     * Executes an AppFunction that uses the multi-service execution architecture (manifest-based
     * services).
     *
     * @param requestInternal The request to execute.
     * @param callingUid The caller UID.
     * @param localCancelTransport The ICancellationSignal to hook remote cancellation into.
     * @param safeExecuteAppFunctionCallback The safe callback wrapping the client.
     * @param callerBinder The binder token.
     * @param canExecuteResult The CallerValidator execution capability.
     * @param targetPackageName The internal target package context for mapping execution.
     */
    public void executeMultiServiceAppFunctionInternal(
            @NonNull ExecuteAppFunctionAidlRequest requestInternal,
            int callingUid,
            @NonNull ICancellationSignal localCancelTransport,
            @NonNull SafeOneTimeExecuteAppFunctionCallback safeExecuteAppFunctionCallback,
            @NonNull IBinder callerBinder,
            Integer canExecuteResult,
            String targetPackageName) {
        int bindFlags = Context.BIND_AUTO_CREATE;
        UserHandle targetUser = requestInternal.getUserHandle();
        if (canExecuteResult == CallerValidator.CAN_EXECUTE_APP_FUNCTIONS_ALLOWED_HAS_PERMISSION) {
            // If the caller doesn't have the permission, do not use
            // BIND_FOREGROUND_SERVICE to avoid it raising its process state
            // by calling its own AppFunctions.
            bindFlags |= Context.BIND_FOREGROUND_SERVICE;
        }
        final int finalBindFlags = bindFlags;

        AppSearchManager perUserAppSearchManager = getAppSearchManagerAsUser(targetUser);
        if (perUserAppSearchManager == null) {
            safeExecuteAppFunctionCallback.onError(
                    new AppFunctionException(ERROR_SYSTEM_ERROR, "AppSearchManager not found."));
            return;
        }

        SearchContext staticMetadataSearchContext =
                new SearchContext.Builder(
                                AppFunctionStaticMetadataHelper.APP_FUNCTION_STATIC_METADATA_DB)
                        .build();
        FutureAppSearchSession futureSession =
                new FutureAppSearchSessionImpl(
                        perUserAppSearchManager, mExecutor, staticMetadataSearchContext);
        var unused =
                mAppFunctionMetadataReader
                        .getAppFunctionServiceClassName(
                                futureSession,
                                new AppFunctionName(
                                        targetPackageName,
                                        requestInternal.getClientRequest().getFunctionIdentifier()))
                        .whenComplete(
                                (serviceClassName, exception) -> {
                                    futureSession.close();
                                    if (exception != null) {
                                        safeExecuteAppFunctionCallback.onError(
                                                new AppFunctionException(
                                                        ERROR_SYSTEM_ERROR,
                                                        "Failed to get AppFunction service class"
                                                                + " name."));
                                        Slog.e(
                                                TAG,
                                                "Failed to get AppFunction service class name.",
                                                exception);
                                        return;
                                    }
                                    if (serviceClassName == null) {
                                        safeExecuteAppFunctionCallback.onError(
                                                new AppFunctionException(
                                                        ERROR_FUNCTION_NOT_FOUND,
                                                        "Cannot find the target function"
                                                                + " metadata."));
                                        return;
                                    }
                                    Intent serviceIntent =
                                            mInternalServiceHelper.resolveAppFunctionService(
                                                    targetPackageName,
                                                    serviceClassName,
                                                    requestInternal.getUserHandle());
                                    if (serviceIntent == null) {
                                        safeExecuteAppFunctionCallback.onError(
                                                new AppFunctionException(
                                                        ERROR_SYSTEM_ERROR,
                                                        "Cannot find the target service."));
                                        return;
                                    }
                                    maybeGrantImplicitAccess(
                                            callingUid,
                                            serviceIntent,
                                            targetUser,
                                            requestInternal
                                                    .getClientRequest()
                                                    .getTargetPackageName());
                                    bindAppFunctionServiceUnchecked(
                                            requestInternal,
                                            serviceIntent,
                                            targetUser,
                                            localCancelTransport,
                                            safeExecuteAppFunctionCallback,
                                            finalBindFlags,
                                            callerBinder,
                                            callingUid);
                                });
    }

    private void bindAppFunctionServiceUnchecked(
            @NonNull ExecuteAppFunctionAidlRequest requestInternal,
            @NonNull Intent serviceIntent,
            @NonNull UserHandle targetUser,
            @NonNull ICancellationSignal cancellationSignalTransport,
            @NonNull SafeOneTimeExecuteAppFunctionCallback safeExecuteAppFunctionCallback,
            int bindFlags,
            @NonNull IBinder callerBinder,
            int callingUid) {
        CancellationSignal cancellationSignal =
                CancellationSignal.fromTransport(cancellationSignalTransport);
        ICancellationCallback cancellationCallback =
                new ICancellationCallback.Stub() {
                    @Override
                    public void sendCancellationTransport(
                            @NonNull ICancellationSignal cancellationTransport) {
                        cancellationSignal.setRemote(cancellationTransport);
                    }
                };
        boolean bindServiceResult =
                mRemoteServiceCaller.runServiceCall(
                        serviceIntent,
                        bindFlags,
                        targetUser,
                        mServiceConfig.getExecuteAppFunctionCancellationTimeoutMillis(),
                        cancellationSignal,
                        new RunAppFunctionServiceCallback(
                                requestInternal,
                                cancellationCallback,
                                safeExecuteAppFunctionCallback,
                                getPackageSigningInfo(
                                        targetUser,
                                        requestInternal.getCallingPackage(),
                                        callingUid)),
                        callerBinder);

        if (!bindServiceResult) {
            Slog.e(TAG, "Failed to bind to the AppFunctionService");
            safeExecuteAppFunctionCallback.onError(
                    new AppFunctionException(
                            ERROR_SYSTEM_ERROR, "Failed to bind the AppFunctionService."));
        }
    }

    @NonNull
    private SigningInfo getPackageSigningInfo(
            @NonNull UserHandle targetUser, @NonNull String packageName, int uid) {
        Objects.requireNonNull(packageName);
        Objects.requireNonNull(targetUser);

        if (uid == Process.ROOT_UID) {
            // root is not a package. It does not have a signing info.
            return new SigningInfo();
        }
        PackageInfo packageInfo =
                Objects.requireNonNull(
                        mPackageManagerInternal.getPackageInfo(
                                packageName,
                                PackageManager.GET_SIGNING_CERTIFICATES,
                                uid,
                                targetUser.getIdentifier()));
        return Objects.requireNonNull(packageInfo.signingInfo);
    }

    private AppSearchManager getAppSearchManagerAsUser(@NonNull UserHandle userHandle) {
        return mContext.createContextAsUser(userHandle, /* flags= */ 0)
                .getSystemService(AppSearchManager.class);
    }

    /** Throws when executing a disabled app function. */
    public static class DisabledAppFunctionException extends RuntimeException {
        public DisabledAppFunctionException(@NonNull String errorMessage) {
            super(errorMessage);
        }
    }
}

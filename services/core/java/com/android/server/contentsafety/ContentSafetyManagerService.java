/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.contentsafety;

import static android.content.Context.BIND_AUTO_CREATE;
import static android.content.Context.BIND_FOREGROUND_SERVICE;
import static android.content.Context.BIND_INCLUDE_CAPABILITIES;

import static com.android.server.contentsafety.ContentSafetyBundleUtil.sanitizeCheckContentParams;
import static com.android.server.contentsafety.ContentSafetyBundleUtil.sanitizeCheckLoadFeatureParams;
import static com.android.server.contentsafety.ContentSafetyBundleUtil.validatePfdReadOnly;

import android.Manifest;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.SuppressLint;
import android.app.contentsafety.ClassifiableContent;
import android.app.contentsafety.ContentClassificationResult;
import android.app.contentsafety.ContentSafetyManager;
import android.app.contentsafety.FeatureException;
import android.app.contentsafety.ICheckContentCallback;
import android.app.contentsafety.IContentSafetyManager;
import android.app.contentsafety.IIsFeatureEnabledCallback;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.LocusId;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.os.BadParcelableException;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.ICancellationSignal;
import android.os.Looper;
import android.os.Message;
import android.os.PersistableBundle;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.UserHandle;
import android.provider.DeviceConfig;
import android.provider.Settings;
import android.service.contentsafety.ContentSafetySandboxedService;
import android.service.contentsafety.IContentSafetySandboxedService;
import android.service.contentsafety.IContentSafetyService;
import android.service.contentsafety.IContentSafetySettingsService;
import android.service.contentsafety.IGetFeatureCallback;
import android.service.contentsafety.ILoadFeatureCallback;
import android.text.TextUtils;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.infra.AndroidFuture;
import com.android.internal.infra.ServiceConnector;
import com.android.internal.os.BackgroundThread;
import com.android.server.SystemService;

import java.io.FileDescriptor;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * This is the system service for handling calls on the {@link ContentSafetyManager}. This service
 * orchestrates the interactions between three remote services: 1. {@link
 * android.service.contentsafety.ContentSafetyService}: The main service. 2. {@link
 * android.service.contentsafety.ContentSafetySandboxedService}: A sandboxed service for processing
 * content. 3. {@link android.service.contentsafety.ContentSafetySettingsService}: A service for
 * handling settings. It manages their lifecycle and forwards connection status updates to the main
 * service.
 */
@Hide
public class ContentSafetyManagerService extends SystemService {
    private static final String TAG = "ContentSafetyManagerService";
    private static final String KEY_SERVICE_ENABLED = "service_enabled";
    private static final String NAMESPACE_CONTENT_SAFETY = "ondevicesafety";

    /** Handler message to {@link #resetTemporaryServices()} */
    private static final int MSG_RESET_TEMPORARY_SERVICE = 0;

    /** Default value in absence of {@link DeviceConfig} override. */
    private static final boolean DEFAULT_SERVICE_ENABLED = true;

    private static final int SENSITIVE_IMAGE_FEATURE_TYPE = 0;

    @SandboxedServiceType private int mSandboxedServiceType;
    private ComponentName mContentSafetyIsolatedComponentName;
    private ComponentName mContentSafetyPccComponentName;
    private ComponentName mContentSafetyComponentName;
    private ComponentName mContentSafetySettingsComponentName;
    private final Executor mResourceClosingExecutor = Executors.newCachedThreadPool();
    private final ExecutorService mExecutor = Executors.newCachedThreadPool();

    private final Context mContext;
    protected final Object mLock = new Object();

    private RemoteContentSafetyService mRemoteContentSafetyService;
    private RemoteContentSafetySandboxedService mRemoteContentSafetyIsolatedService;
    private RemoteContentSafetySandboxedService mRemoteContentSafetyPccService;
    private RemoteContentSafetySandboxedService mRemoteSandboxedService;
    private RemoteContentSafetySettingsService mRemoteContentSafetySettingsService;

    @NonNull private final ServiceConnectionFactory mIsolatedServiceConnectionFactory;
    @NonNull private final ServiceConnectionFactory mPccServiceConnectionFactory;

    volatile boolean mIsServiceEnabled;

    // Caches whether features are enabled to avoid repeated settings calls.
    @GuardedBy("mLock")
    private final SparseArray<Boolean> mFeaturesEnabled;

    // Caches feature bundles from the remote service to avoid repeated get/load calls.
    @GuardedBy("mLock")
    private final SparseArray<Bundle> mFeatureBundleMap;

    /** List of available Sandboxed service types. */
    @Hide
    @IntDef(
            value = {
                SandboxedServiceType.SERVICE_TYPE_PCC,
                SandboxedServiceType.SERVICE_TYPE_ISOLATED
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface SandboxedServiceType {
        /**
         * Indicates that {@link android.service.contentsafety.ContentSafetySandboxedService} is
         * created in PCC process.
         */
        int SERVICE_TYPE_PCC = 0;

        /**
         * Indicates that {@link android.service.contentsafety.ContentSafetySandboxedService} is
         * created in isolated process.
         */
        int SERVICE_TYPE_ISOLATED = 1;
    }

    private boolean mIsSandboxedServicePcc;

    @GuardedBy("mLock")
    private ComponentName[] mTemporaryServiceNames;

    /** Handler used to reset the temporary service names. */
    private Handler mTemporaryHandler;

    public ContentSafetyManagerService(Context context) {
        super(context);
        mContext = context;
        mFeaturesEnabled = new SparseArray<>();
        mFeatureBundleMap = new SparseArray<>();
        mTemporaryServiceNames = new ComponentName[0];
        mSandboxedServiceType = getSandboxedServiceType();
        mIsSandboxedServicePcc = getSandboxedServiceType() == SandboxedServiceType.SERVICE_TYPE_PCC;

        mPccServiceConnectionFactory =
                new ServiceConnectionFactory(SandboxedServiceType.SERVICE_TYPE_PCC);
        mIsolatedServiceConnectionFactory =
                new ServiceConnectionFactory(SandboxedServiceType.SERVICE_TYPE_ISOLATED);
    }

    @Override
    public void onStart() {
        if (android.app.contentsafety.flags.Flags.enableContentsafety()) {
            publishBinderService(
                    Context.CONTENT_SAFETY_SERVICE,
                    getContentSafetyManagerService(),
                    /* allowIsolated= */ true);
        }
    }

    @Override
    public void onBootPhase(int phase) {
        if (android.app.contentsafety.flags.Flags.enableContentsafety()) {
            if (phase == SystemService.PHASE_SYSTEM_SERVICES_READY) {
                DeviceConfig.addOnPropertiesChangedListener(
                        NAMESPACE_CONTENT_SAFETY,
                        BackgroundThread.getExecutor(),
                        (properties) -> onDeviceConfigChange(properties.getKeyset()));

                mIsServiceEnabled = isServiceEnabled();
            } else if (phase == SystemService.PHASE_BOOT_COMPLETED) {
                onBootCompleted();
            }
        }
    }

    private void onBootCompleted() {
        synchronized (mLock) {
            mFeaturesEnabled.put(
                    SENSITIVE_IMAGE_FEATURE_TYPE,
                    isFeatureEnabledInternal(SENSITIVE_IMAGE_FEATURE_TYPE, null, null));
        }
    }

    /** cleanupFeatureBundleMap clears the FeatureBundleMap used by ShellCommand in cts tests. */
    public void cleanupFeatureBundleMap() {
        enforceShellOnly(Binder.getCallingUid(), "cleanupFeatureBundleMap");
        synchronized (mLock) {
            mFeatureBundleMap.clear();
        }
    }

    /** clearFeatureEnabledMap clears the mFeatureEnabled map used by ShellCommand in cts tests. */
    public void clearFeatureEnabledMap() {
        enforceShellOnly(Binder.getCallingUid(), "clearFeatureEnabledMap");
        synchronized (mLock) {
            mFeaturesEnabled.clear();
        }
    }

    /**
     * Gets the cached value of whether the feature is enabled.
     *
     * @param featureId The ID of the feature.
     * @return True if the feature is enabled in the cache, false otherwise.
     */
    public boolean getFeatureEnabledCached(int featureId) {
        enforceShellOnly(Binder.getCallingUid(), "getFeatureEnabledCached");
        synchronized (mLock) {
            return mFeaturesEnabled.get(featureId, false);
        }
    }

    private void onDeviceConfigChange(@NonNull Set<String> keys) {
        if (keys.contains(KEY_SERVICE_ENABLED)) {
            mIsServiceEnabled = isServiceEnabled();
        }
    }

    private boolean isServiceEnabled() {
        if (android.app.contentsafety.flags.Flags.enableContentsafety()) {
            return DeviceConfig.getBoolean(
                    NAMESPACE_CONTENT_SAFETY, KEY_SERVICE_ENABLED, DEFAULT_SERVICE_ENABLED);
        }
        return false;
    }

    private void checkContentInternal(
            int featureType,
            Bundle input,
            @Nullable AndroidFuture cancellationSignalFuture,
            @NonNull ICheckContentCallback callback)
            throws RemoteException {
        if (!android.app.contentsafety.flags.Flags.enableContentsafety()) {
            return;
        }

        if (cancellationSignalFuture != null && cancellationSignalFuture.isCancelled()) {
            Bundle bundle = new Bundle();
            ArrayList<Integer> error = new ArrayList<>();
            error.add(ContentSafetyManager.CONTENT_SAFETY_CHECK_CONTENT_CANCELLED);
            bundle.putIntegerArrayList(Integer.toString(featureType), error);
            callback.onResult(bundle);
            return;
        }

        try {
            sanitizeCheckContentParams(input);
        } catch (BadParcelableException e) {
            Slog.e(TAG, "input Bundle is not Read-only, ", e);
            Bundle bundle = new Bundle();
            ArrayList<Integer> error = new ArrayList<>();
            error.add(ContentSafetyManager.CONTENT_SAFETY_PAYLOAD_NOT_READ_ONLY_ERROR);
            bundle.putIntegerArrayList(Integer.toString(featureType), error);
            callback.onResult(bundle);
            return;
        }

        // Initialize the remote services and set up the lifecycleCallbacks.
        ensureRemoteContentSafetyServicesInitialized();

        if (!mIsServiceEnabled) {
            Slog.w(TAG, "Service not available");
            Bundle bundle = new Bundle();
            ArrayList<Integer> error = new ArrayList<>();
            error.add(ContentSafetyManager.CONTENT_SAFETY_SANDBOXED_SERVICE_ERROR_NOT_AVAILABLE);
            bundle.putIntegerArrayList(Integer.toString(featureType), error);
            callback.onResult(bundle);
            return;
        }

        AndroidFuture checkContentResultFuture = null;
        try {
            boolean featureExists;
            synchronized (mLock) {
                featureExists = mFeatureBundleMap.indexOfKey(featureType) >= 0;
            }
            if (featureExists) {
                // Avoid getFeature and LoadFeature calls.
                try {
                    checkContentResultFuture =
                            mRemoteSandboxedService.postAsync(
                                    service -> {
                                        AndroidFuture future = new AndroidFuture();
                                        service.requestCheckContent(
                                                featureType,
                                                input,
                                                wrapCancellationFuture(cancellationSignalFuture),
                                                wrapCheckContentCallback(future, callback));
                                        return future.orTimeout(
                                                getIdleTimeoutMsContentSafetySandboxedService(),
                                                TimeUnit.MILLISECONDS);
                                    });

                    checkContentResultFuture =
                            checkContentResultFuture.whenCompleteAsync(
                                    (c, e) -> ContentSafetyBundleUtil.tryCloseResource(input),
                                    mResourceClosingExecutor);
                    return;
                } catch (RuntimeException e) {
                    Slog.e(TAG, "Fail to call CheckContent", e);
                    Bundle bundle = new Bundle();
                    ArrayList<Integer> error = new ArrayList<>();
                    error.add(ContentSafetyManager.CONTENT_SAFETY_CHECK_CONTENT_INVOKE_ERROR);
                    bundle.putIntegerArrayList(Integer.toString(featureType), error);
                    callback.onResult(bundle);
                }
            }
            try {
                checkContentResultFuture =
                        mRemoteContentSafetyService.postAsync(
                                csService -> {
                                    AndroidFuture future = new AndroidFuture();
                                    csService.requestGetFeature(
                                            featureType,
                                            wrapCancellationFuture(cancellationSignalFuture),
                                            handleGetFeatureResult(
                                                    featureType,
                                                    input,
                                                    future,
                                                    cancellationSignalFuture,
                                                    callback));
                                    return future.orTimeout(
                                            getIdleTimeoutMsContentService(),
                                            TimeUnit.MILLISECONDS);
                                });
            } catch (RuntimeException e) {
                Slog.e(TAG, "Fail to call getFeature", e);
                Bundle bundle = new Bundle();
                ArrayList<Integer> error = new ArrayList<>();
                error.add(ContentSafetyManager.CONTENT_SAFETY_GET_FEATURE_INVOKE_ERROR);
                bundle.putIntegerArrayList(Integer.toString(featureType), error);
                callback.onResult(bundle);
            }
        } finally {
            if (checkContentResultFuture == null) {
                mResourceClosingExecutor.execute(
                        () -> ContentSafetyBundleUtil.tryCloseResource(input));
            }
        }
    }

    private void checkContentInternalForBatch(
            @NonNull List<ClassifiableContent> input, @NonNull ICheckContentCallback callback)
            throws RemoteException {
        if (!android.app.contentsafety.flags.Flags.contentSafetyApiV2() || callback == null) {
            ContentSafetyBundleUtil.closeAllFds(input);
            return;
        }

        if (input == null) {
            throw new IllegalArgumentException("input is null");
        }

        Map<String, Integer> resultTypes = new HashMap<>();
        for (ClassifiableContent content : input) {
            if (content == null || content.getId() == null || content.getMimeType() == null) {
                ContentSafetyBundleUtil.closeAllFds(input);
                throw new IllegalArgumentException("Input content is invalid");
            }
            if (content.getData() != null) {
                try {
                    validatePfdReadOnly(content.getData());
                } catch (BadParcelableException e) {
                    ContentSafetyBundleUtil.closeAllFds(input);
                    throw new IllegalArgumentException("Input is not read-only.");
                }
            }
            resultTypes.put(content.getId().getId(), ContentClassificationResult.TYPE_UNCLASSIFIED);
        }

        ensureRemoteContentSafetyServicesInitialized();
        boolean isSensitiveImageEnabled;
        boolean isCached;
        synchronized (mLock) {
            isCached = mFeaturesEnabled.indexOfKey(SENSITIVE_IMAGE_FEATURE_TYPE) >= 0;
            isSensitiveImageEnabled = mFeaturesEnabled.get(SENSITIVE_IMAGE_FEATURE_TYPE, false);
        }
        if (isCached) {
            if (!isSensitiveImageEnabled || !mIsServiceEnabled) {
                notifyResultsAndComplete(input, callback, resultTypes);
                return;
            }
            performClassification(input, callback, resultTypes);
        } else {
            queryFeatureEnabledAndPerformClassification(input, callback, resultTypes);
        }
    }

    private void performClassification(
            List<ClassifiableContent> input,
            ICheckContentCallback callback,
            Map<String, Integer> resultTypes)
            throws RemoteException {
        AndroidFuture<Void> checkContentResultFuture = null;
        try {
            synchronized (mLock) {
                if (mFeatureBundleMap.size() == 0) {
                    try {
                        checkContentResultFuture =
                                mRemoteContentSafetyService.postAsync(
                                        csService -> {
                                            AndroidFuture future = new AndroidFuture();
                                            csService.requestGetFeature(
                                                    SENSITIVE_IMAGE_FEATURE_TYPE,
                                                    null,
                                                    handleGetFeatureCallbackForBatch(
                                                            input, future, callback, resultTypes));
                                            return future.orTimeout(
                                                    getIdleTimeoutMsContentService(),
                                                    TimeUnit.MILLISECONDS);
                                        });
                    } catch (RuntimeException e) {
                        notifyResultsAndComplete(input, callback, resultTypes);
                    }
                } else {
                    try {
                        checkContentResultFuture =
                                mRemoteSandboxedService.postAsync(
                                        service -> {
                                            AndroidFuture future = new AndroidFuture();
                                            service.requestClassification(
                                                    input,
                                                    wrapCheckContentCallback(future, callback));
                                            return future.orTimeout(
                                                    getIdleTimeoutMsContentSafetySandboxedService(),
                                                    TimeUnit.MILLISECONDS);
                                        });
                    } catch (RuntimeException e) {
                        notifyResultsAndComplete(input, callback, resultTypes);
                    }
                }
            }
        } finally {
            if (checkContentResultFuture != null) {
                checkContentResultFuture.whenCompleteAsync(
                        (c, e) -> ContentSafetyBundleUtil.closeAllFds(input),
                        mResourceClosingExecutor);
            } else {
                mResourceClosingExecutor.execute(() -> ContentSafetyBundleUtil.closeAllFds(input));
            }
        }
    }

    private void queryFeatureEnabledAndPerformClassification(
            List<ClassifiableContent> input,
            ICheckContentCallback callback,
            Map<String, Integer> resultTypes) {
        try {
            IIsFeatureEnabledCallback settingsCallback =
                    new IIsFeatureEnabledCallback.Stub() {
                        @Override
                        @PermissionManuallyEnforced
                        public void onSuccess(boolean result) throws RemoteException {
                            if (result && mIsServiceEnabled) {
                                performClassification(input, callback, resultTypes);
                            } else {
                                notifyResultsAndComplete(input, callback, resultTypes);
                            }
                        }

                        @Override
                        @PermissionManuallyEnforced
                        public void onFailure(int errorCode) throws RemoteException {
                            notifyResultsAndComplete(input, callback, resultTypes);
                        }
                    };

            updateIsFeatureEnabled(SENSITIVE_IMAGE_FEATURE_TYPE, null, settingsCallback);
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to call updateIsFeatureEnabled", e);
            try {
                notifyResultsAndComplete(input, callback, resultTypes);
            } catch (RemoteException ex) {
                Slog.e(TAG, "Failed to notify failure after updateIsFeatureEnabled failed", ex);
                ContentSafetyBundleUtil.closeAllFds(input);
            }
        }
    }

    private IGetFeatureCallback handleGetFeatureCallbackForBatch(
            List<ClassifiableContent> input,
            AndroidFuture future,
            ICheckContentCallback callback,
            Map<String, Integer> resultTypes) {
        return new IGetFeatureCallback.Stub() {
            @Override
            @PermissionManuallyEnforced
            public void onResult(Bundle result) throws RemoteException {
                mContext.enforceCallingPermission(Manifest.permission.CHECK_CONTENT_SAFETY, TAG);
                try {
                    sanitizeCheckLoadFeatureParams(result);
                    synchronized (mLock) {
                        mFeatureBundleMap.put(SENSITIVE_IMAGE_FEATURE_TYPE, result);
                    }
                    mRemoteSandboxedService.postAsync(
                            service -> {
                                service.requestLoadFeature(
                                        result,
                                        null,
                                        handleLoadFeatureCallbackForBatch(
                                                input, future, callback, resultTypes));
                                return future;
                            });
                } catch (BadParcelableException e) {
                    notifyResultsAndComplete(input, callback, resultTypes);
                    future.completeExceptionally(e);
                }
            }

            @Override
            @PermissionManuallyEnforced
            public void onError(int errorCode) throws RemoteException {
                mContext.enforceCallingPermission(Manifest.permission.CHECK_CONTENT_SAFETY, TAG);
                Slog.e(TAG, "getFeature failed with error: " + errorCode);
                notifyResultsAndComplete(input, callback, resultTypes);
                future.completeExceptionally(new RuntimeException("getFeature failed"));
            }
        };
    }

    private ILoadFeatureCallback handleLoadFeatureCallbackForBatch(
            List<ClassifiableContent> input,
            AndroidFuture future,
            ICheckContentCallback callback,
            Map<String, Integer> resultTypes) {
        return new ILoadFeatureCallback.Stub() {
            @Override
            @PermissionManuallyEnforced
            public void onResult() throws RemoteException {
                mContext.enforceCallingPermission(Manifest.permission.CHECK_CONTENT_SAFETY, TAG);
                mRemoteSandboxedService.postAsync(
                        service -> {
                            service.requestClassification(
                                    input, wrapCheckContentCallback(future, callback));
                            return future;
                        });
            }

            @Override
            @PermissionManuallyEnforced
            public void onError(int errorCode) throws RemoteException {
                mContext.enforceCallingPermission(Manifest.permission.CHECK_CONTENT_SAFETY, TAG);
                Slog.e(TAG, "loadFeature failed with error: " + errorCode);
                notifyResultsAndComplete(input, callback, resultTypes);
                future.completeExceptionally(new RuntimeException("loadFeature failed"));
            }
        };
    }

    private void notifyResultsAndComplete(
            List<ClassifiableContent> input,
            ICheckContentCallback callback,
            Map<String, Integer> resultTypes)
            throws RemoteException {
        List<ContentClassificationResult> results = new ArrayList<>();
        for (ClassifiableContent content : input) {
            Integer type = resultTypes.get(content.getId().getId());
            results.add(
                    new ContentClassificationResult(
                            content.getId(),
                            type != null ? type : ContentClassificationResult.TYPE_UNCLASSIFIED));
        }
        try {
            callback.onClassification(results);
            callback.onClassificationComplete();
        } finally {
            ContentSafetyBundleUtil.closeAllFds(input);
        }
    }

    private String getRemoteSandboxedServicePackageNameInternal() {
        if (!android.app.contentsafety.flags.Flags.enableContentsafety()) {
            return "";
        }
        setRemoteServiceComponentNames();
        return ContentSafetyManagerService.this.getRemoteConfiguredPackageName(
                mContentSafetyPccComponentName == null
                        ? mContentSafetyPccComponentName
                        : mContentSafetyIsolatedComponentName);
    }

    private String getRemoteSettingsServicePackageNameInternal() {
        if (!android.app.contentsafety.flags.Flags.enableContentsafety()) {
            return "";
        }
        setRemoteServiceComponentNames();
        return ContentSafetyManagerService.this.getRemoteConfiguredPackageName(
                mContentSafetySettingsComponentName);
    }

    private void updateIsFeatureEnabled(
            int featureType,
            AndroidFuture cancellationSignalFuture,
            IIsFeatureEnabledCallback callback)
            throws RemoteException {
        if (!android.app.contentsafety.flags.Flags.enableContentsafety()) {
            return;
        }

        if (!mIsServiceEnabled) {
            Slog.w(TAG, "Service not available");
            callback.onFailure(FeatureException.FEATURE_SETTINGS_SERVICE_UNAVAILABLE);
            return;
        }

        ensureRemoteContentSafetyServicesInitialized();

        UserHandle userId = Binder.getCallingUserHandle();
        boolean isRun =
                mRemoteContentSafetySettingsService.run(
                        service -> {
                            AndroidFuture future = new AndroidFuture();
                            service.requestIsFeatureEnabled(
                                    featureType,
                                    userId,
                                    wrapCancellationFuture(cancellationSignalFuture),
                                    wrapIsFeatureEnabledCallback(featureType, future, callback));
                            future.orTimeout(
                                    getIdleTimeoutMsSettingsService(), TimeUnit.MILLISECONDS);
                        });
        Slog.i(
                TAG,
                TextUtils.formatSimple(
                        "ContentSafetyManagerService updateIsFeatureEnabled is %s scheduled",
                        isRun ? "successfully" : "failed to be "));
    }

    private boolean isFeatureEnabledInternal(
            int featureType,
            AndroidFuture cancellationSignalFuture,
            IIsFeatureEnabledCallback callback) {
        boolean isEnabled = false;
        boolean isCached;

        try {
            synchronized (mLock) {
                isCached = mFeaturesEnabled.indexOfKey(featureType) >= 0;
                isEnabled = mFeaturesEnabled.get(featureType, false);
            }

            if (isCached) {
                if (callback != null) {
                    callback.onSuccess(isEnabled);
                }
                return isEnabled;
            }

            AndroidFuture<Boolean> future = new AndroidFuture<>();
            IIsFeatureEnabledCallback callbackInternal = callback;
            if (callback == null) {
                callbackInternal =
                        new IIsFeatureEnabledCallback.Stub() {
                            @Override
                            @PermissionManuallyEnforced
                            public void onSuccess(boolean result) throws RemoteException {
                                synchronized (mLock) {
                                    mFeaturesEnabled.put(featureType, result);
                                }
                                future.complete(result);
                            }

                            @Override
                            @PermissionManuallyEnforced
                            public void onFailure(int errorCode) throws RemoteException {
                                future.completeExceptionally(new TimeoutException());
                            }
                        };
            }

            updateIsFeatureEnabled(featureType, cancellationSignalFuture, callbackInternal);
            if (callback == null) {
                isEnabled = future.get(getIdleTimeoutMsSettingsService(), TimeUnit.MILLISECONDS);
                synchronized (mLock) {
                    mFeaturesEnabled.put(featureType, isEnabled);
                }
            }

        } catch (Exception e) {
            if (callback != null) {
                try {
                    callback.onFailure(FeatureException.FEATURE_SETTINGS_ERROR);
                } catch (RemoteException ex) {
                    // Failed to send failure callback.
                }
            }
            // Don't set the cache value here to make sure next time a new remote request is sent
            // will fetch the feature settings value from the remote service. but a false value will
            // be returned.
        }
        return isEnabled;
    }

    private List<String> getSupportedMimeTypesInternal() throws RemoteException {
        if (!android.app.contentsafety.flags.Flags.contentSafetyApiV2()) {
            return Collections.emptyList();
        }

        if (!mIsServiceEnabled) {
            return Collections.emptyList();
        }

        ensureRemoteContentSafetyServicesInitialized();

        AndroidFuture<List<String>> future =
                mRemoteContentSafetyService.postForResult(
                        service -> {
                            List<String> types = service.getSupportedMimeTypes();
                            return types != null
                                    ? Collections.unmodifiableList(new ArrayList<>(types))
                                    : Collections.emptyList();
                        });

        try {
            return future.get(getIdleTimeoutMsContentService(), TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            future.cancel(true);
            return Collections.emptyList();
        }
    }

    private void cancelClassificationInternal(List<LocusId> contentIds) throws RemoteException {
        if (!android.app.contentsafety.flags.Flags.contentSafetyApiV2()) {
            return;
        }

        if (!mIsServiceEnabled) {
            return;
        }

        ensureRemoteContentSafetyServicesInitialized();

        boolean isRun =
                mRemoteContentSafetyService.run(
                        service -> {
                            service.cancelClassification(contentIds);
                        });
    }

    private void onShellCommandInternal(
            Binder bClass,
            FileDescriptor in,
            FileDescriptor out,
            FileDescriptor err,
            String[] args,
            ShellCallback callback,
            ResultReceiver resultReceiver) {
        if (!android.app.contentsafety.flags.Flags.enableContentsafety()) {
            return;
        }
        new ContentSafetyShellCommand(ContentSafetyManagerService.this)
                .exec(bClass, in, out, err, args, callback, resultReceiver);
    }

    private IBinder getContentSafetyManagerService() {
        return new IContentSafetyManager.Stub() {

            @Override
            @PermissionManuallyEnforced
            public String getRemoteServicePackageName() {
                if (!android.app.contentsafety.flags.Flags.enableContentsafety()) {
                    return "";
                }
                setRemoteServiceComponentNames();
                return ContentSafetyManagerService.this.getRemoteConfiguredPackageName(
                        mContentSafetyComponentName);
            }

            @Override
            @PermissionManuallyEnforced
            public String getRemoteSandboxedServicePackageName() {
                mContext.enforceCallingPermission(Manifest.permission.CHECK_CONTENT_SAFETY, TAG);
                return getRemoteSandboxedServicePackageNameInternal();
            }

            @Override
            @PermissionManuallyEnforced
            public String getRemoteSettingsServicePackageName() {
                mContext.enforceCallingPermission(Manifest.permission.CHECK_CONTENT_SAFETY, TAG);
                return getRemoteSettingsServicePackageNameInternal();
            }

            @Override
            @PermissionManuallyEnforced
            public void requestCheckContent(
                    int featureType,
                    Bundle input,
                    @Nullable AndroidFuture cancellationSignalFuture,
                    @NonNull ICheckContentCallback callback)
                    throws RemoteException {
                mContext.enforceCallingPermission(Manifest.permission.CHECK_CONTENT_SAFETY, TAG);
                checkContentInternal(featureType, input, cancellationSignalFuture, callback);
            }

            @Override
            @PermissionManuallyEnforced
            public void requestClassification(
                    List<ClassifiableContent> input, ICheckContentCallback callback)
                    throws RemoteException {
                mContext.enforceCallingPermission(Manifest.permission.CHECK_CONTENT_SAFETY, TAG);
                checkContentInternalForBatch(input, callback);
            }

            @Override
            @PermissionManuallyEnforced
            public void requestIsFeatureEnabled(
                    int featureType,
                    @Nullable AndroidFuture cancellationSignalFuture,
                    @NonNull IIsFeatureEnabledCallback callback)
                    throws RemoteException {
                mContext.enforceCallingPermission(Manifest.permission.CHECK_CONTENT_SAFETY, TAG);
                isFeatureEnabledInternal(featureType, cancellationSignalFuture, callback);
            }

            @Override
            @PermissionManuallyEnforced
            public List<String> getSupportedMimeTypes() throws RemoteException {
                mContext.enforceCallingPermission(Manifest.permission.CHECK_CONTENT_SAFETY, TAG);
                return getSupportedMimeTypesInternal();
            }

            @Override
            @PermissionManuallyEnforced
            public void cancelClassification(List<LocusId> contentIds) throws RemoteException {
                mContext.enforceCallingPermission(Manifest.permission.CHECK_CONTENT_SAFETY, TAG);
                cancelClassificationInternal(contentIds);
            }

            @Override
            @PermissionManuallyEnforced
            @SuppressLint("SimpleManualPermissionEnforcement")
            public void onShellCommand(
                    FileDescriptor in,
                    FileDescriptor out,
                    FileDescriptor err,
                    String[] args,
                    ShellCallback callback,
                    ResultReceiver resultReceiver) {
                if (android.app.contentsafety.flags.Flags.enableContentsafety()) {
                    mContext.enforceCallingOrSelfPermission(
                            Manifest.permission.CHECK_CONTENT_SAFETY, TAG);
                    onShellCommandInternal(this, in, out, err, args, callback, resultReceiver);
                    return;
                }
            }
        };
    }

    private ICheckContentCallback wrapCheckContentCallback(
            AndroidFuture future, @NonNull ICheckContentCallback callback) {
        return new WrappedCheckContentCallback(
                mRemoteSandboxedService.getCallingUid(), future, callback);
    }

    private IIsFeatureEnabledCallback wrapIsFeatureEnabledCallback(
            int featureType, AndroidFuture future, IIsFeatureEnabledCallback callback) {
        return new WrappedIsFeatureEnabledCallback(
                this,
                featureType,
                mRemoteContentSafetySettingsService.getCallingUid(),
                future,
                callback);
    }

    // Delegate onResult logic to a separate function to ensure the permission check is not
    // accidentally bypassed, raised by MissingEnforcePermissionHelper.
    private void getFeatureCallbackOnResult(
            @CheckLoadFeatureParams Bundle result,
            int featureType,
            Bundle input,
            AndroidFuture future,
            AndroidFuture cancellationSignalFuture,
            @NonNull ICheckContentCallback checkContentCallback)
            throws RemoteException {
        try {
            sanitizeCheckLoadFeatureParams(result);
            var unused =
                    mRemoteSandboxedService.postAsync(
                            service -> {
                                try {
                                    synchronized (mLock) {
                                        mFeatureBundleMap.put(featureType, result);
                                    }
                                } catch (Exception ex) {
                                    Slog.w(
                                            TAG,
                                            TextUtils.formatSimple(
                                                    "Fail to store feature files into local"
                                                            + " map. %s",
                                                    ex));
                                }
                                service.requestLoadFeature(
                                        result,
                                        wrapCancellationFuture(cancellationSignalFuture),
                                        handleLoadFeatureCallback(
                                                featureType,
                                                input,
                                                future,
                                                cancellationSignalFuture,
                                                checkContentCallback));
                                return future.orTimeout(
                                        getIdleTimeoutMsContentSafetySandboxedService(),
                                        TimeUnit.MILLISECONDS);
                            });
            future.complete(null);
        } catch (BadParcelableException e) {
            Slog.w(TAG, "Feature files are not read-only", e);
            Bundle bundle = new Bundle();
            ArrayList<Integer> error = new ArrayList<>();
            error.add(ContentSafetyManager.CONTENT_SAFETY_FEATURE_NOT_READ_ONLY_ERROR);
            bundle.putIntegerArrayList(Integer.toString(featureType), error);
            checkContentCallback.onResult(bundle);
            future.completeExceptionally(new TimeoutException());
        } catch (RuntimeException e) {
            Slog.e(TAG, "Fail to call loadFeature", e);
            Bundle bundle = new Bundle();
            ArrayList<Integer> error = new ArrayList<>();
            error.add(ContentSafetyManager.CONTENT_SAFETY_LOAD_FEATURE_INVOKE_ERROR);
            bundle.putIntegerArrayList(Integer.toString(featureType), error);
            checkContentCallback.onResult(bundle);
        }
    }

    private void getFeatureOnError(int featureType, ICheckContentCallback checkContentCallback)
            throws RemoteException {
        Slog.e(TAG, "getFeature is failed");
        Bundle bundle = new Bundle();
        ArrayList<Integer> error = new ArrayList<>();
        error.add(ContentSafetyManager.CONTENT_SAFETY_LOAD_FEATURE_INTERNAL_ERROR);
        bundle.putIntegerArrayList(Integer.toString(featureType), error);
        checkContentCallback.onResult(bundle);
    }

    @NonNull
    private IGetFeatureCallback handleGetFeatureResult(
            int featureType,
            Bundle input,
            AndroidFuture future,
            AndroidFuture cancellationSignalFuture,
            @NonNull ICheckContentCallback checkContentCallback) {
        return new WrappedGetFeatureCallback(
                this,
                featureType,
                input,
                mRemoteContentSafetyService.getCallingUid(),
                future,
                cancellationSignalFuture,
                checkContentCallback);
    }

    private void loadFeatureCallbackOnResult(
            int featureType,
            Bundle input,
            AndroidFuture future,
            AndroidFuture cancellationSignalFuture,
            ICheckContentCallback checkContentCallback)
            throws RemoteException {
        Slog.i(TAG, "loadFeature is completed successfully");

        // call checkContent
        try {
            AndroidFuture checkContentResultFuture =
                    mRemoteSandboxedService.postAsync(
                            service -> {
                                service.requestCheckContent(
                                        featureType,
                                        input,
                                        wrapCancellationFuture(cancellationSignalFuture),
                                        wrapCheckContentCallback(future, checkContentCallback));
                                return future.orTimeout(
                                        getIdleTimeoutMsContentSafetySandboxedService(),
                                        TimeUnit.MILLISECONDS);
                            });
            Slog.i(TAG, "checkContent is completed successfully ");

            checkContentResultFuture =
                    checkContentResultFuture.whenCompleteAsync(
                            (c, e) -> ContentSafetyBundleUtil.tryCloseResource(input),
                            mResourceClosingExecutor);
            future.complete(null);
        } catch (RuntimeException e) {
            Slog.e(TAG, "Fail to call CheckContent", e);
            Bundle bundle = new Bundle();
            ArrayList<Integer> error = new ArrayList<>();
            error.add(ContentSafetyManager.CONTENT_SAFETY_CHECK_CONTENT_INVOKE_ERROR);
            bundle.putIntegerArrayList(Integer.toString(featureType), error);
            checkContentCallback.onResult(bundle);
        }
    }

    private void loadFeatureCallbackOnError(
            int featureType, ICheckContentCallback checkContentCallback) throws RemoteException {
        Slog.e(TAG, "loadFeature failed");
        Bundle bundle = new Bundle();
        ArrayList<Integer> error = new ArrayList<>();
        error.add(ContentSafetyManager.CONTENT_SAFETY_LOAD_FEATURE_INTERNAL_ERROR);
        bundle.putIntegerArrayList(Integer.toString(featureType), error);
        checkContentCallback.onResult(bundle);
    }

    @NonNull
    private ILoadFeatureCallback handleLoadFeatureCallback(
            int featureType,
            Bundle input,
            AndroidFuture future,
            AndroidFuture cancellationSignalFuture,
            ICheckContentCallback checkContentCallback) {
        return new WrappedLoadFeatureCallback(
                this,
                featureType,
                input,
                mRemoteSandboxedService.getCallingUid(),
                future,
                cancellationSignalFuture,
                checkContentCallback);
    }

    /**
     * Returning the package name of the remote service.
     *
     * @param componentName the component name to retrieve the packageName.
     * @return a package name
     */
    @Nullable
    public String getRemoteConfiguredPackageName(ComponentName componentName) {
        try {
            if (componentName != null) {
                return componentName.getPackageName();
            }
        } catch (Resources.NotFoundException e) {
            Slog.e(TAG, "Could not find resource", e);
        }

        return null;
    }

    private long getIdleTimeoutMsContentSafetySandboxedService() {
        return Settings.Secure.getLongForUser(
                mContext.getContentResolver(),
                // set 5 seconds idle time before initiate timeout
                Settings.Secure.CONTENT_SAFETY_SANDBOXED_IDLE_TIMEOUT_MS,
                TimeUnit.SECONDS.toMillis(5),
                mContext.getUserId());
    }

    private long getIdleTimeoutMsContentService() {
        return Settings.Secure.getLongForUser(
                mContext.getContentResolver(),
                // set 15 seconds before initiate timeout since download feature is called from
                // content safety service
                Settings.Secure.CONTENT_SAFETY_IDLE_TIMEOUT_MS,
                TimeUnit.SECONDS.toMillis(15),
                mContext.getUserId());
    }

    private long getIdleTimeoutMsSettingsService() {
        return Settings.Secure.getLongForUser(
                mContext.getContentResolver(),
                // set 5 seconds idle time before initiate timeout
                Settings.Secure.CONTENT_SAFETY_SETTINGS_IDLE_TIMEOUT_MS,
                TimeUnit.SECONDS.toMillis(5),
                mContext.getUserId());
    }

    private AndroidFuture<IBinder> wrapCancellationFuture(AndroidFuture future) {
        if (future == null) {
            return null;
        }
        AndroidFuture<IBinder> cancellationFuture = new AndroidFuture<>();
        var unused =
                cancellationFuture.whenCompleteAsync(
                        (c, e) -> {
                            if (e != null) {
                                Slog.e(
                                        TAG,
                                        "Error forwarding ICancellationSignal to manager layer",
                                        e);
                                future.completeExceptionally(e);
                            } else {
                                future.complete(
                                        new ICancellationSignal.Stub() {
                                            // Suppressing Lint check
                                            // SimpleManualPermissionEnforcement since cancel() is
                                            // not annotated with @EnforcePermission
                                            @Override
                                            @PermissionManuallyEnforced
                                            @SuppressLint("SimpleManualPermissionEnforcement")
                                            public void cancel() throws RemoteException {
                                                if (android.app.contentsafety.flags.Flags
                                                        .enableContentsafety()) {
                                                    mContext.enforceCallingOrSelfPermission(
                                                            Manifest.permission
                                                                    .CHECK_CONTENT_SAFETY,
                                                            TAG);
                                                    ICancellationSignal.Stub.asInterface(c)
                                                            .cancel();
                                                }
                                            }
                                        });
                            }
                        });
        return cancellationFuture;
    }

    private void ensureRemoteContentSafetyServicesInitialized() {
        synchronized (mLock) {
            setRemoteServiceComponentNames();

            if (mRemoteContentSafetySettingsService == null) {
                // System Service connect to the remote settings service with its own permission.
                Binder.withCleanCallingIdentity(
                        () ->
                                validateServiceRequiresPermission(
                                        mContentSafetySettingsComponentName,
                                        Manifest.permission.BIND_SETTINGS_CONTENT_SAFETY_SERVICE));
                mRemoteContentSafetySettingsService =
                        new RemoteContentSafetySettingsService(
                                mContext,
                                mContentSafetySettingsComponentName,
                                UserHandle.SYSTEM.getIdentifier());
            }

            if (mIsSandboxedServicePcc) {
                if (mRemoteContentSafetyPccService == null) {
                    // System Service connect to the remote PCC service with its own
                    // permission.
                    Binder.withCleanCallingIdentity(
                            () ->
                                    validateServiceRequiresPermission(
                                            mContentSafetyPccComponentName,
                                            Manifest.permission
                                                    .BIND_SANDBOXED_CONTENT_SAFETY_SERVICE));
                    mRemoteContentSafetyPccService =
                            mPccServiceConnectionFactory.create(mContentSafetyPccComponentName);
                }
                mRemoteSandboxedService = mRemoteContentSafetyPccService;
            } else {
                if (mRemoteContentSafetyIsolatedService == null) {
                    // System Service connect to the remote isolated service with its own
                    // permission.
                    Binder.withCleanCallingIdentity(
                            () ->
                                    validateServiceRequiresPermission(
                                            mContentSafetyIsolatedComponentName,
                                            Manifest.permission
                                                    .BIND_SANDBOXED_CONTENT_SAFETY_SERVICE));
                    mRemoteContentSafetyIsolatedService =
                            mIsolatedServiceConnectionFactory.create(
                                    mContentSafetyIsolatedComponentName);
                }
                mRemoteSandboxedService = mRemoteContentSafetyIsolatedService;
            }

            if (mRemoteContentSafetyService == null) {
                Binder.withCleanCallingIdentity(
                        () ->
                                validateServiceRequiresPermission(
                                        mContentSafetyComponentName,
                                        Manifest.permission.BIND_CONTENT_SAFETY_SERVICE));
                mRemoteContentSafetyService =
                        new RemoteContentSafetyService(
                                mContext,
                                mContentSafetyComponentName,
                                UserHandle.SYSTEM.getIdentifier());
            }

            // setup ServiceLifeCycleCallbacks for the Settings Service
            mRemoteContentSafetySettingsService.setServiceLifecycleCallbacks(
                    new ServiceConnector.ServiceLifecycleCallbacks<>() {
                        @Override
                        public void onConnected(@NonNull IContentSafetySettingsService service) {
                            if (mRemoteContentSafetyService != null) {
                                mRemoteContentSafetyService.run(
                                        IContentSafetyService::notifySettingsServiceConnected);
                            }
                        }

                        @Override
                        public void onDisconnected(@NonNull IContentSafetySettingsService service) {
                            if (mRemoteContentSafetyService != null) {
                                mRemoteContentSafetyService.run(
                                        IContentSafetyService::notifySettingsServiceDisconnected);
                            }
                        }

                        @Override
                        public void onBinderDied() {
                            if (mRemoteContentSafetyService != null) {
                                mRemoteContentSafetyService.run(
                                        IContentSafetyService::notifySettingsServiceDisconnected);
                            }
                        }
                    });

            // Setup ServiceLifeCycleCallbacks for the Sandboxed Service
            mRemoteSandboxedService.setServiceLifecycleCallbacks(
                    new ServiceConnector.ServiceLifecycleCallbacks<>() {
                        @Override
                        public void onConnected(@NonNull IContentSafetySandboxedService service) {
                            if (mRemoteContentSafetyService != null) {
                                mRemoteContentSafetyService.run(
                                        IContentSafetyService::notifySandboxedServiceConnected);
                            }
                        }

                        @Override
                        public void onDisconnected(
                                @NonNull IContentSafetySandboxedService service) {
                            if (mRemoteContentSafetyService != null) {
                                mRemoteContentSafetyService.run(
                                        IContentSafetyService::notifySandboxedServiceDisconnected);
                            }
                        }

                        @Override
                        public void onBinderDied() {
                            if (mRemoteContentSafetyService != null) {
                                mRemoteContentSafetyService.run(
                                        IContentSafetyService::notifySandboxedServiceDisconnected);
                            }
                        }
                    });
        }
    }

    private void validateServiceRequiresPermission(
            ComponentName serviceComponent, String requiredPermission) {
        try {
            if (serviceComponent == null || TextUtils.isEmpty(serviceComponent.flattenToString())) {
                throw new IllegalStateException(
                        "Remote Service is not configured to complete" + "the request");
            }
            ServiceInfo serviceInfo =
                    mContext.getPackageManager()
                            .getServiceInfo(
                                    serviceComponent,
                                    PackageManager.MATCH_DIRECT_BOOT_AWARE
                                            | PackageManager.MATCH_DIRECT_BOOT_UNAWARE);
            checkServiceRequiresPermission(serviceInfo, requiredPermission);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(
                    TextUtils.formatSimple(
                            "Could not fetch service info for the remote service %s: %s",
                            serviceComponent.getClassName(), e),
                    e);
        }
    }

    private static void checkServiceRequiresPermission(
            ServiceInfo serviceInfo, String requiredPermission) {
        final String permission = serviceInfo.permission;
        if (!requiredPermission.equals(permission)) {
            throw new SecurityException(
                    TextUtils.formatSimple(
                            "Service %s requires %s permission. Found %s permission",
                            serviceInfo.getComponentName(),
                            requiredPermission,
                            serviceInfo.permission));
        }
    }

    protected void setRemoteServiceComponentNames() {
        try {
            synchronized (mLock) {
                if (mTemporaryServiceNames != null && mTemporaryServiceNames.length == 4) {
                    mContentSafetyComponentName = mTemporaryServiceNames[0];
                    mContentSafetySettingsComponentName = mTemporaryServiceNames[1];
                    mContentSafetyPccComponentName = mTemporaryServiceNames[2];
                    mContentSafetyIsolatedComponentName = mTemporaryServiceNames[3];
                    return;
                }

                mContentSafetyComponentName =
                        ComponentName.unflattenFromString(
                                mContext.getResources()
                                        .getString(R.string.config_defaultContentSafetyService));
                mContentSafetySettingsComponentName =
                        ComponentName.unflattenFromString(
                                mContext.getResources()
                                        .getString(
                                                R.string
                                                        .config_defaultContentSafetySettingsService));
                mContentSafetyIsolatedComponentName =
                        ComponentName.unflattenFromString(
                                mContext.getResources()
                                        .getString(
                                                R.string
                                                        .config_defaultContentSafetyIsolatedService));
                mContentSafetyPccComponentName =
                        ComponentName.unflattenFromString(
                                mContext.getResources()
                                        .getString(R.string.config_defaultContentSafetyPccService));
            }
        } catch (Resources.NotFoundException e) {
            Slog.e(TAG, "Could not find resource", e);
        }
    }

    protected String[] getServiceNames() {
        try {
            synchronized (mLock) {
                if (mTemporaryServiceNames != null && mTemporaryServiceNames.length == 4) {
                    ComponentName isolatedServiceName = mTemporaryServiceNames[3];
                    return new String[] {
                        mTemporaryServiceNames[0].flattenToString(),
                        mTemporaryServiceNames[1].flattenToString(),
                        mTemporaryServiceNames[2].flattenToString(),
                        isolatedServiceName == null ? null : isolatedServiceName.flattenToString()
                    };
                }
                return new String[] {
                    mContext.getResources().getString(R.string.config_defaultContentSafetyService),
                    mContext.getResources()
                            .getString(R.string.config_defaultContentSafetySettingsService),
                    mContext.getResources()
                            .getString(R.string.config_defaultContentSafetyPccService),
                    mContext.getResources()
                            .getString(R.string.config_defaultContentSafetyIsolatedService)
                };
            }
        } catch (Resources.NotFoundException e) {
            Slog.e(TAG, "Could not find resource", e);
            return new String[0];
        }
    }

    private int getSandboxedServiceType() {
        setRemoteServiceComponentNames();
        return (mContentSafetyPccComponentName != null
                        || mContentSafetyIsolatedComponentName == null)
                ? SandboxedServiceType.SERVICE_TYPE_PCC
                : SandboxedServiceType.SERVICE_TYPE_ISOLATED;
    }

    /**
     * Set the names of the temporary services that will be used for testing purposes.
     *
     * @param componentNames temporary service names, should listed with the following order:
     *     ContentSafetyService, ContentSafetySettings, ContentSafetyPccService,
     *     ContentSafetyIsolatedService. Either Pcc or Isolated service name should be set at a time
     *     and set the other name null.
     * @param durationMs duration needed.
     */
    public void setTemporaryServices(@NonNull ComponentName[] componentNames, int durationMs) {
        Objects.requireNonNull(componentNames);
        enforceShellOnly(Binder.getCallingUid(), "setTemporaryServices");
        synchronized (mLock) {
            mTemporaryServiceNames = componentNames;
            if (mRemoteContentSafetyService != null) {
                mRemoteContentSafetyService.unbind();
                mRemoteContentSafetyService = null;
            }
            if (mRemoteContentSafetySettingsService != null) {
                mRemoteContentSafetySettingsService.unbind();
                mRemoteContentSafetySettingsService = null;
            }
            if (mRemoteContentSafetyPccService != null) {
                mRemoteContentSafetyPccService.unbind();
                mRemoteContentSafetyPccService = null;
            }
            if (mRemoteContentSafetyIsolatedService != null) {
                mRemoteContentSafetyIsolatedService.unbind();
                mRemoteContentSafetyIsolatedService = null;
            }
            if (mRemoteSandboxedService != null) {
                mRemoteSandboxedService.unbind();
                mRemoteSandboxedService = null;
            }

            if (durationMs != -1) {
                getTemporaryHandler()
                        .sendEmptyMessageDelayed(MSG_RESET_TEMPORARY_SERVICE, durationMs);
            }
        }
    }

    private synchronized Handler getTemporaryHandler() {
        if (mTemporaryHandler == null) {
            mTemporaryHandler =
                    new Handler(Looper.getMainLooper()) {
                        @Override
                        public void handleMessage(Message msg) {
                            synchronized (mLock) {
                                if (msg.what == MSG_RESET_TEMPORARY_SERVICE) {
                                    resetTemporaryServices();
                                } else {
                                    Slog.wtf(TAG, "invalid handler msg: " + msg);
                                }
                            }
                        }
                    };
        }

        return mTemporaryHandler;
    }

    /**
     * Reset the temporary services set in CTS tests, this method is primarily used to only revert
     * the changes caused by CTS tests.
     */
    public void resetTemporaryServices() {
        synchronized (mLock) {
            if (mTemporaryHandler != null) {
                mTemporaryHandler.removeMessages(MSG_RESET_TEMPORARY_SERVICE);
                mTemporaryHandler = null;
            }

            mRemoteContentSafetyService = null;
            mRemoteContentSafetyIsolatedService = null;
            mRemoteContentSafetyPccService = null;
            mRemoteSandboxedService = null;
            mRemoteContentSafetySettingsService = null;
            mTemporaryServiceNames = new ComponentName[0];
        }
    }

    /**
     * setServiceEnabled used by Shell command to be used in cts tests.
     *
     * @param enabled the value that to be set.
     */
    public void setServiceEnabled(Boolean enabled) {
        enforceShellOnly(Binder.getCallingUid(), "setServiceEnabled");
        synchronized (mLock) {
            mIsServiceEnabled = enabled;
        }
    }

    /**
     * Throws if the caller is not of a shell (or root) UID.
     *
     * @param callingUid pass Binder.callingUid().
     */
    public static void enforceShellOnly(int callingUid, String message) {
        if (callingUid == android.os.Process.SHELL_UID
                || callingUid == android.os.Process.ROOT_UID) {
            return; // okay
        }

        throw new SecurityException(message + ": Only shell user can call it");
    }

    /**
     * {@link Bundle}s annotated with this type will be validated that they are in-effect read-only
     * when passed via Binder IPC. Following restrictions apply :
     *
     * <ul>
     *   <li>{@link PersistableBundle}s are allowed.
     *   <li>Any primitive types or their collections can be added as usual.
     *   <li>IBinder objects should *not* be added.
     *   <li>Parcelable data which has no active-objects, should be added as {@link
     *       Bundle#putByteArray}
     *   <li>Parcelables have active-objects, only following types will be allowed
     *       <ul>
     *         <li>{@link android.os.ParcelFileDescriptor} opened in {@link
     *             android.os.ParcelFileDescriptor#MODE_READ_ONLY}
     *       </ul>
     * </ul>
     *
     * In all other scenarios the system-server might throw a {@link
     * android.os.BadParcelableException} if the Bundle validation fails.
     */
    @Hide
    @Target({ElementType.PARAMETER, ElementType.FIELD})
    public @interface CheckLoadFeatureParams {}

    private static void enforceExpectedCaller(int expectedCallingUid) {
        int callingUid = Binder.getCallingUid();
        if (callingUid != expectedCallingUid) {
            throw new SecurityException(
                    "Calling uid "
                            + callingUid
                            + " does not match expected uid "
                            + expectedCallingUid);
        }
    }

    private static class WrappedCheckContentCallback extends ICheckContentCallback.Stub {
        private final AndroidFuture mFuture;
        private final ICheckContentCallback mCallback;
        private final int mExpectedCallingUid;

        WrappedCheckContentCallback(
                int callingUid, AndroidFuture future, ICheckContentCallback callback) {
            mExpectedCallingUid = callingUid;
            mFuture = future;
            mCallback = callback;
        }

        @Override
        @PermissionManuallyEnforced
        public void onResult(Bundle contentSafetyResult) throws RemoteException {
            enforceExpectedCaller(mExpectedCallingUid);
            mCallback.onResult(contentSafetyResult);
            mFuture.complete(null);
        }

        @Override
        @PermissionManuallyEnforced
        public void onClassification(List<ContentClassificationResult> result)
                throws RemoteException {
            enforceExpectedCaller(mExpectedCallingUid);
            mCallback.onClassification(result);
        }

        @Override
        @PermissionManuallyEnforced
        public void onClassificationComplete() throws RemoteException {
            enforceExpectedCaller(mExpectedCallingUid);
            mCallback.onClassificationComplete();
            mFuture.complete(null);
        }
    }

    private static class WrappedIsFeatureEnabledCallback extends IIsFeatureEnabledCallback.Stub {
        private final AndroidFuture mFuture;
        private final ContentSafetyManagerService mService;
        private final int mFeatureType;
        private final IIsFeatureEnabledCallback mCallback;
        private final int mExpectedCallingUid;

        WrappedIsFeatureEnabledCallback(
                ContentSafetyManagerService service,
                int featureType,
                int callingUid,
                AndroidFuture future,
                IIsFeatureEnabledCallback callback) {
            mService = service;
            mFeatureType = featureType;
            mExpectedCallingUid = callingUid;
            mFuture = future;
            mCallback = callback;
        }

        @Override
        @PermissionManuallyEnforced
        public void onSuccess(boolean result) throws RemoteException {
            enforceExpectedCaller(mExpectedCallingUid);
            synchronized (mService.mLock) {
                mService.mFeaturesEnabled.put(mFeatureType, result);
            }
            mCallback.onSuccess(result);
            mFuture.complete(null);
        }

        @Override
        @PermissionManuallyEnforced
        public void onFailure(int failureStatus) throws RemoteException {
            enforceExpectedCaller(mExpectedCallingUid);
            synchronized (mService.mLock) {
                mService.mFeaturesEnabled.put(mFeatureType, false);
            }
            mCallback.onFailure(failureStatus);
            mFuture.completeExceptionally(new TimeoutException());
        }
    }

    private static class WrappedGetFeatureCallback extends IGetFeatureCallback.Stub {
        private final ContentSafetyManagerService mService;
        private final int mFeatureType;
        private final Bundle mInput;
        private final AndroidFuture mFuture;
        private final AndroidFuture mCancellationSignalFuture;
        private final ICheckContentCallback mCheckContentCallback;
        private final int mExpectedCallingUid;

        WrappedGetFeatureCallback(
                ContentSafetyManagerService service,
                int featureType,
                Bundle input,
                int callingUid,
                AndroidFuture future,
                AndroidFuture cancellationSignalFuture,
                ICheckContentCallback checkContentCallback) {
            mService = service;
            mFeatureType = featureType;
            mInput = input;
            mExpectedCallingUid = callingUid;
            mFuture = future;
            mCancellationSignalFuture = cancellationSignalFuture;
            mCheckContentCallback = checkContentCallback;
        }

        @Override
        @PermissionManuallyEnforced
        public void onResult(@CheckLoadFeatureParams Bundle result) throws RemoteException {
            enforceExpectedCaller(mExpectedCallingUid);
            mService.getFeatureCallbackOnResult(
                    result,
                    mFeatureType,
                    mInput,
                    mFuture,
                    mCancellationSignalFuture,
                    mCheckContentCallback);
        }

        @Override
        @PermissionManuallyEnforced
        public void onError(int errorCode) throws RemoteException {
            enforceExpectedCaller(mExpectedCallingUid);
            mService.getFeatureOnError(mFeatureType, mCheckContentCallback);
        }
    }

    private static class WrappedLoadFeatureCallback extends ILoadFeatureCallback.Stub {
        private final ContentSafetyManagerService mService;
        private final int mFeatureType;
        private final Bundle mInput;
        private final AndroidFuture mFuture;
        private final AndroidFuture mCancellationSignalFuture;
        private final ICheckContentCallback mCheckContentCallback;
        private final int mExpectedCallingUid;

        WrappedLoadFeatureCallback(
                ContentSafetyManagerService service,
                int featureType,
                Bundle input,
                int callingUid,
                AndroidFuture future,
                AndroidFuture cancellationSignalFuture,
                ICheckContentCallback checkContentCallback) {
            mService = service;
            mFeatureType = featureType;
            mInput = input;
            mExpectedCallingUid = callingUid;
            mFuture = future;
            mCancellationSignalFuture = cancellationSignalFuture;
            mCheckContentCallback = checkContentCallback;
        }

        @Override
        @PermissionManuallyEnforced
        public void onResult() throws RemoteException {
            enforceExpectedCaller(mExpectedCallingUid);
            mService.loadFeatureCallbackOnResult(
                    mFeatureType,
                    mInput,
                    mFuture,
                    mCancellationSignalFuture,
                    mCheckContentCallback);
        }

        @Override
        @PermissionManuallyEnforced
        public void onError(int errorCode) throws RemoteException {
            enforceExpectedCaller(mExpectedCallingUid);
            mService.loadFeatureCallbackOnError(mFeatureType, mCheckContentCallback);
        }
    }

    private class ServiceConnectionFactory {
        private final int mBindingFlags;
        private final int mSandboxedServiceType;

        ServiceConnectionFactory(int sandboxedServiceType) {
            mSandboxedServiceType = sandboxedServiceType;
            int flags = BIND_FOREGROUND_SERVICE | BIND_INCLUDE_CAPABILITIES | BIND_AUTO_CREATE;
            // TODO: Should we add the following line?
            // flags |= Context.BIND_SHARED_ISOLATED_PROCESS;
            mBindingFlags = flags;
        }

        RemoteContentSafetySandboxedService create(@NonNull ComponentName componentName) {
            Intent remoteSandboxedServiceIntent =
                    new Intent(ContentSafetySandboxedService.SERVICE_INTERFACE)
                            .setComponent(componentName)
                            .setPackage(componentName.getPackageName());
            RemoteContentSafetySandboxedService connection =
                    new RemoteContentSafetySandboxedService(
                            mContext,
                            remoteSandboxedServiceIntent,
                            mBindingFlags,
                            UserHandle.SYSTEM.getIdentifier(),
                            IContentSafetySandboxedService.Stub::asInterface,
                            mSandboxedServiceType);
            connection.connect();
            return connection;
        }
    }
}

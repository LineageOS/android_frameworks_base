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

package com.android.server.privatecompute;

import static android.service.personalcontext.Flags.allowUnderstanderRegistration;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.app.ondeviceintelligence.Content;
import android.app.ondeviceintelligence.ModelDownloadCallback;
import android.app.ondeviceintelligence.OnDeviceIntelligenceException;
import android.app.ondeviceintelligence.OnDeviceIntelligenceManager;
import android.app.ondeviceintelligence.Part;
import android.app.ondeviceintelligence.contentprotection.ContentProtectionModel;
import android.app.ondeviceintelligence.contentprotection.ContentProtectionRequest;
import android.app.ondeviceintelligence.contentprotection.ContentProtectionResponse;
import android.app.privatecompute.AssistantQueryRequest;
import android.app.privatecompute.PccEgressException;
import android.app.privatecompute.flags.Flags;
import android.app.role.RoleManager;
import android.content.Context;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.Log;

import com.android.internal.infra.AndroidFuture;
import com.android.internal.os.BackgroundThread;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Handles model initialization, status tracking, screening inference, and category conversion
 * for Content Protection inside the PCC egress framework.
 */
final class ContentProtectionHandler {
    private static final String TAG = "ContentProtectionHandler";
    private static final long SCAN_CONTENT_TIMEOUT_MS = 1000L;
    private static final long MODEL_CHECK_COOLDOWN_MS = 3 * 60 * 60 * 1000L; // 3 hours

    private final Context mContext;
    private final ExecutorService mExecutorService;

    private volatile ContentProtectionModel mContentProtectionModel = null;
    private volatile boolean mIsContentProtectionSupported = false;
    private volatile boolean mIsModelDownloading = false;
    private volatile boolean mIsModelDownloaded = false;
    private volatile boolean mRetryModelDownload = false;
    private volatile long mLastModelCheckTimestampMs = 0;

    private final PccSandboxManagerServiceImpl mService;

    ContentProtectionHandler(
            @NonNull Context context,
            @NonNull ExecutorService executorService,
            @NonNull PccSandboxManagerServiceImpl service) {
        mContext = context;
        mExecutorService = executorService;
        mService = service;
    }

    void onUserUnlocked(int userId) {
        if (Flags.enableIntentClassification() && mContentProtectionModel == null) {
            mExecutorService.execute(() -> {
                var unused = initializeContentProtectionModel(userId);
            });
        }
    }

    @RequiresPermission(anyOf = {
            Manifest.permission.INTERACT_ACROSS_USERS_FULL,
            Manifest.permission.INTERACT_ACROSS_USERS
    })
    void resetForTesting() {
        mContentProtectionModel = null;
        mIsContentProtectionSupported = false;
        mIsModelDownloading = false;
        mIsModelDownloaded = false;
        mLastModelCheckTimestampMs = 0;
        if (Flags.enableIntentClassification()) {
            AndroidFuture<ContentProtectionModel> future =
                    fetchContentProtectionModel(mService.getCurrentUser());
            if (future != null) {
                try {
                    future.get(10000, TimeUnit.MILLISECONDS);
                } catch (Exception e) {
                    Log.w(TAG, "resetForTesting: waiting for model check failed or timed out", e);
                }
            }
        }
    }

    @RequiresPermission(anyOf = {
            Manifest.permission.INTERACT_ACROSS_USERS_FULL,
            Manifest.permission.INTERACT_ACROSS_USERS
    })
    @Nullable
    synchronized AndroidFuture<ContentProtectionModel> initializeContentProtectionModel() {
        // Use currently active userId for initial model download. Secondary profiles'
        // download will be triggered upon first request.
        return initializeContentProtectionModel(mService.getCurrentUser());
    }

    @Nullable
    synchronized AndroidFuture<ContentProtectionModel> initializeContentProtectionModel(
            int userId) {
        return fetchContentProtectionModel(userId);
    }

    private boolean hasUserConsentForCurrentAssistant(int userId) {
        if (!allowUnderstanderRegistration()) {
            return true;
        }
        final RoleManager roleManager = mContext.getSystemService(RoleManager.class);
        if (roleManager == null) {
            return true;
        }
        final List<String> holders =
                roleManager.getRoleHoldersAsUser(
                        RoleManager.ROLE_ASSISTANT, UserHandle.of(userId));
        if (holders == null || holders.isEmpty()) {
            return false;
        }
        final String assistantPackage = holders.get(0);
        return mService.hasUserConsent(userId, assistantPackage);
    }

    @Nullable
    private AndroidFuture<ContentProtectionModel> fetchContentProtectionModel(int userId) {
        if (!Flags.enableIntentClassification()) {
            return null;
        }
        if (mContentProtectionModel != null && mIsModelDownloaded && !mRetryModelDownload) {
            return null;
        }
        if (mLastModelCheckTimestampMs > 0
                && SystemClock.elapsedRealtime() - mLastModelCheckTimestampMs
                        < MODEL_CHECK_COOLDOWN_MS) {
            return null;
        }
        mLastModelCheckTimestampMs = SystemClock.elapsedRealtime();

        if (!hasUserConsentForCurrentAssistant(userId)) {
            Log.i(TAG, "ACE settings disabled for current assistant, skipping model fetch");
            return null;
        }

        OnDeviceIntelligenceManager odim =
                mContext.getSystemService(OnDeviceIntelligenceManager.class);
        if (odim == null) {
            Log.w(TAG, "OnDeviceIntelligenceManager service not available");
            return null;
        }

        AndroidFuture<ContentProtectionModel> readyFuture = new AndroidFuture<>();
        try {
            odim.fetchContentProtectionModel(
                    BackgroundThread.getExecutor(),
                    new OutcomeReceiver<
                            ContentProtectionModel, OnDeviceIntelligenceException>() {
                        @Override
                        public void onResult(ContentProtectionModel model) {
                            mIsContentProtectionSupported = true;
                            onContentProtectionModelFetched(model, readyFuture);
                        }

                        @Override
                        public void onError(OnDeviceIntelligenceException e) {
                            Log.e(TAG, "Failed to fetch ContentProtectionModel", e);
                            readyFuture.completeExceptionally(e);
                        }
                    });
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            Log.w(TAG, "Content protection model not available or not configured: " + e);
            readyFuture.completeExceptionally(e);
        }
        return readyFuture;
    }

    @RequiresPermission(Manifest.permission.USE_ON_DEVICE_INTELLIGENCE)
    private void onContentProtectionModelFetched(
            @NonNull ContentProtectionModel model,
            @Nullable AndroidFuture<ContentProtectionModel> readyFuture) {
        mContentProtectionModel = model;
        try {
            model.getStatus(
                    BackgroundThread.getExecutor(),
                    new OutcomeReceiver<Integer, OnDeviceIntelligenceException>() {
                        @Override
                        public void onResult(Integer status) {
                            if (status == ContentProtectionModel.MODEL_STATUS_AVAILABLE) {
                                mIsModelDownloaded = true;
                                mIsModelDownloading = false;
                                if (readyFuture != null) {
                                    readyFuture.complete(model);
                                }
                            } else if (status == ContentProtectionModel.MODEL_STATUS_DOWNLOADING) {
                                mIsModelDownloading = true;
                                mIsModelDownloaded = false;
                                if (readyFuture != null) {
                                    readyFuture.completeExceptionally(
                                            new IllegalStateException(
                                                    "Content protection model is currently"
                                                            + " downloading"));
                                }
                            } else {
                                mIsModelDownloading = true;
                                triggerContentProtectionModelDownload(model, readyFuture);
                            }
                        }

                        @Override
                        public void onError(OnDeviceIntelligenceException e) {
                            Log.e(TAG, "Failed to get ContentProtectionModel status", e);
                            mIsModelDownloading = false;
                            mIsModelDownloaded = false;
                            if (readyFuture != null) {
                                readyFuture.completeExceptionally(e);
                            }
                        }
                    });
        } catch (Exception e) {
            Log.w(TAG, "Exception getting ContentProtectionModel status", e);
            mIsModelDownloading = false;
            mIsModelDownloaded = false;
            if (readyFuture != null) {
                readyFuture.completeExceptionally(e);
            }
        }
    }

    @RequiresPermission(Manifest.permission.USE_ON_DEVICE_INTELLIGENCE)
    private void triggerContentProtectionModelDownload(
            @NonNull ContentProtectionModel model,
            @Nullable AndroidFuture<ContentProtectionModel> readyFuture) {
        try {
            model.download(
                    null,
                    BackgroundThread.getExecutor(),
                    new ModelDownloadCallback() {
                        @Override
                        public void onDownloadCompleted() {
                            mIsModelDownloaded = true;
                            mIsModelDownloading = false;
                            mRetryModelDownload = false;
                            if (readyFuture != null) {
                                readyFuture.complete(model);
                            }
                        }

                        @Override
                        public void onDownloadFailed(int failureStatus, String errorMessage) {
                            Log.e(TAG, "Model download failed: " + errorMessage);
                            mIsModelDownloaded = false;
                            mIsModelDownloading = false;
                            mRetryModelDownload = false;
                            if (readyFuture != null) {
                                readyFuture.completeExceptionally(
                                        new IllegalStateException(
                                                "Download failed: " + errorMessage));
                            }
                        }

                        @Override
                        public void onDownloadStarted(long bytesToDownload) {}

                        @Override
                        public void onDownloadProgress(long totalBytes) {}
                    });
        } catch (Exception e) {
            Log.w(TAG, "Exception initiating ContentProtectionModel download", e);
            mIsModelDownloaded = false;
            mIsModelDownloading = false;
            mRetryModelDownload = false;
            if (readyFuture != null) {
                readyFuture.completeExceptionally(e);
            }
        }
    }

    @Nullable
    ContentProtectionResponse scanContentProtection(
            @NonNull AssistantQueryRequest request, int userId)
            throws Exception {
        if (!mIsContentProtectionSupported) {
            mExecutorService.execute(() -> {
                var unused = initializeContentProtectionModel(userId);
            });
            return ContentProtectionResponse.createInsensitive();
        }
        ContentProtectionModel model = mContentProtectionModel;
        if (mIsModelDownloading) {
            return null;
        }
        if (model == null) {
            mExecutorService.execute(() -> {
                var unused = initializeContentProtectionModel(userId);
            });
            return null;
        }

        String queryString = request.getQuery().getQueryString();
        AndroidFuture<ContentProtectionResponse> future = new AndroidFuture<>();
        Content content = new Content(List.of(Part.createText(queryString)));
        final CancellationSignal cancellationSignal = new CancellationSignal();
        try (ContentProtectionRequest cpRequest = new ContentProtectionRequest(content)) {
            model.scanContent(
                    cpRequest,
                    cancellationSignal,
                    BackgroundThread.getExecutor(),
                    new OutcomeReceiver<
                            ContentProtectionResponse, OnDeviceIntelligenceException>() {
                        @Override
                        public void onResult(ContentProtectionResponse response) {
                            future.complete(response);
                        }

                        @Override
                        public void onError(OnDeviceIntelligenceException error) {
                            final int errorCode = error.getErrorCode();
                            if (errorCode
                                            == OnDeviceIntelligenceException
                                                    .PROCESSING_ERROR_NOT_AVAILABLE
                                     || errorCode
                                            == OnDeviceIntelligenceException
                                                    .PROCESSING_ERROR_SERVICE_UNAVAILABLE
                                     || errorCode
                                            == OnDeviceIntelligenceException
                                                    .ON_DEVICE_INTELLIGENCE_SERVICE_UNAVAILABLE) {
                                mRetryModelDownload = true;
                            }
                            mExecutorService.execute(() -> {
                                var unused = initializeContentProtectionModel(userId);
                            });
                            future.completeExceptionally(error);
                        }
                    });
            return future.get(SCAN_CONTENT_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException | InterruptedException e) {
            cancellationSignal.cancel();
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw e;
        }
    }

    PccEgressException.SensitiveCategoryInfo toSensitiveCategoryInfo(
            @NonNull ContentProtectionResponse response) {
        long bitmask = 0L;
        long mask = response.getDetectedCategories();
        if ((mask & ContentProtectionResponse.FLAG_CATEGORY_HEALTH) != 0) {
            bitmask |= PccEgressException.SensitiveCategoryInfo.FLAG_CATEGORY_HEALTH;
        }
        if ((mask & ContentProtectionResponse.FLAG_CATEGORY_POLITICS) != 0) {
            bitmask |= PccEgressException.SensitiveCategoryInfo.FLAG_CATEGORY_POLITICS;
        }
        if ((mask & ContentProtectionResponse.FLAG_CATEGORY_RELIGION) != 0) {
            bitmask |= PccEgressException.SensitiveCategoryInfo.FLAG_CATEGORY_RELIGION;
        }
        if ((mask & ContentProtectionResponse.FLAG_CATEGORY_FINANCE) != 0) {
            bitmask |= PccEgressException.SensitiveCategoryInfo.FLAG_CATEGORY_FINANCE;
        }
        if ((mask & ContentProtectionResponse.FLAG_CATEGORY_RACE) != 0) {
            bitmask |= PccEgressException.SensitiveCategoryInfo.FLAG_CATEGORY_RACE;
        }
        if ((mask & ContentProtectionResponse.FLAG_CATEGORY_SEXUAL_ORIENTATION) != 0) {
            bitmask |= PccEgressException.SensitiveCategoryInfo.FLAG_CATEGORY_SEXUAL_ORIENTATION;
        }
        if ((mask & ContentProtectionResponse.FLAG_CATEGORY_BIOMETRICS) != 0) {
            bitmask |= PccEgressException.SensitiveCategoryInfo.FLAG_CATEGORY_BIOMETRICS;
        }
        if ((mask & ContentProtectionResponse.FLAG_CATEGORY_TRADE_UNIONS) != 0) {
            bitmask |= PccEgressException.SensitiveCategoryInfo.FLAG_CATEGORY_TRADE_UNIONS;
        }
        if (bitmask == 0 && response.isSensitive()) {
            bitmask |= PccEgressException.SensitiveCategoryInfo.FLAG_CATEGORY_UNKNOWN;
        }
        return new PccEgressException.SensitiveCategoryInfo(bitmask);
    }
}

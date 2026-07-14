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

package android.app.ondeviceintelligence.contentprotection;

import android.annotation.CallbackExecutor;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SystemApi;
import android.app.ondeviceintelligence.BaseOnDeviceModel;
import android.app.ondeviceintelligence.Content;
import android.app.ondeviceintelligence.DownloadCallback;
import android.app.ondeviceintelligence.Feature;
import android.app.ondeviceintelligence.FeatureDetails;
import android.app.ondeviceintelligence.ModelDownloadCallback;
import android.app.ondeviceintelligence.OnDeviceIntelligenceException;
import android.app.ondeviceintelligence.OnDeviceIntelligenceManager;
import android.app.ondeviceintelligence.TokenInfo;
import android.app.privatecompute.flags.Flags;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.PersistableBundle;

import com.android.internal.annotations.VisibleForTesting;

import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Represents a content protection model that can be used to scan content for sensitivity.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_INTENT_CLASSIFICATION)
public final class ContentProtectionModel extends BaseOnDeviceModel implements Parcelable {

    private final Feature mFeature;
    private final String mModelSignature;
    private final long mSupportedSensitivityCategories;
    private final long mMaxTokenLimit;
    private OnDeviceIntelligenceManager mManager;

    /**
     * Constructs a new {@link ContentProtectionModel}.
     *
     * <p>This constructor is typically called by the service implementing
     * {@link android.service.ondeviceintelligence.OnDeviceIntelligenceService} to instantiate
     * the model representation before returning it in
     * {@link android.service.ondeviceintelligence.OnDeviceIntelligenceService#onFetchContentProtectionModel}.
     *
     * <p>The service should populate {@code supportedSensitivityCategories} with a subset of
     * categories defined in {@link ContentProtectionResponse} (e.g.,
     * {@link ContentProtectionResponse#FLAG_CATEGORY_HEALTH}) that reflect the actual capabilities of the
     * underlying model implementation. Not all categories may be supported by a single model
     * depending on its training and configuration.
     *
     * @param feature The underlying feature associated with this model.
     * @param modelSignature A unique signature representing the model build/version.
     * @param supportedSensitivityCategories The sensitivity categories that this model
     *                                       is capable of detecting, represented as a bitmask.
     * @param maxTokenLimit The maximum context length (in tokens) supported by this model for
     *                      scanning.
     * @throws IllegalArgumentException if {@code supportedSensitivityCategories} contains invalid
     *                                  category values.
     */
    public ContentProtectionModel(@NonNull Feature feature, @NonNull String modelSignature,
            @ContentProtectionResponse.SensitivityCategory long supportedSensitivityCategories,
            long maxTokenLimit) {
        mFeature = Objects.requireNonNull(feature);
        mModelSignature = Objects.requireNonNull(modelSignature);
        mSupportedSensitivityCategories = supportedSensitivityCategories;
        if ((mSupportedSensitivityCategories
                & ~ContentProtectionResponse.VALID_CATEGORIES_MASK) != 0L) {
            throw new IllegalArgumentException(
                    "Invalid sensitivity category mask: " + supportedSensitivityCategories);
        }
        mMaxTokenLimit = maxTokenLimit;
    }

    /**
     * Sets the manager for this model.
     */
    @Hide
    @Override
    @VisibleForTesting
    public void setOnDeviceIntelligenceManager(@NonNull OnDeviceIntelligenceManager manager) {
        mManager = manager;
    }

    @Hide
    @Override
    @Nullable
    public OnDeviceIntelligenceManager getManager() {
        return mManager;
    }

    @Hide
    @Override
    @Nullable
    public Feature getFeature() {
        return mFeature;
    }

    /**
     * Returns the supported sensitivity categories as a bitmask.
     *
     * <p>The supported categories depend on the specific model implementation and configuration
     * of the underlying service. Clients should query this to know what categories the model
     * is capable of detecting.
     *
     * @return a bitmask of sensitivity category constants defined in
     *         (e.g.
     *         {@link ContentProtectionResponse#FLAG_CATEGORY_HEALTH}) supported by this model.
     */
    @ContentProtectionResponse.SensitivityCategory
    public long getSupportedSensitivityCategories() {
        return mSupportedSensitivityCategories;
    }

    @Override
    @NonNull
    public String getModelSignature() {
        return mModelSignature;
    }

    @Override
    @NonNull
    public String getName() {
        return mFeature.getName();
    }

    @Override
    @RequiresPermission(android.Manifest.permission.USE_ON_DEVICE_INTELLIGENCE)
    public void getStatus(@NonNull Executor executor,
            @NonNull OutcomeReceiver<@Status Integer, OnDeviceIntelligenceException> callback) {
        Objects.requireNonNull(mManager,
                "OnDeviceIntelligenceManager instance not attached to this Model.");
        mManager.getFeatureDetails(mFeature, executor, new OutcomeReceiver<>() {
            @Override
            public void onResult(FeatureDetails result) {
                int status = result.getFeatureStatus();
                int modelStatus = switch (status) {
                    case FeatureDetails.FEATURE_STATUS_DOWNLOADABLE -> MODEL_STATUS_DOWNLOADABLE;
                    case FeatureDetails.FEATURE_STATUS_DOWNLOADING -> MODEL_STATUS_DOWNLOADING;
                    case FeatureDetails.FEATURE_STATUS_AVAILABLE -> MODEL_STATUS_AVAILABLE;
                    default -> MODEL_STATUS_UNAVAILABLE;
                };
                callback.onResult(modelStatus);
            }

            @Override
            public void onError(OnDeviceIntelligenceException error) {
                callback.onError(error);
            }
        });
    }

    @Override
    @RequiresPermission(android.Manifest.permission.USE_ON_DEVICE_INTELLIGENCE)
    public void download(@Nullable CancellationSignal signal, @NonNull Executor executor,
            @NonNull ModelDownloadCallback callback) {
        Objects.requireNonNull(mManager,
                "OnDeviceIntelligenceManager instance not attached to this Model.");
        mManager.requestFeatureDownload(mFeature, signal, executor, new DownloadCallback() {
            @Override
            public void onDownloadStarted(long bytesToDownload) {
                callback.onDownloadStarted(bytesToDownload);
            }

            @Override
            public void onDownloadProgress(long totalBytesDownloaded) {
                callback.onDownloadProgress(totalBytesDownloaded);
            }

            @Override
            public void onDownloadFailed(int failureStatus, @Nullable String errorMessage,
                    @NonNull PersistableBundle errorParams) {
                callback.onDownloadFailed(failureStatus, errorMessage);
            }

            @Override
            public void onDownloadCompleted(@NonNull PersistableBundle downloadParams) {
                callback.onDownloadCompleted();
            }
        });
    }

    @Override
    public long getMaxTokenLimit() {
        return mMaxTokenLimit;
    }

    @Override
    @RequiresPermission(android.Manifest.permission.USE_ON_DEVICE_INTELLIGENCE)
    public void countTokens(@NonNull Content requestContent, @NonNull Executor executor,
            @NonNull OutcomeReceiver<Long, OnDeviceIntelligenceException> callback) {
        Objects.requireNonNull(mManager,
                "OnDeviceIntelligenceManager instance not attached to this Model.");
        mManager.requestTokenInfo(mFeature, requestContent, null, executor,
                new OutcomeReceiver<>() {
                    @Override
                    public void onResult(TokenInfo result) {
                        callback.onResult((long) result.getCount());
                    }

                    @Override
                    public void onError(OnDeviceIntelligenceException error) {
                        callback.onError(error);
                    }
                });
    }

    /**
     * Scans the content in the request for sensitivity.
     *
     * @param request The scan request.
     * @param signal A signal to cancel the operation.
     * @param executor The executor to run the callback on.
     * @param callback The callback to receive the response.
     */
    @RequiresPermission(android.Manifest.permission.USE_ON_DEVICE_INTELLIGENCE)
    public void scanContent(
            @NonNull ContentProtectionRequest request,
            @Nullable CancellationSignal signal,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull
                    OutcomeReceiver<ContentProtectionResponse, OnDeviceIntelligenceException>
                            callback) {
        Objects.requireNonNull(mManager,
                "OnDeviceIntelligenceManager instance not attached to this Model.");
        mManager.scanContent(mFeature, request, signal, executor, callback);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mFeature, flags);
        dest.writeString8(mModelSignature);
        dest.writeLong(mSupportedSensitivityCategories);
        dest.writeLong(mMaxTokenLimit);
    }

    public static final @NonNull Creator<ContentProtectionModel> CREATOR =
            new Creator<ContentProtectionModel>() {
                @Override
                public ContentProtectionModel createFromParcel(Parcel in) {
                    return new ContentProtectionModel(in);
                }

                @Override
                public ContentProtectionModel[] newArray(int size) {
                    return new ContentProtectionModel[size];
                }
            };

    private ContentProtectionModel(Parcel in) {
        mFeature = in.readTypedObject(Feature.CREATOR);
        mModelSignature = in.readString8();
        mSupportedSensitivityCategories = in.readLong();
        mMaxTokenLimit = in.readLong();
    }
}

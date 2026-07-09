/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app.ondeviceintelligence;

import android.Manifest;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SystemApi;
import android.app.ondeviceintelligence.flags.Flags;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.os.PersistableBundle;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import java.util.concurrent.Executor;

/** Common interface for all on-device models. */
@SystemApi
@FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q2)
public interface OnDeviceModel {
    /** Model is unavailable. */
    public static final int MODEL_STATUS_UNAVAILABLE = 0;

    /** Model can be downloaded. */
    public static final int MODEL_STATUS_DOWNLOADABLE = 1;

    /** Model is being downloaded. */
    public static final int MODEL_STATUS_DOWNLOADING = 2;

    /** Model is available for use. */
    public static final int MODEL_STATUS_AVAILABLE = 3;

    @Hide
    @IntDef(
            value = {
                MODEL_STATUS_UNAVAILABLE,
                MODEL_STATUS_DOWNLOADABLE,
                MODEL_STATUS_DOWNLOADING,
                MODEL_STATUS_AVAILABLE,
            })
    @Retention(RetentionPolicy.SOURCE)
    @Target({ElementType.TYPE_USE, ElementType.METHOD, ElementType.PARAMETER, ElementType.FIELD})
    @interface Status {}

    /**
     * Key for the request options bundle to specify the request kind. The value must be one of the
     * REQUEST_KIND_* constants from {@link RequestKind}, for example {@link
     * RequestKind#REQUEST_KIND_INTERACTIVE}.
     *
     * <p>Note: This is a best-effort override and the remote service might ignore the option
     * provided.
     */
    @FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    public static final String OPTION_OVERRIDE_REQUEST_KIND =
            "android.app.ondeviceintelligence.OPTION_OVERRIDE_REQUEST_KIND";

    @FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    @IntDef(
            value = {
                REQUEST_KIND_UNSPECIFIED,
                REQUEST_KIND_INTERACTIVE,
                REQUEST_KIND_NON_INTERACTIVE,
                REQUEST_KIND_OPPORTUNISTIC
            })
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @Target({ElementType.TYPE_USE, ElementType.METHOD, ElementType.PARAMETER, ElementType.FIELD})
    public @interface RequestKind {}

    /**
     * Default request kind to use when request kind is not specified.
     */
    @FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    public static final int REQUEST_KIND_UNSPECIFIED = 0;

    /**
     * Stacked (LIFO) processing.
     *
     * <p>When processing a new request of kind REQUEST_KIND_INTERACTIVE, if remote service is
     * already busy with another request, the new request should be added at the FRONT of the
     * priority queue and scheduled immediately, and the currently running request should be
     * suspended or terminated: if the currently running request was of kind
     * REQUEST_KIND_OPPORTUNISTIC, it should be terminated, otherwise it should be suspended, to be
     * executed as soon as the new inference completes (unless another REQUEST_KIND_INTERACTIVE
     * request comes in before then).
     *
     * <p>(The remote service should use a LIFO queuing strategy for interactive requests since the
     * user is believed to be more likely to switch back to the UI screen corresponding to the most
     * recent request rather than earlier requests.)
     */
    @FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    public static final int REQUEST_KIND_INTERACTIVE = 1;

    /**
     * Queued (FIFO) processing.
     *
     * <p>When processing a new request of kind REQUEST_KIND_NON_INTERACTIVE, if remote service is
     * already busy with another request, the new request should be added at the BACK of the
     * priority queue, to be executed once there are no outstanding REQUEST_KIND_INTERACTIVE or
     * REQUEST_KIND_OPPORTUNISTIC requests and all prior REQUEST_KIND_NON_INTERACTIVE requests have
     * completed.
     */
    @FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    public static final int REQUEST_KIND_NON_INTERACTIVE = 2;

    /**
     * Immediate processing, if resources are available.
     *
     * <p>When processing a new request of kind REQUEST_KIND_OPPORTUNISTIC, if remote service is
     * already busy with another request, the new request should immediately fail. Also, if a new
     * request of kind REQUEST_KIND_INTERACTIVE comes in while the opportunistic request is
     * processing, the opportunistic request should be terminated and should immediately fail at
     * that point.
     */
    @FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    public static final int REQUEST_KIND_OPPORTUNISTIC = 3;


    /**
     * Returns the unique signature of this model.
     *
     * <p>This can be used for example in the {@link android.app.appsearch.EmbeddingVector}.
     *
     * <p>The signature should typically include the hosting package name, model name, and model
     * version, such that the tuple is unique globally across time.
     *
     * @return The unique signature of this model.
     */
    @NonNull
    String getModelSignature();

    /** Returns the user-friendly name of this model. */
    @NonNull
    String getName();

    /**
     * Checks the current availability status of the model (e.g., {@link
     * #MODEL_STATUS_DOWNLOADABLE}, {@link #MODEL_STATUS_DOWNLOADING}, {@link
     * #MODEL_STATUS_AVAILABLE}).
     *
     * @param executor The executor to run the callback on.
     * @param callback The callback to populate the status of the model.
     */
    void getStatus(
            @NonNull Executor executor,
            @NonNull OutcomeReceiver<@Status Integer, OnDeviceIntelligenceException> callback);

    /**
     * Triggers the download of the model assets.
     *
     * @param signal The signal to invoke cancellation on the operation in the remote
     *     implementation.
     * @param executor The executor to run the callback on.
     * @param callback The callback to populate updates about download status.
     */
    void download(
            @Nullable CancellationSignal signal,
            @NonNull Executor executor,
            @NonNull ModelDownloadCallback callback);

    /**
     * Returns the maximum context length (in tokens) supported by the model.
     *
     * @return The maximum context length.
     */
    long getMaxTokenLimit();

    /**
     * Counts the number of tokens in the given content using the model's tokenizer. This is useful
     * for ensuring that the input content fits within the model's maximum token limit.
     *
     * @param requestContent The content payload to tokenize.
     * @param executor The executor to run the callback on.
     * @param callback The callback to receive the token count.
     */
    void countTokens(
            @NonNull Content requestContent,
            @NonNull Executor executor,
            @NonNull OutcomeReceiver<Long, OnDeviceIntelligenceException> callback);

    @Hide
    void setOnDeviceIntelligenceManager(@NonNull OnDeviceIntelligenceManager manager);

    @Hide
    @Nullable
    OnDeviceIntelligenceManager getManager();

    @Hide
    @Nullable
    Feature getFeature();

    /**
     * Asynchronously prewarms the model, to reduce cold start latency.
     *
     * @param signal The signal to invoke cancellation on the operation in the remote
     *     implementation.
     * @param executor The executor to run the callback on.
     * @param callback The callback to receive the prewarm result.
     */
    @RequiresPermission(Manifest.permission.USE_ON_DEVICE_INTELLIGENCE)
    @FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    default void prewarm(
            @Nullable CancellationSignal signal,
            @NonNull Executor executor,
            @NonNull OutcomeReceiver<PersistableBundle, OnDeviceIntelligenceException> callback) {
        OnDeviceIntelligenceManager manager = getManager();
        Feature feature = getFeature();
        if (manager == null || feature == null) {
            callback.onError(
                    new OnDeviceIntelligenceException(
                            OnDeviceIntelligenceException.PROCESSING_ERROR_SERVICE_UNAVAILABLE));
            return;
        }

        manager.processRequest(
                feature,
                new Bundle(),
                OnDeviceIntelligenceManager.REQUEST_TYPE_PREPARE,
                signal,
                null,
                executor,
                new ProcessingCallback() {
                    @Override
                    public void onResult(Bundle result) {
                        callback.onResult(PersistableBundle.EMPTY);
                    }

                    @Override
                    public void onError(OnDeviceIntelligenceException error) {
                        callback.onError(error);
                    }
                });
    }
}

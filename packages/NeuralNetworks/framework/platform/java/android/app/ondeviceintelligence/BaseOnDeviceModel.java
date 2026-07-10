/*
 * Copyright (C) 2026 The Android Open Source Project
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
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.app.ondeviceintelligence.flags.Flags;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.os.PersistableBundle;
import java.util.concurrent.Executor;

/**
 * Internal base class for on-device models.
 */
@Hide
public abstract class BaseOnDeviceModel implements OnDeviceModel {
    /**
     * Sets the manager for this model.
     */
    @Hide
    public abstract void setOnDeviceIntelligenceManager(@NonNull OnDeviceIntelligenceManager manager);

    /**
     * Gets the manager for this model.
     */
    @Hide
    @Nullable
    public abstract OnDeviceIntelligenceManager getManager();

    /**
     * Gets the feature for this model.
     */
    @Hide
    @Nullable
    public abstract Feature getFeature();

    /**
     * Asynchronously prewarms the model, to reduce cold start latency.
     *
     * @param signal The signal to invoke cancellation on the operation in the remote
     *     implementation.
     * @param executor The executor to run the callback on.
     * @param callback The callback to receive the prewarm result.
     */
    @Override
    @RequiresPermission(Manifest.permission.USE_ON_DEVICE_INTELLIGENCE)
    @FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    public void prewarm(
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

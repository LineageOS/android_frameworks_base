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

package android.service.ondeviceintelligence;

import android.os.PersistableBundle;

/**
 * Asynchronous callback used by {@link OnDeviceIntelligenceGatewayService} to
 * deliver the binder and service metadata.
 *
 * @hide
 */
oneway interface IOnDeviceIntelligenceGatewayServiceCallback {
    /**
     * Invoked when the gateway service details are retrieved.
     *
     * @param serviceBinder Raw custom service Binder to be forwarded to the client.
     * @param serviceMetadata PersistableBundle containing service metadata (e.g. versioning).
     */
    void onServiceDetailsReceived(
            in IBinder serviceBinder,
            in PersistableBundle serviceMetadata);
}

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

import android.service.ondeviceintelligence.IOnDeviceIntelligenceGatewayServiceCallback;

/**
 * Interface for the On-Device Intelligence Gateway Service. This interface is
 * implemented by the configured AI Gateway service (typically an OEM-provided
 * service or AICore acting as a gateway).
 *
 * @hide
 */
oneway interface IOnDeviceIntelligenceGatewayService {
    /**
     * Asynchronously requests the service binder and metadata.
     */
    void getServiceDetails(
            in IOnDeviceIntelligenceGatewayServiceCallback callback);
}

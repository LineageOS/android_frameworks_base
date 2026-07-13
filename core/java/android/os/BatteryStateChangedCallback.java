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

package android.os;

import android.annotation.Hide;
import android.annotation.NonNull;

/**
 * Callback interface to receive updated battery properties.
 */
@Hide
public interface BatteryStateChangedCallback {

    /**
     * Indicates that the battery property is not available from the hardware (e.g. the battery
     * level percentage).
     */
    int ERROR_PROPERTY_UNAVAILABLE = 1;

    /**
     * Called when the battery state changes for the registered properties.
     *
     * @param batteryStateFilter the filter representing the properties that have changed in
     *                           this event
     * @param batteryState the updated battery state
     */
    void onStateChanged(
            @NonNull BatteryStateFilter batteryStateFilter,
            @NonNull BatteryState batteryState);

    /**
     * Called when an error occurs while fetching or listening to battery state changes.
     *
     * @param batteryStateErrorCode the error code indicating the cause of the failure
     * @param errorMsg a detailed description of the error
     */
    void onError(
            @BatteryStateError int batteryStateErrorCode,
            @NonNull String errorMsg);
}

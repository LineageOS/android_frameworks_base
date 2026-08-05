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

package com.android.systemui.auth.biometrics.fingerprint.udfps.interactor

import com.android.systemui.shared.customization.data.SensorLocation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Encapsulates business logic for device entry under-display fingerprint state changes. */
interface DeviceEntryUdfpsInteractor {
    /** Whether the device supports an under display fingerprint sensor. */
    val isUdfpsSupported: StateFlow<Boolean>

    // TODO(b/536944981) - Consider whether to move this into a separate device entry pod.
    /** Whether the under-display fingerprint sensor is enrolled and enabled. */
    val isUdfpsEnrolledAndEnabled: Flow<Boolean>

    // TODO(b/536944981) - Consider whether to move this into a separate device entry pod.
    /** Whether the under display fingerprint sensor is currently running. */
    val isListeningForUdfps: Flow<Boolean>

    /**
     * Location of the under-display fingerprint sensor on the display. Null if the device does not
     * support UDFPS.
     */
    val udfpsLocation: Flow<SensorLocation?>

    val scaleFactor: Float
}

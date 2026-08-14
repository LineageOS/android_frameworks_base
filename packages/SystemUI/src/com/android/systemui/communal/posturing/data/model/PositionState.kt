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

package com.android.systemui.communal.posturing.data.model

import com.android.systemui.communal.posturing.shared.model.ConfidenceLevel

@JvmInline
value class DeviceAngle(val degrees: Int) {
    companion object {
        val UNKNOWN = DeviceAngle(-1)
    }

    val isValid: Boolean
        get() = degrees in 0..360
}

/**
 * Describes the current position and posture of the device.
 *
 * @property stationary confidence level that the device is stationary.
 * @property postured confidence level that the device is in an upright position (eg. on a stand).
 * @property angle The tilt angle of the device in degrees relative to the horizontal plane. 0
 *   indicates lying flat face-up, 90 indicates perfectly upright on an edge, and 180 indicates
 *   lying flat face-down.
 * @property isPostured Whether the device is stationary and upright over the full sample window.
 * @property mayBePostured Whether the device is stationary and upright over the recent sub-window.
 */
data class PositionState(
    @Deprecated("Retained for legacy support only. Use isPostured instead.")
    val stationary: ConfidenceLevel = ConfidenceLevel.Unknown,
    @Deprecated("Retained for legacy support only. Use isPostured instead.")
    val postured: ConfidenceLevel = ConfidenceLevel.Unknown,
    val angle: DeviceAngle = DeviceAngle.UNKNOWN,
    val isPostured: Boolean = false,
    val mayBePostured: Boolean = false,
)

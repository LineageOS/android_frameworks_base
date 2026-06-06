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

package com.android.hardware.input.test.app.model

/** Data class representing an input device found by the system. */
data class InputDeviceInfo(
    val id: Int,
    val vendorId: Int,
    val productId: Int,
    val name: String,
    val type: DeviceType,
) {
    enum class DeviceType(val displayName: String) {
        KEYBOARD("Keyboard"),
        MOUSE("Mouse"),
        OTHER("Other"),
    }
}

/** Represents a possible action that can be mapped to a hardware trigger. */
sealed class ActionOption {
    abstract val label: String

    data class System(val actionType: Int, override val label: String) : ActionOption()

    data class CustomApp(override val label: String) : ActionOption()
}

/** Represents a hardware trigger (button or key). */
data class TriggerOption(val label: String, val keyCode: Int, val type: TriggerType) {
    enum class TriggerType {
        KEYBOARD,
        MOUSE,
    }
}

/** Data class representing a saved mapping between a device, a trigger, and an action. */
data class Mapping(val device: InputDeviceInfo, val triggerLabel: String, val actionLabel: String)

/** Represents the parameters required to configure a custom AppCustomizationAction. */
data class AppActionConfig(
    val packageName: String,
    val activityName: String,
    val intentAction: String? = null,
    val intentData: String? = null,
)

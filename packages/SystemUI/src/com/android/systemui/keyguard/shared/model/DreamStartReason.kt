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

package com.android.systemui.keyguard.shared.model

import android.app.DreamManager
import android.util.Log

/** Represents the reason why a dream started. */
enum class DreamStartReason {
    UNKNOWN,
    POWER_MANAGER_REQUESTED,
    PLAYLIST_CHANGED,
    SYSTEM_COMPONENT_SET,
    SYSTEM_COMPONENT_CLEARED,
    TEST_REQUESTED,
    POWER_BUTTON,
    SHELL_REQUESTED,
    HDMI_STANDBY;

    companion object {
        private const val TAG = "DreamStartReason"

        @JvmStatic
        fun fromDreamManagerReason(@DreamManager.DreamStartReason reason: Int): DreamStartReason {
            return when (reason) {
                DreamManager.DREAM_START_REASON_POWER_MANAGER_REQUESTED -> POWER_MANAGER_REQUESTED
                DreamManager.DREAM_START_REASON_PLAYLIST_CHANGED -> PLAYLIST_CHANGED
                DreamManager.DREAM_START_REASON_SYSTEM_COMPONENT_SET -> SYSTEM_COMPONENT_SET
                DreamManager.DREAM_START_REASON_SYSTEM_COMPONENT_CLEARED -> SYSTEM_COMPONENT_CLEARED
                DreamManager.DREAM_START_REASON_TEST_REQUESTED -> TEST_REQUESTED
                DreamManager.DREAM_START_REASON_POWER_BUTTON -> POWER_BUTTON
                DreamManager.DREAM_START_REASON_SHELL_REQUESTED -> SHELL_REQUESTED
                DreamManager.DREAM_START_REASON_HDMI_STANDBY -> HDMI_STANDBY
                DreamManager.DREAM_START_REASON_UNKNOWN -> UNKNOWN
                else -> {
                    val reasonString = DreamManager.dreamStartReasonToString(reason)
                    Log.w(TAG, "Unknown dream start reason: $reasonString ($reason)")
                    UNKNOWN
                }
            }
        }
    }
}

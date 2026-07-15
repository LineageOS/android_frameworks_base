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

package com.android.systemui.contextualcursor.data.model

/**
 * Holds gesture detection parameters corresponding to
 * SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_* flags.
 */
data class GestureDetectionParameters(
    // When this flag is set to true AND a gesture is detected, the detector will log the cursor
    // positions in the current window to the system log for the feedback mechanism to collect.
    val loggingForFeedback: Boolean = false,

    // Cooldown between the last trigger event and the next detection cycle.
    val cooldownMs: Long = 1000,

    // Idle threshold after which the first window is ignored, default to 15s.
    val idleThresholdMs: Long = 15_000L,

    // How long to ignore cursor events after an idle period, default to 2s.
    val idleIgnoreForwardMs: Long = 2_000L,

    // How long the ignore cursor events after a click release.
    val postClickIgnoreMs: Long = 300L,
)

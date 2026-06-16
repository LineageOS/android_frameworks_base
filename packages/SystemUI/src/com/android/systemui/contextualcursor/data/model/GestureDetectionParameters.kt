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

    // TODO: b/511878622 - Implement V3 detection algorithm.
    val useV3: Boolean = false,
    val v3TriggerThresholds: V3TriggerThresholds = V3TriggerThresholds(),

    // Parameters for V2 detector.
    val v2: V2Parameters = V2Parameters(),
) {
    /** Default sensitivity level parameters for the V2 detection algorithm. */
    data class V2Parameters(
        // Parameters for the touchpad.
        // Level 0 requires a large gesture with many very sharp turns (>140 degrees).
        val level0: V2LevelParameters =
            V2LevelParameters(
                windowSizeMs = 600,
                maxTurnCosine = -0.75f,
                minTurnCount = 4,
                minPathLengthDip = 140,
                minPeakSpeedDipms = 0.40f,
                minTurnSpeedDipms = 0.35f,
                minTurnSegmentLengthDip = 2.0f,
            ),
        // Level 1 requires a medium gesture with many sharp turns (>120 degrees).
        val level1: V2LevelParameters =
            V2LevelParameters(
                windowSizeMs = 600,
                maxTurnCosine = -0.75f,
                minTurnCount = 4,
                minPathLengthDip = 100,
                minPeakSpeedDipms = 0.30f,
                minTurnSpeedDipms = 0.25f,
                minTurnSegmentLengthDip = 2.0f,
            ),
        // Level 2 requires a medium gesture with some sharp turns (>120 degrees).
        val level2: V2LevelParameters =
            V2LevelParameters(
                windowSizeMs = 600,
                maxTurnCosine = -0.5f,
                minTurnCount = 3,
                minPathLengthDip = 60,
                minPeakSpeedDipms = 0.20f,
                minTurnSpeedDipms = 0.15f,
                minTurnSegmentLengthDip = 2.0f,
            ),
        // Level 3 requires a medium gesture with a few sharp turns (>120 degrees).
        val level3: V2LevelParameters =
            V2LevelParameters(
                windowSizeMs = 600,
                maxTurnCosine = -0.5f,
                minTurnCount = 2,
                minPathLengthDip = 20,
                minPeakSpeedDipms = 0.20f,
                minTurnSpeedDipms = 0.05f,
                minTurnSegmentLengthDip = 2.0f,
            ),
        // Parameters for the mouse.
        // Mouse-specific parameters for level 0.
        val level0_mouse: V2LevelParameters =
            V2LevelParameters(
                windowSizeMs = 600,
                maxTurnCosine = -0.75f,
                minTurnCount = 4,
                minPathLengthDip = 160,
                minPeakSpeedDipms = 0.40f,
                minTurnSpeedDipms = 0.35f,
                minTurnSegmentLengthDip = 2.0f,
            ),
        // Mouse-specific parameters for level 1.
        val level1_mouse: V2LevelParameters =
            V2LevelParameters(
                windowSizeMs = 600,
                maxTurnCosine = -0.1f,
                minTurnCount = 4,
                minPathLengthDip = 120,
                minPeakSpeedDipms = 0.30f,
                minTurnSpeedDipms = 0.25f,
                minTurnSegmentLengthDip = 2.0f,
            ),
        // Mouse-specific parameters for level 2.
        val level2_mouse: V2LevelParameters =
            V2LevelParameters(
                windowSizeMs = 600,
                maxTurnCosine = -0.5f,
                minTurnCount = 3,
                minPathLengthDip = 80,
                minPeakSpeedDipms = 0.20f,
                minTurnSpeedDipms = 0.15f,
                minTurnSegmentLengthDip = 2.0f,
            ),
        // Mouse-specific parameters for level 3.
        val level3_mouse: V2LevelParameters =
            V2LevelParameters(
                windowSizeMs = 600,
                maxTurnCosine = -0.5f,
                minTurnCount = 2,
                minPathLengthDip = 40,
                minPeakSpeedDipms = 0.10f,
                minTurnSpeedDipms = 0.05f,
                minTurnSegmentLengthDip = 2.0f,
            ),
    )

    /** V2 detection parameters at a particular sensitivity level. */
    data class V2LevelParameters(
        // The window size in milliseconds.
        val windowSizeMs: Int,
        // The angle between 2 velocity vectors that qualifies as a sharp turn , measured in cosine.
        val maxTurnCosine: Float,
        // The number of sharp turns that must occur in the window.
        val minTurnCount: Int,
        // The total path traced out by the cursor within the window, in device independent pixels.
        val minPathLengthDip: Int,
        // The peak speed that the cursor must reach within the window, in DIPs per ms.
        val minPeakSpeedDipms: Float,
        // The speed that the cursor must reach during a turn, in DIPs per ms.
        val minTurnSpeedDipms: Float,
        // The length of each segment during a valid turn, in DIP.
        val minTurnSegmentLengthDip: Float,
    )

    /** Different sensitivity level thresholds for the V3 detection algorithm. */
    data class V3TriggerThresholds(
        val level0: Float = 0.95f,
        val level1: Float = 0.85f,
        val level2: Float = 0.75f,
        val level3: Float = 0.65f,
    )
}

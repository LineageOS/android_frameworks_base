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
    // TODO: b/514207821 - Add logging for feedback
    val loggingForFeedback: Boolean = false,

    // TODO: b/511878622 - Implement V3 detection algorithm.
    val useV3: Boolean = false,
    val v2: V2Parameters = V2Parameters(),
    val v3TriggerThresholds: V3TriggerThresholds = V3TriggerThresholds(),
) {
    /** Default sensitivity level parameters for the V2 detection algorithm. */
    data class V2Parameters(
        // By default, level 0 requires a large gesture with many very sharp turns (>140 degrees).
        val level0: V2LevelParameters =
            V2LevelParameters(
                windowSizeMs = 600,
                maxTurnCosine = -0.75f,
                minTurnCount = 4,
                minPathLengthDip = 140,
                minPeakSpeedDipms = 0.4f,
            ),
        // By default, level 1 requires a medium gesture with many sharp turns (>120 degrees).
        val level1: V2LevelParameters =
            V2LevelParameters(
                windowSizeMs = 600,
                maxTurnCosine = -0.5f,
                minTurnCount = 4,
                minPathLengthDip = 100,
                minPeakSpeedDipms = 0.3f,
            ),
        // By default, level 2 requires a medium gesture with some sharp turns (>120 degrees).
        val level2: V2LevelParameters =
            V2LevelParameters(
                windowSizeMs = 600,
                maxTurnCosine = -0.5f,
                minTurnCount = 3,
                minPathLengthDip = 60,
                minPeakSpeedDipms = 0.2f,
            ),
        // By default, level 3 requires a medium gesture with a few sharp turns (>120 degrees).
        val level3: V2LevelParameters =
            V2LevelParameters(
                windowSizeMs = 600,
                maxTurnCosine = -0.5f,
                minTurnCount = 2,
                minPathLengthDip = 20,
                minPeakSpeedDipms = 0.2f,
            ),
    )

    /** V2 detection parameters at a particular sensitivity level. */
    data class V2LevelParameters(
        val windowSizeMs: Int,
        val maxTurnCosine: Float,
        val minTurnCount: Int,
        val minPathLengthDip: Int,
        val minPeakSpeedDipms: Float,
    )

    /** Different sensitivity level thresholds for the V3 detection algorithm. */
    data class V3TriggerThresholds(
        val level0: Float = 0.95f,
        val level1: Float = 0.85f,
        val level2: Float = 0.75f,
        val level3: Float = 0.65f,
    )
}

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

package com.android.systemui.agenticon.shared.model

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Configuration values for AgentIcon */
object AgentIconConfig {

    /** Configuration specific to agent state icons. */
    object Icon {
        /** The maximum time we allow for an icon to animate. */
        val maxSingleLoopAnimationDuration: Duration = 3.seconds

        /** The maximum duration for looping icon animations. */
        val maxLoopingAnimationDuration: Duration = 60.seconds

        /**
         * Buffer added to [maxSingleLoopAnimationDuration] to account for dispatch / render lag
         * before timing out.
         */
        val animationSafetyBuffer: Duration = 250.milliseconds

        /** Total timeout for icon animation before falling back and completing. */
        val animationTimeout: Duration = maxSingleLoopAnimationDuration + animationSafetyBuffer

        /** The maximum time we allow for an icon request to be queued and processed. */
        val timeout: Duration = 60.seconds
    }

    /** Configuration specific to whispers. */
    object Whisper {
        /** Minimum active time required for any whisper to be considered shown. */
        val minDurationToBeConsideredShown: Duration = 2.seconds

        /** Settings for task-driven whispers published by assistant apps. */
        object Task {
            val defaultDuration: Duration = 10.seconds
            val timeout: Duration = defaultDuration * 2 + 1.seconds
            val minRemainingDuration: Duration = 3.seconds
        }

        /** Settings for contextual whispers published by the OS (Personal Context). */
        object Contextual {
            val defaultDuration: Duration = 30.seconds

            /** The minimum remaining duration required for this Whisper to be shown at all */
            val minRemainingDuration: Duration = 5.seconds
            val timeout: Duration = defaultDuration * 2 + 1.seconds
        }
    }
}

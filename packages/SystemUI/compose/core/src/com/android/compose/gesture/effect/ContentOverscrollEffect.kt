/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.compose.gesture.effect

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.Orientation

/**
 * An [OverscrollEffect] that tracks overscroll along a specific [Orientation].
 *
 * This interface provides two views of the same overscroll state: [rawDistance] and
 * [visualDistance]. They are always kept in sync via the [OverscrollDistanceConverter]
 * transformation: while [rawDistance] represents the physical accumulation of pixels (input),
 * [visualDistance] represents the actual displacement seen by the user (output).
 */
interface ContentOverscrollEffect : OverscrollEffect {
    /**
     * The total accumulated raw distance of the current overscroll.
     *
     * During [applyToScroll], this value is the primary state, accumulating unconsumed scroll
     * deltas linearly to track the "physical" tension of the drag.
     */
    val rawDistance: RawDistance

    /**
     * The current visual offset or displacement of the content.
     *
     * This is the transformed version of [rawDistance] used for rendering. During a fling recoil or
     * spring-back animation in [applyToFling], the system may animate this visual value directly
     * back to zero, with the underlying [rawDistance] updating in lockstep to remain synchronized.
     */
    val visualDistance: VisualDistance
}

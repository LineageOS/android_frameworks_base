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

package com.android.compose.gesture.effect

import kotlin.math.absoluteValue
import kotlin.math.sign

/**
 * Common contract for distance measurements within an overscroll effect.
 *
 * Provides standard utility properties for checking the state and direction of the overscroll
 * regardless of whether it is in raw or visual space.
 */
interface OverscrollDistance {
    /** The numerical value of the distance. */
    val value: Float

    /**
     * Returns true if the distance is non-zero
     *
     * This check considers tiny, float-math rounding related values as zero.
     */
    val isNonZero: Boolean
        get() = value.absoluteValue > Epsilon

    /** Returns the signum of the distance: -1.0 for negative, 1.0 for positive, 0.0 for zero. */
    val sign: Float
        get() = value.sign

    companion object {
        private const val Epsilon = 0.0001f
    }
}

/**
 * Represents the unadulterated, linear distance of the overscroll.
 *
 * This value tracks the total number of pixels the user has dragged or flung beyond the scroll
 * boundaries. It acts as the "physical input" for the overscroll effect.
 */
@JvmInline
value class RawDistance(override val value: Float) : OverscrollDistance {
    operator fun plus(operand: Float) = RawDistance(value + operand)

    operator fun plus(operand: RawDistance) = RawDistance(value + operand.value)
}

/**
 * Represents the final, transformed distance used for visual rendering.
 *
 * This value is the result of applying a mapping function (e.g., rubber-banding) to a
 * [RawDistance]. This is the value typically passed to drawing logic or used to offset content on
 * screen.
 */
@JvmInline
value class VisualDistance(override val value: Float) : OverscrollDistance {
    operator fun plus(operand: Float) = VisualDistance(value + operand)

    operator fun plus(operand: VisualDistance) = VisualDistance(value + operand.value)
}

/**
 * A converter that manages the transformation between [RawDistance] and [VisualDistance].
 *
 * During active manipulation (dragging), the system typically accumulates [RawDistance] and
 * transforms it into [VisualDistance]. During animations (like a post-fling recoil), the system may
 * animate the [VisualDistance] directly and require the back-calculation to [RawDistance] to
 * maintain internal state consistency.
 */
interface OverscrollDistanceConverter {

    /** Maps [RawDistance] to its corresponding [VisualDistance]. */
    val RawDistance.toVisual: VisualDistance

    /** Maps [VisualDistance] back to a [RawDistance]. */
    val VisualDistance.toRaw: RawDistance

    /**
     * Converts a velocity from the raw coordinate space to the visual coordinate space.
     *
     * @param rawVelocity The velocity in pixels per second relative to the [RawDistance].
     * @return The effective velocity as it applies to the [VisualDistance].
     */
    fun RawDistance.toVisualVelocity(rawVelocity: Float): Float
}

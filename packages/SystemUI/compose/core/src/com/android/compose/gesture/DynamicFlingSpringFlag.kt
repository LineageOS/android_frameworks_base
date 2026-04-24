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

package com.android.compose.gesture

import com.android.systemui.Flags.FLAG_STL_FLING_ANIMATION_CONSUME_OVERSHOOT
import com.android.systemui.Flags.FLAG_STL_FLING_DYNAMIC_SPRING
import com.android.systemui.Flags.stlFlingAnimationConsumeOvershoot
import com.android.systemui.Flags.stlFlingDynamicSpring

/**
 * Enables support for a more dynamic overscroll behavior:
 * - Fling gestures use dynamically computed spring parameters to match the gesture intensity
 * - Overscroll offsets are animated based on the visual offset
 */
internal object DynamicFlingSpringFlag {

    val FLAG_NAMES =
        listOf(FLAG_STL_FLING_DYNAMIC_SPRING, FLAG_STL_FLING_ANIMATION_CONSUME_OVERSHOOT)

    /** Whether all required flags are enabled . */
    val isEnabled: Boolean
        get() = stlFlingDynamicSpring() && stlFlingAnimationConsumeOvershoot()

    /**
     * Called to ensure code is only run when the flag is disabled. This will throw an exception if
     * the flag is enabled to ensure that the refactor author catches issues in testing.
     */
    fun assertInNewMode() {
        check(isEnabled) { "New code path not supported when any of $FLAG_NAMES are disabled." }
    }

    /**
     * Called to ensure code is only run when the flag is disabled. This will throw an exception if
     * the flag is enabled to ensure that the refactor author catches issues in testing.
     */
    fun assertInLegacyMode() {
        check(!isEnabled) { "Legacy code path not supported when all of $FLAG_NAMES are enabled." }
    }
}

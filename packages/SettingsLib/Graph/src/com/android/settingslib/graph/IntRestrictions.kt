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
package com.android.settingslib.graph

/**
 * Restrictions for integer values, defining a range and step size.
 *
 * @property min The minimum allowable value, inclusive. Defaults to [Int.MIN_VALUE].
 * @property max The maximum allowable value, inclusive. Defaults to [Int.MAX_VALUE].
 * @property step The increment step size. Must be greater than 0. Defaults to 1.
 * @throws IllegalArgumentException if `min` is greater than `max` or if `step` is less than or equal to 0.
 */
data class IntRestrictions(
    val min: Int = Int.MIN_VALUE,
    val max: Int = Int.MAX_VALUE,
    val step: Int = 1
)  {
    init {
        require(min <= max) { "min cannot be greater than max: $min > $max" }
        require(step > 0) { "step must be greater than 0: $step" }
    }
}

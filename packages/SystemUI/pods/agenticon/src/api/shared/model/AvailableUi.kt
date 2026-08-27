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

/** Represents the available UI capability for displaying Agent Icon content. */
enum class AvailableUi(
    /** The order of available space. A larger order has enough space to display lower orders. */
    val order: Int
) {
    /** No UI surfaces are attached or feature is disabled / screen is off. */
    NONE(order = 0),

    /** UI surfaces can only display the state icon. */
    ICON(order = 1),

    /** UI surfaces can display full short whispers. */
    SHORT_WHISPER(order = 2);

    /** Returns true if this UI capability satisfies the [required] level. */
    fun canDisplay(required: AvailableUi): Boolean = order >= required.order
}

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

package com.android.compose.modifiers

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties

/**
 * A custom modifier that participates in Compose's gesture handling (such as nested scrolling,
 * overscroll effects, or ripple-delay checks) without making the component focusable.
 *
 * This modifier is used to capture pointer gestures in structural container elements while
 * preventing them from capturing hardware keyboard/D-pad focus traversal.
 */
fun Modifier.noOpScrollable(
    orientation: Orientation,
    overscrollEffect: OverscrollEffect? = null,
    enabled: Boolean = true,
): Modifier {
    return this.scrollable(
            state = ScrollableState { 0f },
            orientation = orientation,
            overscrollEffect = overscrollEffect,
            enabled = enabled,
        )
        .focusProperties { canFocus = false }
}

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

package com.android.systemui.qs.tiles.dialog

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntOffset
import com.android.compose.modifiers.skipToLookaheadSize
import com.google.common.annotations.VisibleForTesting

class AsyncDetailsLookaheadState {
    // Tracks whether the initial binding and inflation for the details tile are complete.
    var isContentReady by mutableStateOf(false)

    // Used to force a lookahead measurement pass when the Android View changes.
    @VisibleForTesting
    var lookaheadInvalidator by mutableStateOf(0)
        private set

    /**
     * The listener we attach to the Android View. Every time the View's layout changes, we update
     * the invalidator with the view's height to trigger remeasurement if the height changes.
     */
    val layoutListener =
        View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            if (isContentReady) {
                lookaheadInvalidator = view.height
            }
        }

    /**
     * Returns a modifier that coordinates with LookaheadScope. It ensures the 'target' size is
     * updated whenever the invalidator changes.
     */
    val modifier: Modifier
        get() =
            if (isContentReady) {
                Modifier.skipToLookaheadSize().layout { measurable, constraints ->
                    if (isLookingAhead) {
                        @Suppress("UNUSED_EXPRESSION") lookaheadInvalidator
                    }

                    measurable.measure(constraints).run {
                        layout(width, height) { place(IntOffset.Zero) }
                    }
                }
            } else {
                Modifier
            }
}

/** Remembers a new [AsyncDetailsLookaheadState]. */
@Composable
fun rememberAsyncDetailsLookaheadState(): AsyncDetailsLookaheadState {
    return remember { AsyncDetailsLookaheadState() }
}

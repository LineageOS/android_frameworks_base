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

package com.android.systemui.notifications.ui.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject

/** ViewModel for the NotificationScrim to be shared between Scenes. */
@SysUISingleton
class NotificationScrimViewModel @Inject constructor() {
    /** Bounds of the NotificationScrim element in pixels. */
    var scrimBoundsInWindow: Rect? by mutableStateOf(null)

    /**
     * Calculates the offset from the target's top-left corner to the top-left corner of the shared
     * scrim.
     *
     * Returns `null` if the scrim bounds are unpopulated or [Rect.Zero] (indicating the scrim is
     * off-screen or has empty bounds).
     */
    fun scrimOffset(coordinates: LayoutCoordinates): Offset? {
        val scrimOffset = scrimBoundsInWindow?.takeIf { it != Rect.Zero }?.topLeft ?: return null
        return scrimOffset - coordinates.positionInWindow()
    }
}

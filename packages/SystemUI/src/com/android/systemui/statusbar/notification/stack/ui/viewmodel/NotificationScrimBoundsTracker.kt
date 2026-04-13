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

package com.android.systemui.statusbar.notification.stack.ui.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject

/**
 * Tracks the global coordinates and corner radius of the notification scrim.
 *
 * This allows other components (like Shade or QS) to preemptively clip their contents so they don't
 * draw under the scrim, solving issues with Out-Of-Process Rendering (OOPR).
 *
 * It is a singleton so that during cross-scene transitions (e.g., from Lockscreen to QS), the
 * flying notification scrim coordinates can be read correctly by the destination scene.
 */
@SysUISingleton
class NotificationScrimBoundsTracker @Inject constructor() {
    var scrimBoundsInWindow: Rect? by mutableStateOf(null)
    var scrimCornerRadius: Float by mutableFloatStateOf(0f)
}

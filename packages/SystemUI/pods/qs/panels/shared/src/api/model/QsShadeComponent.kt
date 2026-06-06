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

package com.android.systemui.qs.panels.shared.model

import androidx.annotation.StringRes
import com.android.systemui.res.R

/** Represents a movable part of the QS shade. */
enum class QsShadeComponent {
    BRIGHTNESS,
    TILES_GRID,
    MEDIA,
}

/** Returns the string resource ID for the label of this component. */
@get:StringRes
val QsShadeComponent.labelRes: Int
    get() =
        when (this) {
            QsShadeComponent.BRIGHTNESS -> R.string.qs_layout_brightness
            QsShadeComponent.TILES_GRID -> R.string.qs_layout_tiles_grid
            QsShadeComponent.MEDIA -> R.string.qs_layout_media_player
        }

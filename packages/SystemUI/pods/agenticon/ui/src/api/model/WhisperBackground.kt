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

package com.android.systemui.agenticon.ui.model

import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.Color

/**
 * Represents the background to apply to a whisper in
 * [com.android.systemui.agenticon.ui.composable.WhisperScene].
 */
sealed interface WhisperBackground {
    /** A default background should be used. */
    data object Default : WhisperBackground

    /**
     * A custom background should be used.
     *
     * @property backgroundDrawable the loaded background
     * @property textColor the text color that best contrasts with the custom background.
     * @property primaryWallpaperColor the color that best matches the custom background, per
     *   [android.app.WallpaperColors]. This color is set as an opaque background to the whisper to
     *   protect against transparent whispers
     */
    data class Custom(
        val backgroundDrawable: Drawable,
        val textColor: Color,
        val primaryWallpaperColor: Color,
    ) : WhisperBackground
}

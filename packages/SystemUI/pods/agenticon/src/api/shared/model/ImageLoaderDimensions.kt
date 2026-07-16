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

import com.android.systemui.graphics.ImageLoader

/**
 * Utility data class to specify custom dimensions to load Agent Icon assets efficiently, by passing
 * dimensions down to [ImageLoader.loadDrawable].
 *
 * @property widthPx width in pixels of the asset to be loaded.
 * @property heightPx height in pixels of the asset to be loaded.
 */
data class ImageLoaderDimensions(
    val widthPx: Int = ImageLoader.DEFAULT_MAX_SAFE_BITMAP_SIZE_PX,
    val heightPx: Int = ImageLoader.DEFAULT_MAX_SAFE_BITMAP_SIZE_PX,
) {
    companion object {
        fun createSquareDimensions(sizePx: Int): ImageLoaderDimensions {
            return ImageLoaderDimensions(widthPx = sizePx, heightPx = sizePx)
        }
    }
}

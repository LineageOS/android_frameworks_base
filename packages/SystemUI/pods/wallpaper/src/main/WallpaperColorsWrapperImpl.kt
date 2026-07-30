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

package com.android.systemui.wallpaper

import android.app.WallpaperColors
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject

/** Implementation of [WallpaperColorsWrapper] delegating to [WallpaperColors]. */
@SysUISingleton
class WallpaperColorsWrapperImpl @Inject constructor() : WallpaperColorsWrapper {
    override fun fromDrawableOptimized(drawable: Drawable): WallpaperColors? {
        return if (drawable is BitmapDrawable && drawable.bitmap != null) {
            // Avoids extra processing if this is already a valid bitmap
            WallpaperColors.fromBitmap(drawable.bitmap)
        } else {
            WallpaperColors.fromDrawable(drawable)
        }
    }
}

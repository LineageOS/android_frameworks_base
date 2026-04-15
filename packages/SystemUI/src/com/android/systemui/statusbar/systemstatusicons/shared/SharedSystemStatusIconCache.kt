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

package com.android.systemui.statusbar.systemstatusicons.shared

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import javax.inject.Inject

/**
 * A cache for system status icons to optimize memory usage, specifically for VectorPainter. It
 * stores rasterized [ImageBitmap] instances of drawables to avoid re-rasterization and reduce
 * memory churn when drawing icons in Compose.
 */
@SysUISingleton
class SharedSystemStatusIconCache @Inject constructor(@Application private val context: Context) {
    private val cache = LruCache<Int, ImageBitmap>(12)

    /**
     * Retrieves the [ImageBitmap] for the given drawable resource ID from the cache, or loads and
     * rasterizes it if not present.
     */
    fun getIconBitmap(@DrawableRes resId: Int): ImageBitmap {
        return cache.get(resId)
            ?: run {
                val drawable = context.getDrawable(resId)!!
                val bitmap =
                    Bitmap.createBitmap(
                        drawable.intrinsicWidth,
                        drawable.intrinsicHeight,
                        Bitmap.Config.ARGB_8888,
                    )
                val canvas = Canvas(bitmap)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)

                val imageBitmap = bitmap.asImageBitmap()
                cache.put(resId, imageBitmap)
                imageBitmap
            }
    }
}

val LocalSharedSystemStatusIconCache =
    staticCompositionLocalOf<SharedSystemStatusIconCache?> { null }

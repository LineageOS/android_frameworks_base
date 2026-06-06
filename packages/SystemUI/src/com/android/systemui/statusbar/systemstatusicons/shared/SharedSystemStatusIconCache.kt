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
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.DisplayAware
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.PerDisplaySingleton
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * A cache for system status icons to optimize memory usage, specifically for VectorPainter. It
 * stores rasterized [ImageBitmap] instances of drawables to avoid re-rasterization and reduce
 * memory churn when drawing icons in Compose.
 */
@PerDisplaySingleton
class SharedSystemStatusIconCache @Inject constructor(@DisplayAware private val context: Context) {
    private val cache = LruCache<Pair<Int, Int>, ImageBitmap>(12)

    /**
     * Retrieves the [ImageBitmap] for the given drawable resource ID from the cache, or loads and
     * rasterizes it at the specified [targetHeight] if not present.
     */
    fun getIconBitmap(@DrawableRes resId: Int, targetHeight: Int): ImageBitmap {
        val key = Pair(resId, targetHeight)
        return cache.get(key)
            ?: run {
                val drawable = context.getDrawable(resId)!!
                val intrWidth = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else 1
                val intrHeight = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else 1
                val heightPx = if (targetHeight > 0) targetHeight else intrHeight
                val aspectRatio = intrWidth.toFloat() / intrHeight.toFloat()
                val widthPx = (heightPx * aspectRatio).roundToInt().let { if (it > 0) it else 1 }
                val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)

                val imageBitmap = bitmap.asImageBitmap()
                cache.put(key, imageBitmap)
                imageBitmap
            }
    }
}

val LocalSharedSystemStatusIconCache =
    staticCompositionLocalOf<SharedSystemStatusIconCache?> { null }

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

package com.android.systemui.statusbar.notification.row.shared

import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.LayerDrawable

/**
 * Utility class to analyze drawables and extract monochrome shapes suitable for AOD tinting.
 *
 * A "monochrome" image, as understood by this class and [MonochromeBitmapUtil], is one where every
 * pixel's RGB color is approximately the same, and the shape comes from the alpha channel. These
 * images are distinct from grayscale and color images, because the system can use a simple tint to
 * change the image to any color without losing meaning.
 */
object MonochromeIconUtil {

    private const val COMPACT_BITMAP_SIZE = 64

    /**
     * Extracts a monochrome drawable that can be safely tinted white for AOD.
     *
     * For [AdaptiveIconDrawable], extracts the background-free monochrome layer directly. For
     * [BitmapDrawable], uses the fast-path to verify its internal bitmap pixels. For all other
     * drawables (Vectors, Layers, Custom), falls back to rendering the original drawable to a
     * compact bitmap and verifying its visual output. Returns the original drawable (preserving
     * wrappers/insets) on success, or null.
     */
    @JvmStatic
    fun extractMonochromeDrawable(drawable: Drawable?): Drawable? {
        if (drawable == null) return null
        val coreDrawable = unwrapDrawable(drawable) ?: return null
        return when {
            coreDrawable is AdaptiveIconDrawable && coreDrawable.monochrome != null ->
                coreDrawable.monochrome

            coreDrawable is BitmapDrawable ->
                drawable.takeIf { MonochromeBitmapUtil.isMonochrome(bitmap = coreDrawable.bitmap) }

            else -> {
                val bitmap =
                    DrawableToBitmapUtil.convertToBitmap(
                        drawable = coreDrawable,
                        maxSizePx = COMPACT_BITMAP_SIZE,
                    )
                drawable.takeIf { MonochromeBitmapUtil.isMonochrome(bitmap = bitmap) }
            }
        }
    }

    /** Recursively strips away decorative wrappers to find the core drawable. */
    private fun unwrapDrawable(drawable: Drawable?): Drawable? {
        var current = drawable
        while (current != null) {
            current =
                when (current) {
                    is DrawableWrapper -> current.drawable
                    is LayerDrawable -> {
                        if (current.numberOfLayers == 1) {
                            current.getDrawable(0)
                        } else {
                            return drawable
                        }
                    }

                    else -> return current
                }
        }
        return null
    }
}

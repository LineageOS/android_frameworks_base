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

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale

object DrawableToBitmapUtil {

    private val threadLocalCanvas = ThreadLocal.withInitial { Canvas() }

    /**
     * Draws the [drawable] into the provided [outBitmap].
     *
     * This operation is allocation-free as it reuses a thread-local Canvas
     * and operates on the caller-provided bitmap.
     *
     * @param drawable The source drawable to render.
     * @param outBitmap The destination bitmap. Must be mutable.
     */
    private fun drawToBitmap(drawable: Drawable, outBitmap: Bitmap) {
        val left = drawable.bounds.left
        val top = drawable.bounds.top
        val right = drawable.bounds.right
        val bottom = drawable.bounds.bottom

        drawable.setBounds(0, 0, outBitmap.width, outBitmap.height)

        val canvas = threadLocalCanvas.get() ?: Canvas()
        canvas.setBitmap(outBitmap)

        try {
            drawable.draw(canvas)
        } finally {
            canvas.setBitmap(null)
            drawable.setBounds(left, top, right, bottom)
        }
    }

    /**
     * Converts a [Drawable] to a [Bitmap], optionally scaling it to fit within [maxSizePx].
     *
     * Non-square drawables are scaled proportionally to preserve their aspect ratio.
     *
     * @param drawable The source drawable to convert.
     * @param maxSizePx The maximum dimension (width or height) of the resulting bitmap.
     *                  If null, the drawable's intrinsic or raw dimensions are used.
     *                  Must be specified if the drawable has no intrinsic size.
     * @return A bitmap representation of the drawable.
     */
    // Suppress Software bitmap is required because Drawables
    // cannot be drawn directly onto hardware bitmaps,
    // and it avoids crashes if callers need to inspect pixels.
    // See go/sysui-hardware-bitmaps.
    @SuppressLint("SoftwareBitmap")
    @JvmStatic
    @JvmOverloads
    fun convertToBitmap(
        drawable: Drawable,
        maxSizePx: Int? = null
    ): Bitmap {
        if (drawable is BitmapDrawable) {
            val bitmap = drawable.bitmap
            val (targetWidth, targetHeight) = calculateTargetSize(
                    bitmap.width,
                    bitmap.height,
                    maxSizePx,
                )
            if (bitmap.width == targetWidth && bitmap.height == targetHeight) {
                return bitmap
            }
            return bitmap.scale(targetWidth, targetHeight)
        }

        val (targetWidth, targetHeight) = calculateTargetSize(
            drawable.intrinsicWidth,
            drawable.intrinsicHeight,
            maxSizePx,
        )

        val bitmap = createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        drawToBitmap(drawable, bitmap)
        return bitmap
    }

    private fun calculateTargetSize(
        srcWidth: Int,
        srcHeight: Int,
        maxSizePx: Int?,
    ): Pair<Int, Int> {
        return when {
            srcWidth <= 0 || srcHeight <= 0 -> {
                if (maxSizePx != null) {
                    maxSizePx to maxSizePx
                } else {
                    throw IllegalArgumentException(
                        "Drawable has no intrinsic size. You must specify maxSizePx."
                    )
                }
            }
            maxSizePx != null -> {
                val maxDim = maxOf(srcWidth, srcHeight)
                if (maxDim > maxSizePx) {
                    val scale = maxSizePx.toFloat() / maxDim
                    (srcWidth * scale).coerceAtLeast(1f).toInt() to
                    (srcHeight * scale).coerceAtLeast(1f).toInt()
                } else {
                    srcWidth to srcHeight
                }
            }
            else -> {
                srcWidth to srcHeight
            }
        }
    }
}
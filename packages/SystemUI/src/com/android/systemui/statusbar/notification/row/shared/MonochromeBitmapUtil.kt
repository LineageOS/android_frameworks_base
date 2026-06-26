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

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min
import androidx.core.graphics.createBitmap

object MonochromeBitmapUtil {
    private const val TOLERANCE = 20
    private const val ALPHA_TOLERANCE = 50
    private const val COMPACT_BITMAP_SIZE = 64
    private const val MAX_BITMAP_DIMENSION = 512

    private val cacheLock = Any()
    private val cache = WeakHashMap<Bitmap, Pair<Boolean, Int>>()

    private val evalLock = Any()
    private var tempBuffer: IntArray? = null
    private var tempCompactBitmap: Bitmap? = null
    private var tempCanvas: Canvas? = null
    private var tempPaint: Paint? = null
    private val tempDestRect = Rect(0, 0, COMPACT_BITMAP_SIZE, COMPACT_BITMAP_SIZE)

    /**
     * Evaluates whether the given [bitmap] is monochrome.
     *
     * Returns `true` if all non-transparent pixels share the same normalized RGB color tone
     * within tolerance. Results are cached against [Bitmap.getGenerationId].
     */
    @JvmStatic
    fun isMonochrome(bitmap: Bitmap): Boolean {
        if (bitmap.width > MAX_BITMAP_DIMENSION || bitmap.height > MAX_BITMAP_DIMENSION) {
            return false
        }

        synchronized(cacheLock) {
            val cached = cache[bitmap]
            if (cached != null && cached.second == bitmap.generationId) {
                return cached.first
            }
        }

        val result: Boolean
        val genId: Int
        synchronized(evalLock) {
            result = evaluateIsMonochrome(bitmap)
            genId = bitmap.generationId
        }

        synchronized(cacheLock) {
            cache[bitmap] = Pair(result, genId)
        }

        return result
    }

    private fun evaluateIsMonochrome(inputBitmap: Bitmap): Boolean {
        var bitmap = inputBitmap
        var width = bitmap.width
        var height = bitmap.height

        // Downsample large bitmaps to COMPACT_BITMAP_SIZE^2 using bilinear filtering
        if (width > COMPACT_BITMAP_SIZE || height > COMPACT_BITMAP_SIZE) {
            var compactBitmap = tempCompactBitmap
            var canvas = tempCanvas
            var paint = tempPaint

            if (compactBitmap == null || canvas == null || paint == null) {
                compactBitmap = createBitmap(COMPACT_BITMAP_SIZE, COMPACT_BITMAP_SIZE)
                canvas = Canvas(compactBitmap)
                paint = Paint().apply {
                    isFilterBitmap = false
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
                }
                tempCompactBitmap = compactBitmap
                tempCanvas = canvas
                tempPaint = paint
            }
            canvas.drawColor(0, PorterDuff.Mode.SRC)
            canvas.drawBitmap(bitmap, null, tempDestRect, paint)
            bitmap = compactBitmap
            width = COMPACT_BITMAP_SIZE
            height = COMPACT_BITMAP_SIZE
        }

        val size = width * height
        var buffer = tempBuffer
        if (buffer == null || buffer.size < size) {
            buffer = IntArray(size)
            tempBuffer = buffer
        }

        bitmap.getPixels(buffer, 0, width, 0, 0, width, height)

        return verifySingleUniformHue(buffer, size)
    }

    /**
     * Scans pixel buffers to verify uniform chromaticity across anti-aliased contours.
     */
    internal fun verifySingleUniformHue(pixels: IntArray, size: Int): Boolean {
        var minR = Int.MAX_VALUE
        var maxR = Int.MIN_VALUE
        var minG = Int.MAX_VALUE
        var maxG = Int.MIN_VALUE
        var minB = Int.MAX_VALUE
        var maxB = Int.MIN_VALUE

        var transparentPixelCount = 0

        for (i in 0 until size) {
            val color = pixels[i]
            if (Color.alpha(color) < ALPHA_TOLERANCE) {
                transparentPixelCount++
                continue
            }

            val r = Color.red(color)
            val g = Color.green(color)
            val b = Color.blue(color)

            minR = min(minR, r)
            maxR = max(maxR, r)
            minG = min(minG, g)
            maxG = max(maxG, g)
            minB = min(minB, b)
            maxB = max(maxB, b)

            if (maxR - minR >= TOLERANCE ||
                maxG - minG >= TOLERANCE ||
                maxB - minB >= TOLERANCE
            ) {
                return false
            }
        }

        val minAlphaVariancePx = (size / 100).coerceAtLeast(1)
        val maxTransparent = size - minAlphaVariancePx
        return transparentPixelCount in minAlphaVariancePx..maxTransparent
    }
}
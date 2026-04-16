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
package com.android.systemui.accessibility

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets
import androidx.annotation.VisibleForTesting

class FullscreenMagnificationBorderView
@JvmOverloads
constructor(context: Context?, attrs: AttributeSet? = null, defStyleAttr: Int = 0) :
    View(context, attrs, defStyleAttr) {
    private val borderPaint = Paint()
    private val borderPath = Path()

    init {
        borderPaint.style = Paint.Style.STROKE
        borderPaint.isAntiAlias = true
    }

    protected override fun onDraw(canvas: Canvas) {
        borderPath.let { canvas.drawPath(it, borderPaint) }
    }

    @VisibleForTesting
    fun getPaint(): Paint {
        return borderPaint
    }

    @VisibleForTesting
    fun getPath(): Path {
        return borderPath
    }

    fun setBorderSpec(
        windowBounds: Rect?,
        windowInsets: WindowInsets,
        strokeWidth: Int,
        color: Int,
    ) {
        windowInsets.displayShape?.path?.let { borderPath.set(it) } ?: borderPath.reset()

        // Some devices do not provide an accurate DisplayShape, so protect against this by
        // checking that the DisplayShape has the expected window bounds.
        val displayShapeBounds = RectF()
        borderPath.computeBounds(displayShapeBounds)
        val roundedDisplayShapeBounds = Rect()
        displayShapeBounds.round(roundedDisplayShapeBounds)
        if (roundedDisplayShapeBounds != windowBounds) {
            // If DisplayShape seems invalid then fall back on using the more widely supported
            // RoundedCorner API.
            val roundedCorner = windowInsets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)
            val cornerRadius = roundedCorner?.radius?.toFloat() ?: 0.0f
            borderPath.reset()
            borderPath.addRoundRect(
                RectF(windowBounds),
                cornerRadius + strokeWidth.toFloat(),
                cornerRadius + strokeWidth.toFloat(),
                Path.Direction.CW,
            )
        }
        borderPaint.strokeWidth = strokeWidth.toFloat()
        borderPaint.setColor(color)
        invalidate()
    }
}

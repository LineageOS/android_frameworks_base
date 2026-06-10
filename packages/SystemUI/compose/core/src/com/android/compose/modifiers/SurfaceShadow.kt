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

package com.android.compose.modifiers

import android.graphics.Paint as AndroidPaint
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp

private val SHADOW_COLOR = Color.Black.copy(alpha = 0.25f)
private val SHADOW_BLUR_RADIUS = 50.dp
private val SHADOW_OFFSET_Y = 10.dp
private val SHADOW_OFFSET_X = 0.dp

/**
 * Draws the surface drop shadow spec: Y-offset: 10dp, Blur: 50dp, Color: Black with 25% opacity.
 * Shape is dependent on the surface and must be passed in.
 */
fun Modifier.surfaceShadow(shape: Shape): Modifier = drawWithCache {
    val paint =
        AndroidPaint().apply {
            color = android.graphics.Color.TRANSPARENT
            setShadowLayer(
                SHADOW_BLUR_RADIUS.toPx(),
                SHADOW_OFFSET_X.toPx(),
                SHADOW_OFFSET_Y.toPx(),
                SHADOW_COLOR.toArgb(),
            )
        }
    val path = Path()
    val outline = shape.createOutline(size, layoutDirection, this)

    onDrawBehind {
        drawIntoCanvas { canvas ->
            val nativeCanvas = canvas.nativeCanvas
            when (outline) {
                is Outline.Rectangle -> {
                    val rect = outline.rect
                    nativeCanvas.drawRect(rect.left, rect.top, rect.right, rect.bottom, paint)
                }
                is Outline.Rounded -> {
                    path.reset()
                    path.addRoundRect(outline.roundRect)
                    nativeCanvas.drawPath(path.asAndroidPath(), paint)
                }
                is Outline.Generic -> {
                    nativeCanvas.drawPath(outline.path.asAndroidPath(), paint)
                }
            }
        }
    }
}

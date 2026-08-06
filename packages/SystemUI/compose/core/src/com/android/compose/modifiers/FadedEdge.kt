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

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Fades out the end edge of a composable's content, presumably to have softer clipping of text that
 * overflows a text field. Supports both RTL and LTR layout directions.
 *
 * @param edgeWidth Width of the faded edge gradient.
 * @param showFade Lambda evaluating whether to apply the fade effect given the laid-out width of
 *   the composable content.
 */
fun Modifier.fadedEndEdge(
    edgeWidth: Dp = FadedEdgeDefaults.EdgeWidth,
    showFade: (width: Float) -> Boolean = { true },
): Modifier =
    graphicsLayer {
            if (showFade(size.width)) {
                compositingStrategy = CompositingStrategy.Offscreen
            }
        }
        .drawWithContent {
            drawContent()
            if (showFade(size.width)) {
                // Draw a blur over the end of the text
                val edgeWidthPx = edgeWidth.toPx()
                if (layoutDirection == LayoutDirection.Rtl) {
                    drawFadedEdge(
                        startX = 0f,
                        endX = edgeWidthPx,
                        colors = listOf(Color.Transparent, Color.Black),
                    )
                } else {
                    drawFadedEdge(
                        startX = size.width - edgeWidthPx,
                        endX = size.width,
                        colors = listOf(Color.Black, Color.Transparent),
                    )
                }
            }
        }

private fun DrawScope.drawFadedEdge(startX: Float, endX: Float, colors: List<Color>) {
    drawRect(
        topLeft = Offset(startX, 0f),
        size = Size(abs(endX - startX), size.height),
        brush = Brush.horizontalGradient(colors = colors, startX = startX, endX = endX),
        blendMode = BlendMode.DstIn,
    )
}

object FadedEdgeDefaults {
    val EdgeWidth = 32.dp
}

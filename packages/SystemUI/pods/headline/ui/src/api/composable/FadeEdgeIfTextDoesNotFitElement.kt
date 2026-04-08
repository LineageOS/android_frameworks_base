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

package com.android.systemui.headline.ui.composable

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** A custom modifier that fades out the edge of the text if it doesn't fit the available width. */
fun Modifier.fadeEdgeIfTextDoesNotFit(
    text: String,
    textStyle: TextStyle,
    textMeasurer: TextMeasurer,
    edgeWidth: Dp = 20.dp,
): Modifier {
    return this.then(FadeEdgeIfTextDoesNotFitElement(text, textStyle, textMeasurer, edgeWidth))
}

private data class FadeEdgeIfTextDoesNotFitElement(
    val text: String,
    val textStyle: TextStyle,
    val textMeasurer: TextMeasurer,
    val edgeWidth: Dp,
) : ModifierNodeElement<FadeEdgeIfTextDoesNotFitNode>() {
    override fun create(): FadeEdgeIfTextDoesNotFitNode =
        FadeEdgeIfTextDoesNotFitNode(text, textStyle, textMeasurer, edgeWidth)

    override fun update(node: FadeEdgeIfTextDoesNotFitNode) {
        node.text = text
        node.textStyle = textStyle
        node.textMeasurer = textMeasurer
        node.edgeWidth = edgeWidth
    }
}

private class FadeEdgeIfTextDoesNotFitNode(
    var text: String,
    var textStyle: TextStyle,
    var textMeasurer: TextMeasurer,
    var edgeWidth: Dp,
) : Modifier.Node(), LayoutModifierNode, DrawModifierNode {

    private var fits = true

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        val intrinsicWidth = textMeasurer.measure(text, textStyle, softWrap = false).size.width
        fits = intrinsicWidth <= placeable.width

        return layout(placeable.width, placeable.height) {
            if (fits) {
                placeable.placeRelative(0, 0)
            } else {
                placeable.placeRelativeWithLayer(0, 0) {
                    compositingStrategy = CompositingStrategy.Offscreen
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()

        if (fits) return

        val edgeWidthPx = minOf(edgeWidth.toPx(), size.width / 2)
        scale(scaleX = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, 1f) {
            drawRect(
                topLeft = Offset.Zero,
                size = size,
                brush =
                    Brush.horizontalGradient(
                        colors = listOf(Color.Black, Color.Transparent),
                        startX = size.width - edgeWidthPx,
                        endX = size.width,
                    ),
                blendMode = BlendMode.DstIn,
            )
        }
    }
}

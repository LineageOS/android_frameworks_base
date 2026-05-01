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

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.unit.dp
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel
import kotlinx.coroutines.launch

/**
 * Draws an alpha scrim around the [HeadlineViewModel.uiBounds] to prevent harsh overlaps.
 *
 * This modifier needs to be applied on the composable displayed under Headline.
 */
public fun Modifier.drawWithHeadlineScrim(scrimBounds: HeadlineViewModel): Modifier {
    return this.then(HeadlineScrimElement(scrimBounds))
}

private data class HeadlineScrimElement(val scrimBounds: HeadlineViewModel) :
    ModifierNodeElement<HeadlineScrimNode>() {
    override fun create(): HeadlineScrimNode = HeadlineScrimNode(scrimBounds)

    override fun update(node: HeadlineScrimNode) {
        node.scrimBounds = scrimBounds
    }
}

private class HeadlineScrimNode(var scrimBounds: HeadlineViewModel) :
    Modifier.Node(), DrawModifierNode {

    private val animatedBounds = Animatable(scrimBounds.uiBounds, RectConverter)

    override fun onAttach() {
        super.onAttach()

        coroutineScope.launch {
            snapshotFlow { scrimBounds.uiBounds }
                .collect { bounds -> animatedBounds.animateTo(bounds) }
        }
    }

    override fun ContentDrawScope.draw() {
        val currentBounds = animatedBounds.value

        // No need for the scrim
        if (currentBounds.width == 0f) {
            drawContent()
            return
        }

        val scrimFadeWidthPx = ScrimFadedEdgeWidth.toPx()
        val positionInRoot = requireLayoutCoordinates().positionInRoot()

        val left = currentBounds.left - positionInRoot.x - scrimFadeWidthPx
        val right = currentBounds.right - positionInRoot.x + scrimFadeWidthPx

        val top = currentBounds.top - positionInRoot.y
        val bottom = currentBounds.bottom - positionInRoot.y

        val scrimRect = Rect(left, top, right, bottom)

        val scrimStart = scrimRect.left / size.width
        val scrimEnd = scrimRect.right / size.width
        val fadeWidth = scrimFadeWidthPx / size.width

        drawIntoCanvas { canvas ->
            // Create the offscreen buffer without blend mode
            canvas.saveLayer(Rect(0f, 0f, size.width, size.height), Paint())

            // Draw content in the layer
            drawContent()

            // Draw the gradient that acts as the mask with blend mode
            drawRect(
                topLeft = scrimRect.topLeft,
                size = scrimRect.size,
                brush =
                    Brush.horizontalGradient(
                        0f to Color.Black,
                        scrimStart to Color.Black,
                        scrimStart + fadeWidth to Color.Transparent,
                        scrimEnd - fadeWidth to Color.Transparent,
                        scrimEnd to Color.Black,
                        1f to Color.Black,
                    ),
                blendMode = BlendMode.DstIn,
            )

            canvas.restore()
        }
    }
}

private val RectConverter =
    TwoWayConverter<Rect, AnimationVector4D>(
        convertToVector = { rect ->
            AnimationVector4D(rect.left, rect.top, rect.right, rect.bottom)
        },
        convertFromVector = { vector -> Rect(vector.v1, vector.v2, vector.v3, vector.v4) },
    )

private val ScrimFadedEdgeWidth = 10.dp

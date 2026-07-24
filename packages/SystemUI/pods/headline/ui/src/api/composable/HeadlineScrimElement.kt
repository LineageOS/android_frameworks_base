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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.unit.dp
import com.android.systemui.headline.ui.model.HeadlineFormat
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel

/**
 * Draws an alpha scrim around the [HeadlineViewModel.uiBounds] to prevent harsh overlaps.
 *
 * This modifier needs to be applied on the composable displayed under Headline.
 */
public fun Modifier.drawWithHeadlineScrim(viewModel: HeadlineViewModel?): Modifier {
    if (viewModel == null) return this
    // 1. Outer layer (Offscreen) enables DstIn blending for the mask when the scrim is active.
    // 2. Inner layer caches content to prevent scrim updates from invalidating
    //    the legacy status bar view.
    return this.graphicsLayer {
            compositingStrategy =
                if (viewModel.format == HeadlineFormat.CAROUSEL && viewModel.uiBounds.width > 0f) {
                    CompositingStrategy.Offscreen
                } else {
                    CompositingStrategy.Auto
                }
        }
        .then(HeadlineScrimElement(viewModel))
        .graphicsLayer()
}

private data class HeadlineScrimElement(val viewModel: HeadlineViewModel) :
    ModifierNodeElement<HeadlineScrimNode>() {
    override fun create(): HeadlineScrimNode = HeadlineScrimNode(viewModel)

    override fun update(node: HeadlineScrimNode) {
        node.viewModel = viewModel
        node.invalidateDraw()
    }
}

private class HeadlineScrimNode(var viewModel: HeadlineViewModel) :
    Modifier.Node(), DrawModifierNode {

    override fun ContentDrawScope.draw() {
        if (viewModel.format != HeadlineFormat.CAROUSEL) {
            drawContent()
            return
        }

        val currentBounds = viewModel.uiBounds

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

        // Draw content (draws the inner graphicsLayer which caches the AndroidView)
        drawContent()

        // Draw the gradient mask directly on the offscreen canvas provided by the outer
        // graphicsLayer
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
    }
}

private val ScrimFadedEdgeWidth = 10.dp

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

package com.android.systemui.agenticon.ui.composable

import android.annotation.SuppressLint
import android.graphics.Rect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

/**
 * A custom modifier that limits the maximum width of the composable so that it does not extend past
 * the provided container bounds.
 */
fun Modifier.limitWidthToContainer(containerBounds: Rect): Modifier {
    return this.then(LimitWidthToContainerElement(containerBounds))
}

@SuppressLint("ModifierNodeInspectableProperties")
private data class LimitWidthToContainerElement(val containerBounds: Rect) :
    ModifierNodeElement<LimitWidthToContainerNode>() {
    override fun create(): LimitWidthToContainerNode = LimitWidthToContainerNode(containerBounds)

    override fun update(node: LimitWidthToContainerNode) {
        node.containerBounds = containerBounds
    }
}

private class LimitWidthToContainerNode(var containerBounds: Rect) :
    Modifier.Node(), LayoutModifierNode, GlobalPositionAwareModifierNode {

    private var initialLeftX: Float? by mutableStateOf(null)
    private var initialRightX: Float? by mutableStateOf(null)

    override fun onDetach() {
        initialLeftX = null
        initialRightX = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (initialLeftX == null && initialRightX == null) {
            with(coordinates.positionInRoot()) {
                initialLeftX = x
                initialRightX = x + coordinates.size.width
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val currentContainerBounds = containerBounds

        val updatedConstraints =
            if (!currentContainerBounds.isEmpty) {
                val maxAvailableWidthPx =
                    if (layoutDirection == LayoutDirection.Ltr) {
                        val pLeftX = initialLeftX
                        if (pLeftX != null) {
                            maxOf(0, (currentContainerBounds.right - pLeftX).roundToInt())
                        } else {
                            constraints.maxWidth
                        }
                    } else {
                        val pRightX = initialRightX
                        if (pRightX != null) {
                            maxOf(0, (pRightX - currentContainerBounds.left).roundToInt())
                        } else {
                            constraints.maxWidth
                        }
                    }
                constraints.copy(maxWidth = minOf(constraints.maxWidth, maxAvailableWidthPx))
            } else {
                constraints
            }

        val placeable = measurable.measure(updatedConstraints)
        return layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int = minOf(measurable.maxIntrinsicWidth(height), getMaxAvailableWidthPx(layoutDirection))

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int = minOf(measurable.minIntrinsicWidth(height), getMaxAvailableWidthPx(layoutDirection))

    private fun getMaxAvailableWidthPx(layoutDirection: LayoutDirection): Int {
        val bounds = containerBounds
        if (bounds.isEmpty) return Int.MAX_VALUE
        return if (layoutDirection == LayoutDirection.Ltr) {
            initialLeftX?.let { maxOf(0, (bounds.right - it).roundToInt()) } ?: Int.MAX_VALUE
        } else {
            initialRightX?.let { maxOf(0, (it - bounds.left).roundToInt()) } ?: Int.MAX_VALUE
        }
    }
}

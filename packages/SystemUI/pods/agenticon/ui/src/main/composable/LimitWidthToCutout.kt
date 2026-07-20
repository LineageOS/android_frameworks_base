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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.android.systemui.common.ui.compose.windowinsets.CutoutLocation
import com.android.systemui.common.ui.compose.windowinsets.DisplayCutout
import kotlin.math.roundToInt

/**
 * A custom modifier that limits the maximum width of the composable so that it does not extend past
 * the center display cutout.
 */
fun Modifier.limitWidthToCutout(displayCutoutProvider: () -> DisplayCutout): Modifier {
    return this.then(LimitWidthToCutoutElement(displayCutoutProvider))
}

private data class LimitWidthToCutoutElement(val displayCutoutProvider: () -> DisplayCutout) :
    ModifierNodeElement<LimitWidthToCutoutNode>() {
    override fun create(): LimitWidthToCutoutNode = LimitWidthToCutoutNode(displayCutoutProvider)

    override fun update(node: LimitWidthToCutoutNode) {
        node.displayCutoutProvider = displayCutoutProvider
    }
}

private class LimitWidthToCutoutNode(var displayCutoutProvider: () -> DisplayCutout) :
    Modifier.Node(), LayoutModifierNode, GlobalPositionAwareModifierNode {

    private var leftX: Float? by mutableStateOf(null)
    private var rightX: Float? by mutableStateOf(null)

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        leftX = coordinates.positionInRoot().x
        rightX = coordinates.positionInRoot().x + coordinates.size.width
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val cutout = displayCutoutProvider()
        val updatedConstraints =
            if (cutout.location == CutoutLocation.CENTER) {
                val maxAvailableWidthPx =
                    if (layoutDirection == LayoutDirection.Ltr) {
                        val posX = leftX
                        if (posX != null) {
                            maxOf(0, (cutout.left - posX).roundToInt())
                        } else {
                            constraints.maxWidth
                        }
                    } else {
                        val pRightX = rightX
                        if (pRightX != null) {
                            maxOf(0, (pRightX - cutout.right).roundToInt())
                        } else {
                            constraints.maxWidth
                        }
                    }
                constraints.copy(maxWidth = minOf(constraints.maxWidth, maxAvailableWidthPx))
            } else {
                // TODO: b/535273730 - We should still enforce a maximum width, determined by the
                // size of R.id.status_bar_start_side_container.
                constraints
            }

        val placeable = measurable.measure(updatedConstraints)
        return layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }
}

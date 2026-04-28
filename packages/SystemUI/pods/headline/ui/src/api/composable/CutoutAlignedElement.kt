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

import android.graphics.RectF
import android.view.DisplayCutout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.Constraints
import com.android.systemui.common.ui.compose.windowinsets.CutoutLocation
import com.android.systemui.common.ui.compose.windowinsets.DisplayCutout as DisplayCutoutInsets
import kotlin.math.roundToInt

/**
 * A custom modifier to align the content of the composable with the display cutout.
 *
 * This will position the content of this composable to align its center with the display cutout if
 * it exists AND is centered on the display. Otherwise, it will center the content in its parent.
 */
public fun Modifier.alignWithCutout(displayCutoutProvider: () -> DisplayCutoutInsets): Modifier {
    return this.then(CutoutAlignedElement(displayCutoutProvider))
}

private data class CutoutAlignedElement(val displayCutoutProvider: () -> DisplayCutoutInsets) :
    ModifierNodeElement<CutoutAlignedNode>() {
    override fun create(): CutoutAlignedNode = CutoutAlignedNode(displayCutoutProvider)

    override fun update(node: CutoutAlignedNode) {
        node.displayCutoutProvider = displayCutoutProvider
    }
}

private class CutoutAlignedNode(var displayCutoutProvider: () -> DisplayCutoutInsets) :
    Modifier.Node(), LayoutModifierNode, GlobalPositionAwareModifierNode {

    /** The shift needed to align the center of the node with the center of the cutout. */
    private var shift by mutableStateOf(Offset.Zero)

    // Cached variables to avoid recomputing path bounds on every position change
    private var lastDisplayCutout: DisplayCutout? = null
    private var displayCutoutCenterY: Float = 0f
    private val displayCutoutBounds = RectF()

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val cutout = displayCutoutProvider()

        // Only try to align if the cutout is centered
        if (cutout.location != CutoutLocation.CENTER) {
            return
        }

        // We use the physical cutout path to calculate the precise visual bounds of the cutout.
        // Using cutout.top directly might give us the safe inset bounds which can be larger than
        // the physical cutout.
        val viewCutout = cutout.viewDisplayCutoutKeyguardStatusBarView

        val cutoutCenterY: Float =
            viewCutout?.let {
                // Only recompute if the instance changed (e.g., on rotation)
                if (it !== lastDisplayCutout) {
                    lastDisplayCutout = it
                    val path = it.cutoutPath
                    displayCutoutCenterY =
                        if (path != null && !path.isEmpty) {
                            path.computeBounds(displayCutoutBounds, true)
                            displayCutoutBounds.centerY()
                        } else {
                            cutout.centerY()
                        }
                }
                displayCutoutCenterY
            } ?: cutout.centerY()

        val cutoutCenterX = (cutout.left + cutout.right) / 2f
        val nodeCenterX = coordinates.positionInRoot().x + coordinates.size.width / 2f
        val nodeCenterY = coordinates.positionInRoot().y + coordinates.size.height / 2f

        shift = Offset(cutoutCenterX - nodeCenterX, cutoutCenterY - nodeCenterY)
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        val cutout = displayCutoutProvider()

        return layout(placeable.width, placeable.height) {
            val deltaX =
                if (cutout.location == CutoutLocation.CENTER) {
                    shift.x
                } else {
                    (constraints.maxWidth - placeable.width) / 2f
                }

            val deltaY =
                if (cutout.location == CutoutLocation.CENTER) {
                    shift.y
                } else {
                    (constraints.maxHeight - placeable.height) / 2f
                }

            // Use place instead of placeRelative because deltaX is calculated based on absolute
            // screen coordinates (cutout), so mirroring it in RTL would break the alignment.
            placeable.place(deltaX.roundToInt(), deltaY.roundToInt())
        }
    }

    private fun DisplayCutoutInsets.centerY(): Float = (top + bottom) / 2f
}

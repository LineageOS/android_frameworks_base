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

package com.android.systemui.notifications.ui.modifier

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo

/**
 * Cuts a hole from the Composable's drawing area. Allows the Composable to draw anywhere, except
 * the provided region.
 *
 * Primarily used to avoid drawing overlaps between the [NotificationScrim] and [QuickQuickSettings]
 * layers by punching a hole through the background during scene transitions.
 *
 * @param roundRectProvider A lambda supplying the window-relative bounds of the hole to cut out.
 */
fun Modifier.drawPunchHole(roundRectProvider: () -> RoundRect?): Modifier =
    this then DrawPunchHoleElement(roundRectProvider)

class DrawPunchHoleNode(var roundRectProvider: () -> RoundRect?) :
    Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    private val clipPath = Path().apply { fillType = PathFillType.EvenOdd }
    private var lastRoundRect: RoundRect? = null
    private var localCoordinates: LayoutCoordinates? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        localCoordinates = coordinates
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val targetRoundRect = roundRectProvider()

        // FAST PATH: If there is no hole to cut out just draw normally.
        val coordinates = localCoordinates
        if (targetRoundRect == null || coordinates == null || !coordinates.isAttached) {
            drawContent()
            return
        }

        val localTopLeft =
            coordinates.windowToLocal(Offset(targetRoundRect.left, targetRoundRect.top))
        val localBottomRight =
            coordinates.windowToLocal(Offset(targetRoundRect.right, targetRoundRect.bottom))
        val localRoundRect =
            targetRoundRect.copy(
                left = localTopLeft.x,
                top = localTopLeft.y,
                right = localBottomRight.x,
                bottom = localBottomRight.y,
            )

        // Only rebuild the path if the resulting RoundRect has changed.
        if (localRoundRect != lastRoundRect) {
            clipPath.rewind()
            clipPath.addRoundRect(localRoundRect)
            lastRoundRect = localRoundRect
        }

        // Draw in the clipped region.
        clipPath(clipPath, clipOp = ClipOp.Difference) { this@draw.drawContent() }
    }
}

data class DrawPunchHoleElement(private val roundRectProvider: () -> RoundRect?) :
    ModifierNodeElement<DrawPunchHoleNode>() {

    override fun create(): DrawPunchHoleNode = DrawPunchHoleNode(roundRectProvider)

    override fun update(node: DrawPunchHoleNode) {
        if (node.roundRectProvider !== roundRectProvider) {
            node.roundRectProvider = roundRectProvider
            node.invalidateDraw()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "DrawPunchHole"
    }
}

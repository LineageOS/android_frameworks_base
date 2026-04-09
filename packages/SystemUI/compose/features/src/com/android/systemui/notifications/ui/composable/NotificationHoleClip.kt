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

package com.android.systemui.notifications.ui.composable

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationScrimBoundsTracker

/**
 * Clips out a hole in the drawing layer of the modified component, exactly matching the current
 * bounds and corner radius of the Notification Scrim.
 *
 * This is used to implement preemptive clipping for Out-Of-Process Rendering (OOPR). By applying
 * this to elements drawn beneath the notification scrim (such as the Shade background or Quick
 * Settings), we ensure they do not draw in the area covered by the scrim, eliminating the need for
 * complex and expensive retroactive blend modes (like DstOut) or temporary offscreen buffers during
 * transitions.
 */
fun Modifier.notificationHoleClip(tracker: NotificationScrimBoundsTracker): Modifier {
    return this.then(NotificationHoleClipElement(tracker))
}

private data class NotificationHoleClipElement(
    private val tracker: NotificationScrimBoundsTracker
) : ModifierNodeElement<NotificationHoleClipNode>() {
    override fun create() = NotificationHoleClipNode(tracker)

    override fun update(node: NotificationHoleClipNode) {
        // Needs to be mutable so we can update the node when recomposition
        // passes a different tracker instance.
        node.tracker = tracker
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "notificationHoleClip"
    }
}

private class NotificationHoleClipNode(internal var tracker: NotificationScrimBoundsTracker) :
    Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    private var myCoordinates: LayoutCoordinates? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        myCoordinates = coordinates
    }

    override fun ContentDrawScope.draw() {
        val targetBoundsInWindow = tracker.scrimBoundsInWindow
        val myCoords = myCoordinates

        if (targetBoundsInWindow != null && myCoords != null && myCoords.isAttached) {
            val topLeftInLocal = myCoords.windowToLocal(targetBoundsInWindow.topLeft)
            val bottomRightInLocal = myCoords.windowToLocal(targetBoundsInWindow.bottomRight)
            val localRect = Rect(topLeftInLocal, bottomRightInLocal)

            val clipPath =
                Path().apply {
                    addRoundRect(RoundRect(localRect, CornerRadius(tracker.scrimCornerRadius)))
                }

            clipPath(clipPath, clipOp = ClipOp.Difference) { this@draw.drawContent() }
        } else {
            drawContent()
        }
    }
}

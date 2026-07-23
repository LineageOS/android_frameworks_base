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

package com.android.wm.shell.splitscreen

import android.graphics.Rect
import android.graphics.RectF
import android.view.SurfaceControl
import android.window.WindowContainerTransaction
import androidx.core.graphics.toRect
import com.android.wm.shell.hierarchy.containers.Container

/**
 * Handles the surface manipulations and layout updates during split-screen divider dragging.
 * This ensures that surface sizing, translation, and dimming stay perfectly synchronized
 * across both the dividers and the task surfaces.
 */
internal class SplitDragController(
    private val delegate: SplitDividerController.LayoutDelegate
) {

    fun onDrag(
        isVerticalDivider: Boolean,
        delta: Int,
        finished: Boolean,
        splitRoot: Container,
        childRoots: List<Container>,
        verticalDividers: List<DividerViewInfo>,
        horizontalDividers: List<DividerViewInfo>,
        displayId: Int,
        verticalDividerPositions: FloatArray,
        horizontalDividerPositions: FloatArray,
        applyTransactionCallback: (WindowContainerTransaction, String) -> Unit
    ) {
        val bounds = splitRoot.props.bounds.toRect()
        val count = childRoots.size

        // Currently, we only drag divider at index 0
        val dividerIndex = 0
        val minPositionOffset = SplitLayoutManager.MIN_POSITION_OFFSET

        if (isVerticalDivider) {
            verticalDividerPositions[dividerIndex] += delta
            if (verticalDividerPositions[dividerIndex] < minPositionOffset) {
                verticalDividerPositions[dividerIndex] = minPositionOffset
            }
            if (verticalDividerPositions[dividerIndex] > bounds.width() - minPositionOffset) {
                verticalDividerPositions[dividerIndex] = bounds.width() - minPositionOffset
            }
        } else {
            horizontalDividerPositions[dividerIndex] += delta
            if (horizontalDividerPositions[dividerIndex] < minPositionOffset) {
                horizontalDividerPositions[dividerIndex] = minPositionOffset
            }
            if (horizontalDividerPositions[dividerIndex] > bounds.height() - minPositionOffset) {
                horizontalDividerPositions[dividerIndex] = bounds.height() - minPositionOffset
            }
        }

        val layoutResult = delegate.calculateLayout(bounds, count, displayId)

        val tx = SurfaceControl.Transaction()
        if (layoutResult.shouldShowVerticalDivider) {
            verticalDividers.getOrNull(0)?.overlay?.surface?.let { surface ->
                surface.setBounds(tx, RectF(layoutResult.verticalDividerBounds))
                surface.setCrop(tx, layoutResult.verticalDividerCrop ?: Rect())
            }
        }
        if (layoutResult.shouldShowHorizontalDivider) {
            horizontalDividers.getOrNull(0)?.overlay?.surface?.let { surface ->
                surface.setBounds(tx, RectF(layoutResult.horizontalDividerBounds))
                surface.setCrop(tx, layoutResult.horizontalDividerCrop ?: Rect())
            }
        }
        tx.apply()

        if (finished) {
            val wct = WindowContainerTransaction()
            delegate.layoutChildren(splitRoot, childRoots, wct)
            applyTransactionCallback.invoke(wct, "resize split on release")
        }
    }
}

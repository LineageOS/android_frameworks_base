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

import android.annotation.UiContext
import android.content.Context
import android.graphics.Rect
import android.window.WindowContainerTransaction
import com.android.wm.shell.hierarchy.containers.Container

/**
 * Visual divider frame setup.
 *
 * Skeleton placeholder for CL 3.
 */
class SplitDividerController(
    @UiContext val context: Context
) {

    val dividerWindowWidth: Int = context.resources.getDimensionPixelSize(
        com.android.wm.shell.R.dimen.split_divider_handle_region_width
    )

    val verticalDividerPositions = FloatArray(SplitLayoutManager.MAX_ALLOWED_TASKS - 1)
    val horizontalDividerPositions = FloatArray(SplitLayoutManager.MAX_ALLOWED_TASKS - 1)

    fun initializeForDisplay(
        display: Container,
        splitRoot: Container,
        wct: WindowContainerTransaction
    ) {
        // Skeleton placeholder
    }

    private var rootContainer: Container? = null

    fun setRootsForTest(root: Container, children: List<Container>) {
        rootContainer = root
    }

    fun onDrag(isVerticalDivider: Boolean, delta: Int, finished: Boolean) {
        val bounds = rootContainer?.props?.bounds ?: return
        val minOffset = SplitLayoutManager.MIN_POSITION_OFFSET
        if (isVerticalDivider) {
            val maxOffset = bounds.width() - minOffset
            val newPos = verticalDividerPositions[0] + delta
            verticalDividerPositions[0] = newPos.coerceIn(minOffset, maxOffset)
        } else {
            val maxOffset = bounds.height() - minOffset
            val newPos = horizontalDividerPositions[0] + delta
            horizontalDividerPositions[0] = newPos.coerceIn(minOffset, maxOffset)
        }
    }

    fun setChildRoots(childRoots: List<Container>) {
        // Skeleton placeholder
    }

    fun updateDividersLayout(layoutResult: LayoutResult, rootBounds: Rect) {
        // Skeleton placeholder
    }

    fun cleanupForDisplay(displayId: Int) {
        // Skeleton placeholder
    }

}

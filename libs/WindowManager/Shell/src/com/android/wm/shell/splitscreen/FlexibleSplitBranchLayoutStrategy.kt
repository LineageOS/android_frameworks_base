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
import com.android.wm.shell.common.split.SplitSpec

/**
 * Flexible split layout strategy where one child is dominant and the other is mostly offscreen.
 */
class FlexibleSplitBranchLayoutStrategy(
    val mainChildIndex: Int = 0
) : SplitBranchLayoutStrategy {
    override fun calculatePartition(
        branch: SplitLayoutNode.Branch,
        parentBounds: RectF,
        dividerController: SplitDividerController,
        dividerWindowWidth: Float,
        nextVerticalDividerIndex: Int,
        nextHorizontalDividerIndex: Int
    ): PartitionResult {
        val count = branch.children.size
        require(count == 2) {
            "FlexibleSplitBranchLayoutStrategy only supports branches with exactly 2 children, " +
                "but got $count"
        }

        val childrenBounds = mutableListOf<RectF>()
        val verticalDividers = mutableListOf<Rect>()
        val horizontalDividers = mutableListOf<Rect>()

        if (branch.isLeftRight) {
            val availableWidth = parentBounds.width() - dividerWindowWidth
            val dominantWidth = availableWidth * (1 - SplitSpec.OFFSCREEN_ASYMMETRIC_RATIO)
            val nonDominantVisibleWidth = availableWidth * SplitSpec.OFFSCREEN_ASYMMETRIC_RATIO

            val child1Bounds: RectF
            val child2Bounds: RectF

            if (mainChildIndex == 0) { // Child 1 is dominant
                child1Bounds = RectF(
                    parentBounds.left,
                    parentBounds.top,
                    parentBounds.left + dominantWidth,
                    parentBounds.bottom
                )
                val dividerLeft = child1Bounds.right
                child2Bounds = RectF(
                    dividerLeft + dividerWindowWidth,
                    parentBounds.top,
                    dividerLeft + dividerWindowWidth + dominantWidth,
                    parentBounds.bottom
                )

                childrenBounds.add(child1Bounds)
                childrenBounds.add(child2Bounds)

                val dividerBounds = Rect(
                    dividerLeft.toInt(),
                    parentBounds.top.toInt(),
                    (dividerLeft + dividerWindowWidth).toInt(),
                    parentBounds.bottom.toInt()
                )
                verticalDividers.add(dividerBounds)
            } else { // Child 2 is dominant
                val dividerLeft = parentBounds.left + nonDominantVisibleWidth
                child1Bounds = RectF(
                    dividerLeft - dominantWidth,
                    parentBounds.top,
                    dividerLeft,
                    parentBounds.bottom
                )
                child2Bounds = RectF(
                    dividerLeft + dividerWindowWidth,
                    parentBounds.top,
                    parentBounds.right,
                    parentBounds.bottom
                )

                childrenBounds.add(child1Bounds)
                childrenBounds.add(child2Bounds)

                val dividerBounds = Rect(
                    dividerLeft.toInt(),
                    parentBounds.top.toInt(),
                    (dividerLeft + dividerWindowWidth).toInt(),
                    parentBounds.bottom.toInt()
                )
                verticalDividers.add(dividerBounds)
            }
        } else { // HORIZONTAL
            val availableHeight = parentBounds.height() - dividerWindowWidth
            val dominantHeight = availableHeight * (1 - SplitSpec.OFFSCREEN_ASYMMETRIC_RATIO)
            val nonDominantVisibleHeight = availableHeight * SplitSpec.OFFSCREEN_ASYMMETRIC_RATIO

            val child1Bounds: RectF
            val child2Bounds: RectF

            if (mainChildIndex == 0) { // Child 1 is dominant
                child1Bounds = RectF(
                    parentBounds.left,
                    parentBounds.top,
                    parentBounds.right,
                    parentBounds.top + dominantHeight
                )
                val dividerTop = child1Bounds.bottom
                child2Bounds = RectF(
                    parentBounds.left,
                    dividerTop + dividerWindowWidth,
                    parentBounds.right,
                    dividerTop + dividerWindowWidth + dominantHeight
                )

                childrenBounds.add(child1Bounds)
                childrenBounds.add(child2Bounds)

                val dividerBounds = Rect(
                    parentBounds.left.toInt(),
                    dividerTop.toInt(),
                    parentBounds.right.toInt(),
                    (dividerTop + dividerWindowWidth).toInt()
                )
                horizontalDividers.add(dividerBounds)
            } else { // Child 2 is dominant
                val dividerTop = parentBounds.top + nonDominantVisibleHeight
                child1Bounds = RectF(
                    parentBounds.left,
                    dividerTop - dominantHeight,
                    parentBounds.right,
                    dividerTop
                )
                child2Bounds = RectF(
                    parentBounds.left,
                    dividerTop + dividerWindowWidth,
                    parentBounds.right,
                    parentBounds.bottom
                )

                childrenBounds.add(child1Bounds)
                childrenBounds.add(child2Bounds)

                val dividerBounds = Rect(
                    parentBounds.left.toInt(),
                    dividerTop.toInt(),
                    parentBounds.right.toInt(),
                    (dividerTop + dividerWindowWidth).toInt()
                )
                horizontalDividers.add(dividerBounds)
            }
        }

        return PartitionResult(childrenBounds, verticalDividers, horizontalDividers)
    }
}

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

/**
 * Standard split layout strategy, distributing bounds based on weights.
 */
class StandardSplitBranchLayoutStrategy : SplitBranchLayoutStrategy {
    override fun calculatePartition(
        branch: SplitLayoutNode.Branch,
        parentBounds: RectF,
        dividerController: SplitDividerController,
        dividerWindowWidth: Float,
        nextVerticalDividerIndex: Int,
        nextHorizontalDividerIndex: Int
    ): PartitionResult {
        val count = branch.children.size
        require(count >= 2) {
            "Branch node must have at least 2 children, but got $count"
        }

        val childrenBounds = mutableListOf<RectF>()
        val verticalDividers = mutableListOf<Rect>()
        val horizontalDividers = mutableListOf<Rect>()

        if (branch.isLeftRight) {
            val sum = branch.children.sumOf { it.weight.toDouble() }.toFloat()
            val totalWeight = if (sum > 0f) sum else count.toFloat()
            var currentWeightSum = 0f
            val positions = FloatArray(count - 1)
            for (i in 0 until count - 1) {
                val dividerIndex = nextVerticalDividerIndex + i
                currentWeightSum += if (sum > 0f) branch.children[i].weight else 1f
                val ratio = currentWeightSum / totalWeight
                val pos = dividerController.verticalDividerPositions.getOrNull(dividerIndex)
                    ?.takeIf { it != 0f }
                    ?: (ratio * (parentBounds.width() - (count - 1) * dividerWindowWidth) +
                        (i + 0.5f) * dividerWindowWidth)
                positions[i] = pos
            }

            for (i in 0 until count) {
                val childLeft = if (i == 0) parentBounds.left
                                else parentBounds.left + positions[i - 1] + dividerWindowWidth / 2f
                val childRight = if (i == count - 1) parentBounds.right
                                 else parentBounds.left + positions[i] - dividerWindowWidth / 2f

                childrenBounds.add(RectF(childLeft, parentBounds.top, childRight, parentBounds.bottom))

                if (i < count - 1) {
                    val dividerBounds = Rect(
                        (parentBounds.left + positions[i] - dividerWindowWidth / 2f).toInt(),
                        parentBounds.top.toInt(),
                        (parentBounds.left + positions[i] + dividerWindowWidth / 2f).toInt(),
                        parentBounds.bottom.toInt()
                    )
                    verticalDividers.add(dividerBounds)
                }
            }
        } else {
            val sum = branch.children.sumOf { it.weight.toDouble() }.toFloat()
            val totalWeight = if (sum > 0f) sum else count.toFloat()
            var currentWeightSum = 0f
            val positions = FloatArray(count - 1)
            for (i in 0 until count - 1) {
                val dividerIndex = nextHorizontalDividerIndex + i
                currentWeightSum += if (sum > 0f) branch.children[i].weight else 1f
                val ratio = currentWeightSum / totalWeight
                val pos = dividerController.horizontalDividerPositions.getOrNull(dividerIndex)
                    ?.takeIf { it != 0f }
                    ?: (ratio * (parentBounds.height() - (count - 1) * dividerWindowWidth) +
                        (i + 0.5f) * dividerWindowWidth)
                positions[i] = pos
            }

            for (i in 0 until count) {
                val childTop = if (i == 0) parentBounds.top
                               else parentBounds.top + positions[i - 1] + dividerWindowWidth / 2f
                val childBottom = if (i == count - 1) parentBounds.bottom
                                  else parentBounds.top + positions[i] - dividerWindowWidth / 2f

                childrenBounds.add(RectF(parentBounds.left, childTop, parentBounds.right, childBottom))

                if (i < count - 1) {
                    val dividerBounds = Rect(
                        parentBounds.left.toInt(),
                        (parentBounds.top + positions[i] - dividerWindowWidth / 2f).toInt(),
                        parentBounds.right.toInt(),
                        (parentBounds.top + positions[i] + dividerWindowWidth / 2f).toInt()
                    )
                    horizontalDividers.add(dividerBounds)
                }
            }
        }

        return PartitionResult(childrenBounds, verticalDividers, horizontalDividers)
    }
}

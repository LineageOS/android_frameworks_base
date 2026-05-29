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
 * Represents a node inside the hierarchical split-screen layout partition tree.
 *
 * The layout tree consists of [Branch] nodes (which define vertical or horizontal partitionings
 * and contain child nodes) and [Leaf] nodes (which represent individual app task slots).
 */
sealed class SplitLayoutNode {
    /** The proportional weight of this node within its parent. Defaults to 1.0f. */
    abstract val weight: Float

    /**
     * Recursively calculates the bounds of this node and all of its descendants, returning a
     * [RecursionLayoutResult] containing child bounds and divider rectangles.
     *
     * @param parentBounds The bounds available for this node to partition.
     * @param dividerController Source of truth for active divider positions.
     * @param dividerWindowWidth The width/thickness of the divider frame in pixels.
     * @param nextVerticalDividerIndex The starting index for vertical dividers at this node level.
     * @param nextHorizontalDividerIndex The starting index for horizontal dividers at this node level.
     * @return Calculated bounds and divider maps for this subtree.
     */
    abstract fun computeLayout(
        parentBounds: RectF,
        dividerController: SplitDividerController,
        dividerWindowWidth: Float,
        nextVerticalDividerIndex: Int = 0,
        nextHorizontalDividerIndex: Int = 0
    ): RecursionLayoutResult

    /**
     * A Leaf node representing an individual app task slot in the split-screen layout.
     *
     * @property index The slot index corresponding to its position in the output bounds list.
     * @property weight The proportional weight of this slot (default 1.0f).
     */
    class Leaf(val index: Int, override val weight: Float = 1.0f) : SplitLayoutNode() {
        override fun computeLayout(
            parentBounds: RectF,
            dividerController: SplitDividerController,
            dividerWindowWidth: Float,
            nextVerticalDividerIndex: Int,
            nextHorizontalDividerIndex: Int
        ): RecursionLayoutResult {
            return RecursionLayoutResult(
                leafBounds = mapOf(index to parentBounds)
            )
        }
    }

    /**
     * A Branch node representing a split container oriented either vertically or horizontally.
     */
    class Branch(
        val isLeftRight: Boolean,
        val children: List<SplitLayoutNode>,
        override val weight: Float = 1.0f,
        val layoutStrategy: SplitBranchLayoutStrategy = StandardSplitBranchLayoutStrategy()
    ) : SplitLayoutNode() {
        override fun computeLayout(
            parentBounds: RectF,
            dividerController: SplitDividerController,
            dividerWindowWidth: Float,
            nextVerticalDividerIndex: Int,
            nextHorizontalDividerIndex: Int
        ): RecursionLayoutResult {
            val partition = layoutStrategy.calculatePartition(
                this,
                parentBounds,
                dividerController,
                dividerWindowWidth,
                nextVerticalDividerIndex,
                nextHorizontalDividerIndex
            )

            val leafBounds = mutableMapOf<Int, RectF>()
            val verticalDividers = mutableListOf<Rect>()
            val horizontalDividers = mutableListOf<Rect>()

            var currentVerticalIndex = nextVerticalDividerIndex + partition.verticalDividers.size
            var currentHorizontalIndex = nextHorizontalDividerIndex + partition.horizontalDividers.size

            for (i in children.indices) {
                val childBounds = partition.childrenBounds[i]
                val childResult = children[i].computeLayout(
                    childBounds,
                    dividerController,
                    dividerWindowWidth,
                    currentVerticalIndex,
                    currentHorizontalIndex
                )

                leafBounds.putAll(childResult.leafBounds)
                verticalDividers.addAll(childResult.verticalDividers)
                horizontalDividers.addAll(childResult.horizontalDividers)

                currentVerticalIndex += childResult.verticalDividers.size
                currentHorizontalIndex += childResult.horizontalDividers.size
            }

            verticalDividers.addAll(partition.verticalDividers)
            horizontalDividers.addAll(partition.horizontalDividers)

            return RecursionLayoutResult(leafBounds, verticalDividers, horizontalDividers)
        }
    }
}

/**
 * Result of partitioning parent bounds into child segments and dividers.
 */
data class PartitionResult(
    val childrenBounds: List<RectF>,
    val verticalDividers: List<Rect> = emptyList(),
    val horizontalDividers: List<Rect> = emptyList()
)

/**
 * Strategy interface for layout calculations of a [SplitLayoutNode.Branch].
 */
interface SplitBranchLayoutStrategy {
    fun calculatePartition(
        branch: SplitLayoutNode.Branch,
        parentBounds: RectF,
        dividerController: SplitDividerController,
        dividerWindowWidth: Float,
        nextVerticalDividerIndex: Int,
        nextHorizontalDividerIndex: Int
    ): PartitionResult
}


/** Holds calculated layout bounds and divider lists returned during tree traversal. */
data class RecursionLayoutResult(
    val leafBounds: Map<Int, RectF> = emptyMap(),
    val verticalDividers: List<Rect> = emptyList(),
    val horizontalDividers: List<Rect> = emptyList()
)

/** State representing a single divider window segment. */
data class DividerState(
    val bounds: Rect,
    val position: Float,
    val crop: Rect?
)

/** Represents calculated bounds for all child tasks and dividers. */
data class LayoutResult(
    val childBounds: List<Rect>,
    val verticalDividers: List<DividerState> = emptyList(),
    val horizontalDividers: List<DividerState> = emptyList()
) {
    val shouldShowVerticalDivider: Boolean get() = verticalDividers.isNotEmpty()
    val showVerticalDivider: Boolean get() = shouldShowVerticalDivider
    val verticalDividerBounds: Rect get() = verticalDividers.firstOrNull()?.bounds ?: Rect()
    val verticalDividerPosition: Float get() = verticalDividers.firstOrNull()?.position ?: 0f
    val verticalDividerCrop: Rect? get() = verticalDividers.firstOrNull()?.crop

    val shouldShowHorizontalDivider: Boolean get() = horizontalDividers.isNotEmpty()
    val showHorizontalDivider: Boolean get() = shouldShowHorizontalDivider
    val horizontalDividerBounds: Rect get() = horizontalDividers.firstOrNull()?.bounds ?: Rect()
    val horizontalDividerPosition: Float get() = horizontalDividers.firstOrNull()?.position ?: 0f
    val horizontalDividerCrop: Rect? get() = horizontalDividers.firstOrNull()?.crop
}

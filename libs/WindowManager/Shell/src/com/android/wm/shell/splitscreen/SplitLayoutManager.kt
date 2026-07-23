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
import android.graphics.RectF
import android.hardware.display.DisplayManager
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_MODES
import android.view.Display.DEFAULT_DISPLAY
import android.window.WindowContainerTransaction
import androidx.core.graphics.toRect
import com.android.internal.annotations.VisibleForTesting
import com.android.wm.shell.common.split.SplitScreenUtils
import com.android.wm.shell.hierarchy.ContainerHierarchy
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.hierarchy.properties.DisplayContainerProperties
import com.android.wm.shell.shared.split.SplitLaunchRequest

/**
 * The layout engine for [SplitMode] that partitions task bounds and calculates
 * geometry for split containers and dividers across displays.
 */
class SplitLayoutManager(
    @UiContext private val context: Context,
    private val hierarchy: ContainerHierarchy,
    private val splitHierarchy: SplitHierarchyManager,
    private val dividerWindowWidthDp: Int? = null,
    private val layoutTreeStrategy: SplitTreeGenerator = DefaultSplitTreeGenerator()
) : SplitDividerController.LayoutDelegate {
    private val nodeWeights = mutableMapOf<Container, Float>()

    override val minPositionOffset: Float
        get() = MIN_POSITION_OFFSET

    private fun getDensity(displayId: Int): Float {
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val display = displayManager?.getDisplay(displayId)
            ?: return context.resources.displayMetrics.density
        val displayContext = context.createDisplayContext(display)
        return displayContext.resources.displayMetrics.density
    }

    override fun getDividerWindowWidth(displayId: Int): Int {
        if (dividerWindowWidthDp != null) {
            return (dividerWindowWidthDp * getDensity(displayId)).toInt()
        }
        return getDividerController(displayId).dividerWindowWidth
    }

    fun setNodeWeight(container: Container, weight: Float) {
        ProtoLog.d(
            WM_SHELL_MODES,
            "setNodeWeight: setting weight of %s to %f",
            container.name,
            weight
        )
        nodeWeights[container] = weight
    }

    fun getNodeWeight(container: Container): Float {
        val weight = nodeWeights[container]
        if (weight == null) {
            ProtoLog.d(
                WM_SHELL_MODES,
                "getNodeWeight: No explicit weight for %s, defaulting to 1.0f",
                container.name
            )
        }
        return weight ?: 1.0f
    }

    /**
     * Initializes the split layout divider positions and node weights based on custom launch weights.
     */
    fun initLaunchLayout(
        splitRoot: Container,
        leaves: List<SplitLaunchRequest.Leaf>,
        nodes: List<Container>
    ) {
        if (leaves.size >= 2) {
            val leaf1 = leaves[0]
            val leaf2 = leaves[1]
            val rootBounds = splitRoot.props.bounds.toRect()
            val displayId = splitHierarchy.getRootsPerDisplay().entries
                .firstOrNull { it.value == splitRoot }?.key ?: 0
            val splitVertically = isLeftRightSplit(displayId, rootBounds)
            val sum = leaf1.weight + leaf2.weight
            val ratio = if (sum > 0f) leaf1.weight / sum else 0.5f

            ProtoLog.d(
                WM_SHELL_MODES,
                "initLaunchLayout: custom launch ratio=%f (vertical=%b, bounds=%s)",
                ratio,
                splitVertically,
                rootBounds.toString()
            )
            val dividerController = getDividerController(displayId)
            if (splitVertically) {
                dividerController.verticalDividerPositions[0] = rootBounds.width() * ratio
            } else {
                dividerController.horizontalDividerPositions[0] = rootBounds.height() * ratio
            }
        }

        for (i in leaves.indices) {
            if (i >= nodes.size) break
            setNodeWeight(nodes[i], leaves[i].weight)
        }
    }

    private val dividerControllers = mutableMapOf<Int, SplitDividerController>()

    fun getDividerController(displayId: Int): SplitDividerController {
        return dividerControllers.getOrPut(displayId) {
            val displayManager = context.getSystemService(DisplayManager::class.java)
            val display = displayManager?.getDisplay(displayId)
            val displayContext = if (display != null) context.createDisplayContext(display) else context
            SplitDividerController(displayContext, this)
        }
    }

    fun removeDividerController(displayId: Int) {
        ProtoLog.d(
            WM_SHELL_MODES,
            "removeDividerController: removing manager for displayId=%d",
            displayId
        )
        dividerControllers.remove(displayId)?.cleanupForDisplay(displayId)
    }

    @VisibleForTesting
    val dividerController: SplitDividerController
        get() = getDividerController(android.view.Display.DEFAULT_DISPLAY)

    override fun layoutChildren(
        root: Container,
        childRoots: List<Container>,
        wct: WindowContainerTransaction,
    ) {
        val displayId =
            splitHierarchy.getRootsPerDisplay().entries.firstOrNull { it.value == root }?.key
            ?: root.props<DisplayContainerProperties>()?.displayId ?: DEFAULT_DISPLAY
        val dividerController = getDividerController(displayId)

        dividerController.setChildRoots(childRoots)
        val rootBounds = root.props.bounds.toRect()
        val count = childRoots.size
        ProtoLog.d(
            WM_SHELL_MODES,
            "layoutChildren: count=%d, bounds=%s",
            count,
            rootBounds.toString()
        )

        if (count == 0) return

        val layoutResult = calculateLayout(rootBounds, count, displayId)

        if (count in 1..MAX_ALLOWED_TASKS) {
            for (i in 0 until count) {
                val bounds = layoutResult.childBounds[i]
                val currentBounds = childRoots[i].props.bounds.toRect()
                if (bounds != currentBounds) {
                    ProtoLog.d(
                        WM_SHELL_MODES,
                        "layoutChildren: child[%d] bounds changed to %s (was %s), container=%s",
                        i,
                        bounds.toString(),
                        currentBounds.toString(),
                        childRoots[i].name
                    )
                    wct.setBounds(childRoots[i].token, bounds)
                }
            }
        }

        dividerController.updateDividersLayout(layoutResult, rootBounds)
    }

    fun isLeftRightSplit(displayId: Int, rootBounds: Rect): Boolean {
        val display = hierarchy.getDisplay(displayId)
        val displayProps = display?.props<DisplayContainerProperties>()
        val displayBounds = displayProps?.bounds
        return SplitScreenUtils.isLeftRightSplit(context, displayId, displayBounds, rootBounds)
    }

    override fun calculateLayout(
        rootBounds: Rect,
        count: Int,
        displayId: Int
    ): LayoutResult {
        return calculateLayout(rootBounds, count, displayId, null)
    }

    @VisibleForTesting
    fun calculateLayout(
        rootBounds: Rect,
        count: Int,
        displayId: Int = 0,
        customTree: SplitLayoutNode? = null
    ): LayoutResult {
        val dividerWindowWidth = getDividerWindowWidth(displayId)
        val dividerController = getDividerController(displayId)
        val childBounds = MutableList(count) { Rect() }

        val splitVertically = isLeftRightSplit(displayId, rootBounds)
        ProtoLog.d(
            WM_SHELL_MODES,
            "calculateLayout: count=%d, displayId=%d, splitVertically=%b",
            count,
            displayId,
            splitVertically
        )

        val root = splitHierarchy.getRootsPerDisplay()[displayId]
        val tree = customTree ?: getLayoutTree(count, splitVertically, root)

        val recursionResult = if (tree != null) {
            val res = tree.computeLayout(
                RectF(rootBounds),
                dividerController,
                dividerWindowWidth.toFloat()
            )
            for (i in 0 until count) {
                val rF = res.leafBounds[i] ?: RectF()
                childBounds[i] = Rect(rF.left.toInt(), rF.top.toInt(), rF.right.toInt(), rF.bottom.toInt())
            }
            res
        } else {
            childBounds[0] = Rect(rootBounds)
            RecursionLayoutResult()
        }

        val showVertical = recursionResult.verticalDividers.isNotEmpty()
        val showHorizontal = recursionResult.horizontalDividers.isNotEmpty()

        val verticalBounds = recursionResult.verticalDividers.firstOrNull() ?: Rect()
        val horizontalBounds = recursionResult.horizontalDividers.firstOrNull() ?: Rect()

        val vertPos = dividerController.verticalDividerPositions[0]
        val horizPos = dividerController.horizontalDividerPositions[0]

        val verticalCrop =
            if (verticalBounds.width() > 0 && !splitVertically && count >= MAX_ALLOWED_TASKS) {
                val cropLength = (horizPos - dividerWindowWidth / 2f).toInt()
                Rect(0, 0, dividerWindowWidth, cropLength)
            } else null

        val horizontalCrop =
            if (horizontalBounds.width() > 0 && splitVertically && count >= MAX_ALLOWED_TASKS) {
                val cropLength = (vertPos - dividerWindowWidth / 2f + 1f).toInt()
                Rect(0, 0, cropLength, dividerWindowWidth)
            } else null

        val verticalDividerStates = recursionResult.verticalDividers.mapIndexed { i, bounds ->
            val pos = dividerController.verticalDividerPositions.getOrNull(i) ?: 0f
            val crop = if (i == 0) verticalCrop else null
            DividerState(bounds, pos, crop)
        }

        val horizontalDividerStates = recursionResult.horizontalDividers.mapIndexed { i, bounds ->
            val pos = dividerController.horizontalDividerPositions.getOrNull(i) ?: 0f
            val crop = if (i == 0) horizontalCrop else null
            DividerState(bounds, pos, crop)
        }

        return LayoutResult(
            childBounds = childBounds,
            verticalDividers = verticalDividerStates,
            horizontalDividers = horizontalDividerStates
        )
    }



    private fun getLayoutTree(
        count: Int,
        splitVertically: Boolean,
        root: Container?
    ): SplitLayoutNode? {
        val nodes = root?.let { splitHierarchy.getNodesForRoot(it) } ?: emptyList()
        return layoutTreeStrategy.getLayoutTree(count, splitVertically, nodes) {
            getNodeWeight(it)
        } ?: layoutTreeStrategy.getLayoutTree(count, splitVertically, emptyList()) { 1.0f }
    }

    companion object {
        const val MAX_ALLOWED_TASKS = 3
        const val MIN_POSITION_OFFSET = 200f
    }
}

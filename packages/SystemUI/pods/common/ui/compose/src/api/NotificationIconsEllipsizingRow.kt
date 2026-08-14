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

package com.android.systemui.common.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import androidx.compose.ui.util.fastMap
import com.android.systemui.common.ui.compose.EllipsizingRowDefaults.FADE_THROUGH_THRESHOLD
import com.android.systemui.common.ui.compose.EllipsizingRowDefaults.PULSE_SCALE_BASE
import com.android.systemui.common.ui.compose.EllipsizingRowDefaults.PULSE_SCALE_TARGET
import com.android.systemui.common.ui.compose.EllipsizingRowDefaults.VISIBILITY_TARGET_CONTENT
import com.android.systemui.common.ui.compose.EllipsizingRowDefaults.VISIBILITY_TARGET_OVERFLOW
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * A row that lays out icons horizontally, collapsing non-fitting items into an animated overflow
 * indicator dot based on the specified [fillDirection].
 *
 * @param spacing the spacing between each icon
 * @param modifier the [Modifier] to be applied to the row
 * @param fillDirection the direction from which the row is filled with icons
 * @param overflowColor the color of the animated overflow indicator dot
 * @param overflowDotSize the diameter of the overflow indicator dot
 * @param overflowDotLayoutSpace the layout space reserved for the overflow indicator dot
 * @param iconsLimit the maximum number of icons to display before forcing an overflow, regardless
 *   of available space
 * @param enableOverflowDot whether to display an animated overflow indicator dot when icons exceed
 *   available space or [iconsLimit]
 * @param content the content block to define icons, scoped to [EllipsizingRowScope]
 */
@Composable
fun NotificationIconsEllipsizingRow(
    spacing: Dp,
    modifier: Modifier = Modifier,
    fillDirection: FillDirection = FillDirection.FromEnd,
    overflowColor: Color = LocalContentColor.current,
    overflowDotSize: TextUnit = 4.sp,
    overflowDotLayoutSpace: TextUnit = 12.sp,
    iconsLimit: Int = Int.MAX_VALUE,
    enableOverflowDot: Boolean = true,
    content: EllipsizingRowScope.() -> Unit,
) {
    val layoutState = remember { IconLayoutState() }
    // Retain items for outgoing animations
    val retainedItems = remember { mutableMapOf<Any, RetainedItem>() }
    var orderedKeys by remember { mutableStateOf<List<Any>>(emptyList()) }

    // Capture caller content
    val scopeImpl = remember {
        object : EllipsizingRowScope {
            val items = mutableListOf<ItemData>()

            override fun item(key: Any, content: @Composable () -> Unit) {
                items.add(ItemData(key, content))
            }
        }
    }
    scopeImpl.items.clear()
    scopeImpl.content()

    // Map incoming items to keys
    val capacity = scopeImpl.items.size
    val incomingKeys = HashSet<Any>(capacity)
    val newOrderedKeys = ArrayList<Any>(capacity)
    scopeImpl.items.forEach { item ->
        val key = item.key
        incomingKeys.add(key)
        newOrderedKeys.add(key)
    }

    // Synchronously update surviving items in memory
    scopeImpl.items.forEach { item ->
        val key = item.key
        val existing = retainedItems[key]
        if (existing == null) {
            retainedItems[key] = RetainedItem(item.content)
        } else {
            existing.content = item.content
        }
    }

    // Try and maintain ordering of departing keys so that they fade out in place
    var departingKeysBuilder: MutableSet<Any>? = null
    orderedKeys.forEachIndexed { index, key ->
        if (key !in incomingKeys) {
            if (index <= newOrderedKeys.size) {
                newOrderedKeys.add(index, key)
            } else {
                newOrderedKeys.add(key)
            }
            if (departingKeysBuilder == null) {
                departingKeysBuilder = HashSet()
            }
            departingKeysBuilder.add(key)
        }
    }

    if (newOrderedKeys != orderedKeys) {
        orderedKeys = newOrderedKeys
    }

    val departingKeys = departingKeysBuilder ?: emptySet()

    // Launch each outgoing animation and clear item
    LaunchedEffect(departingKeys) {
        departingKeys.forEach { key ->
            val retained = retainedItems[key] ?: return@forEach
            launch {
                retained.visibilityProgress.animateTo(0f, spring())
                retainedItems.remove(key)
                orderedKeys = orderedKeys - key
            }
        }
    }

    // Animate returning items back to 1f
    LaunchedEffect(incomingKeys) {
        incomingKeys.forEach { key ->
            val retained = retainedItems[key] ?: return@forEach
            if (retained.visibilityProgress.targetValue != 1f) {
                launch { retained.visibilityProgress.animateTo(1f, spring()) }
            }
        }
    }

    Layout(
        modifier = modifier,
        content = {
            orderedKeys.forEach { key ->
                key(key) {
                    val retained = retainedItems[key]
                    if (retained != null) {
                        Box(
                            Modifier.animateOverflow(
                                overflowIndicatorColor = overflowColor,
                                overflowDotSize = overflowDotSize,
                                visibilityProgressState = retained.visibilityProgress.asState(),
                                key = key,
                            )
                        ) {
                            retained.content()
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        if (measurables.isEmpty()) {
            return@Layout layout(0, 0) {}
        }

        val hasLimitOverflow = measurables.size > iconsLimit
        val measurablesToMeasure =
            if (hasLimitOverflow) {
                // Add one to account for the overflow dot if enabled
                val takeCount = if (enableOverflowDot) iconsLimit + 1 else iconsLimit
                measurables.take(takeCount)
            } else {
                measurables.toList()
            }

        val spacingPx = spacing.roundToPx()
        val dotLayoutSpacePx = overflowDotLayoutSpace.roundToPx()

        // Measure all children with loose constraints to get their preferred sizes.
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val allPlaceables = measurablesToMeasure.fastMap { it.measure(childConstraints) }

        // Determine visibility and overflow based on available space.
        val measureResult: MeasureResult =
            measureIcons(
                measurables = measurablesToMeasure,
                iconPlaceables = allPlaceables,
                constraints = constraints,
                spacingPx = spacingPx,
                dotLayoutSpacePx = dotLayoutSpacePx,
                fillDirection = fillDirection,
                forceOverflow = hasLimitOverflow,
                enableOverflowDot = enableOverflowDot,
                orderedKeys = orderedKeys,
                incomingKeys = incomingKeys,
            )

        // Define the layout boundaries.
        val layoutWidth = constraints.constrainWidth(measureResult.totalWidth)
        val layoutHeight = constraints.constrainHeight(measureResult.totalHeight)

        layout(layoutWidth, layoutHeight) {
            // Calculate overflow count and detect changes for animation triggering.
            val hiddenIconCount = measurables.size - measureResult.visibleIconIndices.size
            val currentOverflowCount =
                if (measureResult.overflowTargetIndex != null) {
                    hiddenIconCount
                } else {
                    0
                }

            // Pulse if the number of overflowed icons has increased.
            val shouldPulse = currentOverflowCount > layoutState.previousOverflowCount
            layoutState.previousOverflowCount = currentOverflowCount

            // Update the animation state of each child via their Modifier.Node.
            measurablesToMeasure.fastForEachIndexed { index, measurable ->
                val animationNode = measurable.parentData as? NotificationsOverflowAnimationNode
                checkNotNull(animationNode) {
                    "Item $index in EllipsizingIconsRow is missing the required Modifier.animateOverflow()."
                }

                val key = animationNode.key
                val isExiting = key !in incomingKeys

                val isOverflowTarget = index == measureResult.overflowTargetIndex
                val isVisibleIcon = index in measureResult.visibleIconIndices
                val isPlaced =
                    isVisibleIcon || isOverflowTarget || (isExiting && animationNode.isPlaced)
                val pulseThisItem = isOverflowTarget && shouldPulse

                // Check if the item is transforming into the dot for the first time.
                val isNewlyOverflowing = !animationNode.isOverflowing && isOverflowTarget

                animationNode.updateOverflowState(
                    isOverflowing = isOverflowTarget,
                    isPlaced = isPlaced,
                    shouldPulse = pulseThisItem && !isNewlyOverflowing,
                )
            }

            val isReversed = fillDirection == FillDirection.FromEnd
            val visibleIndices =
                if (isReversed) {
                    measureResult.visibleIconIndices.reversed()
                } else {
                    measureResult.visibleIconIndices
                }

            // Map of keys to offset. We pre-calculate positions to detect which animations to use.
            // Keys that cross paths will crossfades, others will slide into position
            val keyToOffset = layoutState.currentPositions
            keyToOffset.clear()
            var accumulatedOffset = 0f

            visibleIndices.forEachIndexed { listIndex, childIndex ->
                val animationNode =
                    measurablesToMeasure.getOrNull(childIndex)?.parentData
                        as? NotificationsOverflowAnimationNode ?: return@forEachIndexed
                val key = animationNode.key
                val visibilityProgress = animationNode.visibilityProgressState.value
                keyToOffset[key] = accumulatedOffset
                val placeable = allPlaceables.getOrNull(childIndex) ?: return@forEachIndexed
                val itemSpace =
                    placeable.width +
                        if (
                            listIndex < visibleIndices.lastIndex ||
                                measureResult.overflowTargetIndex != null
                        )
                            spacingPx
                        else 0
                accumulatedOffset += (itemSpace * visibilityProgress)
            }

            measureResult.overflowTargetIndex?.let { index ->
                val placeable = allPlaceables.getOrNull(index) ?: return@let
                val dotOffset = accumulatedOffset + (dotLayoutSpacePx - placeable.width) / 2f
                val animationNode =
                    measurablesToMeasure.getOrNull(index)?.parentData
                        as? NotificationsOverflowAnimationNode ?: return@let
                val key = animationNode.key
                keyToOffset[key] = dotOffset
            }

            // Detect crossings
            val crossedKeys =
                detectCrossings(
                    currentPositions = keyToOffset,
                    previousPositions = layoutState.previousPositions,
                )

            // Update stored positions
            layoutState.previousPositions.clear()
            layoutState.previousPositions.putAll(keyToOffset)

            fun placeItem(index: Int) {
                val placeable = allPlaceables.getOrNull(index) ?: return
                val y = Alignment.CenterVertically.align(placeable.height, layoutHeight)
                val animationNode =
                    measurablesToMeasure.getOrNull(index)?.parentData
                        as? NotificationsOverflowAnimationNode ?: return
                val key = animationNode.key

                if (crossedKeys.contains(key)) {
                    animationNode.skipNextOffsetAnimation()
                    animationNode.triggerFadeIn()
                }

                val targetOffset = keyToOffset[key]
                if (targetOffset != null) {
                    val animatedOffset = animationNode.getAnimatedOffset(targetOffset)
                    val canvasX =
                        if (isReversed) {
                            layoutWidth - placeable.width - animatedOffset
                        } else {
                            animatedOffset
                        }
                    placeable.placeRelative(x = canvasX, y = y)
                }
            }

            // Place the visible icons.
            visibleIndices.forEach(::placeItem)

            // Place dot if needed.
            measureResult.overflowTargetIndex?.let(::placeItem)
        }
    }
}

val OverflowingKey = SemanticsPropertyKey<Boolean>("IsOverflowing")
var SemanticsPropertyReceiver.isOverflowing by OverflowingKey

/**
 * Determines which icons fit within the constraints, prioritizing icons from the end of the list
 * (based on [fillDirection]). Also accounts for the width required by the overflow indicator.
 */
private fun measureIcons(
    measurables: List<Measurable>,
    iconPlaceables: List<Placeable>,
    constraints: Constraints,
    spacingPx: Int,
    dotLayoutSpacePx: Int,
    fillDirection: FillDirection,
    forceOverflow: Boolean,
    enableOverflowDot: Boolean = true,
    orderedKeys: List<Any>,
    incomingKeys: Set<Any>,
): MeasureResult {
    var remainingWidth = constraints.maxWidth
    // Stores indices of icons that fit, sorted from left to right.
    val visibleIconIndices = mutableListOf<Int>()
    var overflowTargetIndex: Int? = null

    val forcedOverflowIndex =
        if (enableOverflowDot && forceOverflow && iconPlaceables.isNotEmpty()) {
            iconPlaceables.size - 1
        } else {
            -1
        }

    val iterationIndices =
        if (fillDirection == FillDirection.FromEnd) {
            // Greedy fitting: Iterate from the end (right) to the start (left).
            iconPlaceables.indices.reversed()
        } else {
            iconPlaceables.indices
        }

    for (index in iterationIndices) {
        if (index == forcedOverflowIndex) {
            overflowTargetIndex = index
            continue
        }
        val placeable = iconPlaceables[index]
        // Calculate width needed, including spacing if it's not the very first icon (rightmost).
        val needsSpacing =
            visibleIconIndices.isNotEmpty() ||
                (overflowTargetIndex != null && fillDirection == FillDirection.FromEnd)
        val requiredWidth =
            if (needsSpacing) {
                spacingPx + placeable.width
            } else {
                placeable.width
            }

        if (remainingWidth >= requiredWidth) {
            remainingWidth -= requiredWidth
            if (fillDirection == FillDirection.FromEnd) {
                // Add to the start of the list to maintain correct LTR order.
                visibleIconIndices.add(0, index)
            } else {
                visibleIconIndices.add(index)
            }
        } else {
            // This is the first icon (from the right) that doesn't fit.
            if (enableOverflowDot) {
                overflowTargetIndex = index
            }
            break
        }
    }

    if (enableOverflowDot && overflowTargetIndex != null) {
        var spaceRequiredForOverflow =
            if (visibleIconIndices.isNotEmpty()) {
                dotLayoutSpacePx + spacingPx
            } else {
                dotLayoutSpacePx
            }

        // If there isn't enough leftover space for the dot slot, greedily drop visible icons from
        // the left.
        while (remainingWidth < spaceRequiredForOverflow && visibleIconIndices.isNotEmpty()) {
            val droppedIndex =
                if (fillDirection == FillDirection.FromEnd) {
                    visibleIconIndices.removeAt(0)
                } else {
                    visibleIconIndices.removeAt(visibleIconIndices.size - 1)
                }
            overflowTargetIndex = droppedIndex
            val droppedPlaceable = iconPlaceables[droppedIndex]

            remainingWidth += droppedPlaceable.width

            if (visibleIconIndices.isNotEmpty()) {
                remainingWidth += spacingPx
            } else {
                spaceRequiredForOverflow = dotLayoutSpacePx
            }
        }
    }

    // Calculate final dimensions based on what is actually visible.
    val (finalWidth, finalHeight) =
        calculateDimensions(
            measurables = measurables,
            iconPlaceables = iconPlaceables,
            visibleIconIndices = visibleIconIndices,
            overflowTargetIndex = overflowTargetIndex,
            spacingPx = spacingPx,
            dotLayoutSpacePx = dotLayoutSpacePx,
            orderedKeys = orderedKeys,
            incomingKeys = incomingKeys,
        )

    return MeasureResult(
        visibleIconIndices = visibleIconIndices,
        overflowTargetIndex = overflowTargetIndex,
        totalWidth = finalWidth,
        totalHeight = finalHeight,
    )
}

/**
 * Calculates the total width and height required for the visible elements (overflow dot + icons)
 * and the spacing between them.
 */
private fun calculateDimensions(
    measurables: List<Measurable>,
    iconPlaceables: List<Placeable>,
    visibleIconIndices: List<Int>,
    overflowTargetIndex: Int?,
    spacingPx: Int,
    dotLayoutSpacePx: Int,
    orderedKeys: List<Any>,
    incomingKeys: Set<Any>,
): Pair<Int, Int> {
    var totalWidth = 0f
    var maxHeight = 0

    // Account for the overflow dot slot, if present.
    if (overflowTargetIndex != null) {
        val overflowTarget = iconPlaceables.getOrNull(overflowTargetIndex)
        if (overflowTarget != null) {
            totalWidth += dotLayoutSpacePx
            maxHeight = max(maxHeight, overflowTarget.height)
        }
    }

    // Account for stable, non-exiting visible icons without their scaled spacing contributions.
    var targetVisibleCount = 0
    visibleIconIndices.fastForEach { childIndex ->
        val placeable = iconPlaceables.getOrNull(childIndex) ?: return@fastForEach
        maxHeight = max(maxHeight, placeable.height)

        val animationNode =
            measurables.getOrNull(childIndex)?.parentData as? NotificationsOverflowAnimationNode
        val key = animationNode?.key ?: orderedKeys.getOrNull(childIndex)
        if (key == null || key in incomingKeys) {
            totalWidth += placeable.width + spacingPx
            targetVisibleCount++
        }
    }

    // Remove the trailing spacing after the rightmost item when there is no overflow dot.
    if (overflowTargetIndex == null && targetVisibleCount > 0) {
        totalWidth -= spacingPx
    }

    return Pair(totalWidth.roundToInt(), maxHeight)
}

/**
 * A modifier that enables an item to participate in the overflow animation of an [EllipsizingRow].
 *
 * When the parent layout determines this item should be the overflow target, this modifier handles
 * the "fade-through" animation: the item's content fades and scales out, while a circular indicator
 * dot fades and scales in.
 *
 * This modifier **must** be applied to every direct child of [EllipsizingRow].
 */
private fun Modifier.animateOverflow(
    overflowIndicatorColor: Color,
    overflowDotSize: TextUnit,
    visibilityProgressState: State<Float>,
    key: Any,
): Modifier =
    this.then(
        NotificationsOverflowAnimationElement(
            key = key,
            overflowIndicatorColor = overflowIndicatorColor,
            overflowDotSize = overflowDotSize,
            visibilityProgressState = visibilityProgressState,
        )
    )

private data class NotificationsOverflowAnimationElement(
    val key: Any,
    val overflowIndicatorColor: Color,
    val overflowDotSize: TextUnit,
    val visibilityProgressState: State<Float>,
) : ModifierNodeElement<NotificationsOverflowAnimationNode>() {

    override fun create() =
        NotificationsOverflowAnimationNode(
            key = key,
            overflowIndicatorColor = overflowIndicatorColor,
            overflowDotSize = overflowDotSize,
            visibilityProgressState = visibilityProgressState,
        )

    override fun update(node: NotificationsOverflowAnimationNode) {
        node.key = key
        node.overflowIndicatorColor = overflowIndicatorColor
        node.overflowDotSize = overflowDotSize
        node.visibilityProgressState = visibilityProgressState
    }

    /** For better tooling support in the Layout Inspector. */
    override fun InspectorInfo.inspectableProperties() {
        name = "animateOverflow"
        properties["key"] = key
        properties["overflowIndicatorColor"] = overflowIndicatorColor
        properties["overflowDotSize"] = overflowDotSize
        properties["visibilityProgress"] = visibilityProgressState.value
    }
}

/**
 * The Modifier.Node responsible for executing the overflow animations and communicating layout
 * intent back to the parent [EllipsizingRow].
 *
 * It implements [DrawModifierNode] to control rendering and [ParentDataModifierNode] so the parent
 * layout can locate and update this specific node instance during the layout phase.
 */
private class NotificationsOverflowAnimationNode(
    var key: Any,
    var overflowIndicatorColor: Color,
    var overflowDotSize: TextUnit,
    var visibilityProgressState: State<Float>,
) : Modifier.Node(), DrawModifierNode, ParentDataModifierNode, SemanticsModifierNode {

    /** Tracks whether this item is currently designated as the overflow indicator. */
    var isOverflowing = false
        private set

    /**
     * Tracks whether this item is currently placed in the layout (either visible or the overflow
     * target).
     */
    var isPlaced = false
        private set

    /**
     * Tracks whether the initial overflow state has been initialized. Used to prevent transition
     * animations from running during the first layout pass.
     */
    private var hasInitializedOverflow = false

    /**
     * An immediate override for the visibility animation progress. Used to force the target
     * visibility state to be drawn immediately during initialization or placement, bypassing the
     * asynchronous nature of [visibilityAnimation] snapping.
     */
    private var immediateVisibilityOverride by mutableStateOf<Float?>(null)

    /**
     * An immediate override for the enter alpha animation. Used to force the alpha to `0f`
     * immediately on the first frame when an item is newly placed, preventing visual flashes before
     * the [enterAlphaAnimation] snap takes effect.
     */
    private var immediateEnterAlphaOverride by mutableStateOf<Float?>(null)

    /** Drives the fade-through animation (1f = content visible, 0f = dot visible). */
    private val visibilityAnimation = Animatable(VISIBILITY_TARGET_CONTENT)

    /** Drives the pulsing animation when new items are added to the overflow. */
    private val pulseAnimation = Animatable(PULSE_SCALE_BASE)

    /** Drives the enter animation (fade-in) when this node is first attached. */
    private val enterAlphaAnimation = Animatable(0f)

    /** Drives the horizontal sliding animation as icons shift positions. */
    private var offsetAnimatable: Animatable<Float, AnimationVector1D>? = null

    /** Paint used for applying alpha during the fade-out of the original content. */
    private val contentPaint = Paint()

    private var skipNextOffsetAnimation = false

    override fun onAttach() {
        coroutineScope.launch { enterAlphaAnimation.animateTo(1f, tween(durationMillis = 300)) }
    }

    fun skipNextOffsetAnimation() {
        skipNextOffsetAnimation = true
    }

    fun triggerFadeIn() {
        immediateEnterAlphaOverride = 0f
        coroutineScope.launch {
            enterAlphaAnimation.snapTo(0f)
            immediateEnterAlphaOverride = null
            enterAlphaAnimation.animateTo(1f, tween(durationMillis = 300))
        }
    }

    /**
     * Returns the animated horizontal offset for this icon. If the target offset has changed,
     * launches an animation to smoothly glide the icon to its new position.
     */
    fun getAnimatedOffset(targetOffset: Float): Int {
        if (offsetAnimatable == null) {
            offsetAnimatable = Animatable(targetOffset)
            skipNextOffsetAnimation = false
        } else if (offsetAnimatable!!.targetValue != targetOffset) {
            if (skipNextOffsetAnimation) {
                coroutineScope.launch { offsetAnimatable!!.snapTo(targetOffset) }
                skipNextOffsetAnimation = false
            } else {
                coroutineScope.launch { offsetAnimatable!!.animateTo(targetOffset, spring()) }
            }
        }
        return offsetAnimatable!!.value.roundToInt()
    }

    /**
     * Updates the overflow state based on the parent layout's decision. This triggers the
     * appropriate animations.
     */
    fun updateOverflowState(isOverflowing: Boolean, isPlaced: Boolean, shouldPulse: Boolean) {
        if (shouldPulse) triggerPulse()

        val isNewlyPlaced = isPlaced && !this.isPlaced
        val wasOverflowing = this.isOverflowing
        val stateUnchanged = this.isOverflowing == isOverflowing && this.isPlaced == isPlaced
        if (stateUnchanged && hasInitializedOverflow) return

        this.isOverflowing = isOverflowing
        this.isPlaced = isPlaced
        invalidateSemantics()
        val targetValue =
            if (isOverflowing) VISIBILITY_TARGET_OVERFLOW else VISIBILITY_TARGET_CONTENT

        val isUncollapsing = wasOverflowing && !isOverflowing

        if (isNewlyPlaced || isUncollapsing) {
            skipNextOffsetAnimation()
        }

        if (!hasInitializedOverflow || isNewlyPlaced) {
            hasInitializedOverflow = true
            immediateVisibilityOverride = targetValue
            coroutineScope.launch {
                visibilityAnimation.snapTo(targetValue)
                immediateVisibilityOverride = null
            }
            if (isNewlyPlaced) {
                immediateEnterAlphaOverride = 0f
                coroutineScope.launch {
                    enterAlphaAnimation.snapTo(0f)
                    immediateEnterAlphaOverride = null
                    enterAlphaAnimation.animateTo(1f, tween(durationMillis = 300))
                }
            }
        } else {
            coroutineScope.launch { visibilityAnimation.animateTo(targetValue, spring()) }
        }
    }

    private fun triggerPulse() {
        // Avoid restarting the pulse if it's already running.
        if (pulseAnimation.isRunning) return

        coroutineScope.launch {
            // Pulse outwards
            pulseAnimation.animateTo(targetValue = PULSE_SCALE_TARGET, animationSpec = spring())
            // Settle back to the base scale
            pulseAnimation.animateTo(targetValue = PULSE_SCALE_BASE, animationSpec = spring())
        }
    }

    override fun ContentDrawScope.draw() {
        val animEnter = enterAlphaAnimation.value
        val animVis = this@NotificationsOverflowAnimationNode.visibilityAnimation.value
        val exitAlpha = visibilityProgressState.value
        if (exitAlpha <= 0f) return

        val enterAlpha = (immediateEnterAlphaOverride ?: animEnter) * exitAlpha
        val visibilityProgress = immediateVisibilityOverride ?: animVis

        // If the item is fully visible, draw its content directly.
        if (visibilityProgress == VISIBILITY_TARGET_CONTENT) {
            if (enterAlpha == 1f && exitAlpha == 1f) {
                drawContent()
            } else {
                contentPaint.alpha = enterAlpha
                drawContext.canvas.saveLayer(Rect(Offset.Zero, size), contentPaint)
                if (exitAlpha < 1f) {
                    withTransform({
                        scale(scaleX = exitAlpha, scaleY = exitAlpha, pivot = center)
                    }) {
                        this@draw.drawContent()
                    }
                } else {
                    withTransform({
                        scale(scaleX = enterAlpha, scaleY = enterAlpha, pivot = center)
                    }) {
                        this@draw.drawContent()
                    }
                }
                drawContext.canvas.restore()
            }
            return
        }

        // The animation is a fade-through, composed of two parts:
        // 1. Content fades/scales out (progress 1.0 down to FADE_THROUGH_THRESHOLD).
        // 2. Indicator fades/scales in (progress FADE_THROUGH_THRESHOLD down to 0.0).

        // Calculate progress for the content fade-out.
        val contentFadeProgress =
            ((visibilityProgress - FADE_THROUGH_THRESHOLD) / (1f - FADE_THROUGH_THRESHOLD))
                .fastCoerceIn(0f, 1f) * enterAlpha

        // Calculate progress for the indicator fade-in.
        val indicatorFadeProgress =
            (1f - (visibilityProgress / FADE_THROUGH_THRESHOLD)).fastCoerceIn(0f, 1f) * enterAlpha

        drawContentWithTransform(contentFadeProgress)
        drawIndicator(indicatorFadeProgress)
    }

    /**
     * Draws the original composable content, applying scale and alpha transformations based on the
     * animation [progress] (1.0 = fully visible, 0.0 = hidden).
     */
    private fun ContentDrawScope.drawContentWithTransform(progress: Float) {
        if (progress <= 0f) return

        contentPaint.alpha = progress

        withTransform({ scale(scaleX = progress, scaleY = progress, pivot = center) }) {
            this@drawContentWithTransform.drawContent()
        }
    }

    /**
     * Draws the circular overflow indicator, fading and scaling it in as the [progress] goes from
     * 0.0 to 1.0, and applying the pulse animation.
     */
    private fun ContentDrawScope.drawIndicator(progress: Float) {
        if (progress <= 0f) return

        val pulseScale = this@NotificationsOverflowAnimationNode.pulseAnimation.value
        val baseRadius = overflowDotSize.toPx() / 2f

        // Radius scales with both the fade-in progress and the pulse animation.
        val animatedRadius = baseRadius * progress * pulseScale

        drawCircle(
            color = overflowIndicatorColor,
            radius = animatedRadius,
            center = center,
            alpha = progress,
        )
    }

    /**
     * Implements ParentDataModifierNode. This allows the parent Layout ([EllipsizingRow]) to access
     * this specific Node instance during the layout phase via measurable.parentData.
     */
    override fun Density.modifyParentData(parentData: Any?) =
        this@NotificationsOverflowAnimationNode

    override fun SemanticsPropertyReceiver.applySemantics() {
        isOverflowing = this@NotificationsOverflowAnimationNode.isOverflowing
    }
}

/**
 * Returns the set of items that crossed paths between [currentPositions] and [previousPositions]
 *
 * You can confirm two items crossed paths by checking if the product of the relative distances
 * between them is negative.
 */
private fun detectCrossings(
    currentPositions: Map<Any, Float>,
    previousPositions: Map<Any, Float>,
): Set<Any> {
    return buildSet {
        currentPositions.forEach { (key, newPos) ->
            // Skip if item was not placed or did not move
            val previousPosition = previousPositions[key] ?: return@forEach
            if (newPos == previousPosition) return@forEach

            currentPositions.forEach { (otherKey, otherNewPos) ->
                if (key == otherKey) return@forEach
                val otherPreviousPosition = previousPositions[otherKey] ?: return@forEach
                val isOtherMoving = otherNewPos != otherPreviousPosition

                // Check sign of the product of the relative distances
                if ((previousPosition - otherPreviousPosition) * (newPos - otherNewPos) < 0) {
                    add(key)
                    if (isOtherMoving) add(otherKey)
                }
            }
        }
    }
}

private class RetainedItem(
    var content: @Composable () -> Unit,
    val visibilityProgress: Animatable<Float, AnimationVector1D> = Animatable(1f),
)

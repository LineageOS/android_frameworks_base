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

package com.android.systemui.notifications.stack.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainWidth

/** Receiver scope for [OverflowColumn] content. */
interface OverflowColumnScope {
    /**
     * Adds a single item.
     *
     * Example:
     * ```kotlin
     * item(key = "header") { HeaderComposable() }
     * ```
     *
     * @param key a stable and unique key representing the item. Using the same key for multiple
     *   items in the list is not allowed. Compose state for the item is preserved during reordering
     *   by strictly tracking this key.
     * @param content the content displayed by a single item
     */
    fun item(key: Any, content: @Composable () -> Unit)

    /**
     * Adds a [count] of items.
     *
     * Example:
     * ```kotlin
     * val messages = listOf(msg1, msg2, msg3)
     * items(
     *     count = messages.size,
     *     key = { index -> messages[index].id }
     * ) { index ->
     *     MessageRow(messages[index])
     * }
     * ```
     *
     * @param count the items count
     * @param key a factory of stable and unique keys representing the item. Using the same key for
     *   multiple items in the list is not allowed. Compose state for individual items is preserved
     *   during reordering by strictly tracking this key.
     * @param content the content displayed by a single item
     */
    fun items(count: Int, key: (index: Int) -> Any, content: @Composable (index: Int) -> Unit)

    /**
     * The overflow content, added to the list whenever at least one item does not fit. May be
     * declared at most once. If not set, overflowing items are dropped.
     *
     * Because the overflow block is hosted in a persistent subcomposition slot, any `remember`ed
     * state within it correctly survives layout recalculations and `foldIndex` updates.
     *
     * @param height a fixed height constraint to this content. Providing this param enables
     *   measuring all items in a single pass, because the foldIndex can be calculated before the
     *   overflow content is even composed.
     * @param content to be composed if at least one item does not fit. Receives [foldIndex], the
     *   index of the first overflown item — equivalently the number of items shown in full.
     */
    fun overflow(height: Dp, content: @Composable (foldIndex: Int) -> Unit)
}

/**
 * Adds a list of items to the column.
 *
 * @param items the list of items to display
 * @param key a factory of stable and unique keys representing the item.
 * @param content the content displayed by a single item
 */
inline fun <T> OverflowColumnScope.items(
    items: List<T>,
    crossinline key: (item: T) -> Any,
    crossinline content: @Composable (item: T) -> Unit,
) {
    items(
        count = items.size,
        key = { index ->
            // Safe to access index-based: evaluated synchronously during the initial layout loop.
            key(items[index])
        },
        content = { index ->
            // TODO(b/545920216): Investigate LazyLayout's state-tearing strategy to avoid getOrNull
            // Use getOrNull to safely handle SnapshotStateList shrinking before the
            // layout phase has a chance to discard this subcomposed slot.
            val item = items.getOrNull(index)
            if (item != null) {
                content(item)
            }
        },
    )
}

/**
 * A non-scrollable vertical layout that displays as many items as can fit, stacked vertically in
 * declaration order. If the container cannot fit all items, the layout reserves space at the bottom
 * to render the caller-provided [OverflowColumnScope.overflow].
 *
 * ```
 * ┌─────────────────────────┐
 * │  ┌───────────────────┐  │
 * │  │                   │  │
 * │  │      Item 1       │  │
 * │  │                   │  │
 * │  └───────────────────┘  │
 * │  ┌───────────────────┐  │
 * │  │                   │  │
 * │  │      Item 2       │  │
 * │  │                   │  │
 * │  └───────────────────┘  │
 * │  ┌───────────────────┐  │
 * │  │                   │  │
 * │  │      Item 3       │  │
 * │  │                   │  │
 * │  └───────────────────┘  │
 * │  ┌───────────────────┐  │
 * │  │     Overflow      │  │
 * │  └───────────────────┘  │
 * └─────────────────────────┘
 * ```
 */
@Composable
fun OverflowColumn(
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: OverflowColumnScope.() -> Unit,
) {
    SubcomposeLayout(modifier) { constraints ->
        // Rebuild the entry list every measure pass so the latest content lambdas are used.
        val scope = OverflowColumnScopeImpl().apply(content)
        val entries = scope.entries
        val overflowContent = scope.overflowContent
        val n = entries.size

        if (n == 0) {
            return@SubcomposeLayout layout(constraints.minWidth, constraints.minHeight) {}
        }

        val spacingPx = verticalArrangement.spacing.roundToPx().coerceAtLeast(0)
        val bounded = constraints.hasBoundedHeight

        // Items: incoming max width, unbounded height -> natural height. Never squeezed to fit.
        val itemConstraints = Constraints(maxWidth = constraints.maxWidth)

        fun measureItem(index: Int): MeasuredGroup =
            MeasuredGroup(
                subcompose(ItemSlot(entries[index].key)) { entries[index].content() }
                    .map { it.measure(itemConstraints) }
            )

        // Measure items: greedy top-down walk against the full available
        // height without overflow. This alone decides the all-fit case.
        val measured = ArrayList<MeasuredGroup>(n)
        var usedFull = 0 // height consumed against maxHeight budget
        var shownFull = 0 // items fitting without any overflow

        while (shownFull < n) {
            val group = measureItem(shownFull)
            val needed = group.stackedHeight + if (shownFull > 0) spacingPx else 0
            // Subcomposition stops at the first item that exceeds the budget;
            // items past this point are never composed.
            if (bounded && usedFull + needed > constraints.maxHeight) break
            measured += group
            usedFull += needed
            shownFull++
        }

        // All fit: place plain items, overflow never composed, slot NOT reserved.
        if (shownFull == n) {
            val width = constraints.constrainWidth(measured.maxOf { it.maxWidth })
            val height =
                usedFull.coerceIn(
                    constraints.minHeight,
                    if (bounded) constraints.maxHeight else Int.MAX_VALUE,
                )
            val positions = arrangeVertically(verticalArrangement, height, measured)
            return@SubcomposeLayout layout(width, height) {
                placeItems(measured, positions, width, horizontalAlignment, layoutDirection)
            }
        }

        // No overflow set: place plain items, overflowing items are dropped.
        if (overflowContent == null) {
            val shown = measured.subList(0, shownFull)
            val width = constraints.constrainWidth(shown.maxOfOrNull { it.maxWidth } ?: 0)
            val height = usedFull.coerceIn(constraints.minHeight, constraints.maxHeight)
            val positions = arrangeVertically(verticalArrangement, height, shown)
            return@SubcomposeLayout layout(width, height) {
                placeItems(shown, positions, width, horizontalAlignment, layoutDirection)
            }
        }

        // Show overflow: items that don't fit are shown in the overflow slot.
        val fixedOverflowHeight =
            overflowContent.height.roundToPx().coerceAtMost(constraints.maxHeight)
        var foldIndex = shownFull
        // Calculate foldIndex: how many of the measured items fit with the overflow slot reserved?
        if (bounded) {
            var h = 0
            foldIndex = 0
            while (foldIndex < shownFull) {
                // Derived from cached measurements only — no extra subcomposition.
                val needed = measured[foldIndex].stackedHeight + if (foldIndex > 0) spacingPx else 0
                if (h + needed + spacingPx + fixedOverflowHeight <= constraints.maxHeight) {
                    h += needed
                    foldIndex++
                } else break
            }
        }

        // Measure overflow content with the incoming fixed height constraint.
        val overflowConstraints =
            Constraints(
                minWidth = 0,
                maxWidth = constraints.maxWidth,
                minHeight = fixedOverflowHeight,
                maxHeight = fixedOverflowHeight,
            )
        val overflow =
            MeasuredGroup(
                subcompose(OverflowSlot) { overflowContent.content(foldIndex) }
                    .map { it.measure(overflowConstraints) }
            )
        val shown = measured.subList(0, foldIndex) + overflow

        val layoutWidth = constraints.constrainWidth(shown.maxOfOrNull { it.maxWidth } ?: 0)

        val actualHeight =
            shown.sumOf { it.stackedHeight } + ((shown.size - 1).coerceAtLeast(0) * spacingPx)
        val layoutHeight = actualHeight.coerceIn(constraints.minHeight, constraints.maxHeight)

        val itemPositions = arrangeVertically(verticalArrangement, layoutHeight, shown)

        layout(layoutWidth, layoutHeight) {
            placeItems(shown, itemPositions, layoutWidth, horizontalAlignment, layoutDirection)
        }
    }
}

private class ItemEntry(val key: Any, val content: @Composable () -> Unit)

private class OverflowColumnScopeImpl : OverflowColumnScope {
    val entries = ArrayList<ItemEntry>()
    var overflowContent: OverflowComposer? = null
        private set

    private val seenKeys = HashSet<Any>()

    override fun item(key: Any, content: @Composable () -> Unit) {
        check(seenKeys.add(key)) { "Duplicate key in OverflowColumn: $key" }
        entries += ItemEntry(key, content)
    }

    override fun items(
        count: Int,
        key: (index: Int) -> Any,
        content: @Composable (index: Int) -> Unit,
    ) {
        for (index in 0 until count) {
            item(key(index)) { content(index) }
        }
    }

    override fun overflow(height: Dp, content: @Composable (foldIndex: Int) -> Unit) {
        check(overflowContent == null) {
            "overflow { } may only be declared once per OverflowColumn"
        }
        overflowContent = OverflowComposer(height, content)
    }
}

private data class OverflowComposer(
    val height: Dp,
    val content: @Composable (foldIndex: Int) -> Unit,
)

/** Item slots are keyed by the caller-provided key. */
private data class ItemSlot(val key: Any)

/** The overflow has a single dedicated slot -> its remembered states survives foldIndex changes. */
private object OverflowSlot

/**
 * A content lambda may emit more than one root composable; the group is treated as one unit,
 * stacked vertically, and fits or overflows together.
 */
private class MeasuredGroup(val placeables: List<Placeable>) {
    val stackedHeight: Int = placeables.sumOf { it.height }
    val maxWidth: Int = placeables.maxOfOrNull { it.width } ?: 0
}

private fun MeasureScope.arrangeVertically(
    arrangement: Arrangement.Vertical,
    regionHeight: Int,
    groups: List<MeasuredGroup>,
): IntArray {
    val sizes = IntArray(groups.size) { groups[it].stackedHeight }
    val positions = IntArray(groups.size)
    with(arrangement) { arrange(regionHeight, sizes, positions) }
    return positions
}

private fun Placeable.PlacementScope.placeItems(
    groups: List<MeasuredGroup>,
    yPositions: IntArray,
    layoutWidth: Int,
    horizontalAlignment: Alignment.Horizontal,
    layoutDirection: LayoutDirection,
) {
    for (j in groups.indices) {
        var y = yPositions[j]
        for (p in groups[j].placeables) {
            val x = horizontalAlignment.align(p.width, layoutWidth, layoutDirection)
            p.place(x, y)
            y += p.height
        }
    }
}

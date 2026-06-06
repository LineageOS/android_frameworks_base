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

package com.android.systemui.headline.ui.composable

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel

@Composable
fun rememberExpandedHeadlineState(viewModel: HeadlineViewModel): ExpandedHeadlineState {
    val currentChips = viewModel.chips

    val state = remember(viewModel) { ExpandedHeadlineState(currentChips) }

    LaunchedEffect(currentChips) { state.update(currentChips) }

    // Prune idle and gone items
    LaunchedEffect(state) {
        snapshotFlow {
                state.items.any {
                    it.transitionState.isIdle &&
                        it.transitionState.targetState == HeadlineCompactChipState.Gone
                }
            }
            .collect {
                if (it) {
                    state.pruneChips()
                }
            }
    }

    return state
}

enum class HeadlineCompactChipState {
    Visible,
    Dot,
    Gone,
}

data class ExpandedHeadlineChip(
    val item: HeadlineItemViewModel,
    val transitionState: MutableTransitionState<HeadlineCompactChipState>,
)

class ExpandedHeadlineState(initialItems: List<HeadlineItemViewModel> = emptyList()) {
    val items: SnapshotStateList<ExpandedHeadlineChip> =
        initialItems
            .mapIndexed { index, chip ->
                val targetState =
                    if (index < MAX_CHIPS_VISIBLE) {
                        HeadlineCompactChipState.Visible
                    } else {
                        HeadlineCompactChipState.Dot
                    }
                val transitionState =
                    MutableTransitionState(HeadlineCompactChipState.Dot).apply {
                        this.targetState = targetState
                    }
                ExpandedHeadlineChip(chip, transitionState)
            }
            .toMutableStateList()

    fun update(newChips: List<HeadlineItemViewModel>) {
        val currentChips = items.toList()
        val updatedChips = mutableListOf<ExpandedHeadlineChip>()
        var activeCount = 0

        // Collect new chips that weren't in the old list
        newChips.forEach { chip ->
            if (currentChips.none { it.item.key == chip.key }) {
                val targetState =
                    if (activeCount < MAX_CHIPS_VISIBLE) {
                        HeadlineCompactChipState.Visible
                    } else {
                        HeadlineCompactChipState.Dot
                    }
                val transitionState =
                    MutableTransitionState(HeadlineCompactChipState.Dot).apply {
                        this.targetState = targetState
                    }
                updatedChips.add(ExpandedHeadlineChip(chip, transitionState))
                activeCount++
            }
        }

        // Iterate over old items to preserve their relative positions
        currentChips.forEach { oldChip ->
            val newChip = newChips.firstOrNull { it.key == oldChip.item.key }
            if (newChip != null) {
                // Chip is still active, update data and target state
                val targetState =
                    if (activeCount < 3) {
                        HeadlineCompactChipState.Visible
                    } else {
                        HeadlineCompactChipState.Dot
                    }
                oldChip.transitionState.targetState = targetState
                updatedChips.add(ExpandedHeadlineChip(newChip, oldChip.transitionState))
                activeCount++
            } else {
                // Chip was removed, change target state and keep in position
                oldChip.transitionState.targetState = HeadlineCompactChipState.Gone
                updatedChips.add(oldChip)
            }
        }

        items.clear()
        items.addAll(updatedChips)
    }

    fun pruneChips() {
        items.removeAll(
            items.filter {
                it.transitionState.isIdle &&
                    it.transitionState.targetState == HeadlineCompactChipState.Gone
            }
        )
    }
}

private const val MAX_CHIPS_VISIBLE = 3

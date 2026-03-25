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

package com.android.systemui.headline.ui.viewmodel

import android.widget.ImageView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateSet
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.util.fastAny
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineBriefItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel.Companion.GoneScene
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import javax.inject.Inject

class MutableHeadlineViewModelImpl @Inject constructor() : MutableHeadlineViewModel {
    override val state: HoistedSceneTransitionLayoutState =
        HoistedSceneTransitionLayoutState(
            initialScene = GoneScene,
            canChangeScene = { scene -> !keysToPrune.contains(scene.toHeadlineItemKey()) },
            onTransitionEnd = { pruneItems() },
            onSnap = { pruneItems() },
        )

    private val keysToPrune: SnapshotStateSet<HeadlineItemKey> = mutableStateSetOf()
    private val _chips: SnapshotStateList<HeadlineChipItemViewModel> = mutableStateListOf()
    private val _briefs: SnapshotStateList<HeadlineBriefItemViewModel> = mutableStateListOf()

    override val chips: List<HeadlineChipItemViewModel> = _chips
    override val briefs: List<HeadlineBriefItemViewModel> = _briefs

    override fun updateChips(chips: List<HeadlineChipItemViewModel>) {
        val newKeys = chips.map { it.key }.toSet()

        // Find the chips that are deleted but still composed
        val composedDeletedItems =
            _chips.filter { !newKeys.contains(it.key) && willItemSceneBeComposed(it.key) }

        _chips.apply {
            clear()

            // Add all new chips, which are sorted by priority
            addAll(chips)

            // Add the deleted chips while waiting for them to be pruned when safe to do so
            addAll(composedDeletedItems)
        }
        keysToPrune.addAll(composedDeletedItems.map { it.key })

        // Transition to the first new item, prioritizing briefs
        val targetScene = briefs.firstOrNull()?.key ?: chips.firstOrNull()?.key
        animateOrSnapTo(targetScene?.takeIf { !keysToPrune.contains(it) }?.toSceneKey())
    }

    override fun updateBriefs(briefs: List<HeadlineBriefItemViewModel>) {
        val newKeys = briefs.map { it.key }.toSet()

        // Find the briefs that are deleted but still composed
        val composedDeletedItems =
            _briefs.filter { !newKeys.contains(it.key) && willItemSceneBeComposed(it.key) }

        _briefs.apply {
            clear()

            // Add all new briefs, which are sorted by priority
            addAll(briefs)

            // Add the deleted briefs while waiting for them to be pruned when safe to do so
            addAll(composedDeletedItems)
        }
        keysToPrune.addAll(composedDeletedItems.map { it.key })

        // Transition to the first new item, prioritizing briefs
        val targetScene = briefs.firstOrNull()?.key ?: chips.firstOrNull()?.key
        animateOrSnapTo(targetScene?.takeIf { !keysToPrune.contains(it) }?.toSceneKey())
    }

    override fun onItemClicked(item: HeadlineItemViewModel) {
        when (val clickBehavior = item.clickBehavior) {
            is OngoingActivityChipModel.ClickBehavior.HideHeadsUpNotification -> {
                clickBehavior.onClick()
            }
            is OngoingActivityChipModel.ClickBehavior.ShowHeadsUpNotification -> {
                clickBehavior.onClick()
            }
            // TODO(b/489457110): Support expandables
            is OngoingActivityChipModel.ClickBehavior.ExpandAction,
            OngoingActivityChipModel.ClickBehavior.None -> {}
        }
    }

    override fun onDotClicked(item: HeadlineItemViewModel) {
        // Animate (or snap) to the item
        animateOrSnapTo(item.key.toSceneKey())
    }

    override fun iconView(key: String): ImageView? {
        // Unsupported for this implementation
        return null
    }

    override var uiBounds: Rect by mutableStateOf(Rect.Zero)

    private fun animateOrSnapTo(scene: SceneKey?) {
        val targetScene = scene ?: GoneScene

        val uiBoundState = state.uiBoundState
        if (uiBoundState != null) {
            uiBoundState.setTargetScene(targetScene)
        } else {
            state.snapTo(targetScene)
        }
    }

    private fun pruneItems() {
        // Clear items that are safe to remove
        val keysSafeToPrune = keysToPrune.filter { !willItemSceneBeComposed(it) }.toSet()

        _chips.removeAll { keysSafeToPrune.contains(it.key) }
        _briefs.removeAll { keysSafeToPrune.contains(it.key) }
        keysToPrune.removeAll(keysSafeToPrune)
    }

    private fun willItemSceneBeComposed(key: HeadlineItemKey): Boolean {
        val scene = key.toSceneKey()
        return scene == state.currentScene ||
            state.currentTransitions.fastAny { it.fromContent == scene || it.toContent == scene }
    }
}

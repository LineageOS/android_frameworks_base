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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.util.fastAny
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineBriefItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel.Companion.GoneScene
import com.android.systemui.headline.ui.viewmodel.toHeadlineItemKey

/**
 * Remembers a [HeadlineCarouselSceneState] for the given [HeadlineViewModel].
 *
 * This state holder manages the [HoistedSceneTransitionLayoutState] and keeps track of items that
 * have been deleted but are still being composed during transitions.
 *
 * @param viewModel The ViewModel providing the data for the Headline UI.
 * @param initialScene The initial scene to display. If null, it defaults to the first available
 *   item or the Gone scene.
 */
@Composable
fun rememberHeadlineCarouselSceneState(
    viewModel: HeadlineViewModel,
    initialScene: SceneKey? = null,
): HeadlineCarouselSceneState {
    val currentChips = viewModel.chips
    val currentBriefs = viewModel.briefs

    val state = remember(viewModel) { HeadlineCarouselSceneState(viewModel, initialScene) }

    // Using a launched effect here means that the state is updated one frame late.
    // This is necessary to avoid recompositions and launching transitions in composition.
    LaunchedEffect(currentChips, currentBriefs) {
        state.onItemsChanged(currentChips, currentBriefs)
    }

    return state
}

/**
 * Holds the STL state for Headline.
 *
 * It manages the [HoistedSceneTransitionLayoutState] and maintains deleted chips and briefs until
 * they are no longer composed.
 *
 * @param initialScene The initial scene to display.
 */
class HeadlineCarouselSceneState(viewModel: HeadlineViewModel, initialScene: SceneKey?) {
    /** The list of active [HeadlineChipItemViewModel]. */
    private var activeChips: List<HeadlineChipItemViewModel> by mutableStateOf(viewModel.chips)

    /** The list of active [HeadlineChipItemViewModel] previously composed. */
    private var activeBriefs: List<HeadlineBriefItemViewModel> by mutableStateOf(viewModel.briefs)

    /** The list of [HeadlineChipItemViewModel] that should be composed for animations purposes. */
    private val retainedChips: SnapshotStateList<HeadlineChipItemViewModel> = mutableStateListOf()

    /** The list of [HeadlineBriefItemViewModel] that should be composed for animations purposes. */
    private val retainedBriefs: SnapshotStateList<HeadlineBriefItemViewModel> = mutableStateListOf()

    /** The list of all chips scenes to be composed, including deleted and retained ones. */
    val allChipsScenes: List<HeadlineChipItemViewModel> by derivedStateOf {
        deriveAllScenes(activeChips, retainedChips)
    }

    /** The list of all briefs scenes to be composed, including deleted and retained ones. */
    val allBriefsScenes: List<HeadlineBriefItemViewModel> by derivedStateOf {
        deriveAllScenes(activeBriefs, retainedBriefs)
    }

    val state: HoistedSceneTransitionLayoutState =
        HoistedSceneTransitionLayoutState(
            initialScene = calculatePreferredScene(viewModel.briefs, viewModel.chips, initialScene),
            canChangeScene = ::canChangeScene,
            onTransitionEnd = { pruneItems() },
            onSnap = { pruneItems() },
        )

    /**
     * Updates the state when the available chips or briefs change.
     *
     * This function calculates which items were removed and should be retained for exit animations,
     * updates the active lists, and triggers a transition to the new preferred scene.
     *
     * @param newChips The new list of active chip view models.
     * @param newBriefs The new list of active brief view models.
     */
    fun onItemsChanged(
        newChips: List<HeadlineChipItemViewModel>,
        newBriefs: List<HeadlineBriefItemViewModel>,
    ) {
        if (newChips == activeChips && newBriefs == activeBriefs) {
            return
        }

        updateRetainedItems(retainedChips, activeChips, newChips) { it.key }
        updateRetainedItems(retainedBriefs, activeBriefs, newBriefs) { it.key }

        activeChips = newChips
        activeBriefs = newBriefs

        // Transition to the preferred scene from the new lists of items
        animateOrSnapTo(calculatePreferredScene(newBriefs, newChips))
    }

    /**
     * Animates or snaps to [scene].
     *
     * If [scene] is null, it falls back to [GoneScene]. It will snap if this state isn't bound to
     * STL yet.
     */
    fun animateOrSnapTo(scene: SceneKey?) {
        val targetScene = scene ?: GoneScene

        val uiBoundState = state.uiBoundState
        if (uiBoundState != null) {
            uiBoundState.setTargetScene(targetScene)
        } else {
            state.snapTo(targetScene)
        }
    }

    /**
     * Find all items that should be composed.
     *
     * This includes:
     * - the currently active items
     * - the retained items, i.e. the items animating out.
     */
    private fun <T : HeadlineItemViewModel> deriveAllScenes(
        active: List<T>,
        retained: List<T>,
    ): List<T> {
        // Dedupe items in case a retained item was readded before it could fully animate out.
        return (active + retained).distinctBy { it.key }
    }

    private fun <T : HeadlineItemViewModel> updateRetainedItems(
        retainedItems: SnapshotStateList<T>,
        previousItems: List<T>,
        newItems: List<T>,
        getKey: (T) -> HeadlineItemKey,
    ) {
        // Find the deleted items
        val newlyDeleted =
            previousItems.filter { item ->
                val key = getKey(item)
                newItems.none { getKey(it) == key } && willItemSceneBeComposed(key)
            }

        // Clear the previously deleted items if they are re-introduced or no longer composed
        retainedItems.removeAll { item ->
            val key = getKey(item)
            newItems.any { getKey(it) == key } || !willItemSceneBeComposed(key)
        }

        retainedItems.addAll(newlyDeleted)
    }

    private fun pruneItems() {
        retainedChips.removeAll { !willItemSceneBeComposed(it.key) }
        retainedBriefs.removeAll { !willItemSceneBeComposed(it.key) }
    }

    /** Returns true if the scene is currently or will be composed. */
    private fun willItemSceneBeComposed(key: HeadlineItemKey): Boolean {
        val scene = key.toSceneKey()
        return scene == state.currentScene ||
            state.currentTransitions.fastAny { it.fromContent == scene || it.toContent == scene }
    }

    /** Returns true if the scene is not marked as deleted and can be changed to. */
    private fun canChangeScene(scene: SceneKey): Boolean {
        val key = scene.toHeadlineItemKey()
        return retainedChips.none { it.key == key } && retainedBriefs.none { it.key == key }
    }

    private companion object {
        /**
         * Calculates the preferred scene to display.
         *
         * It prioritizes [initialScene] if non-null, then the first item in [briefs], then the
         * first item in [chips], and falls back to [GoneScene] if all are empty.
         */
        fun calculatePreferredScene(
            briefs: List<HeadlineBriefItemViewModel>,
            chips: List<HeadlineChipItemViewModel>,
            initialScene: SceneKey? = null,
        ): SceneKey =
            initialScene
                ?: briefs.firstOrNull()?.key?.toSceneKey()
                ?: chips.firstOrNull()?.key?.toSceneKey()
                ?: GoneScene
    }
}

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.util.fastAny
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.compose.animation.scene.SceneKey
import com.android.internal.annotations.VisibleForTesting
import com.android.systemui.headline.shared.HeadlineHunAnimation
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
        state.onItemsChanged(newChips = currentChips, newBriefs = currentBriefs)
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
    private var activeChips: List<HeadlineChipItemViewModel> = viewModel.chips
    private var activeBriefs: List<HeadlineBriefItemViewModel> = viewModel.briefs

    @VisibleForTesting
    var prevScene: SceneKey = GoneScene
        private set

    /** The list of all chips scenes to be composed, including deleted and retained ones. */
    var allChipsScenes: List<HeadlineChipItemViewModel> by mutableStateOf(viewModel.chips)
        private set

    /** The list of all briefs scenes to be composed, including deleted and retained ones. */
    var allBriefsScenes: List<HeadlineBriefItemViewModel> by mutableStateOf(viewModel.briefs)
        private set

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

        val oldKeys = buildSet {
            activeChips.forEach { add(it.key) }
            activeBriefs.forEach { add(it.key) }
        }
        val wereItemsAdded =
            newChips.any { it.key !in oldKeys } || newBriefs.any { it.key !in oldKeys }

        allChipsScenes = calculateNewCombinedList(allChipsScenes, newChips)
        allBriefsScenes = calculateNewCombinedList(allBriefsScenes, newBriefs)

        activeChips = newChips
        activeBriefs = newBriefs

        val initialScene = state.currentScene.takeIf { !wereItemsAdded }
        val newScene =
            calculatePreferredScene(
                briefs = newBriefs,
                chips = newChips,
                initialScene = initialScene,
            )
        if (HeadlineHunAnimation.isEnabled && newScene != state.currentScene) {
            val isCurrentSceneStillValid =
                newChips.any { it.key.toSceneKey() == state.currentScene } ||
                    newBriefs.any { it.key.toSceneKey() == state.currentScene } ||
                    state.currentScene == GoneScene
            prevScene =
                if (isCurrentSceneStillValid) {
                    state.currentScene
                } else {
                    GoneScene
                }
        }

        // Animate to the new preferred scene if items were added OR the current scene is removed,
        // otherwise stay on the current scene
        animateOrSnapTo(newScene)
    }

    /**
     * Find all items that should be composed.
     *
     * This includes:
     * - the currently active items
     * - the retained items, i.e. the items animating out.
     *
     * Retained items are maintained in their current position as they're animating out.
     */
    private fun <T : HeadlineItemViewModel> calculateNewCombinedList(
        previousFullList: List<T>,
        newActiveList: List<T>,
    ): List<T> {
        val activeKeys = newActiveList.map { it.key }.toSet()

        // Find items that were in the previous list but are now retained (deleted but still
        // animating)
        val retained = previousFullList.filter { item ->
            item.key !in activeKeys && willItemSceneBeComposed(item.key)
        }

        // Start with the new active items
        val result = newActiveList.toMutableList()

        // Insert retained items at their old positions
        for (item in retained) {
            val oldIndex = previousFullList.indexOf(item)
            val insertIndex = oldIndex.coerceAtMost(result.size)
            result.add(insertIndex, item)
        }

        return result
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

    private fun pruneItems() {
        allChipsScenes = allChipsScenes.filter { item ->
            item in activeChips || willItemSceneBeComposed(item.key)
        }
        allBriefsScenes = allBriefsScenes.filter { item ->
            item in activeBriefs || willItemSceneBeComposed(item.key)
        }
    }

    /** Returns true if the scene is currently or will be composed. */
    private fun willItemSceneBeComposed(key: HeadlineItemKey): Boolean {
        val scene = key.toSceneKey()
        return scene == state.currentScene ||
            state.currentTransitions.fastAny { it.fromContent == scene || it.toContent == scene }
    }

    /** Returns true if the scene is not marked as deleted and can be changed to. */
    private fun canChangeScene(scene: SceneKey): Boolean {
        return when (val key = scene.toHeadlineItemKey()) {
            is HeadlineItemKey.HeadlineChipItemKey -> {
                activeChips.any { it.key == key } || allChipsScenes.none { it.key == key }
            }
            is HeadlineItemKey.HeadlineBriefItemKey -> {
                activeBriefs.any { it.key == key } || allBriefsScenes.none { it.key == key }
            }
            HeadlineItemKey.None -> true
        }
    }

    private companion object {
        /**
         * Calculates the preferred scene to display.
         *
         * It prioritizes [initialScene] if it is [GoneScene] or still present in the lists, then
         * the first item in [briefs], then the first item in [chips], and falls back to [GoneScene]
         * if all are empty.
         */
        fun calculatePreferredScene(
            briefs: List<HeadlineBriefItemViewModel>,
            chips: List<HeadlineChipItemViewModel>,
            initialScene: SceneKey? = null,
        ): SceneKey {
            // The initial scene is valid if it is GoneScene or still present in the updated lists.
            val initialKey = initialScene?.toHeadlineItemKey()
            val isInitialValid =
                initialScene == GoneScene ||
                    (initialKey != null &&
                        (briefs.any { it.key == initialKey } || chips.any { it.key == initialKey }))

            return if (isInitialValid) {
                initialScene
            } else {
                briefs.firstOrNull()?.key?.toSceneKey()
                    ?: chips.firstOrNull()?.key?.toSceneKey()
                    ?: GoneScene
            }
        }
    }
}

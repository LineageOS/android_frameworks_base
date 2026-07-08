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

import android.annotation.SuppressLint
import android.platform.test.annotations.EnableFlags
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Text
import com.android.systemui.headline.shared.HeadlineHunAnimation
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey.HeadlineChipItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel.Companion.GoneScene
import com.android.systemui.headline.ui.viewmodel.MutableHeadlineViewModelImpl
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class HeadlineCarouselSceneStateTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun allChipsScenes_deduplicatesItems() {
        val viewModel = MutableHeadlineViewModelImpl()
        lateinit var underTest: HeadlineCarouselSceneState
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            underTest = rememberHeadlineCarouselSceneState(viewModel)
            Headline(viewModel, underTest)
        }

        // Add chip1
        viewModel.updateChips(listOf(CHIP_1))
        advanceFrameAndAwaitIdle()

        assertThat(underTest.allChipsScenes).containsExactly(CHIP_1)

        // Remove chip1. This triggers a transition to GoneScene and chip1 should be retained
        viewModel.updateChips(emptyList())
        advanceFrameAndAwaitIdle()

        assertThat(underTest.allChipsScenes).containsExactly(CHIP_1)

        // Add chip1 back while still transitioning
        viewModel.updateChips(listOf(CHIP_1))
        advanceFrameAndAwaitIdle()

        // It should be deduped
        assertThat(underTest.allChipsScenes).containsExactly(CHIP_1)
    }

    @Test
    fun allChipsScenes_doesNotRetainUnnecessaryChips() {
        val viewModel = MutableHeadlineViewModelImpl()
        lateinit var underTest: HeadlineCarouselSceneState
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            underTest = rememberHeadlineCarouselSceneState(viewModel)
            Headline(viewModel, underTest)
        }

        // Start with two chips
        viewModel.updateChips(listOf(CHIP_1, CHIP_2))
        advanceFrameAndAwaitIdle()
        assertThat(underTest.allChipsScenes).containsExactly(CHIP_1, CHIP_2).inOrder()

        // Remove the second chip, it is not the current scene and shouldn't be retained
        viewModel.updateChips(listOf(CHIP_1))
        advanceFrameAndAwaitIdle()

        assertThat(underTest.allChipsScenes).containsExactly(CHIP_1)
    }

    @Test
    fun allChipsScenes_maintainsRetainedOrder() {
        val viewModel = MutableHeadlineViewModelImpl()
        lateinit var underTest: HeadlineCarouselSceneState
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            underTest = rememberHeadlineCarouselSceneState(viewModel)
            Headline(viewModel, underTest)
        }

        // Start with chip1
        viewModel.updateChips(listOf(CHIP_1))
        advanceFrameAndAwaitIdle()

        // Swap for chip2, chip2 should be second and chip1 is retained in first position
        viewModel.updateChips(listOf(CHIP_2))
        advanceFrameAndAwaitIdle()

        assertThat(underTest.allChipsScenes).containsExactly(CHIP_1, CHIP_2).inOrder()

        // Complete the animation, only chip2 remains
        composeTestRule.mainClock.advanceTimeBy(1000L)
        assertThat(underTest.allChipsScenes).containsExactly(CHIP_2)
    }

    @Test
    fun allChipsScenes_maintainsMiddleRetainedOrder() {
        // Start with chip1, chip2, chip3
        val viewModel =
            MutableHeadlineViewModelImpl().apply { updateChips(listOf(CHIP_1, CHIP_2, CHIP_3)) }
        lateinit var underTest: HeadlineCarouselSceneState
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            underTest = rememberHeadlineCarouselSceneState(viewModel)
            Headline(viewModel, underTest)

            // Make chip2 the current scene
            LaunchedEffect(Unit) { underTest.animateOrSnapTo(CHIP_2.key.toSceneKey()) }
        }

        // Remove chip2, it should be retained in the middle
        viewModel.updateChips(listOf(CHIP_1, CHIP_3))
        advanceFrameAndAwaitIdle()

        assertThat(underTest.allChipsScenes).containsExactly(CHIP_1, CHIP_2, CHIP_3).inOrder()
    }

    @Test
    fun onStateChanged_contentUpdateOnly_doesNotChangeScene() {
        // Start with chip1, chip2, chip3
        val viewModel =
            MutableHeadlineViewModelImpl().apply { updateChips(listOf(CHIP_1, CHIP_2, CHIP_3)) }
        lateinit var underTest: HeadlineCarouselSceneState
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            underTest = rememberHeadlineCarouselSceneState(viewModel)
            Headline(viewModel, underTest)

            // Make chip2 the current scene
            LaunchedEffect(Unit) { underTest.animateOrSnapTo(CHIP_2.key.toSceneKey()) }
        }

        // We should be on chip2
        assertThat(underTest.state.currentScene).isEqualTo(CHIP_2.key.toSceneKey())

        // Update content of chip2 (keys remain same)
        val newChip2 =
            HeadlineChipItemViewModel(
                CHIP_2.key,
                listOf(HeadlineItemContent.TextBasedContent.TextItem(Text.Loaded("some text"))),
                emptyList(),
                Expandable.empty(),
            )

        viewModel.updateChips(listOf(CHIP_1, newChip2, CHIP_3))
        advanceFrameAndAwaitIdle()

        // We should STILL be on chip2, not reset to chip1
        assertThat(underTest.state.currentScene).isEqualTo(CHIP_2.key.toSceneKey())
    }

    @SuppressLint("VisibleForTests")
    @Test
    @EnableFlags(HeadlineHunAnimation.FLAG_NAME)
    fun onStateChanged_currentSceneRemoved_transitionsToPreferredScene() {
        // Start with chip1 and chip2
        val viewModel = MutableHeadlineViewModelImpl().apply { updateChips(listOf(CHIP_1, CHIP_2)) }
        lateinit var underTest: HeadlineCarouselSceneState
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            underTest = rememberHeadlineCarouselSceneState(viewModel)
            Headline(viewModel, underTest)

            // Make chip2 the current scene
            LaunchedEffect(Unit) { underTest.animateOrSnapTo(CHIP_2.key.toSceneKey()) }
        }

        // We should be on chip2
        assertThat(underTest.state.currentScene).isEqualTo(CHIP_2.key.toSceneKey())
        assertThat(underTest.prevScene).isEqualTo(GoneScene)

        // Remove chip2 (current scene)
        viewModel.updateChips(listOf(CHIP_1))
        advanceFrameAndAwaitIdle()

        // We should transition to chip1 (new preferred scene) because current scene was removed
        assertThat(underTest.state.currentScene).isEqualTo(CHIP_1.key.toSceneKey())
        assertThat(underTest.prevScene).isEqualTo(GoneScene)
    }

    @SuppressLint("VisibleForTests")
    @Test
    fun onStateChanged_newItemAtTop_movesToNewScene() {
        // Start with chip1
        val viewModel = MutableHeadlineViewModelImpl().apply { updateChips(listOf(CHIP_1)) }
        lateinit var underTest: HeadlineCarouselSceneState
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            underTest = rememberHeadlineCarouselSceneState(viewModel)
            Headline(viewModel, underTest)
        }

        // We should be on chip1
        assertThat(underTest.state.currentScene).isEqualTo(CHIP_1.key.toSceneKey())
        assertThat(underTest.prevScene).isEqualTo(GoneScene)

        // Add chip2 at the top (higher priority)
        viewModel.updateChips(listOf(CHIP_2, CHIP_1))
        advanceFrameAndAwaitIdle()

        // We should move to chip2 because it is newly added
        assertThat(underTest.state.currentScene).isEqualTo(CHIP_2.key.toSceneKey())
        assertThat(underTest.prevScene).isEqualTo(CHIP_1.key.toSceneKey())
    }

    private fun advanceFrameAndAwaitIdle() {
        composeTestRule.mainClock.advanceTimeByFrame()

        // Wait for LaunchedEffect in rememberHeadlineCarouselSceneState to run
        composeTestRule.waitForIdle()
    }

    @Test
    @EnableFlags(HeadlineHunAnimation.FLAG_NAME)
    fun onStateChanged_hunAppears_transitionsToGoneScene() {
        val viewModel =
            MutableHeadlineViewModelImpl().apply {
                updateChips(listOf(CHIP_1))
                updateHasVisibleHun(false)
            }
        lateinit var underTest: HeadlineCarouselSceneState
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            underTest = rememberHeadlineCarouselSceneState(viewModel)
            Headline(viewModel, underTest)
        }

        // Should be on chip1
        assertThat(underTest.state.currentScene).isEqualTo(CHIP_1.key.toSceneKey())

        // Show HUN
        viewModel.updateHasVisibleHun(true)
        advanceFrameAndAwaitIdle()

        // Should move to Gone because the HUN is showing
        assertThat(underTest.state.currentScene).isEqualTo(GoneScene)
    }

    @Test
    @EnableFlags(HeadlineHunAnimation.FLAG_NAME)
    fun onStateChanged_hunDisappears_transitionsToChipScene() {
        val viewModel =
            MutableHeadlineViewModelImpl().apply {
                updateChips(listOf(CHIP_1))
                updateHasVisibleHun(true)
            }
        lateinit var underTest: HeadlineCarouselSceneState
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            underTest = rememberHeadlineCarouselSceneState(viewModel)
            Headline(viewModel, underTest)
        }

        // Should be on Gone
        assertThat(underTest.state.currentScene).isEqualTo(GoneScene)

        // Show HUN
        viewModel.updateHasVisibleHun(false)
        advanceFrameAndAwaitIdle()

        // Should move to chip1 because the HUN is gone
        assertThat(underTest.state.currentScene).isEqualTo(CHIP_1.key.toSceneKey())
    }

    private companion object {
        val CHIP_1 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey("chip1"),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
        val CHIP_2 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey("chip2"),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
        val CHIP_3 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey("chip3"),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
    }
}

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

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey.HeadlineChipItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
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
        composeTestRule.mainClock.advanceTimeByFrame()

        assertThat(underTest.allChipsScenes).containsExactly(CHIP_1)

        // Remove chip1. This triggers a transition to GoneScene and chip1 should be retained
        viewModel.updateChips(emptyList())
        composeTestRule.mainClock.advanceTimeByFrame()

        assertThat(underTest.allChipsScenes).containsExactly(CHIP_1)

        // Add chip1 back while still transitioning
        viewModel.updateChips(listOf(CHIP_1))
        composeTestRule.mainClock.advanceTimeByFrame()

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
        composeTestRule.mainClock.advanceTimeByFrame()
        assertThat(underTest.allChipsScenes).containsExactly(CHIP_1, CHIP_2).inOrder()

        // Remove the second chip, it is not the current scene and shouldn't be retained
        viewModel.updateChips(listOf(CHIP_1))
        composeTestRule.mainClock.advanceTimeByFrame()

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
        composeTestRule.mainClock.advanceTimeByFrame()

        // Swap for chip2, chip2 should be second and chip1 is retained in first position
        viewModel.updateChips(listOf(CHIP_2))
        composeTestRule.mainClock.advanceTimeByFrame()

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
        composeTestRule.mainClock.advanceTimeByFrame()

        assertThat(underTest.allChipsScenes).containsExactly(CHIP_1, CHIP_2, CHIP_3).inOrder()
    }

    private companion object {
        val CHIP_1 =
            HeadlineChipItemViewModel(HeadlineChipItemKey("chip1"), emptyList(), emptyList())
        val CHIP_2 =
            HeadlineChipItemViewModel(HeadlineChipItemKey("chip2"), emptyList(), emptyList())
        val CHIP_3 =
            HeadlineChipItemViewModel(HeadlineChipItemKey("chip3"), emptyList(), emptyList())
    }
}

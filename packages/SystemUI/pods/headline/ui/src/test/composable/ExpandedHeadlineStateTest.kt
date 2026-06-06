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

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.Expandable
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey.HeadlineChipItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.headline.ui.viewmodel.MutableHeadlineViewModelImpl
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ExpandedHeadlineStateTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun update_addsNewItems() {
        val viewModel = MutableHeadlineViewModelImpl()
        lateinit var underTest: ExpandedHeadlineState
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            underTest = rememberExpandedHeadlineState(viewModel)
            ExpandedHeadline(viewModel, underTest)
        }

        viewModel.updateChips(listOf(CHIP_1))
        composeTestRule.mainClock.advanceTimeByFrame()

        assertThat(underTest.items).hasSize(1)
        assertThat(underTest.items[0].item).isEqualTo(CHIP_1)
        assertThat(underTest.items[0].transitionState.currentState)
            .isEqualTo(HeadlineCompactChipState.Dot)
        assertThat(underTest.items[0].transitionState.targetState)
            .isEqualTo(HeadlineCompactChipState.Visible)
    }

    @Test
    fun update_removesItems_marksAsAnimatingOut() {
        val viewModel = MutableHeadlineViewModelImpl()
        lateinit var underTest: ExpandedHeadlineState
        composeTestRule.mainClock.autoAdvance = false
        viewModel.updateChips(listOf(CHIP_1))

        composeTestRule.setContent {
            underTest = rememberExpandedHeadlineState(viewModel)
            ExpandedHeadline(viewModel, underTest)
        }

        viewModel.updateChips(emptyList())
        composeTestRule.mainClock.advanceTimeByFrame()

        assertThat(underTest.items).hasSize(1)
        assertThat(underTest.items[0].item).isEqualTo(CHIP_1)
        assertThat(underTest.items[0].transitionState.targetState)
            .isEqualTo(HeadlineCompactChipState.Gone)
    }

    @Test
    fun update_readdsItem_marksAsActive() {
        val viewModel = MutableHeadlineViewModelImpl()
        lateinit var underTest: ExpandedHeadlineState
        composeTestRule.mainClock.autoAdvance = false
        viewModel.updateChips(listOf(CHIP_1))

        composeTestRule.setContent {
            underTest = rememberExpandedHeadlineState(viewModel)
            ExpandedHeadline(viewModel, underTest)
        }

        // Remove
        viewModel.updateChips(emptyList())
        composeTestRule.mainClock.advanceTimeByFrame()
        assertThat(underTest.items[0].transitionState.targetState)
            .isEqualTo(HeadlineCompactChipState.Gone)

        // Re-add
        viewModel.updateChips(listOf(CHIP_1))
        composeTestRule.mainClock.advanceTimeByFrame()

        assertThat(underTest.items).hasSize(1)
        assertThat(underTest.items[0].item).isEqualTo(CHIP_1)
        assertThat(underTest.items[0].transitionState.targetState)
            .isEqualTo(HeadlineCompactChipState.Visible)
    }

    @Test
    fun targetState_calculation_limitTo3Visible() {
        val viewModel = MutableHeadlineViewModelImpl()
        lateinit var underTest: ExpandedHeadlineState
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            underTest = rememberExpandedHeadlineState(viewModel)
            ExpandedHeadline(viewModel, underTest)
        }

        viewModel.updateChips(listOf(CHIP_1, CHIP_2, CHIP_3, CHIP_4))
        composeTestRule.mainClock.advanceTimeByFrame()

        assertThat(underTest.items).hasSize(4)
        assertThat(underTest.items[0].transitionState.targetState)
            .isEqualTo(HeadlineCompactChipState.Visible)
        assertThat(underTest.items[1].transitionState.targetState)
            .isEqualTo(HeadlineCompactChipState.Visible)
        assertThat(underTest.items[2].transitionState.targetState)
            .isEqualTo(HeadlineCompactChipState.Visible)
        assertThat(underTest.items[3].transitionState.targetState)
            .isEqualTo(HeadlineCompactChipState.Dot)

        // Remove the first chip
        viewModel.updateChips(listOf(CHIP_2, CHIP_3, CHIP_4))
        composeTestRule.mainClock.advanceTimeByFrame()

        assertThat(underTest.items).hasSize(4)
        assertThat(underTest.items[0].transitionState.targetState)
            .isEqualTo(HeadlineCompactChipState.Gone)
        assertThat(underTest.items[1].transitionState.targetState)
            .isEqualTo(HeadlineCompactChipState.Visible)
        assertThat(underTest.items[2].transitionState.targetState)
            .isEqualTo(HeadlineCompactChipState.Visible)
        assertThat(underTest.items[3].transitionState.targetState)
            .isEqualTo(HeadlineCompactChipState.Visible)
    }

    @Test
    fun pruneItems_removesGoneChips() {
        val viewModel = MutableHeadlineViewModelImpl()
        lateinit var underTest: ExpandedHeadlineState
        composeTestRule.mainClock.autoAdvance = false
        viewModel.updateChips(listOf(CHIP_1))

        composeTestRule.setContent {
            underTest = rememberExpandedHeadlineState(viewModel)
            ExpandedHeadline(viewModel, underTest)
        }

        viewModel.updateChips(emptyList())
        composeTestRule.mainClock.advanceTimeByFrame()

        // Complete the animation
        composeTestRule.mainClock.advanceTimeBy(1000L)

        assertThat(underTest.items).isEmpty()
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
        val CHIP_4 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey("chip4"),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
    }
}

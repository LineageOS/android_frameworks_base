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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.Text
import com.android.systemui.compose.modifiers.resIdToTestTag
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.IconBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.TextBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey.HeadlineChipItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.headline.ui.viewmodel.MutableHeadlineViewModelImpl
import com.android.systemui.res.R
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class HeadlineTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun goneState_showsGoneSceneTag() {
        val viewModel = MutableHeadlineViewModelImpl()
        composeTestRule.setContent {
            val sceneState = rememberHeadlineCarouselSceneState(viewModel)
            Box(Modifier.height(HeadlineDefaults.HeadlineHeight)) {
                Headline(viewModel, sceneState)
            }
        }

        composeTestRule.waitForIdle()

        // In idle gone state, we should see the gone scene tag
        composeTestRule.onNodeWithTag(GoneTestTag).assertExists()
    }

    @Test
    fun activeChip_showsChipPillTag() {
        val viewModel = MutableHeadlineViewModelImpl()
        composeTestRule.setContent {
            val sceneState = rememberHeadlineCarouselSceneState(viewModel)
            Box(Modifier.height(HeadlineDefaults.HeadlineHeight)) {
                Headline(viewModel, sceneState)
            }
        }

        // Add a chip
        val chipKey = "my_test_chip"
        val chip =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
        viewModel.updateChips(listOf(chip))

        composeTestRule.waitForIdle()

        // The pill for this chip should be displayed
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey)).assertIsDisplayed()

        // The gone scene tag should NOT be displayed
        composeTestRule.onNodeWithTag(GoneTestTag).assertDoesNotExist()
    }

    @Test
    fun multipleChips_showsActiveChipPillTagOnly() {
        val viewModel = MutableHeadlineViewModelImpl()
        composeTestRule.setContent {
            val sceneState = rememberHeadlineCarouselSceneState(viewModel)
            Box(Modifier.height(HeadlineDefaults.HeadlineHeight)) {
                Headline(viewModel, sceneState)
            }
        }

        // Add two chips
        val chipKey1 = "chip1"
        val chipKey2 = "chip2"
        val chip1 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey1),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
        val chip2 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey2),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
        viewModel.updateChips(listOf(chip1, chip2)) // chip1 is first, so it should be active

        composeTestRule.waitForIdle()

        // Active chip should be displayed
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey1)).assertIsDisplayed()

        // Inactive chip should NOT be displayed
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey2)).assertDoesNotExist()
    }

    @Test
    fun expandedHeadline_showsAllChipPills() {
        val viewModel = MutableHeadlineViewModelImpl()
        composeTestRule.setContent { ExpandedHeadline(viewModel) }

        // Add two chips
        val chipKey1 = "chip1"
        val chipKey2 = "chip2"
        val chip1 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey1),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
        val chip2 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey2),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
        viewModel.updateChips(listOf(chip1, chip2))

        composeTestRule.waitForIdle()

        // In expanded headline, both should be displayed
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey1)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey2)).assertIsDisplayed()
    }

    @Test
    fun chipClickBehaviors_areInvoked() {
        val viewModel = MutableHeadlineViewModelImpl()
        composeTestRule.setContent {
            val sceneState = rememberHeadlineCarouselSceneState(viewModel)
            Box(Modifier.height(HeadlineDefaults.HeadlineHeight)) {
                Headline(viewModel, sceneState)
            }
        }

        var clicked = false
        var longClicked = false

        // Add a chip
        val chipKey = "my_test_chip"
        val chip =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey),
                emptyList(),
                emptyList(),
                Expandable.empty(),
                clickBehavior =
                    OngoingActivityChipModel.ClickBehavior.ExpandAction { clicked = true },
                longClickBehavior =
                    OngoingActivityChipModel.ClickBehavior.ExpandAction { longClicked = true },
            )
        viewModel.updateChips(listOf(chip))

        composeTestRule.waitForIdle()

        // On click
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey)).performClick()
        assertThat(clicked).isTrue()
        assertThat(longClicked).isFalse()

        // On long click
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey)).performTouchInput { longClick() }
        assertThat(longClicked).isTrue()
    }

    @Test
    fun onItemLongClicked_unsupportedBehavior_throwsError() {
        val viewModel = MutableHeadlineViewModelImpl()
        val chip =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey("chip"),
                emptyList(),
                emptyList(),
                Expandable.empty(),
                longClickBehavior =
                    OngoingActivityChipModel.ClickBehavior.ShowHeadsUpNotification {},
            )

        org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            viewModel.onItemLongClicked(chip)
        }

        val chip2 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey("chip2"),
                emptyList(),
                emptyList(),
                Expandable.empty(),
                longClickBehavior =
                    OngoingActivityChipModel.ClickBehavior.HideHeadsUpNotification {},
            )

        org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            viewModel.onItemLongClicked(chip2)
        }
    }

    @Test
    fun privacyChip_scrollToSecond_returnAfterTimeout() {
        lateinit var sceneState: HeadlineCarouselSceneState
        val viewModel = MutableHeadlineViewModelImpl()
        composeTestRule.setContent {
            sceneState = rememberHeadlineCarouselSceneState(viewModel)
            Box(Modifier.height(HeadlineDefaults.HeadlineHeight)) {
                Headline(viewModel, sceneState)
            }
        }

        // Add a privacy-sensitive chip
        val privacyChipKey = "privacy_chip"
        val privacyChip =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(privacyChipKey),
                emptyList(),
                emptyList(),
                Expandable.empty(),
                isImportantForPrivacy = true,
            )

        // Add a regular chip
        val basicChipKey = "test_chip"
        val basicChip =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(basicChipKey),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
        viewModel.updateChips(listOf(privacyChip, basicChip))

        composeTestRule.waitForIdle()

        // Verify privacy chip is shown
        composeTestRule.onNodeWithTag(resIdToTestTag(privacyChipKey)).assertIsDisplayed()

        // Scroll to next chip
        composeTestRule.runOnUiThread { sceneState.animateOrSnapTo(basicChip.key.toSceneKey()) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(resIdToTestTag(basicChipKey)).assertIsDisplayed()

        // Advance time 5 seconds
        composeTestRule.mainClock.advanceTimeBy(5000L)
        composeTestRule.waitForIdle()

        // Returns to privacy chip
        composeTestRule.onNodeWithTag(resIdToTestTag(privacyChipKey)).assertIsDisplayed()
    }

    @Test
    fun nonPrivacyChip_scrollToSecond_doesNotAutoscroll() {
        lateinit var sceneState: HeadlineCarouselSceneState
        val viewModel = MutableHeadlineViewModelImpl()
        composeTestRule.setContent {
            sceneState = rememberHeadlineCarouselSceneState(viewModel)
            Box(Modifier.height(HeadlineDefaults.HeadlineHeight)) {
                Headline(viewModel, sceneState)
            }
        }

        // Add two regular chips
        val firstChipKey = "first_chip"
        val firstChip =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(firstChipKey),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
        val secondChipKey = "second_chip"
        val secondChip =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(secondChipKey),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
        viewModel.updateChips(listOf(firstChip, secondChip))

        composeTestRule.waitForIdle()

        // Scroll to second chip
        composeTestRule.runOnUiThread { sceneState.animateOrSnapTo(secondChip.key.toSceneKey()) }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()

        assertThat(sceneState.state.currentScene).isEqualTo(secondChip.key.toSceneKey())

        // Advance time by 5 seconds
        composeTestRule.mainClock.advanceTimeBy(5000L)
        composeTestRule.waitForIdle()

        // Stays on second chip
        assertThat(sceneState.state.currentScene).isEqualTo(secondChip.key.toSceneKey())
    }

    @Test
    fun dotClick_navigatesToChip() {
        val viewModel = MutableHeadlineViewModelImpl()
        composeTestRule.setContent {
            val sceneState = rememberHeadlineCarouselSceneState(viewModel)
            Box(Modifier.height(HeadlineDefaults.HeadlineHeight)) {
                Headline(viewModel, sceneState)
            }
        }

        val chipKey1 = "chip1"
        val chipKey2 = "chip2"
        val chip1 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey1),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
        val chip2 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey2),
                emptyList(),
                emptyList(),
                Expandable.empty(),
            )
        viewModel.updateChips(listOf(chip1, chip2))

        composeTestRule.waitForIdle()

        // Initially chip1 is active and displayed, chip2 is not displayed
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey1)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey2)).assertDoesNotExist()

        // Click the next dot indicator (for chip2)
        val nextDotLabel = context.getString(R.string.headline_next_content_description)
        composeTestRule.onNodeWithContentDescription(nextDotLabel).performClick()

        composeTestRule.waitForIdle()

        // Now chip2 should be active and displayed
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey2)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey1)).assertDoesNotExist()
    }

    @Test
    fun chipPill_containsBothIconContentDescriptionAndText() {
        val viewModel = MutableHeadlineViewModelImpl()
        composeTestRule.setContent {
            val sceneState = rememberHeadlineCarouselSceneState(viewModel)
            Box(Modifier.height(HeadlineDefaults.HeadlineHeight)) {
                Headline(viewModel, sceneState)
            }
        }

        val chipKey = "chip_with_icon_and_text"
        val iconDescription = "Phone call active"
        val textContent = "05:00"

        val chip =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey),
                startContents =
                    listOf(
                        IconBasedContent.IconItem(
                            Icon.Resource(
                                resId = R.drawable.ic_call,
                                contentDescription = ContentDescription.Loaded(iconDescription),
                            )
                        )
                    ),
                endContents = listOf(TextBasedContent.TextItem(Text.Loaded(textContent))),
                expandable = Expandable.empty(),
            )
        viewModel.updateChips(listOf(chip))

        composeTestRule.waitForIdle()

        val pillNode = composeTestRule.onNodeWithTag(resIdToTestTag(chipKey))
        pillNode.assertIsDisplayed()
        pillNode.assertContentDescriptionContains(iconDescription)
        pillNode.assertTextContains(textContent)
    }

    private companion object {
        val GoneTestTag: String = resIdToTestTag("headline_gone")
    }
}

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

package com.android.systemui.integration.compose.headline

import android.content.applicationContext
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.Text
import com.android.systemui.compose.modifiers.resIdToTestTag
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.headline.ui.composable.headlineComposer
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.IconBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.TextBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey.HeadlineChipItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.kosmos.runTest
import com.android.systemui.res.R
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StatusBarRoot
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.fakeHeadlineItemsAdapter
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.headlineItemsAdapter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.LooperMode

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@EnableSceneContainer
@EnableFlags(StatusBarHeadline.FLAG_NAME)
@SystemUiIntegrationTest
class StatusBarHeadlineTest : IntegrationTestBase() {

    @Before
    fun setUp() {
        kosmos.applicationContext = composeTestRule.activity
        kosmos.headlineItemsAdapter = kosmos.fakeHeadlineItemsAdapter
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun swipeBetweenChips() = kosmos.runTest {
        val chipKey1 = "headline_chip_1"
        val chipKey2 = "headline_chip_2"
        val chip1 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey1),
                listOf(
                    IconBasedContent.IconItem(
                        icon = Icon.Resource(resId = R.drawable.ic_info, contentDescription = null)
                    )
                ),
                listOf(TextBasedContent.TextItem(Text.Loaded("chip 1"))),
                Expandable.empty(),
            )
        val chip2 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey2),
                listOf(
                    IconBasedContent.IconItem(
                        icon = Icon.Resource(resId = R.drawable.ic_cake, contentDescription = null)
                    )
                ),
                listOf(TextBasedContent.TextItem(Text.Loaded("chip 2"))),
                Expandable.empty(),
            )
        fakeHeadlineItemsAdapter.chips.value = listOf(chip1, chip2)

        composeTestRule.setContent {
            Box(Modifier.height(48.dp)) { StatusBarRoot(headlineComposer = headlineComposer) }
        }
        runCurrentAndIdle()

        // Initially chip 1 is displayed, chip 2 is not
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey1)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey2)).assertIsNotDisplayed()

        // Swipe left on chip 1 to switch to chip 2
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey1)).performTouchInput { swipeLeft() }
        runCurrentAndIdle()

        // Now chip 2 is displayed, chip 1 is not
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey2)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey1)).assertIsNotDisplayed()

        // Swipe right on chip 2 to switch back to chip 1
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey2)).performTouchInput { swipeRight() }
        runCurrentAndIdle()

        // Chip 1 is displayed again
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey1)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey2)).assertIsNotDisplayed()
    }
}

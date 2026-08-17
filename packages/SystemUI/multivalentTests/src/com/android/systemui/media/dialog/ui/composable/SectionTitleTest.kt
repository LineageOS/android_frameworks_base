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

package com.android.systemui.media.dialog.ui.composable

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.media.dialog.ui.model.MediaItem.SectionTitleMediaItem
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class SectionTitleTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun sectionTitle_rendersTitle() {
        val testTitleResId = R.string.media_output_group_title
        val testTitle = context.getString(testTitleResId)
        val item = SectionTitleMediaItem(titleResId = testTitleResId)

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) { SectionTitle(item = item) }
        }

        composeTestRule.onNodeWithText(testTitle).assertIsDisplayed()
    }

    @Test
    fun sectionTitle_expandable_rendersExpandIcon() {
        val testTitleResId = R.string.media_output_group_title
        val collapseDescription = context.getString(R.string.accessibility_collapse_group)
        val item =
            SectionTitleMediaItem(
                titleResId = testTitleResId,
                hasGroupExpandButton = true,
                isGroupCollapsed = false,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                SectionTitle(item = item, onExpandClick = {})
            }
        }

        composeTestRule.onNodeWithContentDescription(collapseDescription).assertIsDisplayed()
    }

    @Test
    fun sectionTitle_onExpandClick_triggersCallback() {
        val testTitleResId = R.string.media_output_group_title
        val expandDescription = context.getString(R.string.accessibility_expand_group)
        var clickTriggered = false
        val item =
            SectionTitleMediaItem(
                titleResId = testTitleResId,
                hasGroupExpandButton = true,
                isGroupCollapsed = true,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                SectionTitle(item = item, onExpandClick = { clickTriggered = true })
            }
        }
        composeTestRule.onNodeWithContentDescription(expandDescription).performClick()

        assertThat(clickTriggered).isTrue()
    }

    @Test
    fun sectionTitle_showTopSeparatorTrue_rendersSeparator() {
        val item =
            SectionTitleMediaItem(
                titleResId = R.string.media_output_group_title,
                hasTopSeparator = true,
            )
        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) { SectionTitle(item = item) }
        }

        composeTestRule.onNodeWithTag("TitleSectionSeparator").assertIsDisplayed()
    }

    @Test
    fun sectionTitle_showTopSeparatorFalse_doesNotRenderSeparator() {
        val item =
            SectionTitleMediaItem(
                titleResId = R.string.media_output_group_title,
                hasTopSeparator = false,
            )
        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) { SectionTitle(item = item) }
        }

        composeTestRule.onNodeWithTag("TitleSectionSeparator").assertDoesNotExist()
    }
}

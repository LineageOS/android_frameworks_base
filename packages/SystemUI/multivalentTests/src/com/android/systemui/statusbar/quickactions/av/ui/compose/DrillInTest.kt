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

package com.android.systemui.statusbar.quickactions.av.ui.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class DrillInTest : SysuiTestCase() {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun drillIn_titleAndSubtitle_doNotTruncate() {
        composeTestRule.setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                DrillIn(
                    drillInTitle = "Title",
                    subtitle = "Subtitle",
                    returnToMainPage = {},
                    modifier = Modifier.width(300.dp),
                ) {
                    // Content
                }
            }
        }

        // Verify Title has overflow Visible and no maxLines constraint
        val titleLayoutResults = mutableListOf<TextLayoutResult>()
        composeTestRule
            .onNodeWithTag("drill_in_title")
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(titleLayoutResults)

        val titleResult = titleLayoutResults[0]
        assertEquals(
            "Title should have visible overflow to prevent truncation",
            TextOverflow.Visible,
            titleResult.layoutInput.overflow,
        )
        assertEquals(
            "Title should not have a maxLines limit",
            Int.MAX_VALUE,
            titleResult.layoutInput.maxLines,
        )

        // Verify Subtitle has overflow Visible and no maxLines constraint
        val subtitleLayoutResults = mutableListOf<TextLayoutResult>()
        composeTestRule
            .onNodeWithTag("drill_in_subtitle")
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(subtitleLayoutResults)

        val subtitleResult = subtitleLayoutResults[0]
        assertEquals(
            "Subtitle should have visible overflow to prevent truncation",
            TextOverflow.Visible,
            subtitleResult.layoutInput.overflow,
        )
        assertEquals(
            "Subtitle should not have a maxLines limit",
            Int.MAX_VALUE,
            subtitleResult.layoutInput.maxLines,
        )
    }
}

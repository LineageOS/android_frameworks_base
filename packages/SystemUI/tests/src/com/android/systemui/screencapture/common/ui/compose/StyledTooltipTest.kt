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

package com.android.systemui.screencapture.common.ui.compose

import androidx.compose.material3.Text
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class StyledTooltipTest : SysuiTestCase() {

    @get:Rule val composeRule = createComposeRule()

    @Test
    fun hover_showsTooltip_after2Seconds() {
        composeRule.setContent { StyledTooltip(tooltipText = "My Tip") { Text(text = "Hover Me") } }
        composeRule.mainClock.autoAdvance = false

        composeRule.onNodeWithText("Hover Me").performMouseInput { enter(center) }
        composeRule.mainClock.advanceTimeBy(2500L)

        composeRule.onNodeWithText("My Tip").assertIsDisplayed()
    }

    @Test
    fun hover_doesNotShowTooltip_before2Seconds() {
        composeRule.setContent { StyledTooltip(tooltipText = "My Tip") { Text(text = "Hover Me") } }
        composeRule.mainClock.autoAdvance = false

        composeRule.onNodeWithText("Hover Me").performMouseInput { enter(center) }
        composeRule.mainClock.advanceTimeBy(1500L)

        composeRule.onNodeWithText("My Tip").assertDoesNotExist()
    }

    @Test
    fun mouseExit_hidesTooltip() {
        composeRule.setContent { StyledTooltip(tooltipText = "My Tip") { Text(text = "Hover Me") } }
        composeRule.mainClock.autoAdvance = false

        composeRule.onNodeWithText("Hover Me").performMouseInput { enter(center) }
        composeRule.mainClock.advanceTimeBy(2500L)

        composeRule.onNodeWithText("Hover Me").performMouseInput { exit(Offset(-1f, -1f)) }
        composeRule.mainClock.advanceTimeBy(1000L)

        composeRule.onNodeWithText("My Tip").assertDoesNotExist()
    }

    @Test
    fun blankText_doesNotShowTooltip() {
        composeRule.setContent { StyledTooltip(tooltipText = "   ") { Text(text = "Hover Me") } }
        composeRule.mainClock.autoAdvance = false

        composeRule.onNodeWithText("Hover Me").performMouseInput { enter(center) }
        composeRule.mainClock.advanceTimeBy(2500L)

        composeRule.onNodeWithText("   ").assertDoesNotExist()
    }
}

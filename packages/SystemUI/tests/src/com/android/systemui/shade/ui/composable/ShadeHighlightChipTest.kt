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

package com.android.systemui.shade.ui.composable

import android.testing.TestableLooper
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
class ShadeHighlightChipTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun enterKey_invokesOnClick() {
        var clicked = false
        composeTestRule.setContent {
            ShadeHighlightChip(onClick = { clicked = true }) {
                Box(modifier = Modifier.size(10.dp).testTag("child").focusable())
            }
        }

        composeTestRule.onNodeWithTag("child").requestFocus()
        composeTestRule.onNodeWithTag("child").assertIsFocused()
        composeTestRule.onNodeWithTag("child").performKeyInput { pressKey(Key.Enter) }
        assertThat(clicked).isTrue()
    }

    @Test
    fun numPadEnterKey_invokesOnClick() {
        var clicked = false
        composeTestRule.setContent {
            ShadeHighlightChip(onClick = { clicked = true }) {
                Box(modifier = Modifier.size(10.dp).testTag("child").focusable())
            }
        }

        composeTestRule.onNodeWithTag("child").requestFocus()
        composeTestRule.onNodeWithTag("child").assertIsFocused()
        composeTestRule.onNodeWithTag("child").performKeyInput { pressKey(Key.NumPadEnter) }
        assertThat(clicked).isTrue()
    }

    @Test
    fun spaceKey_doesNotInvokeOnClick() {
        var clicked = false
        composeTestRule.setContent {
            ShadeHighlightChip(onClick = { clicked = true }) {
                Box(modifier = Modifier.size(10.dp).testTag("child").focusable())
            }
        }

        composeTestRule.onNodeWithTag("child").requestFocus()
        composeTestRule.onNodeWithTag("child").assertIsFocused()
        composeTestRule.onNodeWithTag("child").performKeyInput { pressKey(Key.Spacebar) }
        assertThat(clicked).isFalse()
    }
}

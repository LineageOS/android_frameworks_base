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

import android.graphics.drawable.ColorDrawable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.media.dialog.ui.model.QuickAccessShelfButton
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaOutputQuickAccessShelfTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    private val testColor = 0xFF00FF00.toInt()
    private val testColorScheme =
        MediaOutputColorScheme(
            primary = Color(testColor),
            onPrimary = Color.White,
            secondary = Color.Blue,
            secondaryContainer = Color.LightGray,
            surfaceContainer = Color.Gray,
            surfaceContainerHigh = Color.DarkGray,
            onSurface = Color.Black,
            onSurfaceVariant = Color.Gray,
            outline = Color.Black,
            outlineVariant = Color.LightGray,
        )

    @Test
    fun mediaOutputQuickAccessShelf_emptyList_nothingRendered() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalMediaOutputColorScheme provides testColorScheme) {
                MediaOutputQuickAccessShelf(buttons = emptyList())
            }
        }

        // Verify that the root compose node has no children (nothing was rendered)
        val rootNode = composeTestRule.onRoot().fetchSemanticsNode()
        assertThat(rootNode.children).isEmpty()
    }

    @Test
    fun mediaOutputQuickAccessShelf_buttonWithoutIcon_rendered() {
        var clicked = false
        val button =
            QuickAccessShelfButton(title = "Button 1", icon = null, isActivated = false) {
                clicked = true
            }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalMediaOutputColorScheme provides testColorScheme) {
                MediaOutputQuickAccessShelf(buttons = listOf(button))
            }
        }

        // Verify button is rendered with correct text
        composeTestRule.onNode(hasText("Button 1")).assertIsDisplayed()

        // Test click
        composeTestRule.onNode(hasText("Button 1")).performClick()
        assertThat(clicked).isTrue()
    }

    @Test
    fun mediaOutputQuickAccessShelf_buttonWithIcon_rendered() {
        var clicked = false
        val button =
            QuickAccessShelfButton(
                title = "Button 2",
                icon = ColorDrawable(android.graphics.Color.RED),
                isActivated = true,
            ) {
                clicked = true
            }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalMediaOutputColorScheme provides testColorScheme) {
                MediaOutputQuickAccessShelf(buttons = listOf(button))
            }
        }

        // Verify button is rendered with correct text
        composeTestRule.onNode(hasText("Button 2")).assertIsDisplayed()

        // Test click
        composeTestRule.onNode(hasText("Button 2")).performClick()
        assertThat(clicked).isTrue()
    }


}

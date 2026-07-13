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
import com.android.systemui.media.dialog.ui.model.QuickAccessAction
import com.android.systemui.media.dialog.ui.model.QuickAccessShelfButton
import com.android.systemui.res.R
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
                MediaOutputQuickAccessShelf(buttons = emptyList(), onButtonClick = {})
            }
        }

        // Verify that the root compose node has no children (nothing was rendered)
        val rootNode = composeTestRule.onRoot().fetchSemanticsNode()
        assertThat(rootNode.children).isEmpty()
    }

    @Test
    fun mediaOutputQuickAccessShelf_connectDeviceButton_rendered() {
        var clickedAction: QuickAccessAction? = null
        val titleRes = R.string.media_output_dialog_button_connect_device
        val expectedText = context.getString(titleRes)
        val button =
            QuickAccessShelfButton(
                action = QuickAccessAction.CONNECT_DEVICE,
                titleRes = titleRes,
                iconRes = R.drawable.ic_add,
                isActivated = false,
            )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalMediaOutputColorScheme provides testColorScheme) {
                MediaOutputQuickAccessShelf(
                    buttons = listOf(button),
                    onButtonClick = { clickedAction = it },
                )
            }
        }

        // Verify button is rendered with correct text
        composeTestRule.onNode(hasText(expectedText)).assertIsDisplayed()

        // Test click
        composeTestRule.onNode(hasText(expectedText)).performClick()
        assertThat(clickedAction).isEqualTo(QuickAccessAction.CONNECT_DEVICE)
    }

    @Test
    fun mediaOutputQuickAccessShelf_audioSharingButton_rendered() {
        var clickedAction: QuickAccessAction? = null
        val titleRes = R.string.media_output_dialog_button_share_audio
        val expectedText = context.getString(titleRes)
        val button =
            QuickAccessShelfButton(
                action = QuickAccessAction.AUDIO_SHARING,
                titleRes = titleRes,
                iconRes = R.drawable.ic_add,
                isActivated = true,
            )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalMediaOutputColorScheme provides testColorScheme) {
                MediaOutputQuickAccessShelf(
                    buttons = listOf(button),
                    onButtonClick = { clickedAction = it },
                )
            }
        }

        // Verify button is rendered with correct text
        composeTestRule.onNode(hasText(expectedText)).assertIsDisplayed()

        // Test click
        composeTestRule.onNode(hasText(expectedText)).performClick()
        assertThat(clickedAction).isEqualTo(QuickAccessAction.AUDIO_SHARING)
    }
}

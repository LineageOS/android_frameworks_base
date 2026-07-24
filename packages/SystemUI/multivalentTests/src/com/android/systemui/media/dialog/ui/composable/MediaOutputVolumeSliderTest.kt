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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaOutputVolumeSliderTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun mediaOutputVolumeSlider_rendersSlider() {
        val accessibilityLabel =
            context.getString(R.string.media_output_dialog_accessibility_seekbar)

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaOutputVolumeSlider(volume = 5, maxVolume = 10, onVolumeChange = {})
            }
        }

        composeTestRule.onNodeWithContentDescription(accessibilityLabel).assertIsDisplayed()
    }

    @Test
    fun mediaOutputVolumeSlider_dragSlider_invokesCallback() {
        val accessibilityLabel =
            context.getString(R.string.media_output_dialog_accessibility_seekbar)
        var volumeChangedValue: Int? = null

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaOutputVolumeSlider(
                    volume = 5,
                    maxVolume = 10,
                    onVolumeChange = { volumeChangedValue = it },
                )
            }
        }
        // Change progress to 8f (out of 10f maxVolume)
        composeTestRule.onNodeWithContentDescription(accessibilityLabel).performSemanticsAction(
            SemanticsActions.SetProgress
        ) {
            it(8f)
        }

        assertThat(volumeChangedValue).isEqualTo(8)
    }

    @Test
    fun mediaOutputVolumeSlider_disabledState_assertIsNotEnabled() {
        val accessibilityLabel =
            context.getString(R.string.media_output_dialog_accessibility_seekbar)

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaOutputVolumeSlider(
                    volume = 5,
                    maxVolume = 10,
                    onVolumeChange = {},
                    enabled = false,
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(accessibilityLabel).assertIsNotEnabled()
    }

    @Test
    fun mediaOutputVolumeSlider_rendersWithDeviceIcon() {
        val accessibilityLabel =
            context.getString(R.string.media_output_dialog_accessibility_seekbar)
        val testDrawable = ColorDrawable(Color.Red.toArgb())

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaOutputVolumeSlider(
                    volume = 5,
                    maxVolume = 10,
                    onVolumeChange = {},
                    deviceIcon = testDrawable,
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(accessibilityLabel).assertIsDisplayed()
    }

    @Test
    fun mediaOutputVolumeSlider_zeroVolume_rendersMutedSlider() {
        val accessibilityLabel =
            context.getString(R.string.media_output_dialog_accessibility_seekbar)

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaOutputVolumeSlider(volume = 0, maxVolume = 10, onVolumeChange = {})
            }
        }

        composeTestRule.onNodeWithContentDescription(accessibilityLabel).assertIsDisplayed()
    }

    @Test
    fun mediaOutputVolumeSlider_zeroMaxVolume_rendersWithoutCrash() {
        val accessibilityLabel =
            context.getString(R.string.media_output_dialog_accessibility_seekbar)

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaOutputVolumeSlider(volume = 0, maxVolume = 0, onVolumeChange = {})
            }
        }

        composeTestRule.onNodeWithContentDescription(accessibilityLabel).assertIsDisplayed()
    }

    @Test
    fun mediaOutputVolumeSlider_zeroVolume_inputDevice_rendersWithoutCrash() {
        val accessibilityLabel =
            context.getString(R.string.media_output_dialog_accessibility_seekbar)

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaOutputVolumeSlider(
                    volume = 0,
                    maxVolume = 10,
                    onVolumeChange = {},
                    isInputDevice = true,
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(accessibilityLabel).assertIsDisplayed()
    }
}

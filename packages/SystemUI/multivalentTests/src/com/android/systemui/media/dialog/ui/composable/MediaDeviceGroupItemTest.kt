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
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.media.dialog.ui.model.MediaItem
import com.android.systemui.res.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaDeviceGroupItemTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun mediaDeviceGroupItem_withTitle_rendersTitleAndSlider() {
        val groupItem =
            MediaItem.DeviceGroupMediaItem(
                title = "My Group Session",
                currentVolume = 7,
                maxVolume = 10,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceGroupItem(groupItem = groupItem)
            }
        }

        composeTestRule.onNodeWithText("My Group Session").assertIsDisplayed()

        val seekbarLabel = context.getString(R.string.media_output_dialog_accessibility_seekbar)
        composeTestRule.onNodeWithContentDescription(seekbarLabel).assertIsDisplayed()
    }

    @Test
    fun mediaDeviceGroupItem_nullTitle_rendersFallbackTitleAndSlider() {
        val groupItem =
            MediaItem.DeviceGroupMediaItem(title = null, currentVolume = 3, maxVolume = 10)

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceGroupItem(groupItem = groupItem)
            }
        }

        val defaultGroupLabel = context.getString(R.string.media_output_dialog_group)
        composeTestRule.onNodeWithText(defaultGroupLabel).assertIsDisplayed()

        val seekbarLabel = context.getString(R.string.media_output_dialog_accessibility_seekbar)
        composeTestRule.onNodeWithContentDescription(seekbarLabel).assertIsDisplayed()
    }
}

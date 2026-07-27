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
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.theme.PlatformTheme
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.asIcon
import com.android.systemui.media.dialog.ui.model.UiMediaMetadata
import com.android.systemui.res.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaMetadataSectionTest : SysuiTestCase() {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun mediaMetadataSection_rendersTitleAndSubtitle() {
        val metadata =
            UiMediaMetadata(
                title = "Test Song Title",
                subtitle = "Test Artist Name",
                albumArt = null,
                appIcon = null,
                isStopped = false,
            )

        composeRule.setContent {
            PlatformTheme {
                MediaOutputTheme(seedColors = emptyList()) {
                    MediaMetadataSection(metadata = metadata)
                }
            }
        }

        composeRule.onNodeWithText("Test Song Title").assertIsDisplayed()
        composeRule.onNodeWithText("Test Artist Name").assertIsDisplayed()
    }

    @Test
    fun mediaMetadataSection_nullTitle_rendersDefaultTitle() {
        val metadata =
            UiMediaMetadata(
                title = null,
                subtitle = "Test Artist Name",
                albumArt = null,
                appIcon = null,
                isStopped = false,
            )

        composeRule.setContent {
            PlatformTheme {
                MediaOutputTheme(seedColors = emptyList()) {
                    MediaMetadataSection(metadata = metadata)
                }
            }
        }

        val defaultTitle = mContext.getString(R.string.controls_media_title)
        composeRule.onNodeWithText(defaultTitle).assertIsDisplayed()
        composeRule.onNodeWithText("Test Artist Name").assertIsDisplayed()
    }

    @Test
    fun mediaMetadataSection_nullSubtitle_doesNotRenderSubtitle() {
        val metadata =
            UiMediaMetadata(
                title = "Test Song Title",
                subtitle = null,
                albumArt = null,
                appIcon = null,
                isStopped = false,
            )

        composeRule.setContent {
            PlatformTheme {
                MediaOutputTheme(seedColors = emptyList()) {
                    MediaMetadataSection(metadata = metadata)
                }
            }
        }

        composeRule.onNodeWithText("Test Song Title").assertIsDisplayed()
        // The subtitle should not be rendered, so we assert that the previous test's subtitle is
        // not there
        composeRule.onNodeWithText("Test Artist Name").assertDoesNotExist()
    }

    @Test
    fun mediaMetadataSection_albumArtPresent_rendersWithoutCrash() {
        val drawable = mContext.getDrawable(android.R.drawable.ic_media_play)!!
        val testIcon = drawable.asIcon()
        val metadata =
            UiMediaMetadata(
                title = "Test Song Title",
                subtitle = "Test Artist Name",
                albumArt = testIcon,
                appIcon = null,
                isStopped = false,
            )

        composeRule.setContent {
            PlatformTheme {
                MediaOutputTheme(seedColors = emptyList()) {
                    MediaMetadataSection(metadata = metadata)
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Test Song Title").assertIsDisplayed()
        composeRule.onNodeWithText("Test Artist Name").assertIsDisplayed()
    }

    @Test
    fun mediaMetadataSection_appIconPresent_rendersWithoutCrash() {
        val drawable = mContext.getDrawable(android.R.drawable.ic_media_play)!!
        val testIcon = drawable.asIcon()
        val metadata =
            UiMediaMetadata(
                title = "Test Song Title",
                subtitle = "Test Artist Name",
                albumArt = null,
                appIcon = testIcon,
                isStopped = false,
            )

        composeRule.setContent {
            PlatformTheme {
                MediaOutputTheme(seedColors = emptyList()) {
                    MediaMetadataSection(metadata = metadata)
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Test Song Title").assertIsDisplayed()
        composeRule.onNodeWithText("Test Artist Name").assertIsDisplayed()
    }
}

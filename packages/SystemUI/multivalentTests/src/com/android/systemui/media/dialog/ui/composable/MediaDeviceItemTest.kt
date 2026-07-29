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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.media.dialog.ui.model.ConnectionState
import com.android.systemui.media.dialog.ui.model.GroupButtonState
import com.android.systemui.media.dialog.ui.model.MediaItem
import com.android.systemui.media.dialog.ui.model.OngoingSessionState
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaDeviceItemTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    private val testIcon = ColorDrawable(Color.Red.toArgb())

    @Test
    fun mediaDeviceItem_disconnectedState_rendersTitleAndSubtitle() {
        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Test Device",
                subtitle = "Disconnected",
                icon = testIcon,
                connectionState = ConnectionState.DISCONNECTED,
                groupButtonState = GroupButtonState.NONE,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceItem(deviceItem = deviceItem, onOngoingSessionClick = {})
            }
        }

        composeTestRule.onNodeWithText("Test Device").assertIsDisplayed()
        composeTestRule.onNodeWithText("Disconnected").assertIsDisplayed()
    }

    @Test
    fun mediaDeviceItem_connectedFixedVolume_rendersTitleNoSlider() {
        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Test Device Connected",
                subtitle = "Connected fixed volume",
                icon = testIcon,
                connectionState = ConnectionState.CONNECTED,
                isVolumeControlAllowed = false,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceItem(deviceItem = deviceItem, onOngoingSessionClick = {})
            }
        }

        composeTestRule.onNodeWithText("Test Device Connected").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connected fixed volume").assertIsDisplayed()
        // Seekbar should not exist
        val seekbarLabel = context.getString(R.string.media_output_dialog_accessibility_seekbar)
        composeTestRule.onNodeWithContentDescription(seekbarLabel).assertDoesNotExist()
    }

    @Test
    fun mediaDeviceItem_connectedWithVolumeControl_rendersSlider() {
        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Active Device",
                subtitle = "Connected with volume",
                icon = testIcon,
                connectionState = ConnectionState.CONNECTED,
                isVolumeControlAllowed = true,
                currentVolume = 5,
                maxVolume = 10,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceItem(deviceItem = deviceItem, onOngoingSessionClick = {})
            }
        }

        composeTestRule.onNodeWithText("Active Device").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connected with volume").assertIsDisplayed()
        // Seekbar should be displayed
        val seekbarLabel = context.getString(R.string.media_output_dialog_accessibility_seekbar)
        composeTestRule.onNodeWithContentDescription(seekbarLabel).assertIsDisplayed()
    }

    @Test
    fun mediaDeviceItem_connectingState_rendersLoadingIndicator() {
        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Connecting Device",
                subtitle = "Connecting...",
                icon = testIcon,
                connectionState = ConnectionState.CONNECTING,
                groupButtonState = GroupButtonState.NONE,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceItem(deviceItem = deviceItem, onOngoingSessionClick = {})
            }
        }

        composeTestRule.onNodeWithText("Connecting Device").assertIsDisplayed()
        composeTestRule.onNodeWithTag("MediaDeviceItemLoadingIndicator").assertIsDisplayed()
        val addButtonLabel =
            context.getString(
                R.string.accessibility_add_device_to_group_with_name,
                "Connecting Device",
            )
        composeTestRule.onNodeWithContentDescription(addButtonLabel).assertDoesNotExist()
        composeTestRule.onNodeWithTag("MediaDeviceItemDivider").assertDoesNotExist()
    }

    @Test
    fun mediaDeviceItem_disconnectedGroupableAdd_rendersAddButtonAndDivider() {
        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Groupable Device",
                icon = testIcon,
                connectionState = ConnectionState.DISCONNECTED,
                groupButtonState = GroupButtonState.ADD,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceItem(deviceItem = deviceItem, onOngoingSessionClick = {})
            }
        }

        val addButtonLabel =
            context.getString(
                R.string.accessibility_add_device_to_group_with_name,
                "Groupable Device",
            )
        composeTestRule.onNodeWithContentDescription(addButtonLabel).assertIsDisplayed()
        composeTestRule.onNodeWithTag("MediaDeviceItemDivider").assertIsDisplayed()
    }

    @Test
    fun mediaDeviceItem_disconnectedGroupableRemove_rendersRemoveButtonAndDivider() {
        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Groupable Device",
                icon = testIcon,
                connectionState = ConnectionState.DISCONNECTED,
                groupButtonState = GroupButtonState.REMOVE,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceItem(deviceItem = deviceItem, onOngoingSessionClick = {})
            }
        }

        val removeButtonLabel =
            context.getString(
                R.string.accessibility_remove_device_from_group_with_name,
                "Groupable Device",
            )
        composeTestRule.onNodeWithContentDescription(removeButtonLabel).assertIsDisplayed()
        composeTestRule.onNodeWithTag("MediaDeviceItemDivider").assertIsDisplayed()
    }

    @Test
    fun mediaDeviceItem_connectedGroupableAdd_rendersAddButton() {
        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Connected Groupable Device",
                icon = testIcon,
                connectionState = ConnectionState.CONNECTED,
                isVolumeControlAllowed = false, // Render as fixed volume to keep simple layout
                groupButtonState = GroupButtonState.ADD,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceItem(deviceItem = deviceItem, onOngoingSessionClick = {})
            }
        }

        val addButtonLabel =
            context.getString(
                R.string.accessibility_add_device_to_group_with_name,
                "Connected Groupable Device",
            )
        composeTestRule.onNodeWithContentDescription(addButtonLabel).assertIsDisplayed()
        composeTestRule.onNodeWithTag("MediaDeviceItemDivider").assertDoesNotExist()
    }

    @Test
    fun mediaDeviceItem_withStatusIcon_rendersStatusIcon() {
        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Failed Device",
                subtitle = "Connection failed",
                icon = testIcon,
                statusIconResId = R.drawable.media_output_status_failed,
                connectionState = ConnectionState.DISCONNECTED,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceItem(deviceItem = deviceItem, onOngoingSessionClick = {})
            }
        }

        composeTestRule.onNodeWithText("Failed Device").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connection failed").assertIsDisplayed()
        composeTestRule.onNodeWithTag("MediaDeviceItemStatusIcon").assertIsDisplayed()
        composeTestRule.onNodeWithTag("MediaDeviceItemDivider").assertDoesNotExist()
    }

    @Test
    fun mediaDeviceItem_ongoingSessionHost_rendersOngoingSessionButtonAndDivider() {
        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Host Device",
                icon = testIcon,
                connectionState = ConnectionState.DISCONNECTED,
                ongoingSessionState = OngoingSessionState.HOST,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceItem(deviceItem = deviceItem, onOngoingSessionClick = {})
            }
        }

        val buttonLabel = context.getString(R.string.accessibility_open_application)
        composeTestRule.onNodeWithContentDescription(buttonLabel).assertIsDisplayed()
        composeTestRule.onNodeWithTag("MediaDeviceItemDivider").assertIsDisplayed()
    }

    @Test
    fun mediaDeviceItem_ongoingSessionMember_rendersOngoingSessionButtonAndDivider() {
        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Member Device",
                icon = testIcon,
                connectionState = ConnectionState.DISCONNECTED,
                ongoingSessionState = OngoingSessionState.MEMBER,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceItem(deviceItem = deviceItem, onOngoingSessionClick = {})
            }
        }

        val buttonLabel = context.getString(R.string.accessibility_open_application)
        composeTestRule.onNodeWithContentDescription(buttonLabel).assertIsDisplayed()
        composeTestRule.onNodeWithTag("MediaDeviceItemDivider").assertIsDisplayed()
    }

    @Test
    fun mediaDeviceItem_ongoingSessionButtonClick_triggersCallback() {
        var clickedItem: MediaItem.DeviceMediaItem? = null
        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Host Device",
                icon = testIcon,
                connectionState = ConnectionState.DISCONNECTED,
                ongoingSessionState = OngoingSessionState.HOST,
            )

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                MediaDeviceItem(
                    deviceItem = deviceItem,
                    onOngoingSessionClick = { clickedItem = it },
                )
            }
        }

        val buttonLabel = context.getString(R.string.accessibility_open_application)
        composeTestRule.onNodeWithContentDescription(buttonLabel).performClick()

        assertThat(clickedItem).isEqualTo(deviceItem)
    }
}

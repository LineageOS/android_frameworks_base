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

package com.android.systemui.media.dialog.ui.viewmodel

import android.media.RouteListingPreference.Item.SELECTION_BEHAVIOR_TRANSFER
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.media.dialog.data.model.MediaDeviceModel
import com.android.systemui.media.dialog.ui.model.MediaItem
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaOutputItemListProxyTest : SysuiTestCase() {

    private val proxy = MediaOutputItemListProxy()

    @Test
    fun isEmpty_initiallyTrue() {
        assertThat(proxy.isEmpty()).isTrue()
    }

    @Test
    fun updateMediaDevices_initialPopulation_populatesCaches() {
        val device1 = createDevice(id = "id_1", isSelected = true)
        val device2 = createDevice(id = "id_2", isSuggestedDevice = true)
        val device3 = createDevice(id = "id_3")

        proxy.updateMediaDevices(
            listOf(device1, device2, device3),
            currentConnectedDevice = null,
            needToHandleMutingExpectedDevice = false,
        )

        assertThat(proxy.isEmpty()).isFalse()

        val categorized = proxy.getCategorizedDevices()
        assertThat(categorized.selectedDevices).containsExactly(device1)
        assertThat(categorized.suggestedDevices).containsExactly(device2)
        assertThat(categorized.otherDevices).containsExactly(device3)
    }

    @Test
    fun updateMediaDevices_preservesOrderingOfExistingDevices() {
        val device1 = createDevice(id = "id_1", isSelected = true)
        val device2 = createDevice(id = "id_2", isSuggestedDevice = true)
        val device3 = createDevice(id = "id_3")
        val device4 = createDevice(id = "id_4")

        // Initial categorization
        proxy.updateMediaDevices(
            listOf(device1, device2, device3),
            currentConnectedDevice = null,
            needToHandleMutingExpectedDevice = false,
        )

        // Now update with updated versions of devices + a new device (device 4)
        val updatedDevice1 = device1.copy(name = "Updated Device 1")
        val updatedDevice2 = device2.copy(name = "Updated Device 2")
        val updatedDevice3 = device3.copy(name = "Updated Device 3")
        val updatedDevice4 = device4.copy(name = "Updated Device 4")

        // Let's pass them in a different order: 4, 3, 2, 1, and rearrangement is NOT allowed
        proxy.updateMediaDevices(
            listOf(updatedDevice4, updatedDevice3, updatedDevice2, updatedDevice1),
            currentConnectedDevice = null,
            needToHandleMutingExpectedDevice = false,
        )

        val categorized = proxy.getCategorizedDevices()

        // Ordering is preserved based on initial categorization:
        // selected: [device 1]
        // suggested: [device 2]
        // other: [device 3, new device 4] (new devices appended at the end of otherDevices)
        assertThat(categorized.selectedDevices).containsExactly(updatedDevice1).inOrder()
        assertThat(categorized.suggestedDevices).containsExactly(updatedDevice2).inOrder()
        assertThat(categorized.otherDevices)
            .containsExactly(updatedDevice3, updatedDevice4)
            .inOrder()
    }

    @Test
    fun updateMediaDevices_removesOfflineDevices() {
        val device1 = createDevice(id = "id_1", isSelected = true)
        val device2 = createDevice(id = "id_2", isSuggestedDevice = true)
        val device3 = createDevice(id = "id_3")

        proxy.updateMediaDevices(
            listOf(device1, device2, device3),
            currentConnectedDevice = null,
            needToHandleMutingExpectedDevice = false,
        )

        // Update without device2 (it went offline)
        proxy.updateMediaDevices(
            listOf(device1, device3),
            currentConnectedDevice = null,
            needToHandleMutingExpectedDevice = false,
        )

        val categorized = proxy.getCategorizedDevices()
        assertThat(categorized.selectedDevices).containsExactly(device1)
        assertThat(categorized.suggestedDevices).isEmpty()
        assertThat(categorized.otherDevices).containsExactly(device3)
    }

    @Test
    fun clear_clearsAllCaches() {
        val device1 = createDevice(id = "id_1")
        proxy.updateMediaDevices(
            listOf(device1),
            currentConnectedDevice = null,
            needToHandleMutingExpectedDevice = false,
        )
        assertThat(proxy.isEmpty()).isFalse()

        proxy.clear()
        assertThat(proxy.isEmpty()).isTrue()
        val categorized = proxy.getCategorizedDevices()
        assertThat(categorized.selectedDevices).isEmpty()
        assertThat(categorized.suggestedDevices).isEmpty()
        assertThat(categorized.otherDevices).isEmpty()
    }

    @Test
    fun updateMediaDevices_limitsSuggestedDevices() {
        val device1 = createDevice(id = "id_1", isSuggestedDevice = true)
        val device2 = createDevice(id = "id_2", isSuggestedDevice = true)
        val device3 =
            createDevice(id = "id_3", isSuggestedDevice = true) // Overflow suggested device

        proxy.updateMediaDevices(
            listOf(device1, device2, device3),
            currentConnectedDevice = null,
            needToHandleMutingExpectedDevice = false,
        )

        val categorized = proxy.getCategorizedDevices()
        assertThat(categorized.suggestedDevices).containsExactly(device1, device2).inOrder()
        assertThat(categorized.otherDevices).containsExactly(device3)
    }

    @Test
    fun updateMediaDevices_withMutingExpectedDevice_showsMutingAsSelected() {
        val device1 = createDevice(id = "id_1", isMutingExpectedDevice = true)
        val device2 = createDevice(id = "id_2")

        proxy.updateMediaDevices(
            listOf(device1, device2),
            currentConnectedDevice = null,
            needToHandleMutingExpectedDevice = true,
        )

        val categorized = proxy.getCategorizedDevices()
        assertThat(categorized.selectedDevices).containsExactly(device1)
        assertThat(categorized.otherDevices).containsExactly(device2)
    }

    private fun createDevice(
        id: String,
        name: String = "Device $id",
        isSelected: Boolean = false,
        isSuggestedDevice: Boolean = false,
        isMutingExpectedDevice: Boolean = false,
    ): MediaDeviceModel {
        return MediaDeviceModel(
            id = id,
            name = name,
            icon = null,
            isSelected = isSelected,
            isSuggestedDevice = isSuggestedDevice,
            isMutingExpectedDevice = isMutingExpectedDevice,
            selectionBehavior = SELECTION_BEHAVIOR_TRANSFER,
        )
    }

    @Test
    fun createOutputMediaItemList_insertsSectionTitlesCorrectly() {
        val device1 = createDevice(id = "id_1", isSelected = true)
        val device2 = createDevice(id = "id_2", isSuggestedDevice = true)
        val device3 = createDevice(id = "id_3")

        proxy.updateMediaDevices(
            listOf(device1, device2, device3),
            currentConnectedDevice = null,
            needToHandleMutingExpectedDevice = false,
        )

        val mediaItems = proxy.createOutputMediaItemList { model ->
            MediaItem.DeviceMediaItem(id = model.id, title = model.name)
        }

        assertThat(mediaItems).hasSize(5)

        assertThat(mediaItems[0]).isInstanceOf(MediaItem.DeviceMediaItem::class.java)
        assertThat((mediaItems[0] as MediaItem.DeviceMediaItem).id).isEqualTo("id_1")

        assertThat(mediaItems[1]).isInstanceOf(MediaItem.SectionTitleMediaItem::class.java)
        assertThat((mediaItems[1] as MediaItem.SectionTitleMediaItem).titleResId)
            .isEqualTo(R.string.media_output_group_title_suggested)

        assertThat(mediaItems[2]).isInstanceOf(MediaItem.DeviceMediaItem::class.java)
        assertThat((mediaItems[2] as MediaItem.DeviceMediaItem).id).isEqualTo("id_2")

        assertThat(mediaItems[3]).isInstanceOf(MediaItem.SectionTitleMediaItem::class.java)
        assertThat((mediaItems[3] as MediaItem.SectionTitleMediaItem).titleResId)
            .isEqualTo(R.string.media_output_group_title_speakers_and_displays)

        assertThat(mediaItems[4]).isInstanceOf(MediaItem.DeviceMediaItem::class.java)
        assertThat((mediaItems[4] as MediaItem.DeviceMediaItem).id).isEqualTo("id_3")
    }
}

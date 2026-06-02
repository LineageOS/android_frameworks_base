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

import com.android.internal.annotations.GuardedBy
import com.android.systemui.media.dialog.data.model.MediaDeviceModel
import com.android.systemui.media.dialog.ui.model.MediaItem
import com.android.systemui.res.R

/**
 * A proxy holding the list of Output Switcher's output media devices. It caches the list of
 * selected, suggested, and other devices to maintain stable device ordering and categorization
 * after the initial discovery window.
 */
class MediaOutputItemListProxy {
    private val lock = Any()
    @GuardedBy("lock") private val selectedDevices: MutableList<MediaDeviceModel> = mutableListOf()
    @GuardedBy("lock") private val suggestedDevices: MutableList<MediaDeviceModel> = mutableListOf()
    @GuardedBy("lock") private val otherDevices: MutableList<MediaDeviceModel> = mutableListOf()

    /** Returns whether the proxy has cached lists. */
    fun isEmpty(): Boolean =
        synchronized(lock) {
            selectedDevices.isEmpty() && suggestedDevices.isEmpty() && otherDevices.isEmpty()
        }

    /** Clears the cached lists. */
    fun clear() =
        synchronized(lock) {
            selectedDevices.clear()
            suggestedDevices.clear()
            otherDevices.clear()
        }

    /** Removes devices that are muting expected from the cached lists. */
    fun removeMutingExpectedDevices() =
        synchronized(lock) {
            selectedDevices.removeIf { it.isMutingExpectedDevice }
            suggestedDevices.removeIf { it.isMutingExpectedDevice }
            otherDevices.removeIf { it.isMutingExpectedDevice }
        }

    /** Returns the currently cached/categorized devices. */
    fun getCategorizedDevices(): CategorizedDevices =
        synchronized(lock) {
            return CategorizedDevices(
                selectedDevices = selectedDevices.toList(),
                suggestedDevices = suggestedDevices.toList(),
                otherDevices = otherDevices.toList(),
            )
        }

    /**
     * Updates the stable cached lists based on the incoming [devices].
     *
     * It preserves the original ordering of existing devices while updating their status, and
     * appends new devices to the end of the other device category.
     */
    fun updateMediaDevices(
        devices: List<MediaDeviceModel>,
        currentConnectedDevice: MediaDeviceModel?,
        needToHandleMutingExpectedDevice: Boolean,
    ) =
        synchronized(lock) {
            val selectedOrConnectedMediaDeviceIds =
                devices.filter { it.isSelected }.map { it.id }.toMutableSet()
            currentConnectedDevice?.let { selectedOrConnectedMediaDeviceIds.add(it.id) }

            val newSelectedDevices = mutableListOf<MediaDeviceModel>()
            val newSuggestedDevices = mutableListOf<MediaDeviceModel>()
            val newOtherDevices = mutableListOf<MediaDeviceModel>()
            val deviceIdToModelMap: MutableMap<String, MediaDeviceModel> = HashMap()

            buildMediaItemsLocked(
                devices,
                selectedOrConnectedMediaDeviceIds,
                needToHandleMutingExpectedDevice,
                newSelectedDevices,
                newSuggestedDevices,
                newOtherDevices,
                deviceIdToModelMap,
            )

            val updatedSelectedDevices = mutableListOf<MediaDeviceModel>()
            val updatedSuggestedDevices = mutableListOf<MediaDeviceModel>()
            val updatedOtherDevices = mutableListOf<MediaDeviceModel>()

            if (isEmpty()) {
                updatedSelectedDevices.addAll(newSelectedDevices)
                updatedSuggestedDevices.addAll(newSuggestedDevices)
                updatedOtherDevices.addAll(newOtherDevices)
            } else {
                val updatedDeviceIds: MutableSet<String> = HashSet()
                updateMediaItemsLocked(
                    selectedDevices,
                    updatedSelectedDevices,
                    deviceIdToModelMap,
                    updatedDeviceIds,
                )
                updateMediaItemsLocked(
                    suggestedDevices,
                    updatedSuggestedDevices,
                    deviceIdToModelMap,
                    updatedDeviceIds,
                )
                updateMediaItemsLocked(
                    otherDevices,
                    updatedOtherDevices,
                    deviceIdToModelMap,
                    updatedDeviceIds,
                )

                val remainingDevices = mutableListOf<MediaDeviceModel>()
                remainingDevices.addAll(
                    getRemainingMediaItemsLocked(newSelectedDevices, updatedDeviceIds)
                )
                remainingDevices.addAll(
                    getRemainingMediaItemsLocked(newSuggestedDevices, updatedDeviceIds)
                )
                remainingDevices.addAll(
                    getRemainingMediaItemsLocked(newOtherDevices, updatedDeviceIds)
                )
                updatedOtherDevices.addAll(remainingDevices)
            }

            selectedDevices.clear()
            selectedDevices.addAll(updatedSelectedDevices)
            suggestedDevices.clear()
            suggestedDevices.addAll(updatedSuggestedDevices)
            otherDevices.clear()
            otherDevices.addAll(updatedOtherDevices)
        }

    @GuardedBy("lock")
    private fun buildMediaItemsLocked(
        devices: List<MediaDeviceModel>,
        selectedOrConnectedMediaDeviceIds: MutableSet<String>,
        needToHandleMutingExpectedDevice: Boolean,
        selectedDevices: MutableList<MediaDeviceModel>,
        suggestedDevices: MutableList<MediaDeviceModel>,
        otherDevices: MutableList<MediaDeviceModel>,
        deviceIdToModelMap: MutableMap<String, MediaDeviceModel>,
    ) {
        for (device in devices) {
            val deviceId = device.id
            if (needToHandleMutingExpectedDevice && device.isMutingExpectedDevice) {
                selectedDevices.add(0, device)
            } else if (
                !needToHandleMutingExpectedDevice &&
                    selectedOrConnectedMediaDeviceIds.contains(device.id)
            ) {
                selectedDevices.add(device)
            } else if (device.isSuggestedDevice && suggestedDevices.size < MAX_SUGGESTED_COUNT) {
                suggestedDevices.add(device)
            } else {
                otherDevices.add(device)
            }
            deviceIdToModelMap[deviceId] = device
        }
    }

    @GuardedBy("lock")
    private fun updateMediaItemsLocked(
        existingDevices: MutableList<MediaDeviceModel>,
        updatedDevices: MutableList<MediaDeviceModel>,
        deviceIdToModelMap: MutableMap<String, MediaDeviceModel>,
        updatedDeviceIds: MutableSet<String>,
    ) {
        val existingDeviceIds = getDeviceIdsLocked(existingDevices)
        for (deviceId in existingDeviceIds) {
            deviceIdToModelMap[deviceId]?.let {
                updatedDevices.add(it)
                updatedDeviceIds.add(deviceId)
            }
        }
    }

    @GuardedBy("lock")
    private fun getRemainingMediaItemsLocked(
        devices: List<MediaDeviceModel>,
        deviceIds: Set<String>,
    ): List<MediaDeviceModel> {
        return devices.filter { it.id !in deviceIds }
    }

    @GuardedBy("lock")
    private fun getDeviceIdsLocked(devices: List<MediaDeviceModel>): List<String> {
        return devices.map { it.id }
    }

    companion object {
        private const val MAX_SUGGESTED_COUNT = 2
    }

    /**
     * Creates the final flat list of MediaItems by combining the selected, suggested, and other
     * devices, inserting section titles in between.
     */
    fun createOutputMediaItemList(
        mapToDeviceMediaItem: (MediaDeviceModel) -> MediaItem.DeviceMediaItem
    ): List<MediaItem> {
        val mediaItems = mutableListOf<MediaItem>()

        if (selectedDevices.isNotEmpty()) {
            mediaItems.addAll(selectedDevices.map(mapToDeviceMediaItem))
        }

        if (suggestedDevices.isNotEmpty()) {
            mediaItems.add(
                MediaItem.SectionTitleMediaItem(
                    titleResId = R.string.media_output_group_title_suggested
                )
            )
            mediaItems.addAll(suggestedDevices.map(mapToDeviceMediaItem))
        }

        if (otherDevices.isNotEmpty()) {
            mediaItems.add(
                MediaItem.SectionTitleMediaItem(
                    titleResId = R.string.media_output_group_title_speakers_and_displays
                )
            )
            mediaItems.addAll(otherDevices.map(mapToDeviceMediaItem))
        }

        return mediaItems
    }
}

/** Categorized lists of media devices. */
data class CategorizedDevices(
    val selectedDevices: List<MediaDeviceModel>,
    val suggestedDevices: List<MediaDeviceModel>,
    val otherDevices: List<MediaDeviceModel>,
)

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

package com.android.systemui.media.dialog.data.model

import android.graphics.drawable.Drawable
import android.media.MediaRoute2Info
import android.media.NearbyDevice
import com.android.settingslib.media.LocalMediaManager
import com.android.settingslib.media.MediaDevice

/** Immutable model representing a media device with its full state. */
data class MediaDeviceModel(
    val id: String,
    val name: String,
    val icon: Drawable? = null,
    /** Additional descriptive text from the device. */
    val subtitle: String? = null,

    /** The raw device type from MediaDevice. */
    @MediaDevice.MediaDeviceType val deviceType: Int = MediaDevice.MediaDeviceType.TYPE_UNKNOWN,
    /** Whether this is an input device. */
    val isInputDevice: Boolean = false,
    /** Whether this is a remote device (e.g. cast device). */
    val isRemote: Boolean = false,
    /** Whether the system is currently muting audio while waiting for this device to connect. */
    val isMutingExpectedDevice: Boolean = false,

    /** Whether the device is currently connected. */
    val isConnected: Boolean = false,
    /** Whether this device is currently selected for media routing. */
    val isSelected: Boolean,
    /** Whether media output can be moved to this device. */
    val isTransferable: Boolean = false,
    /** Whether the device can be added to the current routing session (Grouping). */
    val isSelectable: Boolean = false,
    /** Whether this device can be deselected from the current routing session. */
    val isDeselectable: Boolean = false,
    /** The current connection state of the device. */
    @LocalMediaManager.MediaDeviceState
    val state: Int = LocalMediaManager.MediaDeviceState.STATE_DISCONNECTED,

    /** How this device behaves when selected See [MediaDevice.getSelectionBehavior] */
    @MediaDevice.SelectionBehavior
    val selectionBehavior: Int = MediaDevice.SelectionBehavior.SELECTION_BEHAVIOR_NONE,
    /**
     * Whether this device is part of an ongoing session. Derived from
     * [android.media.RouteListingPreference.Item#FLAG_ONGOING_SESSION].
     */
    val hasOngoingSession: Boolean = false,
    /**
     * Whether this device is the primary controller for an ongoing shared session. This is based on
     * [android.media.RouteListingPreference.Item.FLAG_ONGOING_SESSION_MANAGED].
     */
    val isHostForOngoingSession: Boolean = false,

    /** Proximity information. */
    @NearbyDevice.RangeZone val rangeZone: Int = NearbyDevice.RANGE_UNKNOWN,
    /** Whether the system suggests this device based on proximity or usage. */
    val isSuggestedDevice: Boolean = false,
    /**
     * Source of the [isSuggestedDevice] value. UNSPECIFIED when [isSuggestedDevice] is false. See
     * [MediaDevice.SuggestionProvider] for value definitions.
     */
    @MediaDevice.SuggestionProvider
    val suggestionProvider: Int = MediaDevice.SUGGESTION_PROVIDER_UNSPECIFIED,

    /** Current volume of this specific device. */
    val currentVolume: Int = 0,
    /** Maximum volume of this specific device. */
    val maxVolume: Int = 0,
)

/** Extension to map a raw [MediaDevice] to its immutable [MediaDeviceModel]. */
fun MediaDevice.toModel(): MediaDeviceModel =
    MediaDeviceModel(
        id = id,
        name = name,
        icon = icon,
        // TODO: b/522130568 - Return a UI-agnostic enum here, map it to a resource ID in the
        // ViewModel,
        //  and resolve to a string in the Compose layer to follow best practices.
        subtitle = if (hasSubtext()) subtextString else null,
        deviceType = deviceType,
        isInputDevice = isInputDevice,
        isRemote =
            features.contains(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK) ||
                features.contains(MediaRoute2Info.FEATURE_REMOTE_AUDIO_PLAYBACK) ||
                features.contains(MediaRoute2Info.FEATURE_REMOTE_VIDEO_PLAYBACK) ||
                features.contains(MediaRoute2Info.FEATURE_REMOTE_GROUP_PLAYBACK),
        isMutingExpectedDevice = isMutingExpectedDevice,
        isConnected = isConnected,
        isSelected = isSelected,
        isTransferable = isTransferable,
        isSelectable = isSelectable,
        isDeselectable = isDeselectable,
        state = state,
        selectionBehavior = selectionBehavior,
        hasOngoingSession = hasOngoingSession(),
        isHostForOngoingSession = isHostForOngoingSession,
        rangeZone = rangeZone,
        isSuggestedDevice = isSuggestedDevice,
        suggestionProvider = suggestionProvider,
        currentVolume = currentVolume,
        maxVolume = maxVolume,
    )

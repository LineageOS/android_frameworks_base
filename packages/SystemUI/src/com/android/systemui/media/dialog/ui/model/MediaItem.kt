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

package com.android.systemui.media.dialog.ui.model

import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes

/**
 * MediaItem represents an item in OutputSwitcher list (could be a MediaDevice, a device group, or a
 * section title.).
 */
sealed class MediaItem {

    /** Represents a media device. */
    data class DeviceMediaItem(
        /** Unique identifier of the device. */
        val id: String,
        /** Text of the title. */
        val title: String,
        /** Optional subtitle to be put below the title. */
        val subtitle: String? = null,
        /** Optional drawable to show as an icon representing this item. */
        val icon: Drawable? = null,
        /** The connection state of the device. */
        val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
        /** The group button state of the device. */
        val groupButtonState: GroupButtonState = GroupButtonState.NONE,
        /** Whether this item is an input device (rather than an output device). */
        val isInputDevice: Boolean = false,
        /** Whether this output device is expected to be muted during a transition. */
        val isMutingExpectedDevice: Boolean = false,

        // Route Listing Preference (RLP) properties
        /** The status icon resource ID to represent device status. */
        @get:DrawableRes val statusIconResId: Int? = null,
        /** The action to trigger when the item row is clicked. */
        val clickAction: DeviceClickAction = DeviceClickAction.None,
        /** Whether the device is disabled (e.g. grayed out in UI). */
        val isDisabled: Boolean = false,

        /** The ongoing session state of this device. */
        val ongoingSessionState: OngoingSessionState = OngoingSessionState.NONE,

        // Volume
        /** Current volume level of the device. */
        val currentVolume: Int = 0,
        /** Maximum volume level of the device. */
        val maxVolume: Int = 0,
        /** Whether volume control is allowed for this device. */
        val isVolumeControlAllowed: Boolean = false,
    ) : MediaItem()

    /**
     * Represents the coalesced active device group master row (visible only when collapsed).
     * Provides a single master volume slider to control all grouped devices together.
     */
    data class DeviceGroupMediaItem(
        /**
         * The dynamic name of the group (for example, "Kitchen + Living Room"), or null to use the
         * View's default fallback.
         */
        val title: String?,
        /** Current master volume progress of the active group session. */
        val currentVolume: Int,
        /** Maximum volume limit of the active group session. */
        val maxVolume: Int,
    ) : MediaItem()

    /** Represents the section title in the Output Switcher list. */
    data class SectionTitleMediaItem(
        /** The string resource ID for the title of this section header. */
        val titleResId: Int,
        /** Whether a group divider has a button that expands group device list */
        val hasGroupExpandButton: Boolean = false,
        /** Whether the group is currently collapsed. */
        val isGroupCollapsed: Boolean = false,
        /** Whether a group divider has a border at the top */
        val hasTopSeparator: Boolean = false,
    ) : MediaItem()
}

/** Represents the possible click actions for a media device row. */
sealed class DeviceClickAction {
    /** The row is disabled or has no click action. */
    object None : DeviceClickAction()

    /** Standard transfer of audio playback to this device. */
    object Transfer : DeviceClickAction()

    /** Opens the app-specific routing activity for this device. */
    data class GoToApp(val routeId: String) : DeviceClickAction()

    /** Cancels the mute await connection. */
    object CancelMuteAwait : DeviceClickAction()
}

/** Represents the connection state of a media device. */
enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
}

/** Represents the group management button state of a media device row. */
enum class GroupButtonState {
    /** The device is currently selected and can be removed from the active group playback. */
    REMOVE,

    /** The device is not currently selected but is selectable to be added to the active group. */
    ADD,

    /** Group management is not applicable or not allowed for this device. */
    NONE,
}

/** Represents the ongoing session state of a media device. */
enum class OngoingSessionState {
    /** This device is hosting an ongoing session. */
    HOST,

    /** This device is a member (but not host) of an ongoing session. */
    MEMBER,

    /** No ongoing session on this device. */
    NONE,
}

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
        /** The membership state of the device in the active group. */
        val selectionAndGroupMemberState: SelectionAndGroupMemberState =
            SelectionAndGroupMemberState.UNSELECTED_FIXED,
        /** Whether or not the item is currently connected. */
        val isConnected: Boolean = false,
        /** Whether this item is an input device (rather than an output device). */
        val isInputDevice: Boolean = false,
        /** Whether this output device is expected to be muted during a transition. */
        val isMutingExpectedDevice: Boolean = false,

        // TODO: b/522589810 - Re-add ongoing session properties using an Enum
        //  to accurately represent the UI state. It should be the UI side of
        //  HasOngoingSession and isHostOngoingSession etc.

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

/** Represents the selection and group membership state of an item in the device list. */
enum class SelectionAndGroupMemberState {
    /** The device is the single selected active device, and grouping is not active. */
    SELECTED_NONE,
    /** The device is selected as a member of the group and can be removed. */
    SELECTED_REMOVABLE,
    /** The device is selected as a member of the group but cannot be removed. */
    SELECTED_FIXED,
    /**
     * The device is not selected and not groupable (single device playback or grouping
     * unavailable).
     */
    UNSELECTED_FIXED,
    /** The device is not in the group but can be added. */
    UNSELECTED_ADDABLE,
}

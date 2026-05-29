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

import android.content.ComponentName
import android.media.MediaRoute2ProviderService
import android.media.RoutingSessionInfo
import com.android.settingslib.media.MissingPermissionsInfo

/** Models the current state of media routing, including available devices and session info. */
data class MediaRouterState(
    /**
     * A collection of all discoverable media devices (e.g., phone speakers, Bluetooth headphones,
     * Cast devices) available for routing.
     */
    val deviceList: List<MediaDeviceModel>,
    /**
     * The device that is currently active and playing media, or null if no device is connected or
     * selected.
     */
    val currentConnectedDevice: MediaDeviceModel?,
    /**
     * The human-readable name of the active routing session, often the app name or the device group
     * name.
     */
    val sessionName: CharSequence?,
    /** The current volume level of the active routing session. */
    val sessionVolume: Int,
    /** The maximum possible volume level for the current session. */
    val sessionVolumeMax: Int,
    /**
     * Determines how the session can be released or stopped (e.g., system-controlled vs.
     * app-controlled).
     */
    @RoutingSessionInfo.ReleaseType val sessionReleaseType: Int,
    /** Indicates whether the current session supports volume adjustment. */
    val isVolumeControlEnabled: Boolean,
    /**
     * When true, indicates that the app has provided a specific preferred order for displaying
     * devices (via [RouteListingPreference]), which should be respected over the system's default
     * sorting (e.g., proximity or history).
     */
    val preferRouteListingOrdering: Boolean,
    /**
     * The component name of an associated app or setting that can be launched for advanced device
     * configuration or pairing.
     */
    val linkedItemComponentName: ComponentName?,
    /**
     * Details about any missing system permissions (like BLUETOOTH_CONNECT) that are preventing
     * certain devices from being discovered or controlled.
     */
    val missingPermissionsInfo: MissingPermissionsInfo?,
    /** An optional error code from the last attempted routing operation. */
    @MediaRoute2ProviderService.Reason val requestFailedReason: Int? = null,
)

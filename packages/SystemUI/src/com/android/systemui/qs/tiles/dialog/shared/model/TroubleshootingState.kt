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

package com.android.systemui.qs.tiles.dialog.shared.model

/** State representing the troubleshooting options available in the UI. */
data class TroubleshootingState(
    @JvmField val wifiState: EntryState = EntryState.Empty,
    @JvmField val mobileState: EntryState = EntryState.Empty,
)

/** Represents the state of a single troubleshooting entry. */
sealed interface EntryState {
    /** The default state before any service response is received. */
    data object Empty : EntryState

    /** A state populated with data from the Troubleshooting service. */
    data class Data(val isVisible: Boolean, val title: String) : EntryState
}

/** Extra data needed to indicate which the troubleshooting page should be launched. */
sealed interface NetworkTroubleshootingExtra {
    data class Wifi(val ssid: String, val networkId: Int) : NetworkTroubleshootingExtra

    data class Cellular(val subId: Int) : NetworkTroubleshootingExtra
}

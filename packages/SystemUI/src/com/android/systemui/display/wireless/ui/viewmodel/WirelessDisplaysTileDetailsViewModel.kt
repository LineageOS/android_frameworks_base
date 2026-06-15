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

package com.android.systemui.display.wireless.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.app.displaylib.wireless.data.UiType
import com.android.app.displaylib.wireless.domain.WirelessDisplaysInteractor
import com.android.app.displaylib.wireless.shared.model.WirelessDisplay
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionResult
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus.CONNECTED
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus.FAILED
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.plugins.qs.TileDetailsViewModel
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

class WirelessDisplaysTileDetailsViewModel
@AssistedInject
constructor(
    @param:ShadeDisplayAware private val context: Context,
    private val interactor: WirelessDisplaysInteractor,
) : TileDetailsViewModel, HydratedActivatable(enableEnqueuedActivations = true) {

    @AssistedFactory
    fun interface Factory {
        fun create(): WirelessDisplaysTileDetailsViewModel
    }

    override suspend fun onActivated() {
        interactor.registerVisibleUi(UiType.FULL)
    }

    override suspend fun onDeactivated() {
        interactor.unregisterVisibleUi(UiType.FULL)
    }

    private var failedDisplayId by mutableStateOf<String?>(null)

    private val displays: List<WirelessDisplay>
        get() =
            interactor.availableWirelessDisplays.map {
                if (it.id == failedDisplayId) {
                    // Keep failure status local to UI
                    it.copy(connectionStatus = FAILED)
                } else {
                    it
                }
            }

    val uiState: WirelessDisplaysTileDetailsUiState
        get() {
            val currentDisplays = displays
            if (currentDisplays.isEmpty()) {
                return WirelessDisplaysTileDetailsUiState.Loading
            }
            val (connected, notConnected) =
                currentDisplays.partition { it.connectionStatus == CONNECTED }
            val (suggested, other) = notConnected.partition { it.isSuggested }
            return WirelessDisplaysTileDetailsUiState.Loaded(
                connectedDisplays = connected,
                suggestedDisplays = suggested,
                otherDisplays = other,
            )
        }

    fun clickOnDisplay(item: WirelessDisplay) {
        if (item.connectionStatus == CONNECTED) {
            // Already connected
            return
        }
        if (interactor.isAnyWirelessDisplayConnecting) {
            // Connection in progress already
            return
        }
        enqueueOnActivatedScope {
            failedDisplayId = null // Clear previous failure
            val result = interactor.connect(item.id)
            if (result is WirelessDisplayConnectionResult.Failure) {
                Log.w(TAG, "Failed to connect to ${item.id}: ${result.reason}")
                failedDisplayId = item.id
            }
        }
    }

    override fun clickOnSettingsButton() {
        // TODO: b/481983562 - Implement settings navigation.
    }

    override val title: String
        get() = context.getString(R.string.quick_settings_wireless_connected_displays_label)

    override val subTitle: String
        get() = context.getString(R.string.quick_settings_wireless_connected_displays_description)

    private companion object {
        const val TAG = "WirelessDisplaysVM"
    }
}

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

package com.android.systemui.qs.tiles.dialog.ui.viewmodel

import android.content.Intent
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.qs.tiles.dialog.data.repository.TroubleshootingRepository
import com.android.systemui.qs.tiles.dialog.shared.model.NetworkTroubleshootingExtra
import com.android.systemui.qs.tiles.dialog.shared.model.TroubleshootingState
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A view model to handle the troubleshooting UI data. */
class TroubleshootingViewModel
@AssistedInject
constructor(private val repository: TroubleshootingRepository) : ExclusiveActivatable() {
    private val _uiState = MutableStateFlow(TroubleshootingState())
    val uiState: StateFlow<TroubleshootingState>
        get() = _uiState

    override suspend fun onActivated() {
        coroutineScope {
            repository.startListening()
            try {
                repository.uiState.collect { state -> _uiState.value = state }
            } finally {
                repository.stopListening()
            }
        }
    }

    /** To launch Wi-Fi troubleshooting page. */
    fun getWifiTroubleshootingPageIntent(ssid: String, networkId: Int): Intent? {
        // Use the type-safe sealed class instead of raw String/Any
        return repository.getTroubleshootingIntent(
            NetworkTroubleshootingExtra.Wifi(ssid = ssid, networkId = networkId)
        )
    }

    /** To launch mobile network troubleshooting page. */
    fun getMobileTroubleshootingPageIntent(subId: Int): Intent? {
        return repository.getTroubleshootingIntent(
            NetworkTroubleshootingExtra.Cellular(subId = subId)
        )
    }

    @AssistedFactory
    fun interface Factory {
        fun create(): TroubleshootingViewModel
    }
}

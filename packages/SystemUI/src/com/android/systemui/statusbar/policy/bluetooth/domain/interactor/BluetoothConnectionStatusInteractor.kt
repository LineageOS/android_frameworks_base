/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.policy.bluetooth.domain.interactor

import android.bluetooth.BluetoothProfile
import com.android.settingslib.bluetooth.CachedBluetoothDevice
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.statusbar.policy.bluetooth.data.repository.BluetoothRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/** Interactor to manage and provide an observable state of Bluetooth connectivity. */
@SysUISingleton
class BluetoothConnectionStatusInteractor
@Inject
constructor(
    repository: BluetoothRepository,
    @Background bgScope: CoroutineScope,
    @param:Background private val bgDispatcher: CoroutineDispatcher,
) {
    private val maxConnectionState =
        repository.connectedDevices.map { devices -> calculateMaxConnectionState(devices) }

    /**
     * Checking for the bluetooth connection state ends up calling IPC via [maxConnectionState].
     * Since this information is needed for the home status bar, it's needed ~always.
     */
    val isBluetoothConnected =
        maxConnectionState
            .map { it == BluetoothProfile.STATE_CONNECTED }
            .stateIn(bgScope, SharingStarted.WhileSubscribed(), false)

    val isBluetoothEnabled = repository.isBluetoothEnabled

    val isBluetoothAudioActive = repository.isBluetoothAudioActive

    val isBluetoothAudioProfileOnly = repository.isBluetoothAudioProfileOnly

    /**
     * [maxConnectionState] calls into the bluetooth service, so we make sure to dispatch it on the
     * background dispatcher
     */
    private suspend fun calculateMaxConnectionState(devices: List<CachedBluetoothDevice>): Int =
        withContext(bgDispatcher) {
            if (devices.isEmpty()) {
                BluetoothProfile.STATE_DISCONNECTED
            }
            devices.maxOfOrNull { it.maxConnectionState } ?: BluetoothProfile.STATE_DISCONNECTED
        }
}

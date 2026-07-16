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

package com.android.systemui.media.dialog.data.repository

import android.bluetooth.BluetoothProfile
import com.android.settingslib.bluetooth.BluetoothUtils
import com.android.settingslib.bluetooth.LocalBluetoothManager
import com.android.settingslib.bluetooth.onProfileConnectionStateChanged
import com.android.settingslib.bluetooth.onServiceStateChanged
import com.android.systemui.dagger.qualifiers.Background
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart

/** Repository for monitoring Bluetooth device states for Media Output Dialog. */
class MediaBluetoothRepository
@Inject
constructor(
    private val localBluetoothManager: LocalBluetoothManager?,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) {
    /** Flow that emits true if there is at least one connected Broadcast Assistant device. */
    val isBroadcastAssistantDeviceConnected: Flow<Boolean> =
        if (localBluetoothManager == null) {
            flowOf(false)
        } else {
            val eventManager = localBluetoothManager.eventManager
            val profileManager = localBluetoothManager.profileManager

            // Monitor profile service state changes. We only care if the Broadcast Assistant
            // profile availability changes (e.g. connected or disconnected).
            val assistantProfileAvailability =
                profileManager.onServiceStateChanged
                    .map { profileManager.leAudioBroadcastAssistantProfile != null }
                    .distinctUntilChanged()

            val serviceStateChanged = assistantProfileAvailability.map { hasAssistant ->
                hasAssistant &&
                    BluetoothUtils.hasConnectedBroadcastAssistantDevice(localBluetoothManager)
            }

            // Monitor connection state changes specifically for the Broadcast Assistant profile.
            // This emits whenever a Broadcast Assistant device connects or disconnects.
            val connectionStateChanged =
                eventManager.onProfileConnectionStateChanged
                    .filter { it.bluetoothProfile == BluetoothProfile.LE_AUDIO_BROADCAST_ASSISTANT }
                    .map {
                        BluetoothUtils.hasConnectedBroadcastAssistantDevice(localBluetoothManager)
                    }

            // Merge both flows to get updates when either the profile becomes available/unavailable
            // or when a device connects/disconnects.
            merge(serviceStateChanged, connectionStateChanged)
                .onStart {
                    emit(BluetoothUtils.hasConnectedBroadcastAssistantDevice(localBluetoothManager))
                }
                .distinctUntilChanged()
                .flowOn(backgroundDispatcher)
        }
}

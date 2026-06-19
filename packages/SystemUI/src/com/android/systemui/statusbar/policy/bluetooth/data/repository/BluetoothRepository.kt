/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.statusbar.policy.bluetooth.data.repository

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.settingslib.bluetooth.BluetoothCallback
import com.android.settingslib.bluetooth.CachedBluetoothDevice
import com.android.settingslib.bluetooth.LocalBluetoothManager
import com.android.settingslib.bluetooth.LocalBluetoothProfileManager
import com.android.systemui.common.coroutine.ChannelExt.trySendWithFailureLogging
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.kairos.awaitClose
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/**
 * Repository for information about bluetooth connections.
 *
 * Note: Right now, this class and [BluetoothController] co-exist. Any new code should go in this
 * implementation, but external clients should query [BluetoothController] instead of this class for
 * now.
 */
interface BluetoothRepository {
    /**
     * A [StateFlow] that emits the current list of [CachedBluetoothDevice] instances that are
     * considered to be connected.
     */
    val connectedDevices: StateFlow<List<CachedBluetoothDevice>>

    /** A [StateFlow] that emits whether bluetooth is enabled (ON or TURNING_ON). */
    val isBluetoothEnabled: StateFlow<Boolean>

    /** A [StateFlow] that emits whether bluetooth audio is active on any connected device. */
    val isBluetoothAudioActive: StateFlow<Boolean>

    /** A [StateFlow] that emits whether all connected devices only support audio profiles. */
    val isBluetoothAudioProfileOnly: StateFlow<Boolean>

    /**
     * Fetches the connection statuses for the given [currentDevices] and invokes [callback] once
     * those statuses have been fetched. The fetching occurs on a background thread because IPCs may
     * be required to fetch the statuses (see b/271058380). However, the callback will be invoked in
     * the main thread.
     */
    fun fetchConnectionStatusInBackground(
        currentDevices: Collection<CachedBluetoothDevice>,
        callback: ConnectionStatusFetchedCallback,
    )
}

/** Implementation of [BluetoothRepository]. */
@SysUISingleton
class BluetoothRepositoryImpl
@Inject
constructor(
    @Background private val scope: CoroutineScope,
    @Background private val bgDispatcher: CoroutineDispatcher,
    private val localBluetoothManager: LocalBluetoothManager?,
) : BluetoothRepository {

    override val connectedDevices: StateFlow<List<CachedBluetoothDevice>> =
        conflatedCallbackFlow {
                val callback =
                    object : BluetoothCallback {
                        override fun onBluetoothStateChanged(bluetoothState: Int) {
                            scope.launch {
                                trySendWithFailureLogging(
                                    getCurrentConnectedDevices(),
                                    TAG,
                                    "onBluetoothStateChanged",
                                )
                            }
                        }

                        override fun onConnectionStateChanged(
                            cachedDevice: CachedBluetoothDevice?,
                            state: Int,
                        ) {
                            scope.launch {
                                trySendWithFailureLogging(
                                    getCurrentConnectedDevices(),
                                    TAG,
                                    "onConnectionStateChanged",
                                )
                            }
                        }

                        override fun onProfileConnectionStateChanged(
                            cachedDevice: CachedBluetoothDevice,
                            state: Int,
                            bluetoothProfile: Int,
                        ) {
                            scope.launch {
                                trySendWithFailureLogging(
                                    getCurrentConnectedDevices(),
                                    TAG,
                                    "onProfileConnectionStateChanged",
                                )
                            }
                        }

                        override fun onAclConnectionStateChanged(
                            cachedDevice: CachedBluetoothDevice,
                            state: Int,
                        ) {
                            scope.launch {
                                trySendWithFailureLogging(
                                    getCurrentConnectedDevices(),
                                    TAG,
                                    "onAclConnectionStateChanged",
                                )
                            }
                        }
                    }

                val serviceListener =
                    object : LocalBluetoothProfileManager.ServiceListener {
                        override fun onServiceConnected() {
                            scope.launch {
                                trySendWithFailureLogging(
                                    getCurrentConnectedDevices(),
                                    TAG,
                                    "onServiceConnected",
                                )
                            }
                        }

                        override fun onServiceDisconnected() {}
                    }

                localBluetoothManager?.eventManager?.registerCallback(callback)
                localBluetoothManager?.profileManager?.addServiceListener(serviceListener)

                awaitClose {
                    localBluetoothManager?.eventManager?.unregisterCallback(callback)
                    localBluetoothManager?.profileManager?.removeServiceListener(serviceListener)
                }
            }
            .onStart { emit(getCurrentConnectedDevices()) }
            .flowOn(bgDispatcher)
            .stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = emptyList(),
            )

    override val isBluetoothEnabled: StateFlow<Boolean> =
        callbackFlow {
                val callback =
                    object : BluetoothCallback {
                        override fun onBluetoothStateChanged(bluetoothState: Int) {
                            trySendWithFailureLogging(
                                bluetoothState == BluetoothAdapter.STATE_ON ||
                                    bluetoothState == BluetoothAdapter.STATE_TURNING_ON,
                                TAG,
                                "onBluetoothStateChanged",
                            )
                        }
                    }
                localBluetoothManager?.eventManager?.registerCallback(callback)
                awaitClose { localBluetoothManager?.eventManager?.unregisterCallback(callback) }
            }
            .onStart { emit(getIsBluetoothEnabled()) }
            .flowOn(bgDispatcher)
            .stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = false,
            )

    override val isBluetoothAudioActive: StateFlow<Boolean> =
        conflatedCallbackFlow {
                val callback =
                    object : BluetoothCallback {
                        override fun onActiveDeviceChanged(
                            activeDevice: CachedBluetoothDevice?,
                            bluetoothProfile: Int,
                        ) {
                            trySendWithFailureLogging(Unit, TAG, "onActiveDeviceChanged")
                        }

                        override fun onBluetoothStateChanged(bluetoothState: Int) {
                            trySendWithFailureLogging(Unit, TAG, "onBluetoothStateChanged")
                        }

                        override fun onConnectionStateChanged(
                            cachedDevice: CachedBluetoothDevice?,
                            state: Int,
                        ) {
                            trySendWithFailureLogging(Unit, TAG, "onConnectionStateChanged")
                        }
                    }

                localBluetoothManager?.eventManager?.registerCallback(callback)
                awaitClose { localBluetoothManager?.eventManager?.unregisterCallback(callback) }
            }
            .onStart { emit(Unit) }
            .map { getIsBluetoothAudioActive() }
            .flowOn(bgDispatcher)
            .stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = false,
            )

    override val isBluetoothAudioProfileOnly: StateFlow<Boolean> =
        conflatedCallbackFlow {
                val callback =
                    object : BluetoothCallback {
                        override fun onBluetoothStateChanged(bluetoothState: Int) {
                            trySendWithFailureLogging(Unit, TAG, "onBluetoothStateChanged")
                        }

                        override fun onConnectionStateChanged(
                            cachedDevice: CachedBluetoothDevice?,
                            state: Int,
                        ) {
                            trySendWithFailureLogging(Unit, TAG, "onConnectionStateChanged")
                        }

                        override fun onProfileConnectionStateChanged(
                            cachedDevice: CachedBluetoothDevice,
                            state: Int,
                            bluetoothProfile: Int,
                        ) {
                            trySendWithFailureLogging(Unit, TAG, "onProfileConnectionStateChanged")
                        }

                        override fun onAclConnectionStateChanged(
                            cachedDevice: CachedBluetoothDevice,
                            state: Int,
                        ) {
                            trySendWithFailureLogging(Unit, TAG, "onAclConnectionStateChanged")
                        }
                    }

                val serviceListener =
                    object : LocalBluetoothProfileManager.ServiceListener {
                        override fun onServiceConnected() {
                            trySendWithFailureLogging(Unit, TAG, "onServiceConnected")
                        }

                        override fun onServiceDisconnected() {}
                    }

                localBluetoothManager?.eventManager?.registerCallback(callback)
                localBluetoothManager?.profileManager?.addServiceListener(serviceListener)

                awaitClose {
                    localBluetoothManager?.eventManager?.unregisterCallback(callback)
                    localBluetoothManager?.profileManager?.removeServiceListener(serviceListener)
                }
            }
            .onStart { emit(Unit) }
            .map { getIsBluetoothAudioProfileOnly() }
            .flowOn(bgDispatcher)
            .stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = false,
            )

    override fun fetchConnectionStatusInBackground(
        currentDevices: Collection<CachedBluetoothDevice>,
        callback: ConnectionStatusFetchedCallback,
    ) {
        scope.launch {
            val result = fetchConnectionStatus(currentDevices)
            callback.onConnectionStatusFetched(result)
        }
    }

    private suspend fun fetchConnectionStatus(
        currentDevices: Collection<CachedBluetoothDevice>
    ): ConnectionStatusModel {
        return withContext(bgDispatcher) {
            val minimumMaxConnectionState =
                localBluetoothManager?.bluetoothAdapter?.connectionState
                    ?: BluetoothProfile.STATE_DISCONNECTED
            var maxConnectionState =
                if (currentDevices.isEmpty()) {
                    minimumMaxConnectionState
                } else {
                    currentDevices
                        .maxOf { it.maxConnectionState }
                        .coerceAtLeast(minimumMaxConnectionState)
                }

            val connectedDevices = currentDevices.filter { it.isConnected }

            if (
                connectedDevices.isEmpty() && maxConnectionState == BluetoothAdapter.STATE_CONNECTED
            ) {
                // If somehow we think we are connected, but have no connected devices, we aren't
                // connected.
                maxConnectionState = BluetoothAdapter.STATE_DISCONNECTED
            }

            ConnectionStatusModel(maxConnectionState, connectedDevices)
        }
    }

    private fun getIsBluetoothEnabled(): Boolean {
        val state =
            localBluetoothManager?.bluetoothAdapter?.bluetoothState ?: BluetoothAdapter.STATE_OFF
        return state == BluetoothAdapter.STATE_ON || state == BluetoothAdapter.STATE_TURNING_ON
    }

    private suspend fun getIsBluetoothAudioActive(): Boolean =
        withContext(bgDispatcher) {
            localBluetoothManager?.cachedDeviceManager?.cachedDevicesCopy?.any { device ->
                device.isActiveDevice(BluetoothProfile.HEADSET) ||
                    device.isActiveDevice(BluetoothProfile.A2DP) ||
                    device.isActiveDevice(BluetoothProfile.HEARING_AID) ||
                    device.isActiveDevice(BluetoothProfile.LE_AUDIO)
            } ?: false
        }

    private suspend fun getIsBluetoothAudioProfileOnly(): Boolean =
        withContext(bgDispatcher) {
            var audioProfileConnected = false
            var otherProfileConnected = false
            val devices =
                localBluetoothManager?.cachedDeviceManager?.cachedDevicesCopy ?: emptyList()
            for (device in devices) {
                for (profile in device.profiles) {
                    val profileId = profile.profileId
                    val isConnected = device.isConnectedProfile(profile)
                    if (
                        profileId == BluetoothProfile.HEADSET ||
                            profileId == BluetoothProfile.A2DP ||
                            profileId == BluetoothProfile.HEARING_AID ||
                            profileId == BluetoothProfile.LE_AUDIO
                    ) {
                        audioProfileConnected = audioProfileConnected || isConnected
                    } else {
                        otherProfileConnected = otherProfileConnected || isConnected
                    }
                }
            }
            audioProfileConnected && !otherProfileConnected
        }

    private suspend fun getCurrentConnectedDevices(): List<CachedBluetoothDevice> {
        return withContext(bgDispatcher) {
            localBluetoothManager?.cachedDeviceManager?.cachedDevicesCopy?.filter { it.isConnected }
                ?: emptyList()
        }
    }

    companion object {
        private const val TAG = "BluetoothRepositoryImpl"
    }
}

data class ConnectionStatusModel(
    /** The maximum connection state out of all current devices. */
    val maxConnectionState: Int,
    /** A list of devices that are currently connected. */
    val connectedDevices: List<CachedBluetoothDevice>,
)

/** Callback notified when the new status has been fetched. */
fun interface ConnectionStatusFetchedCallback {
    fun onConnectionStatusFetched(status: ConnectionStatusModel)
}

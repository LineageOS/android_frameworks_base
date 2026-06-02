/*
 * Copyright 2026 The Android Open Source Project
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

import android.content.Context
import android.media.AudioManager
import android.media.RoutingChangeInfo
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import com.android.settingslib.media.LocalMediaManager
import com.android.settingslib.media.MediaDevice
import com.android.settingslib.media.MissingPermissionsInfo
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.media.dialog.data.model.MediaDeviceModel
import com.android.systemui.media.dialog.data.model.MediaRouterState
import com.android.systemui.media.dialog.data.model.toModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/**
 * Repository for media routing logic. Provides a stream of media routing updates to ensure
 * synchronized UI refreshes.
 */
class MediaRouterRepository
@AssistedInject
constructor(
    @Application private val context: Context,
    @Assisted private val userHandle: UserHandle,
    @Assisted private val localMediaManager: LocalMediaManager,
    private val audioManager: AudioManager,
    private val userManager: UserManager,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Assisted private val scope: CoroutineScope,
) {

    @AssistedFactory
    interface Factory {
        fun create(
            userHandle: UserHandle,
            localMediaManager: LocalMediaManager,
            scope: CoroutineScope,
        ): MediaRouterRepository
    }

    /**
     * Emits the synchronized state of both the media device list and the active routing session.
     */
    val routerStateFlow: StateFlow<MediaRouterState> =
        callbackFlow {
                val callback =
                    object : LocalMediaManager.DeviceCallback {
                        override fun onDeviceListUpdate(devices: List<MediaDevice>?) {
                            trySend(createMediaRouterState(devices = devices))
                        }

                        override fun onSelectedDeviceStateChanged(
                            device: MediaDevice?,
                            state: Int,
                        ) {
                            trySend(createMediaRouterState(connectedDevice = device))
                        }

                        override fun onDeviceAttributesChanged() {
                            trySend(createMediaRouterState())
                        }

                        override fun onRequestFailed(reason: Int) {
                            Log.w(TAG, "Media routing request failed with reason: $reason")
                            trySend(createMediaRouterState(requestFailedReason = reason))
                        }

                        override fun onMissingPermissionsUpdated(info: MissingPermissionsInfo?) {
                            trySend(createMediaRouterState(missingPermissions = info))
                        }
                    }
                localMediaManager.registerCallback(callback)
                awaitClose { localMediaManager.unregisterCallback(callback) }
            }
            .flowOn(backgroundDispatcher)
            .stateIn(scope, SharingStarted.WhileSubscribed(), createMediaRouterState())

    private fun getDeviceList(
        devices: List<MediaDevice>? = localMediaManager.getMediaDevices()
    ): List<MediaDeviceModel> = devices?.map { it.toModel() } ?: emptyList()

    private fun createMediaRouterState(
        devices: List<MediaDevice>? = localMediaManager.getMediaDevices(),
        connectedDevice: MediaDevice? = localMediaManager.getCurrentConnectedDevice(),
        requestFailedReason: Int? = null,
        missingPermissions: MissingPermissionsInfo? = localMediaManager.getMissingPermissionsInfo(),
    ): MediaRouterState =
        MediaRouterState(
            deviceList = getDeviceList(devices),
            currentConnectedDevice = connectedDevice?.toModel(),
            sessionName = localMediaManager.getSessionName(),
            sessionVolume = localMediaManager.getSessionVolume(),
            sessionVolumeMax = localMediaManager.getSessionVolumeMax(),
            sessionReleaseType = localMediaManager.getSessionReleaseType(),
            isVolumeControlEnabled = localMediaManager.isMediaSessionAvailableForVolumeControl(),
            preferRouteListingOrdering = localMediaManager.isPreferenceRouteListingExist(),
            linkedItemComponentName = localMediaManager.getLinkedItemComponentName(),
            missingPermissionsInfo = missingPermissions,
            requestFailedReason = requestFailedReason,
        )

    /**
     * Initiates a connection to the specified device.
     *
     * @param deviceId The ID of the target device to connect to.
     */
    suspend fun connectDevice(deviceId: String) {
        withContext(backgroundDispatcher) {
            val device = localMediaManager.getMediaDeviceById(deviceId) ?: return@withContext

            localMediaManager.connectDevice(
                device,
                RoutingChangeInfo(
                    RoutingChangeInfo.ENTRY_POINT_SYSTEM_OUTPUT_SWITCHER,
                    device.isSuggestedDevice(),
                ),
            )
        }
    }

    /** Adjusts the volume of the entire active routing session. */
    suspend fun adjustSessionVolume(volume: Int) {
        withContext(backgroundDispatcher) { localMediaManager.adjustSessionVolume(volume) }
    }

    /** Adjusts the volume for a specific device. */
    suspend fun adjustDeviceVolume(deviceId: String, volume: Int) {
        withContext(backgroundDispatcher) {
            val device = localMediaManager.getMediaDeviceById(deviceId) ?: return@withContext
            localMediaManager.adjustDeviceVolume(device, volume)
        }
    }

    /** Adds a device to the current routing session (Grouping). */
    suspend fun addDeviceToSession(deviceId: String) {
        withContext(backgroundDispatcher) {
            val device = localMediaManager.getMediaDeviceById(deviceId) ?: return@withContext
            localMediaManager.addDeviceToPlayMedia(
                device,
                RoutingChangeInfo(
                    RoutingChangeInfo.ENTRY_POINT_SYSTEM_OUTPUT_SWITCHER,
                    device.isSuggestedDevice(),
                ),
            )
        }
    }

    /** Removes a device from the current routing session. */
    suspend fun removeDeviceFromSession(deviceId: String) {
        withContext(backgroundDispatcher) {
            val device = localMediaManager.getMediaDeviceById(deviceId) ?: return@withContext
            localMediaManager.removeDeviceFromPlayMedia(
                device,
                RoutingChangeInfo(
                    RoutingChangeInfo.ENTRY_POINT_SYSTEM_OUTPUT_SWITCHER,
                    device.isSuggestedDevice(),
                ),
            )
        }
    }

    /** Stops the current routing session and releases all associated resources. */
    suspend fun releaseSession() {
        withContext(backgroundDispatcher) { localMediaManager.releaseSession() }
    }

    /** Starts scanning for media devices. */
    fun startScan() {
        localMediaManager.startScan()
    }

    /** Stops scanning for media devices. */
    fun stopScan() {
        localMediaManager.stopScan()
    }

    /**
     * Cancels a pending switch to a new device and restores audio to the current one.
     *
     * This is triggered when a user clicks the active device during a "Mute-Await" handshake to
     * abort a transfer. It tells [AudioManager] to stop muting and stay on the current output.
     */
    suspend fun cancelMuteAwaitConnection() {
        withContext(backgroundDispatcher) {
            val mutingExpectedDevice = audioManager.mutingExpectedDevice ?: return@withContext
            try {
                audioManager.cancelMuteAwaitConnection(mutingExpectedDevice)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to cancel mute await connection", e)
            }
        }
    }

    companion object {
        private const val TAG = "MediaRouterRepository"
    }
}

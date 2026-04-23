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

import android.content.Context
import android.media.AudioManager
import androidx.annotation.VisibleForTesting
import com.android.settingslib.media.InfoMediaManager
import com.android.settingslib.media.InputRouteManager
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.media.dialog.data.model.MediaDeviceModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn

/** Repository for [InputRouteManager] interaction logic. */
class InputDeviceRepository
@VisibleForTesting
constructor(
    private val inputRouteManager: InputRouteManager,
    private val backgroundDispatcher: CoroutineDispatcher,
) {

    @Inject
    constructor(
        context: Context,
        audioManager: AudioManager,
        infoMediaManager: InfoMediaManager,
        @Background backgroundDispatcher: CoroutineDispatcher,
    ) : this(InputRouteManager(context, audioManager, infoMediaManager), backgroundDispatcher)

    /**
     * A [Flow] of currently available input devices.
     *
     * Emits a list of [MediaDeviceModel] whenever the underlying [InputRouteManager] updates.
     */
    fun getInputDevices(): Flow<List<MediaDeviceModel>> =
        callbackFlow {
                val callback =
                    InputRouteManager.InputDeviceCallback { devices ->
                        val models =
                            devices.map { device ->
                                MediaDeviceModel(
                                    id = device.id,
                                    name = device.name,
                                    icon = device.icon,
                                    isSelected = device.isSelected,
                                )
                            }
                        trySend(models)
                    }

                // registerCallback calls the callback immediately with the current list.
                inputRouteManager.registerCallback(callback)

                awaitClose {
                    inputRouteManager.unregisterCallback(callback)
                    inputRouteManager.destroy()
                }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    /**
     * Selects a device for input routing.
     *
     * @param deviceId The unique ID of the device to select.
     */
    fun selectDevice(deviceId: String) {
        inputRouteManager.selectDeviceById(deviceId)
    }
}

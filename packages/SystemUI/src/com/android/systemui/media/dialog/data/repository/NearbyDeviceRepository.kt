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

import android.media.INearbyMediaDevicesUpdateCallback
import android.media.NearbyDevice
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.media.nearby.NearbyMediaDevicesManager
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

/** Repository for receiving nearby device proximity updates. */
class NearbyDeviceRepository
@AssistedInject
constructor(
    @Assisted private val scope: CoroutineScope,
    private val nearbyMediaDevicesManager: NearbyMediaDevicesManager,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) {

    @AssistedFactory
    interface Factory {
        fun create(scope: CoroutineScope): NearbyDeviceRepository
    }

    /**
     * A flow of maps containing proximity information for devices. The key is the device ID
     * (mediaRoute2Id) and the value is the @RangeZone.
     */
    val nearbyDeviceFlow: StateFlow<Map<String, Int>> =
        callbackFlow {
                val callback =
                    object : INearbyMediaDevicesUpdateCallback.Stub() {
                        override fun onDevicesUpdated(nearbyDevices: List<NearbyDevice>) {
                            val proximityMap =
                                nearbyDevices.associate { it.mediaRoute2Id to it.rangeZone }
                            trySend(proximityMap)
                        }
                    }

                nearbyMediaDevicesManager.registerNearbyDevicesCallback(callback)
                awaitClose { nearbyMediaDevicesManager.unregisterNearbyDevicesCallback(callback) }
            }
            .flowOn(backgroundDispatcher)
            .stateIn(scope, SharingStarted.WhileSubscribed(), emptyMap())
}

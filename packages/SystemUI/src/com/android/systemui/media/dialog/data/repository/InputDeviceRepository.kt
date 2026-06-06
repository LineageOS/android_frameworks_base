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

import android.media.session.MediaSession
import android.os.UserHandle
import com.android.settingslib.media.InputRouteManager
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.media.dialog.data.model.MediaDeviceModel
import com.android.systemui.media.dialog.data.model.toModel
import com.android.systemui.media.dialog.util.InputRouteManagerFactory
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

/** Repository for [InputRouteManager] interaction logic. */
class InputDeviceRepository
@AssistedInject
constructor(
    @Assisted private val scope: CoroutineScope,
    @Assisted private val packageName: String?,
    @Assisted private val token: MediaSession.Token?,
    @Assisted private val userHandle: UserHandle?,
    inputRouteManagerFactory: InputRouteManagerFactory,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) {
    private val inputRouteManager: InputRouteManager =
        inputRouteManagerFactory.create(packageName, token, userHandle)

    @AssistedFactory
    interface Factory {
        fun create(
            scope: CoroutineScope,
            packageName: String?,
            token: MediaSession.Token? = null,
            userHandle: UserHandle? = null,
        ): InputDeviceRepository
    }

    /**
     * A [StateFlow] of currently available input devices.
     *
     * Emits a list of [MediaDeviceModel] whenever the underlying [InputRouteManager] updates.
     */
    val inputDeviceFlow: StateFlow<List<MediaDeviceModel>> =
        callbackFlow {
                val callback =
                    InputRouteManager.InputDeviceCallback { devices ->
                        val models = devices.map { it.toModel() }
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
            .stateIn(scope, SharingStarted.WhileSubscribed(), emptyList())

    /** Selects a device for input routing by its unique ID. */
    fun selectDeviceById(deviceId: String) {
        inputRouteManager.selectDeviceById(deviceId)
    }
}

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

package com.android.systemui.media.dialog.util

import android.content.Context
import android.media.AudioManager
import android.media.session.MediaSession
import android.os.UserHandle
import com.android.settingslib.bluetooth.LocalBluetoothManager
import com.android.settingslib.media.InfoMediaManager
import com.android.settingslib.media.InputRouteManager
import dagger.Lazy
import javax.inject.Inject

/** Factory to create [InputRouteManager] platform instances. */
class InputRouteManagerFactory
@Inject
constructor(
    private val context: Context,
    private val audioManager: AudioManager,
    private val localBluetoothManager: Lazy<LocalBluetoothManager?>,
) {
    /** Creates [InputRouteManager] for the given package and user handle. */
    fun create(
        packageName: String?,
        token: MediaSession.Token? = null,
        userHandle: UserHandle? = null,
    ): InputRouteManager {
        val infoMediaManager =
            InfoMediaManager.createInstance(
                context,
                packageName,
                userHandle,
                localBluetoothManager.get(),
                token,
            )
        return InputRouteManager(context, audioManager, infoMediaManager)
    }
}

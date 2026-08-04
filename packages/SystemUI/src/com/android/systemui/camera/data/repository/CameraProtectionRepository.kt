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

package com.android.systemui.camera.data.repository

import com.android.systemui.CameraAvailabilityListener
import com.android.systemui.CameraProtectionInfo
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow

/** Interface for repository managing camera protection state. */
interface CameraProtectionRepository {
    /** The currently active camera protection info, or null if no protected camera is open. */
    val activeProtectionInfo: Flow<CameraProtectionInfo?>
}

@SysUISingleton
class CameraProtectionRepositoryImpl
@Inject
constructor(private val cameraAvailabilityListener: CameraAvailabilityListener) :
    CameraProtectionRepository {

    override val activeProtectionInfo: Flow<CameraProtectionInfo?> = conflatedCallbackFlow {
        val callback =
            object : CameraAvailabilityListener.CameraTransitionCallback {
                override fun onApplyCameraProtection(info: CameraProtectionInfo) {
                    trySend(info)
                }

                override fun onHideCameraProtection() {
                    trySend(null)
                }
            }
        cameraAvailabilityListener.addTransitionCallback(callback)
        trySend(cameraAvailabilityListener.activeProtectionInfo)
        awaitClose { cameraAvailabilityListener.removeTransitionCallback(callback) }
    }
}

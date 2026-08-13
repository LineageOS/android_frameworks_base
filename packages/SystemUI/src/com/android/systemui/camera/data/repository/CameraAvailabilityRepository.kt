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

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.UserHandle
import android.provider.MediaStore
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn

/** Repository for camera availability status. */
interface CameraAvailabilityRepository {
    /** Tracks whether the camera can be launched by the user. */
    fun cameraCanLaunchAndNotDisabledByAdmin(userHandle: UserHandle): Flow<Boolean>
}

@SysUISingleton
class CameraAvailabilityRepositoryImpl
@Inject
constructor(
    @Application private val context: Context,
    private val packageManager: PackageManager,
    private val devicePolicyManager: DevicePolicyManager,
    @Background private val bgHandler: Handler,
    @Background private val bgCoroutineContext: CoroutineContext,
) : CameraAvailabilityRepository {

    override fun cameraCanLaunchAndNotDisabledByAdmin(userHandle: UserHandle): Flow<Boolean> =
        callbackFlow {
                fun update() {
                    val canLaunchCamera =
                        packageManager.resolveActivityAsUser(
                            Intent(MediaStore.ACTION_IMAGE_CAPTURE),
                            PackageManager.MATCH_DEFAULT_ONLY,
                            userHandle.identifier,
                        ) != null &&
                            !devicePolicyManager.getCameraDisabled(null, userHandle.identifier)
                    trySend(canLaunchCamera)
                }
                update()

                val receiver =
                    object : BroadcastReceiver() {
                        override fun onReceive(context: Context?, intent: Intent?) {
                            update()
                        }
                    }
                // BroadcastDispatcher does not support IntentFilters with a data scheme
                // (e.g. "package"), so register the receiver directly.
                context.registerReceiverAsUser(
                    receiver,
                    userHandle,
                    IntentFilter().apply {
                        addAction(DevicePolicyManager.ACTION_DEVICE_POLICY_MANAGER_STATE_CHANGED)
                        addAction(Intent.ACTION_PACKAGE_ADDED)
                        addAction(Intent.ACTION_PACKAGE_REMOVED)
                        addAction(Intent.ACTION_PACKAGE_CHANGED)
                        addAction(Intent.ACTION_PACKAGE_REPLACED)
                        addDataScheme("package")
                    },
                    /* broadcastPermission = */ null,
                    bgHandler,
                )

                awaitClose { context.unregisterReceiver(receiver) }
            }
            .flowOn(bgCoroutineContext)
            .distinctUntilChanged()
            .conflate()
}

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

package com.android.systemui.qs.tiles.impl.camera.domain.interactor

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.UserHandle
import android.provider.MediaStore
import com.android.systemui.Flags
import com.android.systemui.camera.data.repository.CameraSensorPrivacyRepository
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.qs.tiles.base.domain.interactor.QSTileDataInteractor
import com.android.systemui.qs.tiles.base.domain.model.DataUpdateTrigger
import com.android.systemui.qs.tiles.impl.camera.domain.model.CameraTileModel
import javax.inject.Inject
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf

/** Provides data and availability for the camera tile. */
class CameraTileDataInteractor
@Inject
constructor(
    @Application private val context: Context,
    private val packageManager: PackageManager,
    private val cameraSensorPrivacyRepository: CameraSensorPrivacyRepository,
    private val devicePolicyManager: DevicePolicyManager,
    @Background private val bgHandler: Handler,
) : QSTileDataInteractor<CameraTileModel> {

    private fun cameraCanLaunchAndNotDisabledByAdmin(userHandle: UserHandle): Flow<Boolean> =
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
            .distinctUntilChanged()
            .conflate()

    override fun tileData(
        user: UserHandle,
        triggers: Flow<DataUpdateTrigger>,
    ): Flow<CameraTileModel> =
        combine(
            cameraCanLaunchAndNotDisabledByAdmin(user),
            cameraSensorPrivacyRepository.isEnabled(user),
        ) { cameraCanLaunch, isCameraSensorPrivacyEnabled ->
            CameraTileModel(enabled = cameraCanLaunch && !isCameraSensorPrivacyEnabled)
        }

    override fun availability(user: UserHandle): Flow<Boolean> = flowOf(isAvailable())

    /** Whether the camera tile is available. */
    fun isAvailable(): Boolean =
        Flags.qsCameraTile() && packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
}

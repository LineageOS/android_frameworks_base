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

import android.os.UserHandle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeCameraAvailabilityRepository : CameraAvailabilityRepository {

    private val userMap = mutableMapOf<Int, MutableStateFlow<Boolean>>()

    override fun cameraCanLaunchAndNotDisabledByAdmin(userHandle: UserHandle): Flow<Boolean> =
        getFlow(userHandle.identifier)

    fun setCanLaunch(userHandle: UserHandle, canLaunch: Boolean) {
        getFlow(userHandle.identifier).value = canLaunch
    }

    private fun getFlow(userId: Int): MutableStateFlow<Boolean> =
        userMap.getOrPut(userId) { MutableStateFlow(true) }
}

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

package com.android.settingslib.metadata.preferencesapi.preconditions

import android.app.ActivityManager
import android.content.Context
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext

/** Precondition verifying that the device is not a low-RAM device. */
class DeviceIsNotLowRam : Precondition {
    override fun getDescription(context: Context): String =
        "The device must not be a low-RAM device."

    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
        val activityManager =
            apiContext.context.getSystemService(ActivityManager::class.java)
        return if (activityManager != null && !activityManager.isLowRamDevice) {
            Allowed
        } else {
            HardwareUnsupported(getDescription(apiContext.context))
        }
    }
}

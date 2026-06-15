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

package com.android.settingslib.metadata.preferencesapi.preconditions.reusable

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.ApiPreconditions
import com.android.settingslib.metadata.preferencesapi.preconditions.HardwareUnsupported
import com.android.settingslib.metadata.preferencesapi.preconditions.Precondition

/**
 * Precondition verifying that the device is not a low-RAM device.
 *
 * Supports:
 * - Object-like usage in DSL: `precondition(DeviceIsNotLowRam)`
 * - Instantiation with a custom reason resource: `precondition(DeviceIsNotLowRam(R.string.custom_reason))`
 * - Instantiation with a custom reason string: `precondition(DeviceIsNotLowRam("custom reason"))`
 */
class DeviceIsNotLowRam private constructor(
    @StringRes private val reasonRes: Int? = null,
    private val reasonString: String? = null
) : Precondition {

    constructor() : this(null, null)

    constructor(@StringRes reasonRes: Int) : this(reasonRes, null)

    constructor(reasonString: String) : this(null, reasonString)

    override fun getDescription(context: Context): String =
        "The device must not be a low-RAM device."

    @RequiresApi(Build.VERSION_CODES.M)
    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
        val activityManager =
            apiContext.context.getSystemService(ActivityManager::class.java)
        return if (activityManager != null && !activityManager.isLowRamDevice) {
            Allowed
        } else {
            if (reasonRes != null) {
                HardwareUnsupported(reasonRes)
            } else {
                HardwareUnsupported(reasonString ?: getDescription(apiContext.context))
            }
        }
    }

    companion object : Precondition {
        private val defaultInstance = DeviceIsNotLowRam()

        override val descriptionRes: Int?
            get() = defaultInstance.descriptionRes

        override fun getDescription(context: Context): String =
            defaultInstance.getDescription(context)

        @RequiresApi(Build.VERSION_CODES.M)
        override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions =
            defaultInstance.evaluate(apiContext)
    }
}
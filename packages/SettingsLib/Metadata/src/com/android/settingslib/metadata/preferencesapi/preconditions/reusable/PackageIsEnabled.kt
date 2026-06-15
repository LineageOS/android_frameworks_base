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

import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.ApiPreconditions
import com.android.settingslib.metadata.preferencesapi.preconditions.HardwareUnsupported
import com.android.settingslib.metadata.preferencesapi.preconditions.Precondition

/**
 * Verifies the state of a specific application.
 *
 * Supports:
 * - Instantiation with package name only: `PackageIsEnabled("com.example.app")`
 * - Instantiation with custom reason resource: `PackageIsEnabled("com.example.app", R.string.custom_reason)`
 * - Instantiation with custom reason string: `PackageIsEnabled("com.example.app", "custom reason")`
 */
class PackageIsEnabled private constructor(
    private val packageName: String,
    @StringRes private val reasonRes: Int? = null,
    private val reasonString: String? = null
) : Precondition {

    constructor(packageName: String) : this(packageName, null, null)

    constructor(packageName: String, @StringRes reasonRes: Int) : this(packageName, reasonRes, null)

    constructor(packageName: String, reasonString: String) : this(packageName, null, reasonString)

    override fun getDescription(context: Context) = "The package '$packageName' must be enabled."

    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
        return try {
            val appInfo = apiContext.context.packageManager.getApplicationInfo(
                packageName,
                0
            )
            if (appInfo.enabled) {
                Allowed
            } else {
                buildDisallowed(apiContext.context)
            }
        } catch (e: PackageManager.NameNotFoundException) {
            buildDisallowed(apiContext.context)
        }
    }

    private fun buildDisallowed(context: Context): ApiPreconditions {
        return if (reasonRes != null) {
            HardwareUnsupported(reasonRes)
        } else {
            HardwareUnsupported(reasonString ?: getDescription(context))
        }
    }
}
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

import android.content.Context
import android.content.pm.PackageManager
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext

/** Verifies the state of a specific application. */
class PackageIsEnabled(private val packageName: String) : Precondition {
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
                HardwareUnsupported(getDescription(apiContext.context))
            }
        } catch (e: PackageManager.NameNotFoundException) {
            HardwareUnsupported(getDescription(apiContext.context))
        }
    }
}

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
import android.os.Build
import android.os.UserManager
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.ApiPreconditions
import com.android.settingslib.metadata.preferencesapi.preconditions.Custom
import com.android.settingslib.metadata.preferencesapi.preconditions.Precondition
import com.android.settingslib.metadata.preferencesapi.preconditions.PreconditionStability

/**
 * Precondition verifying that the device has a minimum number of profiles active.
 *
 * Supports:
 * - Object-like usage in DSL (defaults to at least 2 profiles): `precondition(DeviceHasMultipleProfiles)`
 * - Instantiation with custom limits and/or reasons:
 *   - `precondition(DeviceHasMultipleProfiles(minProfiles = 3))`
 *   - `precondition(DeviceHasMultipleProfiles(reasonRes = R.string.custom_reason))`
 *   - `precondition(DeviceHasMultipleProfiles(minProfiles = 3, reasonString = "custom reason"))`
 *
 * @throws IllegalArgumentException if both [reasonRes] and [reasonString] are provided.
 */
class DeviceHasMultipleProfiles(
    val minProfiles: Int = 2,
    @StringRes private val reasonRes: Int? = null,
    private val reasonString: String? = null
) : Precondition {

    init {
        require(reasonRes == null || reasonString == null) {
            "Cannot provide both reasonRes and reasonString"
        }
    }

    override fun getDescription(context: Context): String =
        if (minProfiles == 2) {
            "The device must have multiple profiles active."
        } else {
            "The device must have at least $minProfiles profiles active."
        }

    @RequiresApi(Build.VERSION_CODES.M)
    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
        val userManager = apiContext.context.getSystemService(UserManager::class.java)
        val profiles = userManager?.userProfiles
        return if (profiles.orEmpty().size >= minProfiles) {
            Allowed
        } else {
            if (reasonRes != null) {
                Custom(reasonRes, PreconditionStability.UNSTABLE)
            } else {
                Custom(
                    reasonString ?: getDescription(apiContext.context),
                    PreconditionStability.UNSTABLE
                )
            }
        }
    }

    companion object : Precondition {
        private val defaultInstance = DeviceHasMultipleProfiles()

        override val descriptionRes: Int?
            get() = defaultInstance.descriptionRes

        override fun getDescription(context: Context): String =
            defaultInstance.getDescription(context)

        @RequiresApi(Build.VERSION_CODES.M)
        override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions =
            defaultInstance.evaluate(apiContext)
    }
}

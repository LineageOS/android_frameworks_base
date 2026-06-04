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
 * Precondition verifying that the device has only one profile active.
 *
 * This checks if the current user has any associated profiles (e.g., work profile, private profile,
 * clone profile). It passes if there are no other profiles besides the main profile.
 *
 * Examples:
 * - Just a personal profile: Passes (True)
 * - Personal profile + Work profile: Fails (False)
 * - Personal profile + Private profile: Fails (False)
 * - Personal profile + Clone profile: Fails (False)
 *
 * Supports:
 * - Object-like usage in DSL: `precondition(DeviceHasSingleProfile)`
 * - Instantiation with a custom reason resource: `precondition(DeviceHasSingleProfile(R.string.custom_reason))`
 * - Instantiation with a custom reason string: `precondition(DeviceHasSingleProfile("custom reason"))`
 */
class DeviceHasSingleProfile private constructor(
    @StringRes private val reasonRes: Int? = null,
    private val reasonString: String? = null
) : Precondition {

    constructor() : this(null, null)

    constructor(@StringRes reasonRes: Int) : this(reasonRes, null)

    constructor(reasonString: String) : this(null, reasonString)

    override fun getDescription(context: Context): String =
        "The device must have only one profile active."

    @RequiresApi(Build.VERSION_CODES.M)
    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
        val userManager = apiContext.context.getSystemService(UserManager::class.java)
        val profiles = userManager?.userProfiles
        return if (profiles.orEmpty().size == 1) {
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
        private val defaultInstance = DeviceHasSingleProfile()

        override val descriptionRes: Int?
            get() = defaultInstance.descriptionRes

        override fun getDescription(context: Context): String =
            defaultInstance.getDescription(context)

        @RequiresApi(Build.VERSION_CODES.M)
        override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions =
            defaultInstance.evaluate(apiContext)
    }
}
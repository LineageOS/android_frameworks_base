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

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.UserHandle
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
 * Passes if a private profile exists on the device.
 *
 * Supports:
 * - Object-like usage in DSL: `precondition(HasPrivateProfile)`
 * - Instantiation with includeDisabled: `precondition(HasPrivateProfile(includeDisabled = true))`
 * - Instantiation with custom reason resource: `precondition(HasPrivateProfile(R.string.custom_reason))`
 * - Instantiation with custom reason string: `precondition(HasPrivateProfile("custom reason"))`
 * - Instantiation with both: `precondition(HasPrivateProfile(includeDisabled = true, reasonRes = R.string.custom_reason))`
 *
 * @throws IllegalArgumentException if both [reasonRes] and [reasonString] are provided.
 */
class HasPrivateProfile(
    includeDisabled: Boolean = false,
    @StringRes reasonRes: Int? = null,
    reasonString: String? = null
) : HasProfileOfType(includeDisabled, reasonRes, reasonString) {

    override val isSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

    override fun getDescription(context: Context) = "The device must have a private profile."

    @SuppressLint("NewApi")
    override suspend fun isProfileOfType(
        context: Context,
        parentUserManager: UserManager,
        userHandle: UserHandle
    ): Boolean {
        return try {
            val userContext = context.createContextAsUser(userHandle, 0)
            val userUserManager = userContext.getSystemService(UserManager::class.java)
            userUserManager?.isPrivateProfile == true
        } catch (_: SecurityException) {
            // createContextAsUser might throw SecurityException if not allowed,
            // but we should be allowed for profiles of current user.
            false
        }
    }

    companion object : Precondition {
        private val defaultInstance = HasPrivateProfile()

        override val descriptionRes: Int?
            get() = defaultInstance.descriptionRes

        override fun getDescription(context: Context): String =
            defaultInstance.getDescription(context)

        @RequiresApi(Build.VERSION_CODES.M)
        override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions =
            defaultInstance.evaluate(apiContext)
    }
}

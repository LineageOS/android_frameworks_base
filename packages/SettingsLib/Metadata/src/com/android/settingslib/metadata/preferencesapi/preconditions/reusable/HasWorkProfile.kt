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
import android.os.UserHandle
import android.os.UserManager
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.preconditions.ApiPreconditions
import com.android.settingslib.metadata.preferencesapi.preconditions.EnterpriseRestriction
import com.android.settingslib.metadata.preferencesapi.preconditions.Precondition

/**
 * Passes if a managed profile exists on the device.
 *
 * Supports:
 * - Object-like usage in DSL: `precondition(HasWorkProfile)`
 * - Instantiation with includeDisabled: `precondition(HasWorkProfile(includeDisabled = true))`
 * - Instantiation with custom reason resource: `precondition(HasWorkProfile(R.string.custom_reason))`
 * - Instantiation with custom reason string: `precondition(HasWorkProfile("custom reason"))`
 * - Instantiation with both: `precondition(HasWorkProfile(includeDisabled = true, reasonRes = R.string.custom_reason))`
 *
 * @throws IllegalArgumentException if both [reasonRes] and [reasonString] are provided.
 */
class HasWorkProfile(
    includeDisabled: Boolean = false,
    @StringRes reasonRes: Int? = null,
    reasonString: String? = null
) : HasProfileOfType(includeDisabled, reasonRes, reasonString) {

    override fun getDescription(context: Context) = "The device must have a work profile."

    @RequiresApi(Build.VERSION_CODES.N)
    override suspend fun isProfileOfType(
        context: Context,
        parentUserManager: UserManager,
        userHandle: UserHandle
    ): Boolean = parentUserManager.isManagedProfile(userHandle.identifier)

    override fun buildDisallowed(context: Context, reason: String): ApiPreconditions =
        EnterpriseRestriction(reason)

    override fun buildDisallowed(context: Context, @StringRes reasonRes: Int): ApiPreconditions =
        EnterpriseRestriction(reasonRes)

    companion object : Precondition {
        private val defaultInstance = HasWorkProfile()

        override val descriptionRes: Int?
            get() = defaultInstance.descriptionRes

        override fun getDescription(context: Context): String =
            defaultInstance.getDescription(context)

        @RequiresApi(Build.VERSION_CODES.N)
        override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions =
            defaultInstance.evaluate(apiContext)
    }
}

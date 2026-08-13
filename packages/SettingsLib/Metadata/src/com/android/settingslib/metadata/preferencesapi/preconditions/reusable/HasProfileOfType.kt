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
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.ApiPreconditions
import com.android.settingslib.metadata.preferencesapi.preconditions.Custom
import com.android.settingslib.metadata.preferencesapi.preconditions.Precondition
import com.android.settingslib.metadata.preferencesapi.preconditions.PreconditionStability

/**
 * Base precondition for checking if a profile of a specific type exists.
 *
 * Handles the profile iteration logic, `includeDisabled` filtering, and constructor parameter validation.
 */
abstract class HasProfileOfType(
    protected val includeDisabled: Boolean = false,
    @StringRes protected val reasonRes: Int? = null,
    protected val reasonString: String? = null
) : Precondition {

    init {
        require(reasonRes == null || reasonString == null) {
            "Cannot provide both reasonRes and reasonString"
        }
    }

    /** Whether this precondition is supported on the current device SDK level. */
    protected open val isSupported: Boolean get() = true

    /** Checks if the given [userHandle] is of the profile type this class is looking for. */
    protected abstract suspend fun isProfileOfType(
        context: Context,
        parentUserManager: UserManager,
        userHandle: UserHandle
    ): Boolean

    protected open fun buildDisallowed(context: Context, reason: String): ApiPreconditions =
        Custom(reason, PreconditionStability.UNSTABLE)

    protected open fun buildDisallowed(context: Context, @StringRes reasonRes: Int): ApiPreconditions =
        Custom(reasonRes, PreconditionStability.UNSTABLE)

    @RequiresApi(Build.VERSION_CODES.M)
    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
        if (!isSupported) {
            return buildDisallowed(apiContext)
        }

        val userManager = apiContext.context.getSystemService(UserManager::class.java)
        val profiles = if (includeDisabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            userManager?.allProfiles
        } else {
            userManager?.userProfiles
        }
        val hasProfile = userManager != null && profiles.orEmpty().any {
            isProfileOfType(apiContext.context, userManager, it)
        }

        return if (hasProfile) {
            Allowed
        } else {
            buildDisallowed(apiContext)
        }
    }

    private fun buildDisallowed(apiContext: ApiOperationContext): ApiPreconditions {
        return if (reasonRes != null) {
            buildDisallowed(apiContext.context, reasonRes)
        } else {
            buildDisallowed(apiContext.context, reasonString ?: getDescription(apiContext.context))
        }
    }
}

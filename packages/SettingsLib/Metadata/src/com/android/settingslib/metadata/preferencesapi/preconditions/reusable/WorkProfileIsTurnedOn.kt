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
import com.android.settingslib.metadata.preferencesapi.preconditions.EnterpriseRestriction
import com.android.settingslib.metadata.preferencesapi.preconditions.Precondition

/**
 * Passes if the work profile is active (not in quiet mode).
 *
 * Supports:
 * - Object-like usage in DSL: `precondition(WorkProfileIsTurnedOn)`
 * - Instantiation with a custom reason resource: `precondition(WorkProfileIsTurnedOn(R.string.custom_reason))`
 * - Instantiation with a custom reason string: `precondition(WorkProfileIsTurnedOn("custom reason"))`
 */
class WorkProfileIsTurnedOn private constructor(
    @StringRes private val reasonRes: Int? = null,
    private val reasonString: String? = null
) : Precondition {

    constructor() : this(null, null)

    constructor(@StringRes reasonRes: Int) : this(reasonRes, null)

    constructor(reasonString: String) : this(null, reasonString)

    override fun getDescription(context: Context) = "The work profile must be turned on."

    @RequiresApi(Build.VERSION_CODES.N)
    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
        val userManager = apiContext.context.getSystemService(UserManager::class.java)
        val workProfile = userManager?.userProfiles?.find { userManager.isManagedProfile(it.identifier) }
        return if (workProfile != null && !userManager.isQuietModeEnabled(workProfile)) {
            Allowed
        } else {
            if (reasonRes != null) {
                EnterpriseRestriction(reasonRes)
            } else {
                EnterpriseRestriction(reasonString ?: getDescription(apiContext.context))
            }
        }
    }

    companion object : Precondition {
        private val defaultInstance = WorkProfileIsTurnedOn()

        override val descriptionRes: Int?
            get() = defaultInstance.descriptionRes

        override fun getDescription(context: Context): String =
            defaultInstance.getDescription(context)

        @RequiresApi(Build.VERSION_CODES.N)
        override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions =
            defaultInstance.evaluate(apiContext)
    }
}
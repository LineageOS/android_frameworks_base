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
import androidx.annotation.StringRes
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.ApiPreconditions
import com.android.settingslib.metadata.preferencesapi.preconditions.EnterpriseRestriction
import com.android.settingslib.metadata.preferencesapi.preconditions.Precondition

/**
 * Precondition verifying that a specific user restriction is not enforced.
 *
 * Supports:
 * - Instantiation with restriction only:
 *   `precondition(NoUserRestriction(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT))`
 * - Instantiation with custom reason resource:
 *   `precondition(NoUserRestriction(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT,
 *   R.string.custom_reason))`
 * - Instantiation with custom reason string:
 *   `precondition(NoUserRestriction(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT, "custom reason"))`
 */
class NoUserRestriction
private constructor(
    private val userRestriction: String,
    @StringRes private val reasonRes: Int? = null,
    private val reasonString: String? = null,
) : Precondition {

    constructor(userRestriction: String) : this(userRestriction, null, null)

    constructor(
        userRestriction: String,
        @StringRes reasonRes: Int,
    ) : this(userRestriction, reasonRes, null)

    constructor(
        userRestriction: String,
        reasonString: String,
    ) : this(userRestriction, null, reasonString)

    override fun getDescription(context: Context): String =
        "User restriction '$userRestriction' must not be set."

    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
        val userManager = apiContext.context.getSystemService(UserManager::class.java)
        val isRestricted =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                userManager?.hasUserRestrictionForUser(userRestriction, apiContext.userHandle) == true
            } else {
                userManager?.hasUserRestriction(userRestriction) == true
            }
        return if (isRestricted) {
            if (reasonRes != null) {
                EnterpriseRestriction(reasonRes)
            } else {
                EnterpriseRestriction(reasonString ?: getDescription(apiContext.context))
            }
        } else {
            Allowed
        }
    }
}

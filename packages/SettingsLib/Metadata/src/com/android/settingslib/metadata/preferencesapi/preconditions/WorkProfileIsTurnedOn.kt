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
import android.os.Build
import android.os.UserManager
import androidx.annotation.RequiresApi
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext

/** Passes if the work profile is active (not in quiet mode). */
data object WorkProfileIsTurnedOn : Precondition {
    override fun getDescription(context: Context) = "The work profile must be turned on."

    @RequiresApi(Build.VERSION_CODES.N)
    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
        val userManager = apiContext.context.getSystemService(UserManager::class.java)
        val workProfile = userManager?.userProfiles?.find { userManager.isManagedProfile(it.identifier) }
        return if (workProfile != null && !userManager.isQuietModeEnabled(workProfile)) {
            Allowed
        } else {
            EnterpriseRestriction(getDescription(apiContext.context))
        }
    }
}

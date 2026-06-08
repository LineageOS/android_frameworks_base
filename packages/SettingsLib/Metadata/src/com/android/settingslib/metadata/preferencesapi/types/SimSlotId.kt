/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.settingslib.metadata.preferencesapi.types

import android.content.Context
import android.telephony.SubscriptionManager
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.R
import com.android.settingslib.metadata.preferencesapi.SafetyAnnotated
import com.android.settingslib.metadata.preferencesapi.safe
import com.android.settingslib.metadata.preferencesapi.unsafe

/** A valid sim slot ID. */
class SimSlotId : DirectFiniteOptionsType<String> {

    override val externalType: EType<String> = EType.String

    override fun getDescription(context: Context) =
        context.getString(R.string.sim_slot_id_type_description)

    override fun getKey(): String = "SimSlotId"

    override suspend fun getOptions(
        context: Context,
        apiContext: ApiContext,
    ): List<Pair<SafetyAnnotated<String>, SafetyAnnotated<String>>> {
        return try {
            val subscriptionManager = context.getSystemService(SubscriptionManager::class.java)
            subscriptionManager
                ?.activeSubscriptionInfoList
                ?.map { it.simSlotIndex.toString().safe() to it.displayName.toString().unsafe() }
                ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }
}

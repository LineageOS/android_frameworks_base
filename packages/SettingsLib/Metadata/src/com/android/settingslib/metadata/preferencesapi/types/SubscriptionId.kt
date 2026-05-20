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
import com.android.settingslib.metadata.KeyParametersSchema
import com.android.settingslib.metadata.preferencesapi.ApiDslValidationException
import com.android.settingslib.metadata.preferencesapi.types.AnyBoolean
import com.android.settingslib.metadata.preferencesapi.types.DirectFiniteOptionsType
import com.android.settingslib.metadata.preferencesapi.types.EType
import com.android.settingslib.metadata.preferencesapi.safe
import com.android.settingslib.metadata.preferencesapi.unsafe
import com.android.settingslib.metadata.preferencesapi.SafetyAnnotated

/** A subscription ID. */
// This is only open to allow the companion object to be created. Do not subclass.
open class SubscriptionId(
    private val includeActive: Boolean = true,
    private val includeInactive: Boolean = false,
) : DirectFiniteOptionsType<Int> {
    init {
        if (!includeActive || includeInactive) {
            throw ApiDslValidationException("SubscriptionId currently only supports active subscriptions.")
        }
    }

    override fun getParametersSchema() = KeyParametersSchema {
        parameter("includeActive", "Whether to include active subscriptions.", type = AnyBoolean)
        parameter(
            "includeInactive",
            "Whether to include inactive subscriptions.",
            type = AnyBoolean,
        )
    }

    override fun getParameters() =
        getParametersSchema()
            .prepare(
                buildMap {
                    includeActive.let { put("includeActive", if (it) "true" else "false") }
                    includeInactive.let { put("includeInactive", if (it) "true" else "false") }
                }
            )

    override val externalType: EType<Int> = EType.Int

    override fun getDescription(context: Context): String = "An ID of a network subscription"

    override fun getKey(): String = when {
        includeActive && includeInactive -> "SubscriptionId_ActiveAndInactive"
        includeActive -> "SubscriptionId_ActiveOnly"
        includeInactive -> "SubscriptionId_InactiveOnly"
        else -> "SubscriptionId_None"
    }

    override suspend fun getOptions(context: Context, apiContext: ApiContext): List<Pair<SafetyAnnotated<Int>, SafetyAnnotated<String>>> {
        return try {
            val subscriptionManager = context.getSystemService(SubscriptionManager::class.java)

            subscriptionManager.activeSubscriptionInfoList
                ?.map { it.subscriptionId.safe() to it.displayName.toString().unsafe() }
                ?.toList() ?: emptyList()
        } catch (e: UnsupportedOperationException) {
            // Do not support telephony subscriptions
            emptyList()
        }
    }

    companion object : SubscriptionId()
}
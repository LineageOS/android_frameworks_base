/*
 * Copyright (C) 2024 The Android Open Source Project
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
package com.android.credentialmanager

import android.content.Intent
import android.credentials.selection.CreateCredentialProviderData
import android.credentials.selection.DisabledProviderData
import android.credentials.selection.GetCredentialProviderData
import android.credentials.selection.ProviderData
import android.credentials.selection.RequestInfo
import android.util.Log
import android.view.autofill.AutofillManager
import com.android.credentialmanager.common.Constants.Constants.LOG_TAG

/**
 * Seam over the "read provider lists out of the launch intent" step.
 *
 * These reads deserialize a [android.content.pm.BaseParceledListSlice] whose backing Binder
 * retriever may already be released on a stale / re-fired intent, throwing
 * IllegalArgumentException("Attempt to transfer null list ...") (b/514933329).
 *
 * The step is extracted behind this interface purely for testability: [Intent] and [android.os.Bundle]
 * are final framework classes that can neither be faked (subclassed) nor made to reproduce that
 * Binder failure with real data, so tests inject a failing fake of this (owned) type instead of
 * mocking framework internals.
 */
interface ProviderListParser {

    /** Reads the enabled provider list. Can throw on a stale ParceledListSlice; guard callers. */
    @Throws(RuntimeException::class)
    fun readEnabled(intent: Intent, requestInfo: RequestInfo?): List<ProviderData>

    /** Reads the disabled provider list. Can throw on a stale ParceledListSlice; guard callers. */
    @Throws(RuntimeException::class)
    fun readDisabled(intent: Intent): List<DisabledProviderData>?

    /** Production implementation that reads directly from the launch intent's extras. */
    object Default : ProviderListParser {

        override fun readEnabled(intent: Intent, requestInfo: RequestInfo?): List<ProviderData> =
            when (requestInfo?.type) {
                RequestInfo.TYPE_CREATE ->
                    intent.extras?.getParcelableArrayList(
                        ProviderData.EXTRA_ENABLED_PROVIDER_DATA_LIST,
                        CreateCredentialProviderData::class.java
                    ) ?: emptyList()
                RequestInfo.TYPE_GET ->
                    getEnabledProviderDataList(intent)
                        ?: getEnabledProviderDataListFromAuthExtras(intent)
                        ?: emptyList()
                else -> {
                    Log.d(LOG_TAG, "Unrecognized request type: ${requestInfo?.type}")
                    emptyList()
                }
            }

        override fun readDisabled(intent: Intent): List<DisabledProviderData>? =
            intent.extras?.getParcelableArrayList(
                ProviderData.EXTRA_DISABLED_PROVIDER_DATA_LIST,
                DisabledProviderData::class.java
            )

        private fun getEnabledProviderDataList(intent: Intent): List<GetCredentialProviderData>? =
            intent.extras?.getParcelableArrayList(
                ProviderData.EXTRA_ENABLED_PROVIDER_DATA_LIST,
                GetCredentialProviderData::class.java
            )

        private fun getEnabledProviderDataListFromAuthExtras(
            intent: Intent
        ): List<GetCredentialProviderData>? =
            intent.getBundleExtra(AutofillManager.EXTRA_AUTH_STATE)
                ?.getParcelableArrayList(
                    ProviderData.EXTRA_ENABLED_PROVIDER_DATA_LIST,
                    GetCredentialProviderData::class.java
                )
    }
}

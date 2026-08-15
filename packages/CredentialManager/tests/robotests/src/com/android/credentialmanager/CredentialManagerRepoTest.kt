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

import android.content.Context
import android.content.Intent
import android.credentials.selection.DisabledProviderData
import android.credentials.selection.ProviderData
import android.credentials.selection.RequestInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.credentialmanager.common.DialogState
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Unit tests for [CredentialManagerRepo] focused on graceful handling of a stale
 * [android.content.pm.BaseParceledListSlice].
 *
 * Reading a provider list deserializes a ParceledListSlice whose backing Binder retriever may
 * already be released on a stale / re-fired intent, throwing
 * IllegalArgumentException("Attempt to transfer null list, did transfer finish?"). This used to
 * crash the whole process (b/514933329); the repo must instead degrade to
 * [DialogState.CANCELED_FOR_INITIALIZATION_ERROR].
 *
 * The failure is injected through a [FakeProviderListParser] (an owned seam) rather than by
 * mocking the framework Intent/Bundle, which are final and cannot reproduce the Binder failure.
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class CredentialManagerRepoTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun init_whenEnabledProviderListReadThrows_doesNotCrashAndCancels() {
        val repo = CredentialManagerRepo(
            context = context,
            intent = Intent(),
            isNewActivity = true,
            providerListParser = FakeProviderListParser(failOn = FailPoint.ENABLED),
        )

        assertThat(repo.initialUiState.dialogState)
            .isEqualTo(DialogState.CANCELED_FOR_INITIALIZATION_ERROR)
    }

    @Test
    fun init_whenDisabledProviderListReadThrows_doesNotCrashAndCancels() {
        val repo = CredentialManagerRepo(
            context = context,
            intent = Intent(),
            isNewActivity = true,
            providerListParser = FakeProviderListParser(failOn = FailPoint.DISABLED),
        )

        assertThat(repo.initialUiState.dialogState)
            .isEqualTo(DialogState.CANCELED_FOR_INITIALIZATION_ERROR)
    }

    private enum class FailPoint { ENABLED, DISABLED }

    /**
     * Fake parser that reproduces the stale-ParceledListSlice failure by throwing from the chosen
     * read, without touching any (unmockable) framework Intent/Bundle internals.
     */
    private class FakeProviderListParser(private val failOn: FailPoint) : ProviderListParser {
        override fun readEnabled(intent: Intent, requestInfo: RequestInfo?): List<ProviderData> {
            if (failOn == FailPoint.ENABLED) throw staleListException()
            return emptyList()
        }

        override fun readDisabled(intent: Intent): List<DisabledProviderData>? {
            if (failOn == FailPoint.DISABLED) throw staleListException()
            return emptyList()
        }
    }
}

private fun staleListException() =
    IllegalArgumentException("Attempt to transfer null list, did transfer finish?")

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
package com.android.systemui.accessibility.accessibilitymenu.settings.data

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Unit tests for [PreferenceRepositoryImpl]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class PreferenceRepositoryTest {

    private lateinit var context: Context
    private lateinit var repository: PreferenceRepository
    private lateinit var sharedPreferences: android.content.SharedPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        repository = PreferenceRepositoryImpl(context)
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
        sharedPreferences.edit().clear().apply()
    }

    @After
    fun tearDown() {
        sharedPreferences.edit().clear().apply()
    }

    @Test
    fun isLargeButtonsEnabledSync_defaultValue_returnsFalse() {
        assertThat(repository.isLargeButtonsEnabledSync()).isFalse()
    }

    @Test
    fun isLargeButtonsEnabledSync_whenTrue_returnsTrue() {
        sharedPreferences.edit().putBoolean(PreferenceRepository.KEY_LARGE_BUTTON, true).apply()

        assertThat(repository.isLargeButtonsEnabledSync()).isTrue()
    }

    @Test
    fun isLargeButtonsEnabled_multipleEmissions_flowEmitsAllChanges() = runBlocking {
        // Collect 3 emissions (initial false, true, false) reactively
        val emissionsDeferred =
            async(Dispatchers.Unconfined) { repository.isLargeButtonsEnabled.take(3).toList() }

        // State mutation 1
        sharedPreferences.edit().putBoolean(PreferenceRepository.KEY_LARGE_BUTTON, true).apply()

        // Delay to ensure the true emission isn't conflated and dropped
        delay(50)

        // State mutation 2
        sharedPreferences.edit().putBoolean(PreferenceRepository.KEY_LARGE_BUTTON, false).apply()

        // Await with a safety timeout for the 3 emissions to complete
        val emissions = withTimeout(2000) { emissionsDeferred.await() }

        assertThat(emissions).containsExactly(false, true, false).inOrder()
    }
}

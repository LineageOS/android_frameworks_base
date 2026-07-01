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

package com.android.settingslib.service

import android.Manifest
import android.content.Context
import android.os.OutcomeReceiver
import android.service.settings.preferences.GetValueRequest
import android.service.settings.preferences.GetValueResult
import android.service.settings.preferences.SetValueRequest
import android.service.settings.preferences.SetValueResult
import android.service.settings.preferences.SettingsPreferenceValue
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.metadata.FixedArrayMap
import com.android.settingslib.metadata.PreferenceScreenMetadataFactory
import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.robotests.R
import com.android.settingslib.testutils.GraphTestUtils
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.function.Consumer
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class SettingsPreferenceServiceTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var service: SettingsPreferenceService

    private val screenKey = "screen_key"
    private val prefKey = "preference_key"
    private val otherPrefKey = "other_preference_key"
    private val dummyScreenKey = "dummy_screen_key"

    @Before
    fun setUp() {
        // Reset registry
        PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap()
        PreferenceScreenRegistry.apiContextGenerator = { context ->
            GraphTestUtils.MockApiContext(context)
        }

        // Setup service
        service = Robolectric.setupService(SettingsPreferenceService::class.java)

        // Grant permissions for set operations
        val shadowApp = shadowOf(context as android.app.Application)
        shadowApp.grantPermissions(
            Manifest.permission.WRITE_SYSTEM_PREFERENCES,
            Manifest.permission.INTERACT_ACROSS_USERS,
            Manifest.permission.INTERACT_ACROSS_PROFILES,
        )
    }

    private fun setupRegistryWithEagerFactory() {
        PreferenceScreenRegistry.apiPreferenceScreenFactories =
            FixedArrayMap(
                1,
                Consumer { initializer ->
                    initializer.put(
                        screenKey,
                        PreferenceScreenMetadataFactory { context ->
                            GraphTestUtils.createApiFirstScreenWithWrapper(
                                screenKey,
                                R.string.preference_purpose,
                                prefKey,
                                otherPrefKey,
                            )
                        },
                    )
                },
            )
    }

    @Test
    fun onGetPreferenceValue_standardRequest_succeeds() {
        // Instantiate screen immediately to populate map (standard way doesn't need resolution
        // though, but handler needs screen)
        val screen =
            GraphTestUtils.createApiFirstScreenWithWrapper(
                screenKey,
                R.string.preference_purpose,
                prefKey,
                otherPrefKey,
            )
        GraphTestUtils.setRegistryFactories(screen)

        val request = GetValueRequest.Builder(screenKey, prefKey).build()
        val latch = CountDownLatch(COUNTDOWN_LATCH)
        var result: GetValueResult? = null

        service.onGetPreferenceValue(
            request,
            object : OutcomeReceiver<GetValueResult, Exception> {
                override fun onResult(r: GetValueResult) {
                    result = r
                    latch.countDown()
                }

                override fun onError(e: Exception) {
                    latch.countDown()
                }
            },
        )

        latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertThat(result).isNotNull()
        assertThat(result!!.resultCode).isEqualTo(GetValueResult.RESULT_OK)
        assertThat(result!!.value?.booleanValue)
            .isTrue() // Default is true in createApiFirstScreenWithWrapper
    }

    @Test
    fun onGetPreferenceValue_combinedKey_succeeds() {
        val screen =
            GraphTestUtils.createApiFirstScreenWithWrapper(
                screenKey,
                R.string.preference_purpose,
                prefKey,
                otherPrefKey,
            )
        GraphTestUtils.setRegistryFactories(screen)

        // Pass combined key in preferenceKey, and dummy in screenKey
        val combinedKey = "$screenKey/$prefKey"
        val request = GetValueRequest.Builder(dummyScreenKey, combinedKey).build()
        val latch = CountDownLatch(COUNTDOWN_LATCH)
        var result: GetValueResult? = null

        service.onGetPreferenceValue(
            request,
            object : OutcomeReceiver<GetValueResult, Exception> {
                override fun onResult(r: GetValueResult) {
                    result = r
                    latch.countDown()
                }

                override fun onError(e: Exception) {
                    latch.countDown()
                }
            },
        )

        latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertThat(result).isNotNull()
        assertThat(result!!.resultCode).isEqualTo(GetValueResult.RESULT_OK)
        assertThat(result!!.value?.booleanValue).isTrue()
    }

    @Test
    fun onGetPreferenceValue_resolvedKey_succeeds() {
        // Use eager factory so screen is NOT instantiated initially
        setupRegistryWithEagerFactory()

        // Pass only preferenceKey, and dummy in screenKey
        val request = GetValueRequest.Builder(dummyScreenKey, prefKey).build()
        val latch = CountDownLatch(COUNTDOWN_LATCH)
        var result: GetValueResult? = null

        service.onGetPreferenceValue(
            request,
            object : OutcomeReceiver<GetValueResult, Exception> {
                override fun onResult(r: GetValueResult) {
                    result = r
                    latch.countDown()
                }

                override fun onError(e: Exception) {
                    latch.countDown()
                }
            },
        )

        latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertThat(result).isNotNull()
        assertThat(result!!.resultCode).isEqualTo(GetValueResult.RESULT_OK)
        assertThat(result!!.value?.booleanValue).isTrue()
    }

    @Test
    fun onSetPreferenceValue_standardRequest_succeeds() {
        val screen =
            GraphTestUtils.createApiFirstScreenWithWrapper(
                screenKey,
                R.string.preference_purpose,
                prefKey,
                otherPrefKey,
            )
        GraphTestUtils.setRegistryFactories(screen)

        val value =
            SettingsPreferenceValue.Builder(SettingsPreferenceValue.TYPE_BOOLEAN)
                .setBooleanValue(false)
                .build()
        val request = SetValueRequest.Builder(screenKey, prefKey, value).build()
        val latch = CountDownLatch(COUNTDOWN_LATCH)
        var result: SetValueResult? = null

        service.onSetPreferenceValue(
            request,
            object : OutcomeReceiver<SetValueResult, Exception> {
                override fun onResult(r: SetValueResult) {
                    result = r
                    latch.countDown()
                }

                override fun onError(e: Exception) {
                    latch.countDown()
                }
            },
        )

        latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertThat(result).isNotNull()
        assertThat(result!!.resultCode).isEqualTo(SetValueResult.RESULT_OK)
    }

    @Test
    fun onSetPreferenceValue_combinedKey_succeeds() {
        val screen =
            GraphTestUtils.createApiFirstScreenWithWrapper(
                screenKey,
                R.string.preference_purpose,
                prefKey,
                otherPrefKey,
            )
        GraphTestUtils.setRegistryFactories(screen)

        val value =
            SettingsPreferenceValue.Builder(SettingsPreferenceValue.TYPE_BOOLEAN)
                .setBooleanValue(false)
                .build()
        val combinedKey = "$screenKey/$prefKey"
        val request = SetValueRequest.Builder(dummyScreenKey, combinedKey, value).build()
        val latch = CountDownLatch(COUNTDOWN_LATCH)
        var result: SetValueResult? = null

        service.onSetPreferenceValue(
            request,
            object : OutcomeReceiver<SetValueResult, Exception> {
                override fun onResult(r: SetValueResult) {
                    result = r
                    latch.countDown()
                }

                override fun onError(e: Exception) {
                    latch.countDown()
                }
            },
        )

        latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertThat(result).isNotNull()
        assertThat(result!!.resultCode).isEqualTo(SetValueResult.RESULT_OK)
    }

    @Test
    fun onSetPreferenceValue_resolvedKey_succeeds() {
        setupRegistryWithEagerFactory()

        val value =
            SettingsPreferenceValue.Builder(SettingsPreferenceValue.TYPE_BOOLEAN)
                .setBooleanValue(false)
                .build()
        val request = SetValueRequest.Builder(dummyScreenKey, prefKey, value).build()
        val latch = CountDownLatch(COUNTDOWN_LATCH)
        var result: SetValueResult? = null

        service.onSetPreferenceValue(
            request,
            object : OutcomeReceiver<SetValueResult, Exception> {
                override fun onResult(r: SetValueResult) {
                    result = r
                    latch.countDown()
                }

                override fun onError(e: Exception) {
                    latch.countDown()
                }
            },
        )

        latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertThat(result).isNotNull()
        assertThat(result!!.resultCode).isEqualTo(SetValueResult.RESULT_OK)
    }

    private companion object {
        const val COUNTDOWN_LATCH = 1
        const val TIMEOUT_SECONDS = 5L
    }
}

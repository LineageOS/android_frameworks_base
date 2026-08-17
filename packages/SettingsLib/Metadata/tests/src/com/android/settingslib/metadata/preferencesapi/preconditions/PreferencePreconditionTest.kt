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
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.FixedArrayMap
import com.android.settingslib.metadata.IntroducedVersion.API_BAKLAVA
import com.android.settingslib.metadata.PreferenceScreenMetadataFactory
import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.Stability
import com.android.settingslib.metadata.preferencesapi.category.Category
import com.android.settingslib.metadata.preferencesapi.types.AnyBoolean
import com.android.settingslib.metadata.preferencesapi.types.AnyInt
import com.android.settingslib.metadata.preferencesapi.types.AnyString
import com.android.settingslib.metadata.test.R
import com.android.settingslib.preference.PreferenceFragment
import com.google.common.truth.Truth.assertThat
import java.util.function.Consumer
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@RunWith(AndroidJUnit4::class)
class PreferencePreconditionTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val apiContext = mock<ApiContext>()
    private val apiOperationContext =
        ApiOperationContext(
            context = context,
            apiContext = apiContext,
            parameters = ValidatedKeyParameters.EMPTY,
        )

    @Before
    fun setUp() {
        PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap()
        PreferenceScreenRegistry.uiPreferenceScreenFactories = FixedArrayMap()
        PreferenceScreenRegistry.clearForTesting()
        PreferenceScreenRegistry.apiContextGenerator = { apiContext }
    }

    @After
    fun tearDown() {
        PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap()
        PreferenceScreenRegistry.uiPreferenceScreenFactories = FixedArrayMap()
        PreferenceScreenRegistry.clearForTesting()
    }

    private fun registerScreen(screenKey: String, screen: PreferencesApiScreen) {
        val testFactories =
            FixedArrayMap<String, PreferenceScreenMetadataFactory>(
                1,
                Consumer { initializer ->
                    initializer.put(screenKey, PreferenceScreenMetadataFactory { screen })
                },
            )
        PreferenceScreenRegistry.apiPreferenceScreenFactories = testFactories
    }

    @Test
    fun evaluate_whenPreferenceValueMatches_returnsTrue() = runTest {
        val screenKey = "screen_key"
        val prefKey = "pref_key"
        val screen =
            object :
                PreferencesApiScreen(
                    key = screenKey,
                    topLevelSettingsCategory = Category.SYSTEM,
                    fragment = PreferenceFragment::class,
                    purpose = R.string.preference_screen_purpose,
                ) {
                init {
                    preference(
                        key = prefKey,
                        purpose = R.string.preference_purpose1,
                        type = AnyBoolean,
                        introducedVersion = API_BAKLAVA,
                    ) {
                        get { execute { true } }
                    }
                }
            }
        registerScreen(screenKey, screen)

        val precondition = IsEqualToPreferencePrecondition(key = prefKey, value = true)

        assertThat(precondition.evaluate(apiOperationContext)).isTrue()
    }

    @Test
    fun evaluate_whenPreferenceValueDoesNotMatch_returnsFalse() = runTest {
        val screenKey = "screen_key"
        val prefKey = "pref_key"
        val screen =
            object :
                PreferencesApiScreen(
                    key = screenKey,
                    topLevelSettingsCategory = Category.SYSTEM,
                    fragment = PreferenceFragment::class,
                    purpose = R.string.preference_screen_purpose,
                ) {
                init {
                    preference(
                        key = prefKey,
                        purpose = R.string.preference_purpose1,
                        type = AnyBoolean,
                        introducedVersion = API_BAKLAVA,
                    ) {
                        get { execute { false } }
                    }
                }
            }
        registerScreen(screenKey, screen)

        val precondition = IsEqualToPreferencePrecondition(key = prefKey, value = true)

        assertThat(precondition.evaluate(apiOperationContext)).isFalse()
    }

    @Test
    fun evaluate_whenPreferenceScreenNotFound_returnsFalse() = runTest {
        val precondition = IsEqualToPreferencePrecondition(key = "unknown_pref_key", value = true)

        assertThat(precondition.evaluate(apiOperationContext)).isFalse()
    }

    @Test
    fun evaluate_whenPreferenceNotFoundInScreen_returnsFalse() = runTest {
        val screenKey = "screen_key"
        val screen =
            object :
                PreferencesApiScreen(
                    key = screenKey,
                    topLevelSettingsCategory = Category.SYSTEM,
                    fragment = PreferenceFragment::class,
                    purpose = R.string.preference_screen_purpose,
                ) {
                init {
                    preference(
                        key = "existing_pref",
                        purpose = R.string.preference_purpose1,
                        type = AnyBoolean,
                        introducedVersion = API_BAKLAVA,
                    ) {
                        get { execute { true } }
                    }
                }
            }
        registerScreen(screenKey, screen)
        // Manually register mapping to point to screenKey, but the preference is not in the screen
        PreferenceScreenRegistry.registerPreferenceToScreenMapping("missing_pref", screenKey)

        val precondition = IsEqualToPreferencePrecondition(key = "missing_pref", value = true)

        assertThat(precondition.evaluate(apiOperationContext)).isFalse()
    }

    @Test
    fun evaluate_withDifferentTypes_matchesCorrectly() = runTest {
        val screenKey = "screen_key"
        val intPrefKey = "int_pref"
        val stringPrefKey = "string_pref"
        val screen =
            object :
                PreferencesApiScreen(
                    key = screenKey,
                    topLevelSettingsCategory = Category.SYSTEM,
                    fragment = PreferenceFragment::class,
                    purpose = R.string.preference_screen_purpose,
                ) {
                init {
                    preference(
                        key = intPrefKey,
                        purpose = R.string.preference_purpose1,
                        type = AnyInt,
                        introducedVersion = API_BAKLAVA,
                    ) {
                        get { execute { 42 } }
                    }

                    preference(
                        key = stringPrefKey,
                        purpose = R.string.preference_purpose2,
                        type = AnyString,
                        introducedVersion = API_BAKLAVA,
                    ) {
                        get { execute { "hello" } }
                    }
                }
            }
        registerScreen(screenKey, screen)

        val intMatch = IsEqualToPreferencePrecondition(key = intPrefKey, value = 42)
        val intMismatch = IsEqualToPreferencePrecondition(key = intPrefKey, value = 99)
        val stringMatch = IsEqualToPreferencePrecondition(key = stringPrefKey, value = "hello")
        val stringMismatch = IsEqualToPreferencePrecondition(key = stringPrefKey, value = "world")

        assertThat(intMatch.evaluate(apiOperationContext)).isTrue()
        assertThat(intMismatch.evaluate(apiOperationContext)).isFalse()
        assertThat(stringMatch.evaluate(apiOperationContext)).isTrue()
        assertThat(stringMismatch.evaluate(apiOperationContext)).isFalse()
    }

    @Test
    fun getStability_whenPreferenceExists_returnsPreferenceStability() = runTest {
        val screenKey = "screen_key"
        val stablePrefKey = "stable_pref"
        val unstablePrefKey = "unstable_pref"
        val screen =
            object :
                PreferencesApiScreen(
                    key = screenKey,
                    topLevelSettingsCategory = Category.SYSTEM,
                    fragment = PreferenceFragment::class,
                    purpose = R.string.preference_screen_purpose,
                ) {
                init {
                    preference(
                        key = stablePrefKey,
                        purpose = R.string.preference_purpose1,
                        type = AnyBoolean,
                        introducedVersion = API_BAKLAVA,
                    ) {
                        stability(Stability.STABLE_UNTIL_APK_UPDATE)
                        get { execute { true } }
                    }

                    preference(
                        key = unstablePrefKey,
                        purpose = R.string.preference_purpose2,
                        type = AnyBoolean,
                        introducedVersion = API_BAKLAVA,
                    ) {
                        stability(Stability.UNSTABLE)
                        get { execute { true } }
                    }
                }
            }
        registerScreen(screenKey, screen)

        val stablePrecondition = IsEqualToPreferencePrecondition(key = stablePrefKey, value = true)
        val unstablePrecondition =
            IsEqualToPreferencePrecondition(key = unstablePrefKey, value = true)

        assertThat(stablePrecondition.getStability(apiOperationContext))
            .isEqualTo(Stability.STABLE_UNTIL_APK_UPDATE)
        assertThat(unstablePrecondition.getStability(apiOperationContext))
            .isEqualTo(Stability.UNSTABLE)
    }

    @Test
    fun getStability_whenPreferenceNotFound_returnsUnstable() = runTest {
        val precondition = IsEqualToPreferencePrecondition(key = "unknown_pref_key", value = true)

        assertThat(precondition.getStability(apiOperationContext)).isEqualTo(Stability.UNSTABLE)
    }

    @Test
    fun preferenceValue_isEqualTo_createsIsEqualToPreferencePrecondition() {
        val precondition = preferenceValue("test_key").isEqualTo("expected_value")

        assertThat(precondition).isInstanceOf(IsEqualToPreferencePrecondition::class.java)
        val equalToPrecondition = precondition as IsEqualToPreferencePrecondition
        assertThat(equalToPrecondition.value).isEqualTo("expected_value")
    }

    @Test
    fun preferenceValue_withKeyParameters_createsIsEqualToPreferencePrecondition() {
        val keyParameters = ValidatedKeyParameters.EMPTY
        val precondition = preferenceValue("test_key", keyParameters).isEqualTo(123)

        assertThat(precondition).isInstanceOf(IsEqualToPreferencePrecondition::class.java)
        val equalToPrecondition = precondition as IsEqualToPreferencePrecondition
        assertThat(equalToPrecondition.value).isEqualTo(123)
    }

    @Test
    fun preferenceValue_dsl_evaluatesCorrectly() = runTest {
        val screenKey = "screen_key"
        val prefKey = "pref_key"
        val screen =
            object :
                PreferencesApiScreen(
                    key = screenKey,
                    topLevelSettingsCategory = Category.SYSTEM,
                    fragment = PreferenceFragment::class,
                    purpose = R.string.preference_screen_purpose,
                ) {
                init {
                    preference(
                        key = prefKey,
                        purpose = R.string.preference_purpose1,
                        type = AnyString,
                        introducedVersion = API_BAKLAVA,
                    ) {
                        get { execute { "active" } }
                    }
                }
            }
        registerScreen(screenKey, screen)

        val activePrecondition = preferenceValue(prefKey).isEqualTo("active")
        val inactivePrecondition = preferenceValue(prefKey).isEqualTo("inactive")

        assertThat(activePrecondition.evaluate(apiOperationContext)).isTrue()
        assertThat(inactivePrecondition.evaluate(apiOperationContext)).isFalse()
    }
}


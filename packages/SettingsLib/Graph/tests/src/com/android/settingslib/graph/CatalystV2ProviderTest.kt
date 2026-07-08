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

package com.android.settingslib.graph

import android.app.Application
import android.content.Context
import android.os.Bundle
import android.platform.test.flag.junit.SetFlagsRule
import com.android.settingslib.graph.proto.PreconditionStability as PreconditionStabilityProto
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.catalyst.flags.Flags
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.ipc.ApiPermissionChecker
import com.android.settingslib.metadata.*
import com.android.settingslib.metadata.preferencesapi.*
import com.android.settingslib.metadata.preferencesapi.category.Category
import com.android.settingslib.metadata.preferencesapi.preconditions.Custom
import com.android.settingslib.metadata.preferencesapi.types.AnyString
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CatalystV2ProviderTest {
    @get:Rule
    val setFlagsRule = SetFlagsRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val application: Application = context.applicationContext as Application

    private val readPermissionChecker = object : ApiPermissionChecker<Any> {
        override fun hasPermission(application: Application, callingPid: Int, callingUid: Int, request: Any) = true
    }
    private val setPreferencesPermissionChecker = object : ApiPermissionChecker<SetPreferencesRequest> {
        override fun hasPermission(application: Application, callingPid: Int, callingUid: Int, request: SetPreferencesRequest) = true
    }

    private lateinit var service: CatalystV2Provider
    private lateinit var originalFactories: FixedArrayMap<String, PreferenceScreenMetadataFactory>

    @Before
    fun setUp() {
        setFlagsRule.enableFlags(Flags.FLAG_SETTINGS_CATALYST_INFRA_UPDATE_26Q4)
        PreferenceScreenRegistry.clearForTesting()
        originalFactories = PreferenceScreenRegistry.apiPreferenceScreenFactories
        PreferenceScreenRegistry.apiContextGenerator = { _ ->
            object : ApiContext {
                override fun getString(resId: Int): String = "fake_string"
            }
        }
        service = LocalCatalystV2Provider(
            application,
            readPermissionChecker,
            setPreferencesPermissionChecker
        )
    }

    @After
    fun tearDown() {
        PreferenceScreenRegistry.apiPreferenceScreenFactories = originalFactories
        PreferenceScreenRegistry.clearForTesting()
    }

    private fun setupFakeScreens() {
        val screenKey = "test_screen"
        val screenFactory = PreferenceScreenMetadataFactory { _ ->
            object : PreferencesApiScreen(
                key = screenKey,
                topLevelSettingsCategory = Category.SYSTEM,
                spaRoutePrefix = "test_route",
                purpose = 1,
            ) {
                init {
                    preference(
                        key = "pref1",
                        purpose = 1,
                        type = AnyString,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                        tags("tag1")
                        get { execute { "val1" } }
                    }
                    preference(
                        key = "pref2",
                        purpose = 1,
                        type = AnyString,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                        tags("tag2")
                        get { execute { "val2" } }
                    }
                }
            }
        }

        PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap(1) { initializer ->
            initializer.put(screenKey, screenFactory)
        }
    }

    private fun setupFakeScreenWithManyPreferences(count: Int) {
        val screenKey = "test_screen"
        val screenFactory = PreferenceScreenMetadataFactory { _ ->
            object : PreferencesApiScreen(
                key = screenKey,
                topLevelSettingsCategory = Category.SYSTEM,
                spaRoutePrefix = "test_route",
                purpose = 1,
            ) {
                init {
                    for (i in 1..count) {
                        val key = String.format("pref_%03d", i)
                        preference(
                            key = key,
                            purpose = 1,
                            type = AnyString,
                            introducedVersion = IntroducedVersion.API_BAKLAVA,
                        ) {
                            sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                            get { execute { "val$i" } }
                        }
                    }
                }
            }
        }
        PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap(1) { initializer ->
            initializer.put(screenKey, screenFactory)
        }
    }

    @Test
    fun getPreferences_emptyFilters_matchesAll() {
        runBlocking {
            setupFakeScreens()
            val request = GetPreferencesRequest(
                includeFilters = emptySet(),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = false,
                pageToken = null
            )

            val response = service.getPreferences(request)

            assertThat(response.preferences).hasSize(2)
            val keys = response.preferences.map { it.definition.key }
            assertThat(keys).containsExactly("pref1", "pref2")
        }
    }

    @Test
    fun getPreferences_includeFilter_matchesSpecificKey() {
        runBlocking {
            setupFakeScreens()
            val request = GetPreferencesRequest(
                includeFilters = setOf(GetPreferencesFilter(preferenceKey = "pref1")),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = false,
                pageToken = null
            )

            val response = service.getPreferences(request)

            assertThat(response.preferences).hasSize(1)
            assertThat(response.preferences.first().definition.key).isEqualTo("pref1")
        }
    }

    @Test
    fun getPreferences_includeFilter_matchesSpecificTag() {
        runBlocking {
            setupFakeScreens()
            val request = GetPreferencesRequest(
                includeFilters = setOf(GetPreferencesFilter(preferenceKey = null, tag = "tag2")),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = false,
                pageToken = null
            )

            val response = service.getPreferences(request)

            assertThat(response.preferences).hasSize(1)
            assertThat(response.preferences.first().definition.key).isEqualTo("pref2")
        }
    }

    @Test
    fun getPreferences_excludeFilter_excludesSpecificKey() {
        runBlocking {
            setupFakeScreens()
            val request = GetPreferencesRequest(
                includeFilters = emptySet(),
                excludeFilters = setOf(GetPreferencesFilter(preferenceKey = "pref1")),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = false,
                pageToken = null
            )

            val response = service.getPreferences(request)

            assertThat(response.preferences).hasSize(1)
            assertThat(response.preferences.first().definition.key).isEqualTo("pref2")
        }
    }

    @Test
    fun getPreferences_invalidFiltersIgnored() {
        runBlocking {
            setupFakeScreens()
            // Invalid filter: has parameters but no preferenceKey
            val invalidFilter = GetPreferencesFilter(
                preferenceKey = null,
                parametersMaps = setOf(ParametersMap.ofStatic(mapOf("param" to "val")))
            )
            val request = GetPreferencesRequest(
                includeFilters = setOf(invalidFilter),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = false,
                pageToken = null
            )

            val response = service.getPreferences(request)

            // Invalid filter is ignored, resulting in empty include filters, which matches all
            assertThat(response.preferences).hasSize(2)
        }
    }

    @Test
    fun getPreferences_pagination_works() {
        runBlocking {
            setupFakeScreenWithManyPreferences(120)

            // Request 1: First page
            val request1 = GetPreferencesRequest(
                includeFilters = emptySet(),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = false,
                pageToken = null
            )
            val response1 = service.getPreferences(request1)

            assertThat(response1.preferences).hasSize(99)
            val token = response1.nextPageToken
            assertThat(token).isNotNull()

            // Request 2: Second page
            val request2 = GetPreferencesRequest(
                includeFilters = emptySet(),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = false,
                pageToken = token
            )
            val response2 = service.getPreferences(request2)

            assertThat(response2.preferences).hasSize(21)
            assertThat(response2.nextPageToken).isNull()

            val allKeys = response1.preferences.map { it.definition.key } +
                    response2.preferences.map { it.definition.key }

            assertThat(allKeys.toSet()).hasSize(120)
        }
    }

    @Test
    fun getPreferences_pagination_filtersChanged_throwsException() {
        runBlocking {
            setupFakeScreenWithManyPreferences(120)

            // Request 1: First page with no filters
            val request1 = GetPreferencesRequest(
                includeFilters = emptySet(),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = false,
                pageToken = null
            )
            val response1 = service.getPreferences(request1)
            val token = response1.nextPageToken
            assertThat(token).isNotNull()

            // Request 2: Second page but with different filters
            val request2 = GetPreferencesRequest(
                includeFilters = setOf(GetPreferencesFilter(preferenceKey = "pref_001")),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = false,
                pageToken = token
            )

            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    service.getPreferences(request2)
                }
            }
        }
    }

    @Test
    fun getPreferences_pagination_deletedCursor_resumesCorrectly() {
        runBlocking {
            setupFakeScreenWithManyPreferences(120)

            // Request 1: First page (0-99)
            val request1 = GetPreferencesRequest(
                includeFilters = emptySet(),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = false,
                pageToken = null
            )
            val response1 = service.getPreferences(request1)
            val token = response1.nextPageToken
            assertThat(token).isNotNull()

            // The last processed key was "pref_099".
            // We delete pref_099 by registering a new screen without it.
            val screenKey = "test_screen"
            val screenFactory = PreferenceScreenMetadataFactory { _ ->
                object : PreferencesApiScreen(
                    key = screenKey,
                    topLevelSettingsCategory = Category.SYSTEM,
                    spaRoutePrefix = "test_route",
                    purpose = 1,
                ) {
                    init {
                        for (i in 1..120) {
                            if (i == 99) continue
                            val key = String.format("pref_%03d", i)
                            preference(
                                key = key,
                                purpose = 1,
                                type = AnyString,
                                introducedVersion = IntroducedVersion.API_BAKLAVA,
                            ) {
                                sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                                get { execute { "val$i" } }
                            }
                        }
                    }
                }
            }
            PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap(1) { initializer ->
                initializer.put(screenKey, screenFactory)
            }

            // Request 2: Second page with the old token
            val request2 = GetPreferencesRequest(
                includeFilters = emptySet(),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = false,
                pageToken = token
            )
            val response2 = service.getPreferences(request2)

            // It should resume from "pref_100" and return 21 items (pref_100..pref_120)
            assertThat(response2.preferences).hasSize(21)
            val keys = response2.preferences.map { it.definition.key }
            assertThat(keys).containsExactly(
                "pref_100", "pref_101", "pref_102", "pref_103", "pref_104", "pref_105",
                "pref_106", "pref_107", "pref_108", "pref_109", "pref_110",
                "pref_111", "pref_112", "pref_113", "pref_114", "pref_115",
                "pref_116", "pref_117", "pref_118", "pref_119", "pref_120"
            )
        }
    }

    @Test
    fun getPreferences_parameterizedScreen_propagatesParams() {
        runBlocking {
            val screenKey = "param_screen"
            val schema = KeyParametersSchema {
                parameter("param1", "test_purpose", required = true, type = AnyString)
            }
            val screenFactory = object : PreferenceScreenMetadataParameterizedFactory {
                override val parametersSchema: KeyParametersSchema = schema

                override fun createWithKeyParameters(context: Context, keyParameters: ValidatedKeyParameters): PreferenceScreenMetadata {
                    return object : PreferencesApiScreen(
                        key = screenKey,
                        topLevelSettingsCategory = Category.SYSTEM,
                        purpose = 1,
                    ) {
                        init {
                            this.parametersSchema = schema
                            initializeParameters(keyParameters)
                            preference(
                                key = "pref1",
                                purpose = 1,
                                type = AnyString,
                                introducedVersion = IntroducedVersion.API_BAKLAVA,
                            ) {
                                sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                                get { execute { "val1" } }
                            }
                        }
                    }
                }

                override fun keyParameters(context: Context, apiContext: ApiContext): Flow<ValidatedKeyParameters> {
                    return flowOf(schema.prepare("param1" to "val1"))
                }

                override fun create(context: Context, args: Bundle): PreferenceScreenMetadata = createWithKeyParameters(context, schema.prepare(args))
                override fun parameters(context: Context): Flow<Bundle> = emptyFlow()
                override fun create(context: Context): PreferenceScreenMetadata = createWithKeyParameters(context, schema.prepareEmpty())
            }

            PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap(1) { initializer ->
                initializer.put(screenKey, screenFactory)
            }

            val request = GetPreferencesRequest(
                includeFilters = emptySet(),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = true,
                preconditionsIncluded = false,
                pageToken = null
            )

            val response = service.getPreferences(request)

            val pref = response.preferences.first { it.definition.key == "pref1" }
            val paramsSchema = pref.definition.params
            assertThat(paramsSchema).isNotNull()
            assertThat(paramsSchema!!.params).containsKey("param1")
            val paramSchema = paramsSchema.params["param1"]!!
            assertThat(paramSchema.type.typeSpecKey).isEqualTo(AnyString.getKey())
        }
    }

    @Test
    fun getPreferences_preconditionStability_mappedCorrectly() {
        runBlocking {
            val screenKey = "precond_screen"
            val screenFactory = PreferenceScreenMetadataFactory { _ ->
                object : PreferencesApiScreen(
                    key = screenKey,
                    topLevelSettingsCategory = Category.SYSTEM,
                    spaRoutePrefix = "test_route",
                    purpose = 1,
                ) {
                    init {
                        precondition("stable_precond") {
                            Custom("reason1", com.android.settingslib.metadata.preferencesapi.preconditions.PreconditionStability.STABLE_UNTIL_APK_UPDATE)
                        }
                        precondition("unstable_precond") {
                            Custom("reason2", com.android.settingslib.metadata.preferencesapi.preconditions.PreconditionStability.UNSTABLE)
                        }
                        preference(
                            key = "pref1",
                            purpose = 1,
                            type = AnyString,
                            introducedVersion = IntroducedVersion.API_BAKLAVA,
                        ) {
                            sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                            get { execute { "val1" } }
                        }
                    }
                }
            }
            PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap(1) { initializer ->
                initializer.put(screenKey, screenFactory)
            }

            val request = GetPreferencesRequest(
                includeFilters = emptySet(),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = true,
                pageToken = null
            )

            val response = service.getPreferences(request)

            assertThat(response.preconditions).hasSize(2)
            val stablePrecond = response.preconditions.first { it.definition.preconditionKey == "stable_precond" }
            val unstablePrecond = response.preconditions.first { it.definition.preconditionKey == "unstable_precond" }

            val stableInst = stablePrecond.instances?.first()
            val unstableInst = unstablePrecond.instances?.first()

            assertThat(stableInst?.stabilityLevel).isEqualTo(PreconditionStabilityProto.STABLE_UNTIL_APK_UPDATE.number)
            assertThat(unstableInst?.stabilityLevel).isEqualTo(PreconditionStabilityProto.UNSTABLE.number)
        }
    }

    @Test
    fun getPreferences_readPermissionDenied_returnsNullValue() {
        runBlocking {
            val screenKey = "test_screen"
            val screenFactory = PreferenceScreenMetadataFactory { _ ->
                object : PreferencesApiScreen(
                    key = screenKey,
                    topLevelSettingsCategory = Category.SYSTEM,
                    spaRoutePrefix = "test_route",
                    purpose = 1,
                ) {
                    init {
                        preference(
                            key = "pref_secure",
                            purpose = 1,
                            type = AnyString,
                            introducedVersion = IntroducedVersion.API_BAKLAVA,
                        ) {
                            sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                            get {
                                permissions("com.fake.permission")
                                execute { "secure_val" }
                            }
                        }
                    }
                }
            }
            PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap(1) { initializer ->
                initializer.put(screenKey, screenFactory)
            }

            val request = GetPreferencesRequest(
                includeFilters = setOf(GetPreferencesFilter(preferenceKey = "pref_secure")),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
                typeSpecsIncluded = false,
                preconditionsIncluded = false,
                pageToken = null
            )

            val response = service.getPreferences(request)
            val pref = response.preferences.first { it.definition.key == "pref_secure" }
            val inst = pref.instances?.first()
            assertThat(inst?.value).isNull()
        }
    }

    @Test
    fun getTypeSpecs_allFilters_returnsTypeSpecs() {
        runBlocking {
            setupFakeScreens()

            val request = GetTypeSpecsRequest(
                filter = GetTypeSpecsFilter.allKeysAllParameters(),
                includeDynamicData = false
            )

            val response = service.getTypeSpecs(request)

            assertThat(response.typeSpecs).isNotEmpty()
            val anyStringType = response.typeSpecs.firstOrNull { it.definition.typeSpecKey == "AnyString" }
            assertThat(anyStringType).isNotNull()
        }
    }

    @Test
    fun setPreferences_writablePreference_updatesValue() {
        var writtenValue: String? = null
        val screenKey = "test_screen"
        val screenFactory = PreferenceScreenMetadataFactory { _ ->
            object : PreferencesApiScreen(
                key = screenKey,
                topLevelSettingsCategory = Category.SYSTEM,
                spaRoutePrefix = "test_route",
                purpose = 1,
            ) {
                init {
                    preference(
                        key = "pref_writable",
                        purpose = 1,
                        type = AnyString,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                        get { execute { "val" } }
                        set {
                            execute { value ->
                                writtenValue = value
                            }
                        }
                    }
                }
            }
        }
        PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap(1) { initializer ->
            initializer.put(screenKey, screenFactory)
        }

        val request = SetPreferencesRequest(
            requests = listOf(
                SetPreferenceRequest(
                    preferenceKey = "$screenKey/pref_writable",
                    value = BasicValue.ofString("new_val")
                )
            )
        )

        service.setPreferences(request)

        assertThat(writtenValue).isEqualTo("new_val")
    }
}

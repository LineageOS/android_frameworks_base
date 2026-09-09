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
import android.content.ContextWrapper
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.graph.proto.PreconditionStability as PreconditionStabilityProto
import com.android.settingslib.ipc.ApiPermissionChecker
import com.android.settingslib.metadata.FixedArrayMap
import com.android.settingslib.metadata.IntroducedVersion
import com.android.settingslib.metadata.KeyParametersSchema
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.metadata.PreferenceScreenMetadataFactory
import com.android.settingslib.metadata.PreferenceScreenMetadataParameterizedFactory
import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.metadata.SettingsApiCallerSource
import com.android.settingslib.metadata.SettingsApiCallerSourceContext
import com.android.settingslib.metadata.SettingsApiOperationType
import com.android.settingslib.metadata.SettingsApiProviderMetricsLogger
import com.android.settingslib.metadata.SettingsApiResult
import com.android.settingslib.metadata.SensitivityLevel
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.Stability
import com.android.settingslib.metadata.preferencesapi.category.Category
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.safe
import com.android.settingslib.metadata.preferencesapi.preconditions.Custom
import com.android.settingslib.metadata.preferencesapi.preconditions.DisabledByDeviceConfiguration
import com.android.settingslib.metadata.preferencesapi.types.AnyBoolean
import com.android.settingslib.metadata.preferencesapi.types.AnyInt
import com.android.settingslib.metadata.preferencesapi.types.AnyString
import com.android.settingslib.metadata.preferencesapi.types.clearCache
import com.android.settingslib.metadata.preferencesapi.types.GeneratedValue
import com.android.settingslib.metadata.preferencesapi.types.GeneratedParameterType
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CatalystV2ProviderTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val application: Application = context.applicationContext as Application

    private val readPermissionChecker =
        object : ApiPermissionChecker<Any> {
            override fun hasPermission(
                application: Application,
                callingPid: Int,
                callingUid: Int,
                request: Any,
            ) = true
        }
    private val setPreferencesPermissionChecker =
        object : ApiPermissionChecker<SetPreferencesRequest> {
            override fun hasPermission(
                application: Application,
                callingPid: Int,
                callingUid: Int,
                request: SetPreferencesRequest,
            ) = true
        }

    private lateinit var service: CatalystV2Provider
    private lateinit var originalFactories: FixedArrayMap<String, PreferenceScreenMetadataFactory>

    private var prefStringVal: String = ""
    private var prefIntVal: Int = 0
    private var prefBoolVal: Boolean = false

    @Before
    fun setUp() {
        PreferenceScreenRegistry.clearForTesting()
        clearCache()
        originalFactories = PreferenceScreenRegistry.apiPreferenceScreenFactories
        PreferenceScreenRegistry.apiContextGenerator = { _ ->
            object : ApiContext {
                override fun getString(resId: Int): String = "fake_string"
            }
        }
        service =
            LocalCatalystV2Provider(
                application,
                readPermissionChecker,
                setPreferencesPermissionChecker,
            )
    }

    @After
    fun tearDown() {
        PreferenceScreenRegistry.apiPreferenceScreenFactories = originalFactories
        PreferenceScreenRegistry.clearForTesting()
        clearCache()
    }

    private fun setupFakeScreens() {
        val screenKey = "test_screen"
        val screenFactory = PreferenceScreenMetadataFactory { _ ->
            object :
                PreferencesApiScreen(
                    key = screenKey,
                    topLevelSettingsCategory = Category.SYSTEM,
                    spaRoutePrefix = "test_route",
                    purpose = 1,
                ) {
                init {
                    precondition("stable_precond") {
                        Custom("stable", Stability.STABLE_UNTIL_APK_UPDATE)
                    }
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

        PreferenceScreenRegistry.apiPreferenceScreenFactories =
            FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }
    }

    private fun setupFakeScreensForSetPreferences() {
        prefStringVal = ""
        prefIntVal = 0
        prefBoolVal = false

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
                        key = "pref_with_set_string",
                        purpose = 1,
                        type = AnyString,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                        tags("tag1")
                        get { execute { prefStringVal } }
                        set { execute { value -> prefStringVal = value } }
                    }
                    preference(
                        key = "pref_without_set",
                        purpose = 1,
                        type = AnyString,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                        tags("tag2")
                        get { execute { "val1" } }
                    }
                    preference(
                        key = "pref_precond_failing",
                        purpose = 1,
                        type = AnyString,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                        precondition("Disabled") {
                            DisabledByDeviceConfiguration("Preference disabled due to missing device")
                        }
                        get { execute { "val2" } }
                        set { execute { } }
                    }
                    preference(
                        key = "pref_value_precond_failing",
                        purpose = 1,
                        type = AnyString,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                        get { execute { "val3" } }
                        set {
                            valuePrecondition("Value should be formatted") { value ->
                                if (value == "invalid_val") {
                                    Custom("Wrong formatted value", Stability.UNSTABLE)
                                } else {
                                    Allowed
                                }
                            }
                            execute { }
                        }
                    }
                    preference(
                        key = "pref_sensitivity_deep_link_only",
                        purpose = 1,
                        type = AnyString,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.DEEP_LINK_ONLY)
                        get { execute { "val4" } }
                        set { execute { } }
                    }
                    preference(
                        key = "pref_sensitivity_requires_confirmation",
                        purpose = 1,
                        type = AnyString,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.REQUIRES_CONFIRMATION)
                        get { execute { "val5" } }
                        set { execute { } }
                    }
                    preference(
                        key = "pref_sensitivity_do_not_expose",
                        purpose = 1,
                        type = AnyString,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.DO_NOT_EXPOSE)
                        get { execute { "val6" } }
                        set { execute { } }
                    }
                    preference(
                        key = "pref_permission_denied",
                        purpose = 1,
                        type = AnyString,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                        get { execute { "val7" } }
                        set {
                            permissions("com.nonexistent.permission")
                            execute { }
                        }
                    }
                    preference(
                        key = "pref_with_set_int",
                        purpose = 1,
                        type = AnyInt,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                        get { execute { prefIntVal } }
                        set { execute { value -> prefIntVal = value } }
                    }
                    preference(
                        key = "pref_with_set_bool",
                        purpose = 1,
                        type = AnyBoolean,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                        get { execute { prefBoolVal } }
                        set { execute { value -> prefBoolVal = value } }
                    }
                    preference(
                        key = "pref_throwing",
                        purpose = 1,
                        type = AnyString,
                        introducedVersion = IntroducedVersion.API_BAKLAVA,
                    ) {
                        sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                        get { execute { "val8" } }
                        set {
                            execute {
                                throw RuntimeException("Validation error")
                            }
                        }
                    }
                }
            }
        }

        PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap(1) { initializer ->
            initializer.put(screenKey, screenFactory)
        }
        PreferenceScreenRegistry.registerPreferenceToScreenMapping(
            "pref_with_set_string",
            screenKey
        )
        PreferenceScreenRegistry.registerPreferenceToScreenMapping("pref_without_set", screenKey)
        PreferenceScreenRegistry.registerPreferenceToScreenMapping(
            "pref_precond_failing",
            screenKey
        )
        PreferenceScreenRegistry.registerPreferenceToScreenMapping(
            "pref_value_precond_failing",
            screenKey
        )
        PreferenceScreenRegistry.registerPreferenceToScreenMapping(
            "pref_sensitivity_deep_link_only",
            screenKey
        )
        PreferenceScreenRegistry.registerPreferenceToScreenMapping(
            "pref_sensitivity_requires_confirmation",
            screenKey
        )
        PreferenceScreenRegistry.registerPreferenceToScreenMapping(
            "pref_sensitivity_do_not_expose",
            screenKey
        )
        PreferenceScreenRegistry.registerPreferenceToScreenMapping(
            "pref_permission_denied",
            screenKey
        )
        PreferenceScreenRegistry.registerPreferenceToScreenMapping("pref_with_set_int", screenKey)
        PreferenceScreenRegistry.registerPreferenceToScreenMapping("pref_with_set_bool", screenKey)
        PreferenceScreenRegistry.registerPreferenceToScreenMapping("pref_throwing", screenKey)
    }

    private fun setupFakeScreenWithManyPreferences(count: Int) {
        val screenKey = "test_screen"
        val screenFactory = PreferenceScreenMetadataFactory { _ ->
            object :
                PreferencesApiScreen(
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
        PreferenceScreenRegistry.apiPreferenceScreenFactories =
            FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }
    }

    @Test
    fun getPreferences_emptyFilters_matchesAll() {
        runBlocking {
            setupFakeScreens()
            val request =
                GetPreferencesRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = false,
                    pageToken = null,
                )

            val response = service.getPreferences(request, 0, 0)

            assertThat(response.preferences).hasSize(2)
            val keys = response.preferences.map { it.definition.key }
            assertThat(keys).containsExactly("pref1", "pref2")
        }
    }

    @Test
    fun getPreferences_includeFilter_matchesSpecificKey() {
        runBlocking {
            setupFakeScreens()
            val request =
                GetPreferencesRequest(
                    includeFilters = setOf(GetFilter(key = "pref1")),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = false,
                    pageToken = null,
                )

            val response = service.getPreferences(request, 0, 0)

            assertThat(response.preferences).hasSize(1)
            assertThat(response.preferences.first().definition.key).isEqualTo("pref1")
        }
    }

    @Test
    fun getPreferences_includeFilter_matchesSpecificTag() {
        runBlocking {
            setupFakeScreens()
            val request =
                GetPreferencesRequest(
                    includeFilters = setOf(GetFilter(key = null, tag = "tag2")),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = false,
                    pageToken = null,
                )

            val response = service.getPreferences(request, 0, 0)

            assertThat(response.preferences).hasSize(1)
            assertThat(response.preferences.first().definition.key).isEqualTo("pref2")
        }
    }

    @Test
    fun getPreferences_excludeFilter_excludesSpecificKey() {
        runBlocking {
            setupFakeScreens()
            val request =
                GetPreferencesRequest(
                    includeFilters = emptySet(),
                    excludeFilters = setOf(GetFilter(key = "pref1")),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = false,
                    pageToken = null,
                )

            val response = service.getPreferences(request, 0, 0)

            assertThat(response.preferences).hasSize(1)
            assertThat(response.preferences.first().definition.key).isEqualTo("pref2")
        }
    }

    @Test
    fun getPreferences_invalidFiltersIgnored() {
        runBlocking {
            setupFakeScreens()
            // Invalid filter: has parameters but no preferenceKey
            val invalidFilter =
                GetFilter(
                    key = null,
                    parametersMaps = setOf(ParametersMap.ofStatic(mapOf("param" to "val"))),
                )
            val request =
                GetPreferencesRequest(
                    includeFilters = setOf(invalidFilter),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = false,
                    pageToken = null,
                )

            val response = service.getPreferences(request, 0, 0)

            // Invalid filter is ignored, resulting in empty include filters, which matches all
            assertThat(response.preferences).hasSize(2)
        }
    }

    @Test
    fun getPreferences_pagination_works() {
        runBlocking {
            setupFakeScreenWithManyPreferences(120)

            // Request 1: First page
            val request1 =
                GetPreferencesRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = false,
                    pageToken = null,
                )
            val response1 = service.getPreferences(request1, 0, 0)

            assertThat(response1.preferences).hasSize(99)
            val token = response1.nextPageToken
            assertThat(token).isNotNull()

            // Request 2: Second page
            val request2 =
                GetPreferencesRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = false,
                    pageToken = token,
                )
            val response2 = service.getPreferences(request2, 0, 0)

            assertThat(response2.preferences).hasSize(21)
            assertThat(response2.nextPageToken).isNull()

            val allKeys =
                response1.preferences.map { it.definition.key } +
                    response2.preferences.map { it.definition.key }

            assertThat(allKeys.toSet()).hasSize(120)
        }
    }

    @Test
    fun getPreferences_pagination_filtersChanged_throwsException() {
        runBlocking {
            setupFakeScreenWithManyPreferences(120)

            // Request 1: First page with no filters
            val request1 =
                GetPreferencesRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = false,
                    pageToken = null,
                )
            val response1 = service.getPreferences(request1, 0, 0)
            val token = response1.nextPageToken
            assertThat(token).isNotNull()

            // Request 2: Second page but with different filters
            val request2 =
                GetPreferencesRequest(
                    includeFilters = setOf(GetFilter(key = "pref_01")),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = false,
                    pageToken = token,
                )

            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { service.getPreferences(request2, 0, 0) }
            }
        }
    }

    @Test
    fun getPreferences_pagination_deletedCursor_resumesCorrectly() {
        runBlocking {
            setupFakeScreenWithManyPreferences(120)

            // Request 1: First page (0-99)
            val request1 =
                GetPreferencesRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = false,
                    pageToken = null,
                )
            val response1 = service.getPreferences(request1, 0, 0)
            val token = response1.nextPageToken
            assertThat(token).isNotNull()

            // The last processed key was "pref_099".
            // We delete pref_099 by registering a new screen without it.
            val screenKey = "test_screen"
            val screenFactory = PreferenceScreenMetadataFactory { _ ->
                object :
                    PreferencesApiScreen(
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
            PreferenceScreenRegistry.apiPreferenceScreenFactories =
                FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }

            // Request 2: Second page with the old token
            val request2 =
                GetPreferencesRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = false,
                    pageToken = token,
                )
            val response2 = service.getPreferences(request2, 0, 0)

            // It should resume from "pref_100" and return 21 items (pref_100..pref_120)
            assertThat(response2.preferences).hasSize(21)
            val keys = response2.preferences.map { it.definition.key }
            assertThat(keys)
                .containsExactly(
                    "pref_100",
                    "pref_101",
                    "pref_102",
                    "pref_103",
                    "pref_104",
                    "pref_105",
                    "pref_106",
                    "pref_107",
                    "pref_108",
                    "pref_109",
                    "pref_110",
                    "pref_111",
                    "pref_112",
                    "pref_113",
                    "pref_114",
                    "pref_115",
                    "pref_116",
                    "pref_117",
                    "pref_118",
                    "pref_119",
                    "pref_120",
                )
        }
    }

    @Test
    fun getPreferences_parameterizedScreen_propagatesParams() {
        runBlocking {
            val screenKey = "param_screen"
            val paramType =
                GeneratedParameterType("test_purpose") {
                    listOf(
                        GeneratedValue("val1".safe(), "desc1".safe()),
                    )
                }
            val schema = KeyParametersSchema {
                parameter("param1", "test_purpose", required = true, type = paramType)
            }
            val screenFactory =
                object : PreferenceScreenMetadataParameterizedFactory {
                    override val parametersSchema: KeyParametersSchema = schema

                    override fun createWithKeyParameters(
                        context: Context,
                        keyParameters: ValidatedKeyParameters,
                    ): PreferenceScreenMetadata {
                        return object :
                            PreferencesApiScreen(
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

                    override fun keyParameters(
                        context: Context,
                        apiContext: ApiContext,
                    ): Flow<ValidatedKeyParameters> {
                        return flowOf(schema.prepare("param1" to "val1"))
                    }

                    override fun create(context: Context, args: Bundle): PreferenceScreenMetadata =
                        createWithKeyParameters(context, schema.prepare(args))

                    override fun parameters(context: Context): Flow<Bundle> = emptyFlow()

                    override fun create(context: Context): PreferenceScreenMetadata =
                        createWithKeyParameters(context, schema.prepareEmpty())
                }

            PreferenceScreenRegistry.apiPreferenceScreenFactories =
                FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }

            val request =
                GetPreferencesRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = true,
                    preconditionsIncluded = false,
                    pageToken = null,
                )

            val response = service.getPreferences(request, 0, 0)

            val pref = response.preferences.first { it.definition.key == "pref1" }
            val paramsSchema = pref.definition.params
            assertThat(paramsSchema).isNotNull()
            assertThat(paramsSchema!!.params).containsKey("param1")
            val paramSchema = paramsSchema.params["param1"]!!
            assertThat(paramSchema.type.typeSpecKey).isEqualTo(paramType.getKey())
        }
    }

    @Test
    fun getPreferences_preconditionStability_mappedCorrectly() {
        runBlocking {
            val screenKey = "precond_screen"
            val screenFactory = PreferenceScreenMetadataFactory { _ ->
                object :
                    PreferencesApiScreen(
                        key = screenKey,
                        topLevelSettingsCategory = Category.SYSTEM,
                        spaRoutePrefix = "test_route",
                        purpose = 1,
                    ) {
                    init {
                        precondition("stable_precond") {
                            Custom("reason1", Stability.STABLE_UNTIL_APK_UPDATE)
                        }
                        precondition("unstable_precond") { Custom("reason2", Stability.UNSTABLE) }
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
            PreferenceScreenRegistry.apiPreferenceScreenFactories =
                FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }

            val request =
                GetPreferencesRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = true,
                    pageToken = null,
                )

            val response = service.getPreferences(request, 0, 0)

            assertThat(response.preconditions).hasSize(2)
            val stablePrecond =
                response.preconditions.first { it.definition.preconditionKey == "stable_precond" }
            val unstablePrecond =
                response.preconditions.first { it.definition.preconditionKey == "unstable_precond" }

            val stableInst = stablePrecond.instances?.first()
            val unstableInst = unstablePrecond.instances?.first()

            assertThat(stableInst?.stabilityLevel)
                .isEqualTo(PreconditionStabilityProto.STABLE_UNTIL_APK_UPDATE.number)
            assertThat(unstableInst?.stabilityLevel)
                .isEqualTo(PreconditionStabilityProto.UNSTABLE.number)
        }
    }

    @Test
    fun getScreens_includeFilter_matchesSpecificKey() {
        runBlocking {
            setupFakeScreens()
            val request =
                GetScreensRequest(
                    includeFilters = setOf(GetFilter(key = "test_screen")),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                )

            val response = service.getScreens(request, 0, 0)

            assertThat(response.screens).hasSize(1)
            assertThat(response.screens.first().definition.key).isEqualTo("test_screen")
        }
    }

    @Test
    fun getScreens_excludeFilter_excludesSpecificKey() {
        runBlocking {
            setupFakeScreens()
            val request =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = setOf(GetFilter(key = "test_screen")),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                )

            val response = service.getScreens(request, 0, 0)

            assertThat(response.screens).isEmpty()
        }
    }

    @Test
    fun getScreens_excludeFilter_excludesSpecificParams() {
        runBlocking {
            val screenKey = "param_screen"
            val paramType =
                GeneratedParameterType("test_purpose") {
                    listOf(
                        GeneratedValue("val1".safe(), "desc1".safe()),
                        GeneratedValue("val2".safe(), "desc2".safe()),
                    )
                }
            val schema = KeyParametersSchema {
                parameter("param1", "test_purpose", required = true, type = paramType)
            }
            val screenFactory =
                object : PreferenceScreenMetadataParameterizedFactory {
                    override val parametersSchema: KeyParametersSchema = schema

                    override fun createWithKeyParameters(
                        context: Context,
                        keyParameters: ValidatedKeyParameters,
                    ): PreferenceScreenMetadata {
                        return object :
                            PreferencesApiScreen(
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
                                    get { execute { "val_" + keyParameters.values["param1"] } }
                                }
                            }
                        }
                    }

                    override fun keyParameters(
                        context: Context,
                        apiContext: ApiContext,
                    ): Flow<ValidatedKeyParameters> {
                        return flowOf(
                            schema.prepare("param1" to "val1"),
                            schema.prepare("param1" to "val2"),
                        )
                    }

                    override fun create(context: Context, args: Bundle): PreferenceScreenMetadata =
                        createWithKeyParameters(context, schema.prepare(args))

                    override fun parameters(context: Context): Flow<Bundle> = emptyFlow()

                    override fun create(context: Context): PreferenceScreenMetadata =
                        createWithKeyParameters(context, schema.prepareEmpty())
                }

            PreferenceScreenRegistry.apiPreferenceScreenFactories =
                FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }

            val request =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters =
                        setOf(
                            GetFilter(
                                key = "param_screen",
                                parametersMaps =
                                    setOf(ParametersMap.ofStatic(mapOf("param1" to "val2"))),
                            )
                        ),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = false,
                    includePreconditions = false,
                    pageToken = null,
                )

            val response = service.getScreens(request, 0, 0)

            assertThat(response.screens).hasSize(1)
            assertThat(response.screens.first().definition.key).isEqualTo("param_screen")

            assertThat(response.preferences).hasSize(1)
            val pref = response.preferences.first()
            assertThat(pref.definition.key).isEqualTo("pref1")

            // Should only contain the instance for val1, because val2 was excluded
            assertThat(pref.instances).hasSize(1)
            val inst = pref.instances!!.first()
            assertThat(inst.value).isEqualTo(BasicValue.ofString("val_val1"))
            assertThat(inst.parametersMap?.toStringMap()).containsExactly("param1", "val1")
        }
    }

    @Test
    fun getScreens_parameterizedScreen_includeDynamicData_resolvesAllParametersAndPreconditions() {
        runBlocking {
            val screenKey = "param_precond_screen"
            val paramType =
                GeneratedParameterType("param_precond_test_purpose") {
                    listOf(
                        GeneratedValue("pkg_allowed".safe(), "desc1".safe()),
                        GeneratedValue("pkg_disallowed".safe(), "desc2".safe()),
                    )
                }
            val schema = KeyParametersSchema {
                parameter("package_name", "param_precond_test_purpose", required = true, type = paramType)
            }
            val screenFactory =
                object : PreferenceScreenMetadataParameterizedFactory {
                    override val parametersSchema: KeyParametersSchema = schema

                    override fun createWithKeyParameters(
                        context: Context,
                        keyParameters: ValidatedKeyParameters,
                    ): PreferenceScreenMetadata {
                        return object :
                            PreferencesApiScreen(
                                key = screenKey,
                                topLevelSettingsCategory = Category.SYSTEM,
                                purpose = 1,
                            ) {
                            init {
                                this.parametersSchema = schema
                                initializeParameters(keyParameters)
                                preference(
                                    key = "pref_param",
                                    purpose = 1,
                                    type = AnyBoolean,
                                    introducedVersion = IntroducedVersion.API_BAKLAVA,
                                ) {
                                    sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                                    precondition("pref_access_precond") {
                                        val pkg = parameters["package_name"]
                                        if (pkg == "pkg_disallowed") {
                                            Custom("disallowed_for_pkg", Stability.UNSTABLE)
                                        } else {
                                            Allowed
                                        }
                                    }
                                    get { execute { true } }
                                }
                            }
                        }
                    }

                    override fun keyParameters(
                        context: Context,
                        apiContext: ApiContext,
                    ): Flow<ValidatedKeyParameters> {
                        return flowOf(
                            schema.prepare("package_name" to "pkg_allowed"),
                            schema.prepare("package_name" to "pkg_disallowed"),
                        )
                    }

                    override fun create(context: Context, args: Bundle): PreferenceScreenMetadata =
                        createWithKeyParameters(context, schema.prepare(args))

                    override fun parameters(context: Context): Flow<Bundle> = emptyFlow()

                    override fun create(context: Context): PreferenceScreenMetadata =
                        createWithKeyParameters(context, schema.prepareEmpty())
                }

            PreferenceScreenRegistry.apiPreferenceScreenFactories =
                FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }

            val request =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                )

            val response = service.getScreens(request, 0, 0)

            assertThat(response.screens).hasSize(1)
            val screen = response.screens.first()
            assertThat(screen.definition.key).isEqualTo(screenKey)

            assertThat(response.preferences).hasSize(1)
            val pref = response.preferences.first()
            assertThat(pref.definition.key).isEqualTo("pref_param")
            assertThat(pref.instances).hasSize(2)
            assertThat(pref.instances!!.map { it.parametersMap?.toStringMap() })
                .containsExactly(
                    mapOf("package_name" to "pkg_allowed"),
                    mapOf("package_name" to "pkg_disallowed"),
                )

            assertThat(response.preconditions).isNotEmpty()
            val precond =
                response.preconditions.first { it.definition.description == "pref_access_precond" }
            assertThat(precond.instances).hasSize(2)
            val allowedInstance =
                precond.instances!!.find {
                    it.parametersMap?.toStringMap() == mapOf("package_name" to "pkg_allowed")
                }
            assertThat(allowedInstance?.allowed).isTrue()
            val disallowedInstance =
                precond.instances!!.find {
                    it.parametersMap?.toStringMap() == mapOf("package_name" to "pkg_disallowed")
                }
            assertThat(disallowedInstance?.allowed).isFalse()
            assertThat(disallowedInstance?.disallowedReason).isEqualTo("disallowed_for_pkg")
        }
    }

    @Test
    fun getScreens_parameterizedScreen_metadataOnly_evaluatesSingleRepresentativeParameter() {
        runBlocking {
            val screenKey = "param_precond_screen"
            val paramType =
                GeneratedParameterType("param_precond_test_purpose") {
                    listOf(
                        GeneratedValue("pkg_allowed".safe(), "desc1".safe()),
                        GeneratedValue("pkg_disallowed".safe(), "desc2".safe()),
                    )
                }
            val schema = KeyParametersSchema {
                parameter("package_name", "param_precond_test_purpose", required = true, type = paramType)
            }
            val screenFactory =
                object : PreferenceScreenMetadataParameterizedFactory {
                    override val parametersSchema: KeyParametersSchema = schema

                    override fun createWithKeyParameters(
                        context: Context,
                        keyParameters: ValidatedKeyParameters,
                    ): PreferenceScreenMetadata {
                        return object :
                            PreferencesApiScreen(
                                key = screenKey,
                                topLevelSettingsCategory = Category.SYSTEM,
                                purpose = 1,
                            ) {
                            init {
                                this.parametersSchema = schema
                                initializeParameters(keyParameters)
                                preference(
                                    key = "pref_param",
                                    purpose = 1,
                                    type = AnyBoolean,
                                    introducedVersion = IntroducedVersion.API_BAKLAVA,
                                ) {
                                    sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                                    get { execute { true } }
                                }
                            }
                        }
                    }

                    override fun keyParameters(
                        context: Context,
                        apiContext: ApiContext,
                    ): Flow<ValidatedKeyParameters> {
                        return flowOf(
                            schema.prepare("package_name" to "pkg_allowed"),
                            schema.prepare("package_name" to "pkg_disallowed"),
                        )
                    }

                    override fun create(context: Context, args: Bundle): PreferenceScreenMetadata =
                        createWithKeyParameters(context, schema.prepare(args))

                    override fun parameters(context: Context): Flow<Bundle> = emptyFlow()

                    override fun create(context: Context): PreferenceScreenMetadata =
                        createWithKeyParameters(context, schema.prepareEmpty())
                }

            PreferenceScreenRegistry.apiPreferenceScreenFactories =
                FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }

            val request =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = false,
                    includePreferences = false,
                    includeTypeSpecs = false,
                    includePreconditions = false,
                    pageToken = null,
                )

            val response = service.getScreens(request, 0, 0)

            assertThat(response.screens).hasSize(1)
            val screen = response.screens.first()
            assertThat(screen.definition.key).isEqualTo(screenKey)
            assertThat(response.preferences).isEmpty()
        }
    }

    @Test
    fun getScreens_excludeDynamicData_returnsNoInstances() {
        runBlocking {
            setupFakeScreens()
            val request =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = false,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                )

            val response = service.getScreens(request, 0, 0)

            assertThat(response.screens).hasSize(1)

            // Preferences should be present but have no instances
            assertThat(response.preferences).hasSize(2)
            for (pref in response.preferences) {
                assertThat(pref.instances).isNull()
            }

            // Preconditions should be present but have no instances
            assertThat(response.preconditions).isNotEmpty()
            for (precond in response.preconditions) {
                assertThat(precond.instances).isNull()
            }

            // Type specs should be present but have no instances
            assertThat(response.typeSpecs).isNotEmpty()
            for (typeSpec in response.typeSpecs) {
                assertThat(typeSpec.instances).isEmpty()
            }
        }
    }

    @Test
    fun getScreens_excludePreferences_returnsNoPreferences() {
        runBlocking {
            setupFakeScreens()
            val request =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = false,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                )

            val response = service.getScreens(request, 0, 0)

            assertThat(response.screens).hasSize(1)
            assertThat(response.preferences).isEmpty()
        }
    }

    @Test
    fun getScreens_underLimit_returnsSinglePage() {
        runBlocking {
            setupManyFakeScreens(15)

            val request =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                )
            val response = service.getScreens(request, 0, 0)

            assertThat(response.screens).hasSize(15)
            assertThat(response.nextPageToken).isNull()

            val allKeys = response.screens.map { it.definition.key }
            assertThat(allKeys).hasSize(15)
            assertThat(allKeys.toSet()).hasSize(15)
        }
    }

    @Test
    fun getScreens_pagination_works() {
        runBlocking {
            // We need to exceed 1000 preferences to trigger pagination.
            // Screen 1: 600 prefs
            // Screen 2: 500 prefs
            // Screen 3: 100 prefs
            val screenToPrefCount = mapOf("screen_1" to 600, "screen_2" to 500, "screen_3" to 100)
            setupFakeScreensWithPrefs(screenToPrefCount)

            // Request 1: First page
            val request1 =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                )
            val response1 = service.getScreens(request1, 0, 0)

            // Page 1 should contain screen_1 (600 prefs)
            // It should NOT contain screen_2 because screen_1 + screen_2 = 1100 prefs >= 1000 limit
            assertThat(response1.screens).hasSize(1)
            assertThat(response1.screens.first().definition.key).isEqualTo("screen_1")
            assertThat(response1.preferences).hasSize(600)

            val token = response1.nextPageToken
            assertThat(token).isNotNull()

            // Request 2: Second page
            val request2 =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = token,
                )
            val response2 = service.getScreens(request2, 0, 0)

            // Page 2 should contain screen_2 (500 prefs) and screen_3 (100 prefs)
            // Total prefs in Page 2 = 600
            assertThat(response2.screens).hasSize(2)
            val screenKeys = response2.screens.map { it.definition.key }
            assertThat(screenKeys).containsExactly("screen_2", "screen_3")
            assertThat(response2.preferences).hasSize(600)
            assertThat(response2.nextPageToken).isNull()
        }
    }

    private fun setupFakeScreensWithTags() {
        val screenKey = "test_screen"
        val screenFactory = PreferenceScreenMetadataFactory { _ ->
            object :
                PreferencesApiScreen(
                    key = screenKey,
                    topLevelSettingsCategory = Category.SYSTEM,
                    spaRoutePrefix = "test_route",
                    purpose = 1,
                ) {
                init {
                    tags("screen_tag1")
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
        PreferenceScreenRegistry.apiPreferenceScreenFactories =
            FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }
    }

    @Test
    fun getScreens_includeFilter_matchesSpecificTag() {
        runBlocking {
            setupFakeScreensWithTags()
            val request =
                GetScreensRequest(
                    includeFilters = setOf(GetFilter(key = null, tag = "screen_tag1")),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                )

            val response = service.getScreens(request, 0, 0)

            assertThat(response.screens).hasSize(1)
            assertThat(response.screens.first().definition.key).isEqualTo("test_screen")
        }
    }

    @Test
    fun getScreens_includeTypeSpecs_false_returnsNoTypeSpecs() {
        runBlocking {
            setupFakeScreens()
            val request =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = false,
                    includePreconditions = true,
                    pageToken = null,
                )

            val response = service.getScreens(request, 0, 0)

            assertThat(response.screens).hasSize(1)
            assertThat(response.typeSpecs).isEmpty()
        }
    }

    @Test
    fun getScreens_includePreconditions_false_returnsNoPreconditions() {
        runBlocking {
            setupFakeScreens()
            val request =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = false,
                    pageToken = null,
                )

            val response = service.getScreens(request, 0, 0)

            assertThat(response.screens).hasSize(1)
            assertThat(response.preconditions).isEmpty()
        }
    }

    @Test
    fun getScreens_includePreconditionsInstanceDataForMetadata_evaluatesScreenAndAccessPreconditionsOnly() {
        runBlocking {
            val screenKey = "metadata_precond_screen"
            val screenFactory = PreferenceScreenMetadataFactory { _ ->
                object :
                    PreferencesApiScreen(
                        key = screenKey,
                        topLevelSettingsCategory = Category.SYSTEM,
                        spaRoutePrefix = "test_route",
                        purpose = 1,
                    ) {
                    init {
                        precondition("screen_precond") {
                            Custom("screen_reason", Stability.STABLE_UNTIL_APK_UPDATE)
                        }
                        preference(
                            key = "pref1",
                            purpose = 1,
                            type = AnyString,
                            introducedVersion = IntroducedVersion.API_BAKLAVA,
                        ) {
                            sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                            precondition("access_precond") {
                                Custom("access_reason", Stability.STABLE_UNTIL_APK_UPDATE)
                            }
                            get {
                                precondition("get_precond") {
                                    Custom("get_reason", Stability.STABLE_UNTIL_APK_UPDATE)
                                }
                                execute { "val1" }
                            }
                            set {
                                precondition("set_precond") {
                                    Custom("set_reason", Stability.STABLE_UNTIL_APK_UPDATE)
                                }
                                execute { _ -> }
                            }
                        }
                    }
                }
            }
            PreferenceScreenRegistry.apiPreferenceScreenFactories =
                FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }

            val request =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = false,
                    includePreferences = true,
                    includeTypeSpecs = false,
                    includePreconditions = true,
                    includePreconditionsInstanceDataForMetadata = true,
                )

            val response = service.getScreens(request, 0, 0)

            val precondMap = response.preconditions.associateBy { it.definition.description }
            assertThat(precondMap["screen_precond"]?.instances).isNotNull()
            assertThat(precondMap["screen_precond"]?.instances?.first()?.disallowedReason)
                .isEqualTo("screen_reason")

            assertThat(precondMap["access_precond"]?.instances).isNotNull()
            assertThat(precondMap["access_precond"]?.instances?.first()?.disallowedReason)
                .isEqualTo("access_reason")

            assertThat(precondMap["get_precond"]?.instances).isNull()
            assertThat(precondMap["set_precond"]?.instances).isNull()

            assertThat(response.typeSpecs).isNotEmpty()
        }
    }

    @Test
    fun getScreens_ignorePageLimit_returnsAll() {
        runBlocking {
            val screenToPrefCount = mapOf("screen_1" to 600, "screen_2" to 500, "screen_3" to 100)
            setupFakeScreensWithPrefs(screenToPrefCount)

            val request =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    ignorePageLimit = true,
                    pageToken = null,
                )
            val response = service.getScreens(request, 0, 0)

            assertThat(response.screens).hasSize(3)
            assertThat(response.preferences).hasSize(1200)
            assertThat(response.nextPageToken).isNull()
        }
    }

    @Test
    fun getScreens_pagination_filtersChanged_throwsException() {
        runBlocking {
            val screenToPrefCount = mapOf("screen_1" to 600, "screen_2" to 500)
            setupFakeScreensWithPrefs(screenToPrefCount)

            // Request 1: First page
            val request1 =
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                )
            val response1 = service.getScreens(request1, 0, 0)
            val token = response1.nextPageToken
            assertThat(token).isNotNull()

            // Request 2: Second page but with different filters
            val request2 =
                GetScreensRequest(
                    includeFilters = setOf(GetFilter(key = "screen_2")),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = token,
                )

            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { service.getScreens(request2, 0, 0) }
            }
        }
    }

    private fun setupManyFakeScreens(count: Int) {
        val factories =
            FixedArrayMap<String, PreferenceScreenMetadataFactory>(count) { initializer ->
                for (i in 1..count) {
                    val screenKey = String.format("test_screen_%02d", i)
                    val screenFactory = PreferenceScreenMetadataFactory { _ ->
                        object :
                            PreferencesApiScreen(
                                key = screenKey,
                                topLevelSettingsCategory = Category.SYSTEM,
                                spaRoutePrefix = "test_route_$i",
                                purpose = 1,
                            ) {
                            init {
                                preference(
                                    key = "pref_$i",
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
                    initializer.put(screenKey, screenFactory)
                }
            }
        PreferenceScreenRegistry.apiPreferenceScreenFactories = factories
    }

    private fun setupFakeScreensWithPrefs(screenToPrefCount: Map<String, Int>) {
        val factories =
            FixedArrayMap<String, PreferenceScreenMetadataFactory>(screenToPrefCount.size) {
                initializer ->
                for ((screenKey, prefCount) in screenToPrefCount) {
                    val screenFactory = PreferenceScreenMetadataFactory { _ ->
                        object :
                            PreferencesApiScreen(
                                key = screenKey,
                                topLevelSettingsCategory = Category.SYSTEM,
                                spaRoutePrefix = "route_$screenKey",
                                purpose = 1,
                            ) {
                            init {
                                for (i in 1..prefCount) {
                                    preference(
                                        key = "${screenKey}_pref_$i",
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
                    initializer.put(screenKey, screenFactory)
                }
            }
        PreferenceScreenRegistry.apiPreferenceScreenFactories = factories
    }

    @Test
    fun getScreens_emptyFilters_matchesAll() {
        runBlocking {
            val screenKey = "test_screen"
            val screenFactory = PreferenceScreenMetadataFactory { _ ->
                object :
                    PreferencesApiScreen(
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
            PreferenceScreenRegistry.apiPreferenceScreenFactories =
                FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }

            val request =
                GetPreferencesRequest(
                    includeFilters = setOf(GetFilter(key = "pref_secure")),
                    excludeFilters = emptySet(),
                    dynamicDataIncluded = true,
                    typeSpecsIncluded = false,
                    preconditionsIncluded = false,
                    pageToken = null,
                )

            val response = service.getPreferences(request, 0, 0)
            val pref = response.preferences.first { it.definition.key == "pref_secure" }
            val inst = pref.instances?.first()
            assertThat(inst?.value).isNull()
        }
    }

    @Test
    fun getTypeSpecs_allFilters_returnsTypeSpecs() {
        runBlocking {
            setupFakeScreens()

            val request =
                GetTypeSpecsRequest(
                    filter = GetTypeSpecsFilter.allKeysAllParameters(),
                    includeDynamicData = false,
                )

            val response = service.getTypeSpecs(request, 0, 0)

            assertThat(response.typeSpecs).isNotEmpty()
            val anyStringType =
                response.typeSpecs.firstOrNull { it.definition.typeSpecKey == "AnyString" }
            assertThat(anyStringType).isNotNull()
        }
    }

    @Test
    fun setPreferences_writablePreference_updatesValue() = runBlocking {
        var writtenValue: String? = null
        val screenKey = "test_screen"
        val screenFactory = PreferenceScreenMetadataFactory { _ ->
            object :
                PreferencesApiScreen(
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
                        set { execute { value -> writtenValue = value } }
                    }
                }
            }
        }
        PreferenceScreenRegistry.apiPreferenceScreenFactories =
            FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }
        PreferenceScreenRegistry.registerPreferenceToScreenMapping("pref_writable", screenKey)

        val request =
            SetPreferencesRequest(
                requests =
                    listOf(
                        SetPreferenceRequest(
                            preferenceKey = "pref_writable",
                            value = BasicValue.ofString("new_val"),
                        )
                    )
            )

        service.setPreferences(request, 0, 0)

        assertThat(writtenValue).isEqualTo("new_val")
    }

    @Test
    fun getScreens_readPermissionDenied_throwsSecurityException() {
        val deniedProvider =
            LocalCatalystV2Provider(
                context = application,
                readPermissionChecker = { _, _, _, _ -> false },
                writePermissionChecker = setPreferencesPermissionChecker,
            )

        assertThrows(SecurityException::class.java) {
            runBlocking {
                deniedProvider.getScreens(
                    GetScreensRequest(),
                    0,
                    0,
                )
            }
        }
    }

    @Test
    fun getPreferences_readPermissionDenied_throwsSecurityException() {
        val deniedProvider =
            LocalCatalystV2Provider(
                context = application,
                readPermissionChecker = { _, _, _, _ -> false },
                writePermissionChecker = setPreferencesPermissionChecker,
            )

        assertThrows(SecurityException::class.java) {
            runBlocking {
                deniedProvider.getPreferences(
                    GetPreferencesRequest(),
                    0,
                    0,
                )
            }
        }
    }

    @Test
    fun getTypeSpecs_readPermissionDenied_throwsSecurityException() {
        val deniedProvider =
            LocalCatalystV2Provider(
                context = application,
                readPermissionChecker = { _, _, _, _ -> false },
                writePermissionChecker = setPreferencesPermissionChecker,
            )

        assertThrows(SecurityException::class.java) {
            runBlocking {
                deniedProvider.getTypeSpecs(
                    GetTypeSpecsRequest(),
                    0,
                    0,
                )
            }
        }
    }

    @Test
    fun checkPermission_nullApplicationContext_throwsSecurityException() {
        val contextWithoutApp =
            object : ContextWrapper(context) {
                override fun getApplicationContext(): Context? = null
            }
        val providerWithNullApp =
            LocalCatalystV2Provider(
                context = contextWithoutApp,
                readPermissionChecker = readPermissionChecker,
                writePermissionChecker = setPreferencesPermissionChecker,
            )

        assertThrows(SecurityException::class.java) {
            runBlocking {
                providerWithNullApp.getScreens(
                    GetScreensRequest(),
                    0,
                    0,
                )
            }
        }

        assertThrows(SecurityException::class.java) {
            runBlocking {
                providerWithNullApp.getPreferences(
                    GetPreferencesRequest(),
                    0,
                    0,
                )
            }
        }

        assertThrows(SecurityException::class.java) {
            runBlocking {
                providerWithNullApp.getTypeSpecs(
                    GetTypeSpecsRequest(),
                    0,
                    0,
                )
            }
        }

        val setReq = SetPreferenceRequest("pref_writable", null, BasicValue.ofString("val"))
        val setResponse =
            runBlocking {
                providerWithNullApp.setPreferences(
                    SetPreferencesRequest(listOf(setReq)),
                    0,
                    0,
                )
            }
        assertThat(setResponse.results).hasSize(1)
        assertThat(setResponse.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_PERMISSION_DENIED)
    }

    @Test
    fun setPreferences_validRequest_returnsSuccess() = runBlocking {
        setupFakeScreensForSetPreferences()
        val setReq =
            SetPreferenceRequest("pref_with_set_string", null, BasicValue.ofString("new_val"))
        val request = SetPreferencesRequest(listOf(setReq))

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(1)
        assertThat(response.results[0].preferenceKey).isEqualTo("pref_with_set_string")
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_SUCCESS)
    }

    @Test
    fun setPreferences_emptyRequests_returnsEmptyResult() = runBlocking {
        setupFakeScreensForSetPreferences()
        val request = SetPreferencesRequest(emptyList())

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).isEmpty()
    }

    @Test
    fun setPreferences_abortOnFailure_stopsOnFirstFailure() = runBlocking {
        setupFakeScreensForSetPreferences()
        val invalidReq = SetPreferenceRequest("invalid_key", null, BasicValue.ofString("val"))
        val validReq =
            SetPreferenceRequest("pref_with_set_string", null, BasicValue.ofString("new_val"))
        val request = SetPreferencesRequest(
            listOf(invalidReq, validReq),
            SetStrategy.ABORT_ON_FAILURE
        )

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(1)
        assertThat(response.results[0].preferenceKey).isEqualTo("invalid_key")
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_UNKNOWN)
    }

    @Test
    fun setPreferences_abortOnFailure_successThenFailure_aborts() = runBlocking {
        setupFakeScreensForSetPreferences()
        val validReq =
            SetPreferenceRequest("pref_with_set_string", null, BasicValue.ofString("first_val"))
        val invalidReq =
            SetPreferenceRequest("invalid_key", null, BasicValue.ofString("second_val"))
        val unreachableReq = SetPreferenceRequest("pref_with_set_int", null, BasicValue.ofInt(12))
        val request = SetPreferencesRequest(
            listOf(validReq, invalidReq, unreachableReq),
            SetStrategy.ABORT_ON_FAILURE
        )

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(2)
        assertThat(response.results[0].preferenceKey).isEqualTo("pref_with_set_string")
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_SUCCESS)
        assertThat(response.results[1].preferenceKey).isEqualTo("invalid_key")
        assertThat(response.results[1].status).isEqualTo(SetResult.STATUS_FAILURE_UNKNOWN)
        assertThat(prefStringVal).isEqualTo("first_val")
        assertThat(prefIntVal).isEqualTo(0)
    }

    @Test
    fun setPreferences_abortOnFailure_allSuccess_processesAll() = runBlocking {
        setupFakeScreensForSetPreferences()
        val req1 = SetPreferenceRequest("pref_with_set_string", null, BasicValue.ofString("val1"))
        val req2 = SetPreferenceRequest("pref_with_set_int", null, BasicValue.ofInt(23))
        val request = SetPreferencesRequest(listOf(req1, req2), SetStrategy.ABORT_ON_FAILURE)

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(2)
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_SUCCESS)
        assertThat(response.results[1].status).isEqualTo(SetResult.STATUS_SUCCESS)
        assertThat(prefStringVal).isEqualTo("val1")
        assertThat(prefIntVal).isEqualTo(23)
    }

    @Test
    fun setPreferences_continueOnFailure_processesAllRequests() = runBlocking {
        setupFakeScreensForSetPreferences()
        val invalidReq = SetPreferenceRequest("invalid_key", null, BasicValue.ofString("val"))
        val validReq =
            SetPreferenceRequest("pref_with_set_string", null, BasicValue.ofString("new_val"))
        val request = SetPreferencesRequest(
            listOf(invalidReq, validReq),
            SetStrategy.CONTINUE_ON_FAILURE
        )

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(2)
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_UNKNOWN)
        assertThat(response.results[1].status).isEqualTo(SetResult.STATUS_SUCCESS)
    }

    @Test
    fun setPreferences_batchMultipleScreens_indexesAndSetsPreferencesCorrectly() = runBlocking {
        setupFakeScreensForSetPreferences()
        val req1 =
            SetPreferenceRequest("pref_with_set_string", null, BasicValue.ofString("test_val"))
        val req2 = SetPreferenceRequest("pref_with_set_int", null, BasicValue.ofInt(96))
        val req3 = SetPreferenceRequest("non_existent_key", null, BasicValue.ofString("val"))
        val req4 = SetPreferenceRequest("pref_with_set_bool", null, BasicValue.ofBoolean(false))

        val request = SetPreferencesRequest(
            listOf(req1, req2, req3, req4),
            SetStrategy.CONTINUE_ON_FAILURE
        )

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(4)
        assertThat(response.results[0].preferenceKey).isEqualTo("pref_with_set_string")
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_SUCCESS)
        assertThat(prefStringVal).isEqualTo("test_val")
        assertThat(response.results[1].preferenceKey).isEqualTo("pref_with_set_int")
        assertThat(response.results[1].status).isEqualTo(SetResult.STATUS_SUCCESS)
        assertThat(response.results[2].preferenceKey).isEqualTo("non_existent_key")
        assertThat(prefIntVal).isEqualTo(96)
        assertThat(response.results[2].status).isEqualTo(SetResult.STATUS_FAILURE_UNKNOWN)
        assertThat(response.results[3].preferenceKey).isEqualTo("pref_with_set_bool")
        assertThat(response.results[3].status).isEqualTo(SetResult.STATUS_SUCCESS)
        assertThat(prefBoolVal).isEqualTo(false)
    }

    @Test
    fun setPreferences_permissionCheckerDenies_returnsPermissionDenied() = runBlocking {
        setupFakeScreensForSetPreferences()
        val denyingChecker = object : ApiPermissionChecker<SetPreferencesRequest> {
            override fun hasPermission(
                application: Application,
                callingPid: Int,
                callingUid: Int,
                request: SetPreferencesRequest
            ) = false
        }
        val customService = LocalCatalystV2Provider(
            application,
            readPermissionChecker,
            denyingChecker
        )
        val setReq = SetPreferenceRequest("pref_with_set_string", null, BasicValue.ofString("val"))
        val request = SetPreferencesRequest(listOf(setReq))

        val response = customService.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(1)
        assertThat(response.results[0].preferenceKey).isEqualTo("pref_with_set_string")
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_PERMISSION_DENIED)
    }

    @Test
    fun setPreferences_writePermissionChecker_throwsPermissionDeniedException_multipleRequests() =
        runBlocking {
            val denyingChecker = object : ApiPermissionChecker<SetPreferencesRequest> {
                override fun hasPermission(
                    application: Application,
                    callingPid: Int,
                    callingUid: Int,
                    request: SetPreferencesRequest
                ) =
                    throw LocalCatalystV2Provider.PermissionDeniedException("Custom permission error")
            }
            val customService = LocalCatalystV2Provider(
                application,
                readPermissionChecker,
                denyingChecker
            )
            val req1 = SetPreferenceRequest("pref_1", null, BasicValue.ofString("val1"))
            val req2 = SetPreferenceRequest("pref_2", null, BasicValue.ofString("val2"))
            val request = SetPreferencesRequest(listOf(req1, req2))

            val response = customService.setPreferences(request, 0, 0)

            assertThat(response.results).hasSize(2)
            assertThat(response.results[0].preferenceKey).isEqualTo("pref_1")
            assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_PERMISSION_DENIED)
            assertThat(response.results[0].failureReason).isEqualTo("Custom permission error")
            assertThat(response.results[1].preferenceKey).isEqualTo("pref_2")
            assertThat(response.results[1].status).isEqualTo(SetResult.STATUS_FAILURE_PERMISSION_DENIED)
            assertThat(response.results[1].failureReason).isEqualTo("Custom permission error")
        }

    @Test
    fun setPreferences_writePermissionChecker_throwsPermissionDeniedException_singleRequest() =
        runBlocking {
            val denyingChecker = object : ApiPermissionChecker<SetPreferencesRequest> {
                override fun hasPermission(
                    application: Application,
                    callingPid: Int,
                    callingUid: Int,
                    request: SetPreferencesRequest
                ) =
                    throw LocalCatalystV2Provider.PermissionDeniedException("Custom permission denied error")
            }
            val customService = LocalCatalystV2Provider(
                application,
                readPermissionChecker,
                denyingChecker
            )
            val setReq =
                SetPreferenceRequest("pref_with_set_string", null, BasicValue.ofString("val"))
            val request = SetPreferencesRequest(listOf(setReq))

            val response = customService.setPreferences(request, 0, 0)

            assertThat(response.results).hasSize(1)
            assertThat(response.results[0].preferenceKey).isEqualTo("pref_with_set_string")
            assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_PERMISSION_DENIED)
            assertThat(response.results[0].failureReason).isEqualTo("Custom permission denied error")
        }

    @Test
    fun setPreferences_writePermissionChecker_throwsGenericException_multipleRequests() =
        runBlocking {
            val throwingChecker = object : ApiPermissionChecker<SetPreferencesRequest> {
                override fun hasPermission(
                    application: Application,
                    callingPid: Int,
                    callingUid: Int,
                    request: SetPreferencesRequest
                ) = throw RuntimeException("Permission checker internal error")
            }
            val customService = LocalCatalystV2Provider(
                application,
                readPermissionChecker,
                throwingChecker
            )
            val req1 = SetPreferenceRequest("pref_1", null, BasicValue.ofString("val1"))
            val req2 = SetPreferenceRequest("pref_2", null, BasicValue.ofString("val2"))
            val request = SetPreferencesRequest(listOf(req1, req2))

            val response = customService.setPreferences(request, 0, 0)

            assertThat(response.results).hasSize(2)
            assertThat(response.results[0].preferenceKey).isEqualTo("pref_1")
            assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_INTERNAL_ERROR)
            assertThat(response.results[0].failureReason).isEqualTo("RuntimeException: Permission checker internal error")
            assertThat(response.results[1].preferenceKey).isEqualTo("pref_2")
            assertThat(response.results[1].status).isEqualTo(SetResult.STATUS_FAILURE_INTERNAL_ERROR)
            assertThat(response.results[1].failureReason).isEqualTo("RuntimeException: Permission checker internal error")
        }

    @Test
    fun setPreferences_writePermissionChecker_throwsGenericException_singleRequest() =
        runBlocking {
            val throwingChecker = object : ApiPermissionChecker<SetPreferencesRequest> {
                override fun hasPermission(
                    application: Application,
                    callingPid: Int,
                    callingUid: Int,
                    request: SetPreferencesRequest
                ) = throw RuntimeException("Permission checker internal error")
            }
            val customService = LocalCatalystV2Provider(
                application,
                readPermissionChecker,
                throwingChecker
            )
            val setReq =
                SetPreferenceRequest("pref_with_set_string", null, BasicValue.ofString("val"))
            val request = SetPreferencesRequest(listOf(setReq))

            val response = customService.setPreferences(request, 0, 0)

            assertThat(response.results).hasSize(1)
            assertThat(response.results[0].preferenceKey).isEqualTo("pref_with_set_string")
            assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_INTERNAL_ERROR)
            assertThat(response.results[0].failureReason).isEqualTo("RuntimeException: Permission checker internal error")
        }

    @Test
    fun setPreferences_writeNotSupported_returnsPermissionDenied() = runBlocking {
        setupFakeScreensForSetPreferences()
        val setReq = SetPreferenceRequest("pref_without_set", null, BasicValue.ofString("val"))
        val request = SetPreferencesRequest(listOf(setReq))

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(1)
        assertThat(response.results[0].preferenceKey).isEqualTo("pref_without_set")
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_PERMISSION_DENIED)
        assertThat(response.results[0].failureReason).isEqualTo("Set is not supported for preference pref_without_set")
    }

    @Test
    fun setPreferences_writePermissionsDenied_returnsPermissionDenied() = runBlocking {
        setupFakeScreensForSetPreferences()
        val setReq =
            SetPreferenceRequest("pref_permission_denied", null, BasicValue.ofString("val"))
        val request = SetPreferencesRequest(listOf(setReq))

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(1)
        assertThat(response.results[0].preferenceKey).isEqualTo("pref_permission_denied")
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_PERMISSION_DENIED)
        assertThat(response.results[0].failureReason).isEqualTo(
            "Set unavailable for preference pref_permission_denied due to required permissions"
        )
    }

    @Test
    fun setPreferences_writePermitDeniedDueToDeepLinkOnlySensitivity_returnsPermissionDenied() =
        runBlocking {
            setupFakeScreensForSetPreferences()
            val setReq =
                SetPreferenceRequest(
                    "pref_sensitivity_deep_link_only",
                    null,
                    BasicValue.ofString("val")
                )
            val request = SetPreferencesRequest(listOf(setReq))

            val response = service.setPreferences(request, 0, 0)

            assertThat(response.results).hasSize(1)
            assertThat(response.results[0].preferenceKey).isEqualTo("pref_sensitivity_deep_link_only")
            assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_PERMISSION_DENIED)
            assertThat(response.results[0].failureReason).isEqualTo(
                "Set unavailable for preference pref_sensitivity_deep_link_only due to sensitivity level restrictions"
            )
        }

    @Test
    fun setPreferences_writePermitDeniedDueToRequiresConfirmationSensitivity_returnsPermissionDenied() =
        runBlocking {
            setupFakeScreensForSetPreferences()
            val setReq =
                SetPreferenceRequest(
                    "pref_sensitivity_requires_confirmation",
                    null,
                    BasicValue.ofString("val")
                )
            val request = SetPreferencesRequest(listOf(setReq))

            val response = service.setPreferences(request, 0, 0)

            assertThat(response.results).hasSize(1)
            assertThat(response.results[0].preferenceKey).isEqualTo("pref_sensitivity_requires_confirmation")
            assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_PERMISSION_DENIED)
            assertThat(response.results[0].failureReason).isEqualTo(
                "Set unavailable for preference pref_sensitivity_requires_confirmation due to sensitivity level restrictions"
            )
        }

    @Test
    fun setPreferences_writePermitDeniedDueToDoNotExposeSensitivity_returnsPermissionDenied() =
        runBlocking {
            setupFakeScreensForSetPreferences()
            val setReq =
                SetPreferenceRequest(
                    "pref_sensitivity_do_not_expose",
                    null,
                    BasicValue.ofString("val")
                )
            val request = SetPreferencesRequest(listOf(setReq))

            val response = service.setPreferences(request, 0, 0)

            assertThat(response.results).hasSize(1)
            assertThat(response.results[0].preferenceKey).isEqualTo("pref_sensitivity_do_not_expose")
            assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_PERMISSION_DENIED)
            assertThat(response.results[0].failureReason).isEqualTo(
                "Set unavailable for preference pref_sensitivity_do_not_expose due to sensitivity level restrictions"
            )
        }

    @Test
    fun setPreferences_preferenceWithFailingPrecondition_returnsPreconditionNotMet() = runBlocking {
        setupFakeScreensForSetPreferences()
        val setReq = SetPreferenceRequest("pref_precond_failing", null, BasicValue.ofString("val"))
        val request = SetPreferencesRequest(listOf(setReq))

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(1)
        assertThat(response.results[0].preferenceKey).isEqualTo("pref_precond_failing")
        assertThat(response.results[0].status).isEqualTo(
            SetResult.STATUS_FAILURE_PRECONDITION_NOT_MET
        )
        assertThat(response.results[0].failureReason).contains("Preference disabled due to missing device")
    }

    @Test
    fun setPreferences_preferenceWithFailingValuePrecondition_returnsPreconditionNotMet() =
        runBlocking {
            setupFakeScreensForSetPreferences()
            val setReq =
                SetPreferenceRequest(
                    "pref_value_precond_failing",
                    null,
                    BasicValue.ofString("invalid_val")
                )
            val request = SetPreferencesRequest(listOf(setReq))

            val response = service.setPreferences(request, 0, 0)

            assertThat(response.results).hasSize(1)
            assertThat(response.results[0].preferenceKey).isEqualTo("pref_value_precond_failing")
            assertThat(response.results[0].status).isEqualTo(
                SetResult.STATUS_FAILURE_PRECONDITION_NOT_MET
            )
            assertThat(response.results[0].failureReason).contains("Wrong formatted value")
        }

    @Test
    fun setPreferences_unsupportedBasicValue_returnsPreconditionNotMet() = runBlocking {
        setupFakeScreensForSetPreferences()
        val customReq = SetPreferenceRequest("pref_with_set_int", null, BasicValue.ofUnknown())
        val request = SetPreferencesRequest(listOf(customReq))

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(1)
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_PRECONDITION_NOT_MET)
        assertThat(response.results[0].failureReason).isEqualTo("Unsupported or invalid value provided for preference pref_with_set_int")
    }

    @Test
    fun setPreferences_genericException_returnsInternalError() = runBlocking {
        setupFakeScreensForSetPreferences()
        val setReq = SetPreferenceRequest("pref_throwing", null, BasicValue.ofString("val"))
        val request = SetPreferencesRequest(listOf(setReq))

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(1)
        assertThat(response.results[0].preferenceKey).isEqualTo("pref_throwing")
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_FAILURE_INTERNAL_ERROR)
    }

    @Test
    fun getScreens_whenTimeoutRunnerReturnsTimedOut_returnsEmptyScreens() = runBlocking {
        setupFakeScreens()
        val fakeRunner = FakeScreenTimeoutRunner(ScreenTimeoutResult.TimedOut)
        val provider =
            LocalCatalystV2Provider(
                application,
                readPermissionChecker,
                setPreferencesPermissionChecker,
                timeoutRunner = fakeRunner,
            )

        val response =
            provider.getScreens(
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                ),
                0,
                0,
            )

        assertThat(response.screens).isEmpty()
    }

    @Test
    fun getScreens_whenTimeoutRunnerReturnsFailure_returnsEmptyScreens() = runBlocking {
        setupFakeScreens()
        val fakeRunner =
            FakeScreenTimeoutRunner(
                ScreenTimeoutResult.Failure(RuntimeException("Screen build error"))
            )
        val provider =
            LocalCatalystV2Provider(
                application,
                readPermissionChecker,
                setPreferencesPermissionChecker,
                timeoutRunner = fakeRunner,
            )

        val response =
            provider.getScreens(
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                ),
                0,
                0,
            )

        assertThat(response.screens).isEmpty()
    }

    @Test
    fun getScreens_withCoroutineScreenTimeoutRunner_processesScreenSuccessfully() = runBlocking {
        setupFakeScreens()
        val coroutineRunner = CoroutineScreenTimeoutRunner()
        val provider =
            LocalCatalystV2Provider(
                application,
                readPermissionChecker,
                setPreferencesPermissionChecker,
                timeoutRunner = coroutineRunner,
            )

        val response =
            provider.getScreens(
                GetScreensRequest(
                    includeFilters = setOf(GetFilter(key = "test_screen")),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                ),
                0,
                0,
            )

        assertThat(response.screens).hasSize(1)
        assertThat(response.screens.first().definition.key).isEqualTo("test_screen")
    }

    @Test
    fun getScreens_whenOneScreenTimesOut_otherScreensAreProcessed() = runBlocking {
        setupManyFakeScreens(3)
        val callCount = AtomicInteger(0)
        val partialTimeoutRunner =
            object : ScreenTimeoutRunner {
                override suspend fun <T> runWithTimeout(
                    timeout: Duration,
                    block: suspend CoroutineScope.() -> T,
                ): ScreenTimeoutResult<T> {
                    val count = callCount.incrementAndGet()
                    return if (count == 2) {
                        ScreenTimeoutResult.TimedOut
                    } else {
                        ScreenTimeoutResult.Success(coroutineScope(block))
                    }
                }
            }
        val provider =
            LocalCatalystV2Provider(
                application,
                readPermissionChecker,
                setPreferencesPermissionChecker,
                timeoutRunner = partialTimeoutRunner,
            )

        val response =
            provider.getScreens(
                GetScreensRequest(
                    includeFilters = emptySet(),
                    excludeFilters = emptySet(),
                    includeDynamicData = true,
                    includePreferences = true,
                    includeTypeSpecs = true,
                    includePreconditions = true,
                    pageToken = null,
                ),
                0,
                0,
            )

        // 2 of 3 screens should succeed
        assertThat(response.screens).hasSize(2)
    }

    @Test
    fun getScreens_withOverwritePerScreenTimeout_usesOverwrittenTimeout() = runBlocking {
        setupFakeScreens()
        val fakeRunner = FakeScreenTimeoutRunner(ScreenTimeoutResult.TimedOut)
        val provider =
            LocalCatalystV2Provider(
                application,
                readPermissionChecker,
                setPreferencesPermissionChecker,
                timeoutRunner = fakeRunner,
            )

        provider.getScreens(
            GetScreensRequest(
                includeFilters = setOf(GetFilter(key = "test_screen")),
                excludeFilters = emptySet(),
                includeDynamicData = true,
                includePreferences = true,
                includeTypeSpecs = true,
                includePreconditions = true,
                pageToken = null,
                overwritePerScreenTimeout = 3000,
            ),
            0,
            0,
        )

        assertThat(fakeRunner.lastTimeout).isEqualTo(3000.milliseconds)
    }

    @Test
    fun getScreens_withoutOverwritePerScreenTimeout_usesDefaultTimeout() = runBlocking {
        setupFakeScreens()
        val fakeRunner = FakeScreenTimeoutRunner(ScreenTimeoutResult.TimedOut)
        val provider =
            LocalCatalystV2Provider(
                application,
                readPermissionChecker,
                setPreferencesPermissionChecker,
                timeoutRunner = fakeRunner,
            )

        provider.getScreens(
            GetScreensRequest(
                includeFilters = setOf(GetFilter(key = "test_screen")),
                excludeFilters = emptySet(),
                includeDynamicData = true,
                includePreferences = true,
                includeTypeSpecs = true,
                includePreconditions = true,
                pageToken = null,
            ),
            0,
            0,
        )

        assertThat(fakeRunner.lastTimeout).isEqualTo(1000.milliseconds)
    }

    private class FakeScreenTimeoutRunner(private val resultToReturn: ScreenTimeoutResult<*>) :
        ScreenTimeoutRunner {
        var lastTimeout: kotlin.time.Duration? = null
        override suspend fun <T> runWithTimeout(
            timeout: Duration,
            block: suspend CoroutineScope.() -> T,
        ): ScreenTimeoutResult<T> {
            lastTimeout = timeout
            @Suppress("UNCHECKED_CAST")
            return resultToReturn as ScreenTimeoutResult<T>
        }
    }

    private fun setupParameterizedScreenForSetPreferences(
        screenKey: String = "param_screen",
        prefKey: String = "param_pref",
        paramName: String = "test_param_key",
        required: Boolean = true,
        onSet: (String, String) -> Unit = { _, _ -> },
        onGet: (String) -> String = { "val" }
    ) {
        val paramType = GeneratedParameterType(1) {
            listOf(
                GeneratedValue("parameter1".safe(), "desc1".safe()),
                GeneratedValue("parameter2".safe(), "desc2".safe()),
            )
        }

        class TestParamScreen : PreferencesApiScreen(
            key = screenKey,
            topLevelSettingsCategory = Category.SYSTEM,
            purpose = 1,
        ) {
            init {
                parameters {
                    parameter(paramName, 1, required = required, type = paramType)
                    prepareSpaRoute { "testRoute" }
                }

                preference(
                    key = prefKey,
                    purpose = 1,
                    type = AnyString,
                    introducedVersion = IntroducedVersion.API_BAKLAVA,
                ) {
                    sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                    get { execute { onGet(parameters[paramName] ?: "") } }
                    set {
                        execute { value ->
                            onSet(parameters[paramName] ?: "", value)
                        }
                    }
                }
            }
        }

        val screenFactory: PreferenceScreenMetadataFactory =
            object : PreferenceScreenMetadataParameterizedFactory {
                override val parametersSchema: KeyParametersSchema
                    get() = TestParamScreen().parametersSchema!!

                override fun keyParameters(
                    context: Context,
                    apiContext: ApiContext
                ): Flow<ValidatedKeyParameters> =
                    flowOf(parametersSchema.prepare(paramName to "parameter2"))

                override fun parameters(context: Context): Flow<Bundle> =
                    flowOf(Bundle().apply { putString(paramName, "parameter2") })

                override fun createWithKeyParameters(
                    context: Context,
                    keyParameters: ValidatedKeyParameters
                ): PreferenceScreenMetadata {
                    val screen = TestParamScreen()
                    screen.initializeParameters(keyParameters)
                    return screen
                }

                override fun create(context: Context, args: Bundle): PreferenceScreenMetadata =
                    createWithKeyParameters(context, parametersSchema.prepare(args))

                override fun create(context: Context): PreferenceScreenMetadata =
                    createWithKeyParameters(context, parametersSchema.prepareEmpty())
            }

        PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap(1) { initializer ->
            initializer.put(screenKey, screenFactory)
        }
        PreferenceScreenRegistry.registerPreferenceToScreenMapping(prefKey, screenKey)
    }

    @Test
    fun setPreferences_parameterizedScreen_passesParametersAndSetsPreference() = runBlocking {
        val paramPrefValue =
            mutableMapOf("parameter1" to "default", "parameter2" to "default")
        setupParameterizedScreenForSetPreferences(
            onSet = { param, value -> paramPrefValue[param] = value },
            onGet = { param -> paramPrefValue[param]!! }
        )

        val parametersMap = ParametersMap.ofStatic(mapOf("test_param_key" to "parameter2"))
        val req = SetPreferenceRequest("param_pref", parametersMap, BasicValue.ofString("new_val"))
        val request = SetPreferencesRequest(listOf(req), SetStrategy.CONTINUE_ON_FAILURE)

        val response = service.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(1)
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_SUCCESS)

        // check that only the requested parameter's associated value changed
        assertThat(paramPrefValue["parameter1"]).isEqualTo("default")
        assertThat(paramPrefValue["parameter2"]).isEqualTo("new_val")
    }

    @Test
    fun setPreferences_parameterizedScreen_missingRequiredParameter_returnsPreconditionNotMet() =
        runBlocking {
            setupParameterizedScreenForSetPreferences()

            // Request with invalid parameter key (missing test_param_key)
            val invalidParamsReq = SetPreferenceRequest(
                "param_pref",
                ParametersMap.ofStatic(mapOf("wrong_param" to "val")),
                BasicValue.ofString("new_val")
            )
            val invalidResponse = service.setPreferences(
                SetPreferencesRequest(listOf(invalidParamsReq)),
                0,
                0
            )

            assertThat(invalidResponse.results).hasSize(1)
            assertThat(invalidResponse.results[0].status).isEqualTo(
                SetResult.STATUS_FAILURE_PRECONDITION_NOT_MET
            )
            assertThat(invalidResponse.results[0].failureReason).isEqualTo(
                "Failed to prepare parameters for screen param_screen"
            )

            // Request with null parameters (missing test_param_key)
            val nullParamsReq = SetPreferenceRequest(
                "param_pref",
                null,
                BasicValue.ofString("new_val")
            )
            val nullResponse = service.setPreferences(
                SetPreferencesRequest(listOf(nullParamsReq)),
                0,
                0
            )

            assertThat(nullResponse.results).hasSize(1)
            assertThat(nullResponse.results[0].status).isEqualTo(
                SetResult.STATUS_FAILURE_PRECONDITION_NOT_MET
            )
            assertThat(nullResponse.results[0].failureReason).isEqualTo(
                "Failed to prepare parameters for screen param_screen"
            )
        }

    @Test
    fun setPreferences_nonParameterizedScreen_withParameters_returnsPreconditionNotMet() =
        runBlocking {
            setupFakeScreensForSetPreferences()
            val reqWithParams = SetPreferenceRequest(
                "pref_with_set_string",
                ParametersMap.ofStatic(mapOf("unexpected_param" to "val")),
                BasicValue.ofString("new_val")
            )
            val response = service.setPreferences(
                SetPreferencesRequest(listOf(reqWithParams)),
                0,
                0
            )

            assertThat(response.results).hasSize(1)
            assertThat(response.results[0].status).isEqualTo(
                SetResult.STATUS_FAILURE_PRECONDITION_NOT_MET
            )
            assertThat(response.results[0].failureReason).contains(
                "Parameters provided for non-parameterized screen"
            )
        }

    @Test
    fun getParametersFromSchema_finiteOptionsType_returnsValidatedParameters() = runBlocking {
        val screenKey = "finite_screen"
        val paramType =
            GeneratedParameterType("test_purpose", key = "finite_screen_param_type") {
                listOf(
                    GeneratedValue("opt1".safe(), "desc1".safe()),
                    GeneratedValue("opt2".safe(), "desc2".safe()),
                )
            }
        val schema = KeyParametersSchema {
            parameter("param1", "test_purpose", required = true, type = paramType)
        }
        val factory =
            object : PreferenceScreenMetadataParameterizedFactory {
                override val parametersSchema: KeyParametersSchema = schema

                override fun createWithKeyParameters(
                    context: Context,
                    keyParameters: ValidatedKeyParameters,
                ): PreferenceScreenMetadata =
                    object : PreferencesApiScreen(screenKey, Category.SYSTEM, 1) {}

                override fun keyParameters(
                    context: Context,
                    apiContext: ApiContext,
                ): Flow<ValidatedKeyParameters> = emptyFlow()

                override fun create(context: Context, args: Bundle): PreferenceScreenMetadata =
                    createWithKeyParameters(context, schema.prepare(args))

                override fun parameters(context: Context): Flow<Bundle> = emptyFlow()

                override fun create(context: Context): PreferenceScreenMetadata =
                    createWithKeyParameters(context, schema.prepareEmpty())
            }
        PreferenceScreenRegistry.apiPreferenceScreenFactories =
            FixedArrayMap(1) { initializer -> initializer.put(screenKey, factory) }

        val apiContext =
            object : ApiContext {
                override fun getString(resId: Int): String = "fake"
            }

        val result =
            (service as LocalCatalystV2Provider).getParametersFromSchema(
                application,
                apiContext,
                screenKey,
            )
        assertThat(result).hasSize(2)
        assertThat(result[0].values).isEqualTo(mapOf("param1" to "opt1"))
        assertThat(result[1].values).isEqualTo(mapOf("param1" to "opt2"))
    }

    @Test
    fun getParametersFromSchema_nonFiniteType_returnsEmptyList() = runBlocking {
        val screenKey = "non_finite_screen"
        val schema = KeyParametersSchema {
            parameter("param1", "test_purpose", required = true, type = AnyString)
        }
        val factory =
            object : PreferenceScreenMetadataParameterizedFactory {
                override val parametersSchema: KeyParametersSchema = schema

                override fun createWithKeyParameters(
                    context: Context,
                    keyParameters: ValidatedKeyParameters,
                ): PreferenceScreenMetadata =
                    object : PreferencesApiScreen(screenKey, Category.SYSTEM, 1) {}

                override fun keyParameters(
                    context: Context,
                    apiContext: ApiContext,
                ): Flow<ValidatedKeyParameters> = emptyFlow()

                override fun create(context: Context, args: Bundle): PreferenceScreenMetadata =
                    createWithKeyParameters(context, schema.prepare(args))

                override fun parameters(context: Context): Flow<Bundle> = emptyFlow()

                override fun create(context: Context): PreferenceScreenMetadata =
                    createWithKeyParameters(context, schema.prepareEmpty())
            }
        PreferenceScreenRegistry.apiPreferenceScreenFactories =
            FixedArrayMap(1) { initializer -> initializer.put(screenKey, factory) }

        val apiContext =
            object : ApiContext {
                override fun getString(resId: Int): String = "fake"
            }

        val result =
            (service as LocalCatalystV2Provider).getParametersFromSchema(
                application,
                apiContext,
                screenKey,
            )
        assertThat(result).isEmpty()
    }

    @Test
    fun getParametersFromSchema_multipleParameters_returnsEmptyList() = runBlocking {
        val screenKey = "multi_param_screen"
        val paramType =
            GeneratedParameterType("test_purpose") {
                listOf(GeneratedValue("opt1".safe(), "desc1".safe()))
            }
        val schema = KeyParametersSchema {
            parameter("param1", "purpose1", required = true, type = paramType)
            parameter("param2", "purpose2", required = true, type = paramType)
        }
        val factory =
            object : PreferenceScreenMetadataParameterizedFactory {
                override val parametersSchema: KeyParametersSchema = schema

                override fun createWithKeyParameters(
                    context: Context,
                    keyParameters: ValidatedKeyParameters,
                ): PreferenceScreenMetadata =
                    object : PreferencesApiScreen(screenKey, Category.SYSTEM, 1) {}

                override fun keyParameters(
                    context: Context,
                    apiContext: ApiContext,
                ): Flow<ValidatedKeyParameters> = emptyFlow()

                override fun create(context: Context, args: Bundle): PreferenceScreenMetadata =
                    createWithKeyParameters(context, schema.prepare(args))

                override fun parameters(context: Context): Flow<Bundle> = emptyFlow()

                override fun create(context: Context): PreferenceScreenMetadata =
                    createWithKeyParameters(context, schema.prepareEmpty())
            }
        PreferenceScreenRegistry.apiPreferenceScreenFactories =
            FixedArrayMap(1) { initializer -> initializer.put(screenKey, factory) }

        val apiContext =
            object : ApiContext {
                override fun getString(resId: Int): String = "fake"
            }

        val result =
            (service as LocalCatalystV2Provider).getParametersFromSchema(
                application,
                apiContext,
                screenKey,
            )
        assertThat(result).isEmpty()
    }

    @Test
    fun getParametersFromSchema_unregisteredScreen_returnsEmptyList() = runBlocking {
        val apiContext =
            object : ApiContext {
                override fun getString(resId: Int): String = "fake"
            }
        val result =
            (service as LocalCatalystV2Provider).getParametersFromSchema(
                application,
                apiContext,
                "unknown_screen",
            )
        assertThat(result).isEmpty()
    }

    private class TestMetricsLogger : SettingsApiProviderMetricsLogger {
        data class LogEntry(
            val callerSource: Int,
            val callingUid: Int,
            val operationType: Int,
            val screenKeys: List<String>,
            val preferenceKeys: List<String>,
            val result: Int,
            val latencyMs: Long,
        )

        val logs = mutableListOf<LogEntry>()

        override fun logOperation(
            callerSource: Int,
            callingUid: Int,
            operationType: Int,
            screenKeys: List<String>,
            preferenceKeys: List<String>,
            result: Int,
            latencyMs: Long,
        ) {
            logs.add(
                LogEntry(
                    callerSource = callerSource,
                    callingUid = callingUid,
                    operationType = operationType,
                    screenKeys = screenKeys,
                    preferenceKeys = preferenceKeys,
                    result = result,
                    latencyMs = latencyMs,
                )
            )
        }
    }

    @Test
    fun getScreens_withMetricsLogger_logsOperation() = runBlocking {
        setupFakeScreens()
        val fakeLogger = TestMetricsLogger()
        val customService =
            LocalCatalystV2Provider(
                context = context,
                readPermissionChecker = readPermissionChecker,
                writePermissionChecker = setPreferencesPermissionChecker,
                callerSource = SettingsApiCallerSource.INTERNAL,
                metricsLogger = fakeLogger,
            )

        val request =
            GetScreensRequest(
                includeFilters = setOf(GetFilter(key = "test_screen")),
                excludeFilters = emptySet()
            )
        customService.getScreens(request, 0, 0)

        assertThat(fakeLogger.logs).hasSize(1)
        val log = fakeLogger.logs[0]
        assertThat(log.callerSource).isEqualTo(SettingsApiCallerSource.INTERNAL)
        assertThat(log.operationType).isEqualTo(SettingsApiOperationType.GET_SCREENS)
        assertThat(log.screenKeys).containsExactly("test_screen")
        assertThat(log.preferenceKeys).isEmpty()
        assertThat(log.result).isEqualTo(SettingsApiResult.SUCCESS)
    }

    @Test
    fun getPreferences_withMetricsLogger_logsOperation() = runBlocking {
        setupFakeScreens()
        val fakeLogger = TestMetricsLogger()
        val customService =
            LocalCatalystV2Provider(
                context = context,
                readPermissionChecker = readPermissionChecker,
                writePermissionChecker = setPreferencesPermissionChecker,
                callerSource = SettingsApiCallerSource.INTERNAL,
                metricsLogger = fakeLogger,
            )

        val request =
            GetPreferencesRequest(
                includeFilters = setOf(GetFilter(key = "pref1")),
                excludeFilters = emptySet()
            )
        customService.getPreferences(request, 0, 0)

        assertThat(fakeLogger.logs).hasSize(1)
        val log = fakeLogger.logs[0]
        assertThat(log.callerSource).isEqualTo(SettingsApiCallerSource.INTERNAL)
        assertThat(log.operationType).isEqualTo(SettingsApiOperationType.GET_PREFERENCES)
        assertThat(log.screenKeys).isEmpty()
        assertThat(log.preferenceKeys).containsExactly("pref1")
        assertThat(log.result).isEqualTo(SettingsApiResult.SUCCESS)
    }

    @Test
    fun getTypeSpecs_withMetricsLogger_logsOperation() = runBlocking {
        setupFakeScreens()
        val fakeLogger = TestMetricsLogger()
        val customService =
            LocalCatalystV2Provider(
                context = context,
                readPermissionChecker = readPermissionChecker,
                writePermissionChecker = setPreferencesPermissionChecker,
                callerSource = SettingsApiCallerSource.INTERNAL,
                metricsLogger = fakeLogger,
            )

        val request =
            GetTypeSpecsRequest(
                filter = setOf(GetTypeSpecsFilter(screenKey = "screen1", preferenceKey = "pref1"))
            )
        customService.getTypeSpecs(request, 0, 0)

        assertThat(fakeLogger.logs).hasSize(1)
        val log = fakeLogger.logs[0]
        assertThat(log.callerSource).isEqualTo(SettingsApiCallerSource.INTERNAL)
        assertThat(log.operationType).isEqualTo(SettingsApiOperationType.GET_TYPE_SPECS)
        assertThat(log.screenKeys).containsExactly("screen1")
        assertThat(log.preferenceKeys).containsExactly("pref1")
        assertThat(log.result).isEqualTo(SettingsApiResult.SUCCESS)
    }

    @Test
    fun setPreferences_withMetricsLogger_logsSplitResults() = runBlocking {
        setupFakeScreensForSetPreferences()
        val fakeLogger = TestMetricsLogger()
        val customService =
            LocalCatalystV2Provider(
                context = context,
                readPermissionChecker = readPermissionChecker,
                writePermissionChecker = setPreferencesPermissionChecker,
                callerSource = SettingsApiCallerSource.INTERNAL,
                metricsLogger = fakeLogger,
            )

        // 1 successful request and 1 precondition failed request
        val successReq =
            SetPreferenceRequest(
                "pref_with_set_string",
                null,
                BasicValue.ofString("new_val")
            )
        val failedPreconditionReq =
            SetPreferenceRequest(
                "pref_with_set_string",
                ParametersMap.ofStatic(mapOf("unexpected_param" to "val")),
                BasicValue.ofString("new_val")
            )

        val request =
            SetPreferencesRequest(
                listOf(successReq, failedPreconditionReq),
                SetStrategy.CONTINUE_ON_FAILURE
            )
        val response = customService.setPreferences(request, 0, 0)

        assertThat(response.results).hasSize(2)
        assertThat(response.results[0].status).isEqualTo(SetResult.STATUS_SUCCESS)
        assertThat(response.results[1].status).isEqualTo(
            SetResult.STATUS_FAILURE_PRECONDITION_NOT_MET
        )

        // Verify split logs: 1 for SUCCESS and 1 for PRECONDITION_FAILED
        assertThat(fakeLogger.logs).hasSize(2)
        val successLog = fakeLogger.logs.first { it.result == SettingsApiResult.SUCCESS }
        val failedLog =
            fakeLogger.logs.first { it.result == SettingsApiResult.PRECONDITION_FAILED }

        assertThat(successLog.operationType).isEqualTo(SettingsApiOperationType.SET_PREFERENCES)
        assertThat(successLog.preferenceKeys).containsExactly("pref_with_set_string")
        assertThat(successLog.screenKeys).isEmpty()

        assertThat(failedLog.operationType).isEqualTo(SettingsApiOperationType.SET_PREFERENCES)
        assertThat(failedLog.preferenceKeys).containsExactly("pref_with_set_string")
        assertThat(failedLog.screenKeys).isEmpty()
    }

    @Test
    fun getScreens_withSettingsApiCallerSourceContext_overridesDefaultCallerSource() = runBlocking {
        val fakeLogger = TestMetricsLogger()
        val customService =
            LocalCatalystV2Provider(
                context = context,
                readPermissionChecker = readPermissionChecker,
                writePermissionChecker = setPreferencesPermissionChecker,
                callerSource = SettingsApiCallerSource.INTERNAL,
                metricsLogger = fakeLogger,
            )

        val request =
            GetScreensRequest(includeFilters = emptySet(), excludeFilters = emptySet())
        withContext(
            SettingsApiCallerSourceContext(
                SettingsApiCallerSource.APP_FUNCTION
            )
        ) {
            customService.getScreens(request, 0, 0)
        }

        assertThat(fakeLogger.logs).hasSize(1)
        assertThat(fakeLogger.logs[0].callerSource)
            .isEqualTo(SettingsApiCallerSource.APP_FUNCTION)
    }

    @Test
    fun setPreferences_withSettingsApiCallerSourceContext_overridesDefaultCallerSource() = runBlocking {
        setupFakeScreensForSetPreferences()
        val fakeLogger = TestMetricsLogger()
        val customService =
            LocalCatalystV2Provider(
                context = context,
                readPermissionChecker = readPermissionChecker,
                writePermissionChecker = setPreferencesPermissionChecker,
                callerSource = SettingsApiCallerSource.INTERNAL,
                metricsLogger = fakeLogger,
            )

        val request =
            SetPreferencesRequest(
                requests =
                    listOf(
                        SetPreferenceRequest(
                            preferenceKey = "pref_with_set_string",
                            value = BasicValue.ofString("new_val1"),
                        )
                    )
            )
        withContext(
            SettingsApiCallerSourceContext(
                SettingsApiCallerSource.APP_FUNCTION
            )
        ) {
            customService.setPreferences(request, 0, 0)
        }

        assertThat(fakeLogger.logs).hasSize(1)
        assertThat(fakeLogger.logs[0].callerSource)
            .isEqualTo(SettingsApiCallerSource.APP_FUNCTION)
    }

    @Test
    fun getPreferences_withMetricsLogger_logsSplitResults() = runBlocking {
        setupFakeScreens()
        val fakeLogger = TestMetricsLogger()
        val customService =
            LocalCatalystV2Provider(
                context = context,
                readPermissionChecker = readPermissionChecker,
                writePermissionChecker = setPreferencesPermissionChecker,
                callerSource = SettingsApiCallerSource.INTERNAL,
                metricsLogger = fakeLogger,
            )

        val request =
            GetPreferencesRequest(
                includeFilters = setOf(
                    GetFilter(key = "pref1"),
                    GetFilter(key = "non_existent_pref")
                ),
                excludeFilters = emptySet()
            )
        customService.getPreferences(request, 0, 0)

        assertThat(fakeLogger.logs).hasSize(2)
        val successLog = fakeLogger.logs.first { it.result == SettingsApiResult.SUCCESS }
        val notFoundLog = fakeLogger.logs.first { it.result == SettingsApiResult.NOT_FOUND }

        assertThat(successLog.operationType).isEqualTo(SettingsApiOperationType.GET_PREFERENCES)
        assertThat(successLog.preferenceKeys).containsExactly("pref1")
        assertThat(successLog.screenKeys).isEmpty()

        assertThat(notFoundLog.operationType).isEqualTo(SettingsApiOperationType.GET_PREFERENCES)
        assertThat(notFoundLog.preferenceKeys).containsExactly("non_existent_pref")
        assertThat(notFoundLog.screenKeys).isEmpty()
    }

    @Test
    fun getScreens_withMetricsLogger_logsSplitResults() = runBlocking {
        setupFakeScreens()
        val fakeLogger = TestMetricsLogger()
        val customService =
            LocalCatalystV2Provider(
                context = context,
                readPermissionChecker = readPermissionChecker,
                writePermissionChecker = setPreferencesPermissionChecker,
                callerSource = SettingsApiCallerSource.INTERNAL,
                metricsLogger = fakeLogger,
            )

        val request =
            GetScreensRequest(
                includeFilters = setOf(
                    GetFilter(key = "test_screen"),
                    GetFilter(key = "non_existent_screen")
                ),
                excludeFilters = emptySet()
            )
        customService.getScreens(request, 0, 0)

        assertThat(fakeLogger.logs).hasSize(2)
        val successLog = fakeLogger.logs.first { it.result == SettingsApiResult.SUCCESS }
        val notFoundLog = fakeLogger.logs.first { it.result == SettingsApiResult.NOT_FOUND }

        assertThat(successLog.operationType).isEqualTo(SettingsApiOperationType.GET_SCREENS)
        assertThat(successLog.screenKeys).containsExactly("test_screen")
        assertThat(successLog.preferenceKeys).isEmpty()

        assertThat(notFoundLog.operationType).isEqualTo(SettingsApiOperationType.GET_SCREENS)
        assertThat(notFoundLog.screenKeys).containsExactly("non_existent_screen")
        assertThat(notFoundLog.preferenceKeys).isEmpty()
    }

    @Test
    fun getPreferences_withMetricsLogger_logsPreconditionFailed() = runBlocking {
        setupFakeScreensForSetPreferences()
        val fakeLogger = TestMetricsLogger()
        val customService =
            LocalCatalystV2Provider(
                context = context,
                readPermissionChecker = readPermissionChecker,
                writePermissionChecker = setPreferencesPermissionChecker,
                callerSource = SettingsApiCallerSource.INTERNAL,
                metricsLogger = fakeLogger,
            )

        val request =
            GetPreferencesRequest(
                includeFilters = setOf(
                    GetFilter(key = "pref_with_set_string"),
                    GetFilter(key = "pref_precond_failing"),
                ),
                excludeFilters = emptySet(),
                dynamicDataIncluded = true,
            )
        customService.getPreferences(request, 0, 0)

        assertThat(fakeLogger.logs).hasSize(2)
        val successLog = fakeLogger.logs.first { it.result == SettingsApiResult.SUCCESS }
        val precondFailedLog =
            fakeLogger.logs.first { it.result == SettingsApiResult.PRECONDITION_FAILED }

        assertThat(successLog.operationType).isEqualTo(SettingsApiOperationType.GET_PREFERENCES)
        assertThat(successLog.preferenceKeys).containsExactly("pref_with_set_string")
        assertThat(successLog.screenKeys).isEmpty()

        assertThat(precondFailedLog.operationType).isEqualTo(SettingsApiOperationType.GET_PREFERENCES)
        assertThat(precondFailedLog.preferenceKeys).containsExactly("pref_precond_failing")
        assertThat(precondFailedLog.screenKeys).isEmpty()
    }

    @Test
    fun getScreens_withMetricsLogger_logsPreconditionFailed() = runBlocking {
        val screenKey = "failing_precond_screen"
        val screenFactory = PreferenceScreenMetadataFactory { _ ->
            object :
                PreferencesApiScreen(
                    key = screenKey,
                    topLevelSettingsCategory = Category.SYSTEM,
                    spaRoutePrefix = "test_route",
                    purpose = 1,
                ) {
                init {
                    precondition("disabled_precond") {
                        DisabledByDeviceConfiguration("Disabled")
                    }
                }
            }
        }
        PreferenceScreenRegistry.apiPreferenceScreenFactories =
            FixedArrayMap(1) { initializer -> initializer.put(screenKey, screenFactory) }

        val fakeLogger = TestMetricsLogger()
        val customService =
            LocalCatalystV2Provider(
                context = context,
                readPermissionChecker = readPermissionChecker,
                writePermissionChecker = setPreferencesPermissionChecker,
                callerSource = SettingsApiCallerSource.INTERNAL,
                metricsLogger = fakeLogger,
            )

        val request =
            GetScreensRequest(
                includeFilters = setOf(GetFilter(key = screenKey)),
                excludeFilters = emptySet(),
                includeDynamicData = true,
            )
        customService.getScreens(request, 0, 0)

        assertThat(fakeLogger.logs).hasSize(1)
        val log = fakeLogger.logs[0]
        assertThat(log.operationType).isEqualTo(SettingsApiOperationType.GET_SCREENS)
        assertThat(log.screenKeys).containsExactly(screenKey)
        assertThat(log.preferenceKeys).isEmpty()
        assertThat(log.result).isEqualTo(SettingsApiResult.PRECONDITION_FAILED)
    }

    @Test
    fun getPreferences_withMetricsLogger_logsPermissionDenied() {
        val fakeLogger = TestMetricsLogger()
        val deniedProvider =
            LocalCatalystV2Provider(
                context = context,
                readPermissionChecker = { _, _, _, _ -> false },
                writePermissionChecker = setPreferencesPermissionChecker,
                callerSource = SettingsApiCallerSource.INTERNAL,
                metricsLogger = fakeLogger,
            )

        val request =
            GetPreferencesRequest(
                includeFilters = setOf(GetFilter(key = "pref1")),
                excludeFilters = emptySet()
            )

        assertThrows(SecurityException::class.java) {
            runBlocking {
                deniedProvider.getPreferences(request, 0, 0)
            }
        }

        assertThat(fakeLogger.logs).hasSize(1)
        val log = fakeLogger.logs[0]
        assertThat(log.operationType).isEqualTo(SettingsApiOperationType.GET_PREFERENCES)
        assertThat(log.preferenceKeys).containsExactly("pref1")
        assertThat(log.screenKeys).isEmpty()
        assertThat(log.result).isEqualTo(SettingsApiResult.PERMISSION_DENIED)
    }

    @Test
    fun getScreens_withMetricsLogger_logsPermissionDenied() {
        val fakeLogger = TestMetricsLogger()
        val deniedProvider =
            LocalCatalystV2Provider(
                context = context,
                readPermissionChecker = { _, _, _, _ -> false },
                writePermissionChecker = setPreferencesPermissionChecker,
                callerSource = SettingsApiCallerSource.INTERNAL,
                metricsLogger = fakeLogger,
            )

        val request =
            GetScreensRequest(
                includeFilters = setOf(GetFilter(key = "test_screen")),
                excludeFilters = emptySet()
            )

        assertThrows(SecurityException::class.java) {
            runBlocking {
                deniedProvider.getScreens(request, 0, 0)
            }
        }

        assertThat(fakeLogger.logs).hasSize(1)
        val log = fakeLogger.logs[0]
        assertThat(log.operationType).isEqualTo(SettingsApiOperationType.GET_SCREENS)
        assertThat(log.screenKeys).containsExactly("test_screen")
        assertThat(log.preferenceKeys).isEmpty()
        assertThat(log.result).isEqualTo(SettingsApiResult.PERMISSION_DENIED)
    }
}

private fun ParametersMap.toStringMap(): Map<String, String> {
    return this.params.mapValues {
        val basicVal = it.value.value
        if (basicVal is BasicValue.StringValue) {
            basicVal.value
        } else {
            ""
        }
    }
}

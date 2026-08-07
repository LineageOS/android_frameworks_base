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

import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.FixedArrayMap
import com.android.settingslib.metadata.IntroducedVersion.API_CINNAMON_BUN
import com.android.settingslib.metadata.KeyParametersSchema
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.metadata.PreferenceScreenMetadataFactory
import com.android.settingslib.metadata.PreferenceScreenMetadataParameterizedFactory
import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.category.Category
import com.android.settingslib.metadata.preferencesapi.types.AnyBoolean
import com.android.settingslib.metadata.preferencesapi.types.AnyString
import com.android.settingslib.testutils.GraphTestUtils
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TypeSpecsResolverTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val apiContext = GraphTestUtils.MockApiContext(context)

    private class TestScreen : PreferencesApiScreen(
        key = "test_screen",
        topLevelSettingsCategory = Category.SYSTEM,
        purpose = 1,
    ) {
        init {
            preference(
                key = "test_pref",
                purpose = 1,
                type = AnyString,
                introducedVersion = API_CINNAMON_BUN,
            ) {
                get { execute { "test" } }
            }
        }
    }

    private class TestParamScreen : PreferencesApiScreen(
        key = "test_param_screen",
        topLevelSettingsCategory = Category.SYSTEM,
        purpose = 2,
    ) {
        init {
            parameters {
                parameter("param1", 2, required = true, type = AnyBoolean)
                prepareSpaRoute { "testRoute" }
            }
        }
    }

    private class TestParamScreenFactory : PreferenceScreenMetadataParameterizedFactory {
        override val parametersSchema: KeyParametersSchema = KeyParametersSchema {
            parameter("param1", 2, required = true, type = AnyBoolean)
        }
        override fun create(context: Context, args: Bundle): PreferenceScreenMetadata = TestParamScreen()
        override fun createWithKeyParameters(context: Context, keyParameters: ValidatedKeyParameters): PreferenceScreenMetadata = TestParamScreen()
        override fun parameters(context: Context): Flow<Bundle> = kotlinx.coroutines.flow.flowOf(Bundle().apply { putBoolean("param1", true) })
        override fun keyParameters(context: Context, apiContext: ApiContext): Flow<ValidatedKeyParameters> = kotlinx.coroutines.flow.flowOf(parametersSchema.prepare("param1" to "true"))
    }

    @Before
    fun setUp() {
        val factories = FixedArrayMap(2) { initializer ->
            initializer.put("test_param_screen", TestParamScreenFactory())
            initializer.put("test_screen", PreferenceScreenMetadataFactory { TestScreen() })
        }
        PreferenceScreenRegistry.apiPreferenceScreenFactories = factories
        PreferenceScreenRegistry.uiPreferenceScreenFactories = factories
    }

    @After
    fun tearDown() {
        PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap()
        PreferenceScreenRegistry.uiPreferenceScreenFactories = FixedArrayMap()
    }

    @Test
    fun resolve_withKeyFilter_scansScreensToDiscoverType() = runBlocking {
        val resolver = TypeSpecsResolver(context, apiContext)

        val request = GetTypeSpecsRequest(
            filter = setOf(GetTypeSpecsFilter(key = "AnyString")),
            includeDynamicData = false,
        )

        val responses = resolver.resolve(request, CoroutineScope(Dispatchers.Default))

        assertThat(responses).hasSize(1)
        assertThat(responses.first().definition.typeSpecKey).isEqualTo("AnyString")
    }

    @Test
    fun resolve_withParameterKeyFilter_resolvesParameterType() = runBlocking {
        val resolver = TypeSpecsResolver(context, apiContext)

        val request = GetTypeSpecsRequest(
            filter = setOf(GetTypeSpecsFilter(key = "AnyBoolean")),
            includeDynamicData = false,
        )

        val responses = resolver.resolve(request, CoroutineScope(Dispatchers.Default))

        assertThat(responses).hasSize(1)
        assertThat(responses.first().definition.typeSpecKey).isEqualTo("AnyBoolean")
    }

    @Test
    fun resolve_withPreferenceKeyFilter_resolvesPreferenceTypeSpec() = runBlocking {
        val resolver = TypeSpecsResolver(context, apiContext)

        val request = GetTypeSpecsRequest(
            filter = setOf(GetTypeSpecsFilter(preferenceKey = "test_pref")),
            includeDynamicData = false,
        )

        val responses = resolver.resolve(request, CoroutineScope(Dispatchers.Default))

        assertThat(responses).hasSize(1)
        assertThat(responses.first().definition.typeSpecKey).isEqualTo("AnyString")
    }

    @Test
    fun resolve_withNonexistentKeyFilter_returnsEmptySet() = runBlocking {
        val resolver = TypeSpecsResolver(context, apiContext)

        val request = GetTypeSpecsRequest(
            filter = setOf(GetTypeSpecsFilter(key = "NonexistentType")),
            includeDynamicData = false,
        )

        val responses = resolver.resolve(request, CoroutineScope(Dispatchers.Default))

        assertThat(responses).isEmpty()
    }

    @Test
    fun resolve_withScreenKeyFilter_collectsTypesFromScreenHierarchyAndParameters() = runBlocking {
        val resolver = TypeSpecsResolver(context, apiContext)

        val request = GetTypeSpecsRequest(
            filter = setOf(GetTypeSpecsFilter(screenKey = "test_param_screen")),
            includeDynamicData = false,
        )

        val responses = resolver.resolve(request, CoroutineScope(Dispatchers.Default))

        assertThat(responses).hasSize(1)
        assertThat(responses.first().definition.typeSpecKey).isEqualTo("AnyBoolean")
    }

    @Test
    fun resolve_emptyFilter_resolvesAllRegisteredScreens() = runBlocking {
        val resolver = TypeSpecsResolver(context, apiContext)

        val request = GetTypeSpecsRequest(
            filter = emptySet(),
            includeDynamicData = false,
        )

        val responses = resolver.resolve(request, CoroutineScope(Dispatchers.Default))

        assertThat(responses.any { it.definition.typeSpecKey == "AnyString" }).isTrue()
        assertThat(responses.any { it.definition.typeSpecKey == "AnyBoolean" }).isTrue()
    }

    @Test
    fun resolve_includeDynamicDataFalse_returnsEmptyInstances() = runBlocking {
        val resolver = TypeSpecsResolver(context, apiContext)

        val request = GetTypeSpecsRequest(
            filter = emptySet(),
            includeDynamicData = false,
        )

        val responses = resolver.resolve(request, CoroutineScope(Dispatchers.Default))

        assertThat(responses).isNotEmpty()
        for (state in responses) {
            assertThat(state.instances).isEmpty()
        }
    }
}
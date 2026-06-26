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

package com.android.settingslib.metadata.preferencesapi.adapter

import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.KeyParametersSchema
import com.android.settingslib.metadata.PreferenceHierarchy
import com.android.settingslib.metadata.PreferenceScreenMetadataFactory
import com.android.settingslib.metadata.PreferenceScreenMetadataParameterizedFactory
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferenceHierarchy
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.category.Category
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.metadata.HighlightMenuKeyProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import androidx.fragment.app.Fragment

@RunWith(RobolectricTestRunner::class)
class PreferencesApiScreenFactoryAdapterTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun testFactory_ParameterizedFactoryAdapterMapping() {
        val fakeV1Factory = FakeV1Factory()
        val adapter = PreferencesApiScreenParameterizedFactoryAdapter(fakeV1Factory)

        // Verify parameters schema propagates
        assertThat(adapter.parametersSchema).isEqualTo(fakeV1Factory.parametersSchema)

        // Verify createWithKeyParameters wraps screen successfully
        val screenInstance =
            adapter.createWithKeyParameters(context, ValidatedKeyParameters.EMPTY)
        assertThat(screenInstance).isInstanceOf(PreferencesApiScreenAdapter::class.java)
        assertThat(screenInstance.key).isEqualTo("fake_v1_screen")
    }

    @Test
    fun testFactory_NonParameterizedFactoryDelegation() {
        val fakeV1Factory = object : PreferenceScreenMetadataFactory {
            val screen = FakeV1Screen()
            override fun create(context: Context) = screen
        }
        val adapter = PreferencesApiScreenFactoryAdapter(fakeV1Factory)

        // Verify create delegates and wraps screen successfully
        val screenInstance = adapter.create(context)
        assertThat(screenInstance).isInstanceOf(PreferencesApiScreenAdapter::class.java)
        assertThat(screenInstance.key).isEqualTo("fake_v1_screen")
    }

    @Test
    fun testFactory_ParameterizedFactoryDelegations() {
        runBlocking {
            val fakeV1Factory = FakeV1Factory()
            val adapter = PreferencesApiScreenParameterizedFactoryAdapter(fakeV1Factory)

            // Verify create(context, Bundle) delegates
            val bundleArgs = Bundle().apply { putString("fake_arg", "fake_val") }
            val screenArgsInstance = adapter.create(context, bundleArgs)
            assertThat(screenArgsInstance).isInstanceOf(PreferencesApiScreenAdapter::class.java)
            assertThat(screenArgsInstance.key).isEqualTo("fake_v1_screen")

            // Verify parameters(context) delegates
            val parameters = adapter.parameters(context).toList()
            assertThat(parameters).hasSize(1)
            assertThat(parameters[0].getString("fake_flow_arg")).isEqualTo("fake_flow_val")

            // Verify acceptEmptyArguments delegates
            assertThat(adapter.acceptEmptyArguments()).isTrue()
        }
    }

    @Test
    fun testFactory_NativePreferencesApiScreenNotWrapped() {
        val nativeV2Screen = FakeNativeV2Screen()
        val fakeFactory = PreferenceScreenMetadataFactory { nativeV2Screen }
        val adapter = PreferencesApiScreenFactoryAdapter(fakeFactory)

        // Verify native V2 screen is returned directly without wrapping in PreferencesApiScreenAdapter
        val screenInstance = adapter.create(context)
        assertThat(screenInstance).isNotInstanceOf(PreferencesApiScreenAdapter::class.java)
        assertThat(screenInstance).isSameInstanceAs(nativeV2Screen)
    }

    @Test
    fun testFactory_NativePreferencesApiScreenParameterizedNotWrapped() {
        val nativeV2Screen = FakeNativeV2Screen()
        val fakeFactory = FakeNativeV2Factory(nativeV2Screen)
        val adapter = PreferencesApiScreenParameterizedFactoryAdapter(fakeFactory)

        // Verify create(context) native bypass
        val screenInstance = adapter.create(context)
        assertThat(screenInstance).isNotInstanceOf(PreferencesApiScreenAdapter::class.java)
        assertThat(screenInstance).isSameInstanceAs(nativeV2Screen)

        // Verify create(context, args) native bypass
        val screenArgsInstance = adapter.create(context, Bundle.EMPTY)
        assertThat(screenArgsInstance).isNotInstanceOf(PreferencesApiScreenAdapter::class.java)
        assertThat(screenArgsInstance).isSameInstanceAs(nativeV2Screen)

        // Verify createWithKeyParameters native bypass
        val screenKeyParamsInstance =
            adapter.createWithKeyParameters(context, ValidatedKeyParameters.EMPTY)
        assertThat(screenKeyParamsInstance).isNotInstanceOf(PreferencesApiScreenAdapter::class.java)
        assertThat(screenKeyParamsInstance).isSameInstanceAs(nativeV2Screen)
    }

    class FakeV1Screen : PreferenceScreenMetadata,
        com.android.settingslib.preference.PreferenceScreenProvider,
        HighlightMenuKeyProvider {
        override val key = "fake_v1_screen"
        override val purpose = 622
        override val title = 0
        override val highlightMenuKey = 0
        override fun fragmentClass(): Class<out Fragment>? = null
        override fun createPreferenceScreen(
            factory: com.android.settingslib.preference.PreferenceScreenFactory,
            coroutineScope: CoroutineScope
        ): androidx.preference.PreferenceScreen? = null

        override fun getPreferenceHierarchy(
            context: Context,
            coroutineScope: CoroutineScope
        ): PreferenceHierarchy =
            preferenceHierarchy(context) {}
    }

    class FakeV1Factory : PreferenceScreenMetadataParameterizedFactory {
        override val parametersSchema = KeyParametersSchema { }
        override fun create(context: Context) = FakeV1Screen()
        override fun create(context: Context, args: Bundle) = FakeV1Screen()
        override fun createWithKeyParameters(
            context: Context,
            keyParameters: ValidatedKeyParameters
        ) = FakeV1Screen()

        override fun parameters(context: Context): Flow<Bundle> = flowOf(
            Bundle().apply { putString("fake_flow_arg", "fake_flow_val") }
        )

        override fun keyParameters(context: Context, apiContext: ApiContext) =
            flowOf(ValidatedKeyParameters.EMPTY)

        override fun acceptEmptyArguments() = true
    }

    class FakeNativeV2Screen : PreferencesApiScreen(
        key = "fake_native_v2_screen",
        topLevelSettingsCategory = Category.SYSTEM,
        purpose = 0
    ) {
        override fun getPreferenceHierarchy(context: Context, coroutineScope: CoroutineScope) =
            preferenceHierarchy(context) {}
    }

    class FakeNativeV2Factory(private val screen: PreferencesApiScreen) :
        PreferenceScreenMetadataParameterizedFactory {
        override val parametersSchema = KeyParametersSchema { }
        override fun create(context: Context) = screen
        override fun create(context: Context, args: Bundle) = screen
        override fun createWithKeyParameters(
            context: Context,
            keyParameters: ValidatedKeyParameters
        ) = screen

        override fun parameters(context: Context) = flowOf(Bundle.EMPTY)
        override fun keyParameters(context: Context, apiContext: ApiContext) =
            flowOf(ValidatedKeyParameters.EMPTY)

        override fun acceptEmptyArguments() = true
    }
}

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
import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.test.core.app.ApplicationProvider
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.datastore.Permissions
import com.android.settingslib.metadata.HighlightMenuKeyProvider
import com.android.settingslib.metadata.PersistentPreference
import com.android.settingslib.metadata.PreferenceAvailabilityProvider
import com.android.settingslib.metadata.PreferenceHierarchy
import com.android.settingslib.metadata.PreferenceMetadata
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.metadata.SensitivityLevel
import com.android.settingslib.metadata.UI_ONLY_PREFERENCE
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferenceHierarchy
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.category.Category
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.Custom
import com.android.settingslib.metadata.preferencesapi.preconditions.PreconditionStability
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PreferencesApiScreenAdapterTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun testWrapper_MetadataMapping() {
        val fakeV1Screen = FakeV1Screen()
        val wrapper = PreferencesApiScreenAdapter.create(context, fakeV1Screen)

        assertThat(wrapper.key).isEqualTo(fakeV1Screen.key)
        assertThat(wrapper.purpose).isEqualTo(fakeV1Screen.purpose)
        assertThat(wrapper.topLevelSettingsCategory).isEqualTo(Category.SYSTEM)
        assertThat(wrapper.screenPreconditions).isEmpty()
    }

    @Test
    fun testWrapper_PreferenceFiltering() {
        val fakeV1Screen = FakeV1Screen()
        val wrapper = PreferencesApiScreenAdapter.create(context, fakeV1Screen)

        // FakeV1Screen defines 3 preferences: 1 data, 1 UI-only, 1 sub-screen
        // Wrapper should only contain the data preference
        assertThat(wrapper.preferences).hasSize(1)
        assertThat(wrapper.preferences[0].key).isEqualTo("prf_data_pref_enabled")
    }

    @Test
    fun testWrapper_ScreenPreconditionsAndPermissionsMapping() {
        runBlocking {
            val fakeV1Screen = FakeV1ScreenWithPreconditions()
            val wrapper = PreferencesApiScreenAdapter.create(context, fakeV1Screen)

            // Verify screen permissions mapped (defaults to EMPTY in V1)
            assertThat(wrapper.screenPermissions).isEqualTo(Permissions.EMPTY)

            // Verify screen preconditions list size
            assertThat(wrapper.screenPreconditions).hasSize(1)

            val precondition = wrapper.screenPreconditions[0]
            assertThat(precondition.getDescription(context)).isEqualTo("Fake availability description")

            // Verify evaluation (Allowed when isAvailable = true)
            fakeV1Screen.isAvailableVal = true
            val opContext = ApiOperationContext(
                context = context,
                apiContext = mock<ApiContext>(),
                parameters = ValidatedKeyParameters.EMPTY
            )
            assertThat(precondition.evaluate(opContext)).isEqualTo(Allowed)

            // Verify evaluation (Custom when isAvailable = false)
            fakeV1Screen.isAvailableVal = false
            val checkResult = precondition.evaluate(opContext)
            assertThat(checkResult).isInstanceOf(Custom::class.java)
            assertThat((checkResult as Custom).getReason(context)).isEqualTo("Fake availability description")
        }
    }

    @Test
    fun testWrapper_CategoryResolution() {
        // highlightMenuKey = 0 resolves to Category.SYSTEM
        val fakeV1ScreenDefault = FakeV1ScreenWithCategory(0)
        val wrapperDefault = PreferencesApiScreenAdapter.create(context, fakeV1ScreenDefault)
        assertThat(wrapperDefault.topLevelSettingsCategory).isEqualTo(Category.SYSTEM)

        // highlightMenuKey pointing to a string matching Category resolves successfully
        val mockContext = mock<Context> {
            on { getString(1001) } doReturn "top_level_network"
            on { resources } doReturn context.resources
        }
        val fakeV1ScreenNetwork = FakeV1ScreenWithCategory(1001)
        val wrapperNetwork = PreferencesApiScreenAdapter.create(mockContext, fakeV1ScreenNetwork)
        assertThat(wrapperNetwork.topLevelSettingsCategory).isEqualTo(Category.NETWORK)
    }

    @Test
    fun testWrapper_FragmentAdapterVariants() {
        // Screen with fragment class instantiates PreferencesApiScreenWithFragmentAdapter
        val fakeV1ScreenWithFragment = FakeV1ScreenWithFragment(Fragment::class.java)
        val wrapperWithFragment =
            PreferencesApiScreenAdapter.create(context, fakeV1ScreenWithFragment)
        assertThat(wrapperWithFragment.fragmentClass()).isEqualTo(Fragment::class.java)

        // Screen without fragment class instantiates PreferencesApiScreenWithoutFragmentAdapter
        val fakeV1ScreenNoFragment = FakeV1ScreenWithFragment(null)
        val wrapperNoFragment = PreferencesApiScreenAdapter.create(context, fakeV1ScreenNoFragment)
        assertThat(wrapperNoFragment.fragmentClass()).isNull()
    }

    @Test
    fun testWrapper_SensitivityLevelAndTags() {
        val fakeV1Screen = FakeV1ScreenWithMetadata()
        val wrapper = PreferencesApiScreenAdapter.create(context, fakeV1Screen)

        // Verify sensitivity level delegates
        assertThat(wrapper.sensitivityLevel).isEqualTo(SensitivityLevel.REQUIRES_CONFIRMATION)

        // Verify tags are propagated, "api-first" is appended, and default "getUncategorizedDeviceState" is appended
        assertThat(wrapper.tags(context)).asList()
            .containsExactly("fake_tag", "api-first", "getUncategorizedDeviceState")
    }

    @Test
    fun testWrapper_LaunchIntentAndExtrasDelegation() {
        val fakeV1Screen = FakeV1ScreenWithLaunchDetails()
        val wrapper = PreferencesApiScreenAdapter.create(context, fakeV1Screen)

        // Verify getLaunchIntent delegates
        val intent = wrapper.getLaunchIntent(context, null)
        assertThat(intent).isNotNull()
        assertThat(intent?.action).isEqualTo("fake_intent_action")

        // Verify getLaunchScreenExtra delegates
        val bundle = wrapper.getLaunchScreenExtra(context)
        assertThat(bundle.getString("fake_extra_key")).isEqualTo("fake_extra_val")
    }

    @Test
    fun testWrapper_CustomLaunchIntentOverridesFragmentClass() {
        val fakeV1Screen = FakeV1ScreenWithFragmentAndCustomLaunchIntent()
        val wrapper = PreferencesApiScreenAdapter.create(context, fakeV1Screen)

        assertThat(wrapper.fragmentClass()).isNull()
        val intent = wrapper.getLaunchIntent(context, null)

        assertThat(intent).isNotNull()
        assertThat(intent?.action).isEqualTo("fake_custom_action")
    }

    class FakeV1Screen : PreferenceScreenMetadata,
        com.android.settingslib.preference.PreferenceScreenProvider,
        HighlightMenuKeyProvider {
        override val key = "fake_v1_screen"
        override val purpose = 456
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
            preferenceHierarchy(context) {
                +FakeDataPreference()
                +FakeUiOnlyPreference()
                +FakeSubScreen()
            }
    }

    class FakeV1ScreenWithPreconditions : PreferenceScreenMetadata,
        PreferenceAvailabilityProvider,
        HighlightMenuKeyProvider {
        override val key = "fake_v1_screen_preconditions"
        override val purpose = 0
        override val title = 0
        override val highlightMenuKey = 0
        override fun fragmentClass(): Class<out Fragment>? = null

        var isAvailableVal = true

        override val availabilityDescription = "Fake availability description"
        override fun isAvailable(context: Context) = isAvailableVal
        override fun getAvailabilityStability() = PreconditionStability.UNSTABLE

        override fun getPreferenceHierarchy(
            context: Context,
            coroutineScope: CoroutineScope
        ): PreferenceHierarchy =
            preferenceHierarchy(context) {}
    }

    class FakeDataPreference : PersistentPreference<Boolean> {
        override val key = "prf_data_pref_enabled"
        override val storageKey = "data_pref"
        override val purpose = 123
        override val valueType = Boolean::class.javaObjectType
        override val supportsWrite = true
    }

    class FakeUiOnlyPreference : PreferenceMetadata {
        override val key = "ui_only_pref"
        override val purpose = 0
        override fun tags(context: Context) = arrayOf(UI_ONLY_PREFERENCE)
    }

    class FakeSubScreen : PreferenceScreenMetadata {
        override val key = "sub_screen"
        override val purpose = 0
        override val title = 0
        override fun fragmentClass() = null
        override fun getPreferenceHierarchy(
            context: Context,
            coroutineScope: CoroutineScope
        ): PreferenceHierarchy =
            preferenceHierarchy(context) {}
    }

    class FakeV1ScreenWithCategory(private val menuKeyRes: Int) : PreferenceScreenMetadata,
        HighlightMenuKeyProvider {
        override val key = "fake_v1_screen_category"
        override val purpose = 0
        override val title = 0
        override val highlightMenuKey = menuKeyRes
        override fun fragmentClass(): Class<out Fragment>? = null
        override fun getPreferenceHierarchy(
            context: Context,
            coroutineScope: CoroutineScope
        ): PreferenceHierarchy =
            preferenceHierarchy(context) {}
    }

    class FakeV1ScreenWithFragment(private val fragmentClazz: Class<out Fragment>?) :
        PreferenceScreenMetadata,
        HighlightMenuKeyProvider {
        override val key = "fake_v1_screen_fragment"
        override val purpose = 0
        override val title = 0
        override val highlightMenuKey = 0
        override fun fragmentClass() = fragmentClazz
        override fun getPreferenceHierarchy(
            context: Context,
            coroutineScope: CoroutineScope
        ): PreferenceHierarchy =
            preferenceHierarchy(context) {}
    }

    class FakeV1ScreenWithMetadata : PreferenceScreenMetadata,
        HighlightMenuKeyProvider {
        override val key = "fake_v1_screen_metadata"
        override val purpose = 0
        override val title = 0
        override val highlightMenuKey = 0
        override val sensitivityLevel = SensitivityLevel.REQUIRES_CONFIRMATION
        override fun tags(context: Context) = arrayOf("fake_tag")
        override fun fragmentClass(): Class<out Fragment>? = null
        override fun getPreferenceHierarchy(
            context: Context,
            coroutineScope: CoroutineScope
        ): PreferenceHierarchy =
            preferenceHierarchy(context) {}
    }

    class FakeV1ScreenWithLaunchDetails : PreferenceScreenMetadata,
        HighlightMenuKeyProvider {
        override val key = "fake_v1_screen_launch"
        override val purpose = 0
        override val title = 0
        override val highlightMenuKey = 0
        override fun fragmentClass(): Class<out Fragment>? = null

        override fun getLaunchIntent(context: Context, metadata: PreferenceMetadata?): Intent {
            return Intent("fake_intent_action")
        }

        override fun getLaunchScreenExtra(context: Context): Bundle {
            return Bundle().apply { putString("fake_extra_key", "fake_extra_val") }
        }

        override fun getPreferenceHierarchy(
            context: Context,
            coroutineScope: CoroutineScope
        ): PreferenceHierarchy =
            preferenceHierarchy(context) {}
    }

    class FakeV1ScreenWithFragmentAndCustomLaunchIntent : PreferenceScreenMetadata,
        HighlightMenuKeyProvider {
        override val key = "fake_v1_screen_fragment_custom_launch"
        override val purpose = 0
        override val title = 0
        override val highlightMenuKey = 0
        override fun fragmentClass(): Class<out Fragment> = Fragment::class.java

        override fun getLaunchIntent(context: Context, metadata: PreferenceMetadata?): Intent {
            return Intent("fake_custom_action")
        }

        override fun getPreferenceHierarchy(
            context: Context,
            coroutineScope: CoroutineScope
        ): PreferenceHierarchy =
            preferenceHierarchy(context) {}
    }
}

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
import android.os.UserHandle
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.IntroducedVersion.API_BAKLAVA
import com.android.settingslib.metadata.IntroducedVersion.API_CINNAMON_BUN
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.ApiPreferenceConfigBuilder
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.category.Category
import com.android.settingslib.metadata.preferencesapi.multiusers.ManagementScope.OWN_USER
import com.android.settingslib.metadata.preferencesapi.multiusers.PreferenceTarget.USER
import com.android.settingslib.metadata.preferencesapi.preconditions.reusable.HasWorkProfile
import com.android.settingslib.metadata.preferencesapi.types.AnyBoolean
import com.android.settingslib.metadata.test.R
import com.android.settingslib.preference.PreferenceFragment
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever

@RunWith(AndroidJUnit4::class)
class PreconditionsDslTest {

    @Test
    fun dsl_acceptsPreconditionObjects_PreferenceBuilder() = runTest {
        val preference = ApiPreferenceConfigBuilder(
            "key",
            R.string.preference_purpose1,
            AnyBoolean,
            API_BAKLAVA,
            USER(canManage = OWN_USER),
            null,
            emptyList(),
            { null },
            { null }
        ).apply {
            // Add reusable precondition directly to PreferenceBuilder
            precondition(HasWorkProfile)
            get { execute { true } }
        }.build()

        val context = ApplicationProvider.getApplicationContext<Context>()
        assertThat(preference.preconditions.size).isEqualTo(1)
        assertThat(
            preference.preconditions.first().getDescription(context)
        ).isEqualTo("The device must have a work profile.")

        val mockContext = mock(Context::class.java)
        val mockUserManager = mock(UserManager::class.java)
        whenever(mockContext.getSystemService(UserManager::class.java)).thenReturn(mockUserManager)
        whenever(mockUserManager.userProfiles).thenReturn(listOf(UserHandle.of(0)))
        whenever(mockUserManager.isManagedProfile(0)).thenReturn(false)

        val mockApiContext = mock(ApiContext::class.java)

        val apiOperationContext = ApiOperationContext(
            context = mockContext,
            mockApiContext,
            parameters = ValidatedKeyParameters.EMPTY
        )
        val result = preference.preconditions.first().evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(EnterpriseRestriction::class.java)
        assertThat((result as EnterpriseRestriction).getReason(mockContext)).isEqualTo("The device must have a work profile.")
    }

    @Test
    fun dsl_acceptsPreconditionObjects_GetBuilder() = runTest {
        val preference = ApiPreferenceConfigBuilder(
            "key",
            R.string.preference_purpose1,
            AnyBoolean,
            API_BAKLAVA,
            USER(canManage = OWN_USER),
            null,
            emptyList(),
            { null },
            { null }
        ).apply {
            get {
                precondition(HasWorkProfile)
                execute { true }
            }
        }.build()

        val context = ApplicationProvider.getApplicationContext<Context>()
        assertThat(preference.get.preconditions.size).isEqualTo(1)
        assertThat(
            preference.get.preconditions.first().getDescription(context)
        ).isEqualTo("The device must have a work profile.")
    }

    @Test
    fun dsl_acceptsPreconditionObjects_ScreenBuilder() = runTest {
        val screen = object : PreferencesApiScreen(
            key = "screen_key",
            topLevelSettingsCategory = Category.SYSTEM,
            fragment = PreferenceFragment::class,
            purpose = R.string.preference_screen_purpose,
        ) {
            init {
                precondition(HasWorkProfile)
                preference(
                    key = "key",
                    purpose = R.string.preference_purpose1,
                    type = AnyBoolean,
                    introducedVersion = API_CINNAMON_BUN,
                ) {
                    get { execute { true } }
                }
            }
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        assertThat(screen.screenPreconditions.size).isEqualTo(1)
        assertThat(
            screen.screenPreconditions.first().getDescription(context)
        ).isEqualTo("The device must have a work profile.")
    }

    @Test
    fun dsl_acceptsPreconditionObjects_SetBuilder() = runTest {
        val preference = ApiPreferenceConfigBuilder(
            "key",
            R.string.preference_purpose1,
            AnyBoolean,
            API_BAKLAVA,
            USER(canManage = OWN_USER),
            null,
            emptyList(),
            { null },
            { null }
        ).apply {
            get { execute { true } }
            set {
                precondition(HasWorkProfile)
                execute {}
            }
        }.build()

        val context = ApplicationProvider.getApplicationContext<Context>()
        assertThat(preference.set!!.preconditions.size).isEqualTo(1)
        assertThat(
            preference.set!!.preconditions.first().getDescription(context)
        ).isEqualTo("The device must have a work profile.")
    }

    @Test
    fun dsl_acceptsPreconditionObjects_WarningBuilder() = runTest {
        val preference = ApiPreferenceConfigBuilder(
            "key",
            R.string.preference_purpose1,
            AnyBoolean,
            API_BAKLAVA,
            USER(canManage = OWN_USER),
            null,
            emptyList(),
            { null },
            { null }
        ).apply {
            get { execute { true } }
            set {
                warning {
                    precondition(HasWorkProfile)
                    warn("Warning message")
                }
                execute {}
            }
        }.build()

        val context = ApplicationProvider.getApplicationContext<Context>()
        assertThat(preference.set!!.warning!!.preconditions.size).isEqualTo(1)
        assertThat(
            preference.set!!.warning!!.preconditions.first().getDescription(context)
        ).isEqualTo("The device must have a work profile.")
    }
}

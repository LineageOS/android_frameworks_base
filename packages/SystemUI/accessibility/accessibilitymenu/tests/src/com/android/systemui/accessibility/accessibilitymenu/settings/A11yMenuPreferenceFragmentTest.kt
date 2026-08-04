/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.accessibility.accessibilitymenu.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.view.accessibility.Flags
import androidx.core.net.toUri
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.collapsingtoolbar.R as CollapsingToolbarR
import com.android.systemui.accessibility.accessibilitymenu.A11yMenuApplication
import com.android.systemui.accessibility.accessibilitymenu.R
import com.android.systemui.accessibility.accessibilitymenu.settings.data.PreferenceRepository
import com.android.systemui.accessibility.accessibilitymenu.settings.data.PreferenceRepositoryImpl
import com.android.systemui.accessibility.accessibilitymenu.settings.ui.view.A11yMenuPreferenceFragment
import com.android.systemui.accessibility.accessibilitymenu.settings.ui.view.A11yMenuSettingsActivity
import com.android.systemui.accessibility.accessibilitymenu.settings.ui.view.HelpPreference
import com.android.systemui.accessibility.accessibilitymenu.settings.ui.view.LargeButtonPreference
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

/** Tests for [A11yMenuPreferenceFragment]. */
@RunWith(AndroidJUnit4::class)
class A11yMenuPreferenceFragmentTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private lateinit var originalRepo: PreferenceRepository
    private lateinit var application: A11yMenuApplication
    private lateinit var sharedPreferences: android.content.SharedPreferences

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        originalRepo = application.preferenceRepository
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(application)
        sharedPreferences.edit().clear().commit()
        application
            .getSharedPreferences(
                PreferenceRepositoryImpl.SETTINGS_BACKUP_NAME,
                Context.MODE_PRIVATE,
            )
            .edit()
            .clear()
            .commit()
    }

    @After
    fun tearDown() {
        application.setPreferenceRepositoryForTest(originalRepo)
        sharedPreferences.edit().clear().commit()
        application
            .getSharedPreferences(
                PreferenceRepositoryImpl.SETTINGS_BACKUP_NAME,
                Context.MODE_PRIVATE,
            )
            .edit()
            .clear()
            .commit()
    }

    @Test
    @EnableFlags(Flags.FLAG_A11YMENU_REFRESH)
    fun isLargeButtonsEnabled_withA11yMenuApplication_returnsRepositoryValue() {
        val mockRepo: PreferenceRepository = mock()
        mockRepo.stub { on { isLargeButtonsEnabledSync() } doReturn true }
        application.setPreferenceRepositoryForTest(mockRepo)

        val isEnabled = A11yMenuPreferenceFragment.isLargeButtonsEnabled(application)

        assertThat(isEnabled).isTrue()
        verify(mockRepo).isLargeButtonsEnabledSync()
    }

    @Test
    fun isLargeButtonsEnabled_withNormalContext_fallbackToSharedPreferences() {
        val normalContext =
            object : ContextWrapper(application) {
                override fun getApplicationContext(): Context = this
            }

        val prefs = PreferenceManager.getDefaultSharedPreferences(normalContext)
        val key = normalContext.getString(R.string.pref_large_buttons)
        prefs.edit().putBoolean(key, true).commit()

        val isEnabled = A11yMenuPreferenceFragment.isLargeButtonsEnabled(normalContext)

        assertThat(isEnabled).isTrue()
    }

    @Test
    fun launchFragment_preferenceItemsCountIsTwo() {
        launchFragment { fragment ->
            assertThat(fragment.preferenceScreen.preferenceCount).isEqualTo(2)
        }
    }

    @Test
    fun launchFragment_verifyPreferencesOrder() {
        launchFragment { fragment ->
            assertThat(fragment.preferenceScreen.getPreference(0).key)
                .isEqualTo(LargeButtonPreference.KEY)
            assertThat(fragment.preferenceScreen.getPreference(1).key).isEqualTo(HelpPreference.KEY)
        }
    }

    @Test
    fun launchFragment_canResolveBrowserIntent_helpPreferenceIsVisible() {
        assumeTrue(canResolveBrowserIntent())

        launchFragment { fragment ->
            val helpPreference = fragment.findPreference<Preference>(HelpPreference.KEY)

            assertThat(helpPreference).isNotNull()
            assertThat(helpPreference!!.isVisible).isTrue()
        }
    }

    @Test
    fun launchFragment_cannotResolveBrowserIntent_helpPreferenceIsInvisible() {
        assumeFalse(canResolveBrowserIntent())

        launchFragment { fragment ->
            val helpPreference = fragment.findPreference<Preference>(HelpPreference.KEY)

            assertThat(helpPreference).isNotNull()
            assertThat(helpPreference!!.isVisible).isFalse()
        }
    }

    private fun canResolveBrowserIntent(): Boolean {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val browserIntent = Intent(Intent.ACTION_VIEW, context.getString(R.string.help_url).toUri())

        return context.packageManager.queryIntentActivities(browserIntent, 0).isNotEmpty()
    }

    private inline fun launchFragment(crossinline action: (A11yMenuPreferenceFragment) -> Unit) {
        ActivityScenario.launch(A11yMenuSettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                // Activity executes commit() so it's guaranteed to be in the fragment manager if
                // activity is created.
                // executePendingTransactions() ensures immediate fragment availability inside the
                // block for assertions.
                activity.supportFragmentManager.executePendingTransactions()
                val fragment =
                    activity.supportFragmentManager.findFragmentById(
                        CollapsingToolbarR.id.content_frame
                    ) as A11yMenuPreferenceFragment
                action(fragment)
            }
        }
    }
}

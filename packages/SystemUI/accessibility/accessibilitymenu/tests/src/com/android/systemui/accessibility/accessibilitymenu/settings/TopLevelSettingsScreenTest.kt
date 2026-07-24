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

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.datastore.SharedPreferencesStorage
import com.android.settingslib.metadata.FixedArrayMap
import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.metadata.preferencesapi.adapter.ApiAdapterUtils
import com.android.systemui.accessibility.accessibilitymenu.R
import com.android.systemui.accessibility.accessibilitymenu.settings.data.PreferenceRepositoryImpl
import com.android.systemui.accessibility.accessibilitymenu.settings.ui.view.A11yMenuSettingsActivity
import com.android.systemui.accessibility.accessibilitymenu.settings.ui.view.TopLevelSettingsScreen
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Test class for [TopLevelSettingsScreen]. */
@RunWith(AndroidJUnit4::class)
class TopLevelSettingsScreenTest {
    private val appContext: Context = ApplicationProvider.getApplicationContext()
    private val preferenceScreenCreator = TopLevelSettingsScreen()

    @Before
    fun setUp() {
        // Setup preference screen registry for test
        val storage =
            SharedPreferencesStorage.getDefault(
                context = appContext,
                name = PreferenceRepositoryImpl.SETTINGS_BACKUP_NAME,
            )
        PreferenceScreenRegistry.setKeyValueStoreProvider { context, preference -> storage }
        PreferenceScreenRegistry.uiPreferenceScreenFactories =
            FixedArrayMap(1) { it.put(TopLevelSettingsScreen.KEY) { TopLevelSettingsScreen() } }
        PreferenceScreenRegistry.apiPreferenceScreenFactories =
            ApiAdapterUtils.wrapFactories(PreferenceScreenRegistry.uiPreferenceScreenFactories)
    }

    @Test
    fun getKey() {
        assertThat(preferenceScreenCreator.key).isEqualTo(TopLevelSettingsScreen.KEY)
    }

    @Test
    fun getTitle() {
        assertThat(preferenceScreenCreator.title)
            .isEqualTo(R.string.accessibility_menu_settings_name)
    }

    @Test
    fun getPurpose() {
        assertThat(preferenceScreenCreator.purpose)
            .isEqualTo(R.string.accessibility_menu_top_level_settings_purpose)
    }

    @Test
    fun getLaunchIntent_returnsA11yMenuSettingsActivityIntent() {
        val intent = preferenceScreenCreator.getLaunchIntent(appContext, null)
        assertThat(intent).isNotNull()
        assertThat(intent!!.action).isEqualTo(Intent.ACTION_MAIN)
        assertThat(intent.component)
            .isEqualTo(ComponentName(appContext, A11yMenuSettingsActivity::class.java))
    }
}

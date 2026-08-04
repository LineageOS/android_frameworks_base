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

package com.android.systemui.accessibility.accessibilitymenu

import android.app.Application
import android.content.Context
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.datastore.SharedPreferencesStorage
import com.android.settingslib.metadata.FixedArrayMap
import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.metadata.preferencesapi.adapter.ApiAdapterUtils
import com.android.systemui.accessibility.accessibilitymenu.menu.domain.repository.ShortcutRepository
import com.android.systemui.accessibility.accessibilitymenu.menu.domain.repository.ShortcutRepositoryImpl
import com.android.systemui.accessibility.accessibilitymenu.settings.data.PreferenceRepository
import com.android.systemui.accessibility.accessibilitymenu.settings.data.PreferenceRepositoryImpl
import com.android.systemui.accessibility.accessibilitymenu.settings.ui.view.TopLevelSettingsScreen

/** Application class for the Accessibility Menu. */
class A11yMenuApplication : Application() {

    lateinit var preferenceRepository: PreferenceRepository
        private set

    lateinit var shortcutRepository: ShortcutRepository
        private set

    override fun onCreate() {
        super.onCreate()

        val storage =
            SharedPreferencesStorage.getDefault(
                context = this,
                name = PreferenceRepositoryImpl.SETTINGS_BACKUP_NAME,
            )
        val prefRepository = PreferenceRepositoryImpl(this)
        preferenceRepository = prefRepository
        shortcutRepository = ShortcutRepositoryImpl()

        PreferenceScreenRegistry.apiContextGenerator = { context -> A11yMenuApiContext(context) }
        PreferenceScreenRegistry.setKeyValueStoreProvider { _, _ -> storage }
        PreferenceScreenRegistry.uiPreferenceScreenFactories =
            FixedArrayMap(1) { it.put(TopLevelSettingsScreen.KEY) { TopLevelSettingsScreen() } }
        PreferenceScreenRegistry.apiPreferenceScreenFactories =
            ApiAdapterUtils.wrapFactories(PreferenceScreenRegistry.uiPreferenceScreenFactories)
    }

    @androidx.annotation.VisibleForTesting
    fun setPreferenceRepositoryForTest(repository: PreferenceRepository) {
        preferenceRepository = repository
    }
}

private class A11yMenuApiContext(private val context: Context) : ApiContext {
    override fun getString(resId: Int): String = context.getString(resId)
}

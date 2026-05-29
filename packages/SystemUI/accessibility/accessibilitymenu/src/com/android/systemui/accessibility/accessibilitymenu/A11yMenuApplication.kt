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
import com.android.systemui.accessibility.accessibilitymenu.settings.TopLevelSettingsScreen

/** Application class for the Accessibility Menu. */
class A11yMenuApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        if (Flags.catalystA11yMenu()) {
            val storage =
                SharedPreferencesStorage.getDefault(
                    context = this,
                    name = "a11y_menu_settings_backup",
                )
            PreferenceScreenRegistry.apiContextGenerator = { context ->
                A11yMenuApiContext(context)
            }
            PreferenceScreenRegistry.setKeyValueStoreProvider { context, preference -> storage }
            PreferenceScreenRegistry.preferenceScreenMetadataFactories =
                FixedArrayMap(1) { it.put(TopLevelSettingsScreen.KEY) { TopLevelSettingsScreen() } }
        }
    }
}

private class A11yMenuApiContext(private val context: Context) : ApiContext {
    override fun getString(resId: Int): String = context.getString(resId)
}

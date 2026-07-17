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

package com.android.systemui.accessibility.accessibilitymenu.settings.data

import android.content.Context
import android.content.SharedPreferences
import com.android.settingslib.datastore.SharedPreferencesStorage
import com.android.systemui.accessibility.accessibilitymenu.menu.domain.repository.MenuSettingsRepository
import kotlinx.coroutines.flow.Flow

/** Repository to manage and expose AccessibilityMenu preferences. */
interface PreferenceRepository : MenuSettingsRepository {
    /** Synchronously checks if large buttons preference is enabled. */
    fun isLargeButtonsEnabledSync(): Boolean

    companion object {
        const val KEY_LARGE_BUTTON = "pref_large_buttons"
    }
}

/** Implementation of [PreferenceRepository] using [SharedPreferencesStorage]. */
class PreferenceRepositoryImpl(private val context: Context) : PreferenceRepository {

    private val storage: SharedPreferencesStorage by lazy {
        SharedPreferencesStorage.getDefault(context, SETTINGS_BACKUP_NAME)
    }

    private val sharedPreferences: SharedPreferences
        get() = storage.sharedPreferences

    override val isLargeButtonsEnabled: Flow<Boolean> by lazy {
        storage.observeBooleanKey(PreferenceRepository.KEY_LARGE_BUTTON, false)
    }

    override fun isLargeButtonsEnabledSync(): Boolean {
        return sharedPreferences.getBoolean(PreferenceRepository.KEY_LARGE_BUTTON, false)
    }

    companion object {
        const val SETTINGS_BACKUP_NAME = "a11y_menu_settings_backup"
    }
}

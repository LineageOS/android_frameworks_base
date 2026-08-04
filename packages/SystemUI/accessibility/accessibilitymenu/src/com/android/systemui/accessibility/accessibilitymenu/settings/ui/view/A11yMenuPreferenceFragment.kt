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

package com.android.systemui.accessibility.accessibilitymenu.settings.ui.view

import android.content.Context
import android.view.accessibility.Flags
import androidx.preference.PreferenceManager
import com.android.settingslib.preference.PreferenceFragment
import com.android.systemui.accessibility.accessibilitymenu.A11yMenuApplication
import com.android.systemui.accessibility.accessibilitymenu.R

/** Settings/preferences fragment for AccessibilityMenu. */
class A11yMenuPreferenceFragment : PreferenceFragment() {

    override fun getPreferenceScreenBindingKey(context: Context): String =
        TopLevelSettingsScreen.KEY

    companion object {
        /**
         * Returns large buttons settings state.
         *
         * @param context The parent context
         * @return `true` large button is enabled; `false` large button is disabled
         */
        @JvmStatic
        fun isLargeButtonsEnabled(context: Context?): Boolean {
            if (context == null) {
                return false
            }
            val appContext = context.applicationContext
            if (Flags.a11ymenuRefresh() && appContext is A11yMenuApplication) {
                return appContext.preferenceRepository.isLargeButtonsEnabledSync()
            }
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            val key = context.resources.getString(R.string.pref_large_buttons)
            return prefs.getBoolean(key, false)
        }
    }
}

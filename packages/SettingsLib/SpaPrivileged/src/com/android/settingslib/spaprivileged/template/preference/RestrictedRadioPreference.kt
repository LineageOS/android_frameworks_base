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

package com.android.settingslib.spaprivileged.template.preference

import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Composable
import com.android.settingslib.spa.widget.preference.ListPreferenceModel
import com.android.settingslib.spa.widget.preference.RadioPreferences
import com.android.settingslib.spaprivileged.model.enterprise.Restrictions
import com.android.settingslib.spaprivileged.model.enterprise.RestrictionsProviderFactory
import com.android.settingslib.spaprivileged.model.enterprise.RestrictionsProviderImpl
import com.android.settingslib.spaprivileged.template.preference.RestrictedRadioPreferenceModel.Companion.RestrictedRadioWrapper

@Composable
fun RestrictedRadioPreference(
    model: ListPreferenceModel,
    restrictions: Restrictions,
    ifBlockedByAdminOverrideSelectedIdTo: Int? = null,
) {
    RestrictedRadioPreference(
        model = model,
        restrictions = restrictions,
        restrictionsProviderFactory = ::RestrictionsProviderImpl,
        ifBlockedByAdminOverrideSelectedIdTo = ifBlockedByAdminOverrideSelectedIdTo,
    )
}

@VisibleForTesting
@Composable
internal fun RestrictedRadioPreference(
    model: ListPreferenceModel,
    restrictions: Restrictions,
    ifBlockedByAdminOverrideSelectedIdTo: Int? = null,
    restrictionsProviderFactory: RestrictionsProviderFactory,
) {
    if (restrictions.isEmpty()) {
        RadioPreferences(model)
        return
    }
    restrictionsProviderFactory.RestrictedRadioWrapper(
        model = model,
        restrictions = restrictions,
        ifBlockedByAdminOverrideSelectedIdTo = ifBlockedByAdminOverrideSelectedIdTo,
    ) {
        RadioPreferences(it)
    }
}

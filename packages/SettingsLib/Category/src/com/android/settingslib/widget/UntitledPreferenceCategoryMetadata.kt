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

package com.android.settingslib.widget

import android.content.Context
import com.android.settingslib.metadata.IntroducedVersion
import com.android.settingslib.metadata.PreferenceGroup
import com.android.settingslib.metadata.UI_ONLY_PREFERENCE
import com.android.settingslib.preference.PreferenceBinding

/** Metadata and binding for [UntitledPreferenceCategory]. */
class UntitledPreferenceCategoryMetadata(
    override val key: String,
    override val purpose: Int,
    override val introducedVersion: String = IntroducedVersion.API_BAKLAVA,
) : PreferenceGroup, PreferenceBinding {

    override fun tags(context: Context) = arrayOf(UI_ONLY_PREFERENCE, introducedVersion)

    override fun createWidget(context: Context) = UntitledPreferenceCategory(context)
}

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
package com.android.settingslib.graph

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Filtering criteria for querying type specifications in a [GetTypeSpecsRequest].
 *
 * All non-null fields in this filter act as restrictive matching criteria.
 *
 * @property key The globally unique identifier key of the target data type specification ([ApiType.getKey])
 *   to resolve (e.g. `CustomEnum:com.android.settings.display.darkmode.DarkThemeMode` or `TimeOfDay`). If `null`, types matching any type spec key are included.
 * @property preferenceKey The preference key ([PreferenceMetadata.key]) whose associated data type specification
 *   should be resolved (e.g. `dark_theme_mode_selector`). If `null`, preferences matching any preference key are included.
 * @property screenKey The preference screen key whose associated preference hierarchy and parameter
 *   schema types should be resolved. If `null`, types across all registered preference screens are searched.
 * @property parameters A set of parameter specialization constraints to filter runtime type instances.
 *   If `null`, all parameter specializations are included.
 */
@Parcelize
data class GetTypeSpecsFilter(
    val key: String? = null,
    val preferenceKey: String? = null,
    val screenKey: String? = null,
    val parameters: Set<Parameters>? = null
) : Parcelable {
    companion object {
        fun allKeysAllParameters() = setOf(GetTypeSpecsFilter())
    }
}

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

/**
 * Filter criteria used when requesting type specifications.
 *
 * @property key The unique identifier key for a setting.
 * @property preferenceKey The preference key associated with the setting.
 * @property screenKey The screen key where the setting is located.
 * @property parametersMaps A set of parameter maps to filter by.
 */
data class GetTypeSpecsFilter(
    val key: String? = null,
    val preferenceKey: String? = null,
    val screenKey: String? = null,
    val parametersMaps: Set<ParametersMap>? = null
)  {
    companion object {
        /**
         * Creates a filter that matches all keys and all parameters (i.e., no filtering).
         *
         * @return A set containing a single, empty [GetTypeSpecsFilter].
         */
        fun allKeysAllParameters() = setOf(GetTypeSpecsFilter())
    }
}

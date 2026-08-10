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
 * A filter used to query elements (preferences, screens, type specs) from the settings graph.
 *
 * The filter matches if the element's key matches [key], or if it has a tag that matches [tag].
 * If [parametersMaps] is specified, it restricts the match to specific parameter values.
 *
 * @property key The key of the element to match, or null to match any key.
 * @property parametersMaps The set of parameter maps to match, restricting the filter to specific instances.
 * @property tag The tag of the element to match, or null to match any tag.
 */
data class GetFilter(
    val key: String?,
    val parametersMaps: Set<ParametersMap> = emptySet(),
    val tag: String? = null
)

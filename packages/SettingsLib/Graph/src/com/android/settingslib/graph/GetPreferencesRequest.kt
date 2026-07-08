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
 * Request details for retrieving preferences from the preference graph.
 *
 * @property includeFilters Set of filters specifying which preferences to include in the response.
 *   If empty, matches all preferences.
 * @property excludeFilters Set of filters specifying which preferences to exclude from the response.
 * @property dynamicDataIncluded Whether to include instances.
 * @property typeSpecsIncluded Whether to include type specification schemas in the response.
 * @property preconditionsIncluded Whether to evaluate and return precondition status (e.g. availability,
 *   restrictions) for the preferences.
 * @property pageToken Token for retrieving the next page of results in a paginated query.
 */
data class GetPreferencesRequest(
    val includeFilters: Set<GetPreferencesFilter> = emptySet(),
    val excludeFilters: Set<GetPreferencesFilter> = emptySet(),
    val dynamicDataIncluded: Boolean = false,
    val typeSpecsIncluded: Boolean = false,
    val preconditionsIncluded: Boolean = true,
    val pageToken: String? = null,
) 

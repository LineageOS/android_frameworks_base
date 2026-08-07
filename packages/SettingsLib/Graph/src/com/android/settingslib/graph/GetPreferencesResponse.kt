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
 * Response containing catalyst data returned for a [GetPreferencesRequest].
 *
 * @property preferences Set of resolved preference states containing metadata and dynamic values.
 * @property typeSpecs Set of type specification states defined for preferences.
 * @property preconditions Set of precondition states evaluated for preferences.
 * @property nextPageToken Token to retrieve the next page of results. If null, there are no more pages.
 */
data class GetPreferencesResponse(
    val preferences: Set<PreferenceState> = emptySet(),
    val typeSpecs: Set<TypeSpecState> = emptySet(),
    val preconditions: Set<PreconditionState> = emptySet(),
    val nextPageToken: String? = null,
) 

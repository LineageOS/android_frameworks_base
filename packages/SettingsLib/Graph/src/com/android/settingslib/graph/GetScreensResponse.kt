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
 * Response for [GetScreensServiceClient.getScreens].
 *
 * @property screens the set of screen definitions and their instances.
 * @property preferences the set of preference definitions and their values, if requested.
 * @property typeSpecs the set of type specs, if requested.
 * @property preconditions the set of preconditions.
 * @property nextPageToken token for the next page of results, or null if there are no more results.
 */
@Parcelize
data class GetScreensResponse(
    val screens: Set<ScreenDefinitionResponse>,
    val preferences: Set<PreferenceDefinitionResponse>,
    val typeSpecs: Set<TypeSpecDefinitionResponse>,
    val preconditions: Set<PreconditionDefinitionResponse> = emptySet(),
    val nextPageToken: String? = null
) : Parcelable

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
 * Request for [GetScreensServiceClient.getScreens].
 *
 * @property targets the filters to apply when retrieving screens. Defaults to all keys and all parameters.
 * @property visitedScreens visited preference screen keys to filter out.
 * @property includeDynamicData if true, dynamic data will be included in the response. If false
 *   then only static data will be included.
 * @property includePreferences if true, preferences will be included in the response under the
 *   [GetScreensResponse.preferences] key. Otherwise only the references to the preferences will be
 *   available and the preferences themselves must be fetched separately.
 * @property includeTypeSpecs if true, type specs will be included in the response under the
 *   [GetScreensResponse.typeSpecs] key. Otherwise only the references to the type specs will be
 *   available and the type specs themselves must be fetched separately.
 * @property includePreconditions if true, preconditions will be included in the response.
 * @property onlyIncludePreferences if true, only screens that contain preferences will be returned.
 * @property pageToken token for the next page of results.
 * @property pageSize maximum number of screens to return.
 */
@Parcelize
data class GetScreensRequest(
    val targets: Set<GetScreensFilter> = GetScreensFilter.allKeysAllParameters(),
    val visitedScreens: Set<String> = setOf(),
    val includeDynamicData: Boolean = false,
    val includePreferences: Boolean = false,
    val includeTypeSpecs: Boolean = false,
    val includePreconditions: Boolean = true,
    val onlyIncludePreferences: Boolean = true,
    val pageToken: String? = null,
    val pageSize: Int? = null,
) : Parcelable

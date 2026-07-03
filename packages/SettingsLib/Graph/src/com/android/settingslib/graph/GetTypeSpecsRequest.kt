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
 * Request object for querying type specification definitions and their cached or runtime instances.
 *
 * This request is passed to [IGetScreensService.getTypeSpecs] or [TypeSpecsResolver.resolve] to discover
 * available preference or parameter types across the settings graph.
 *
 * @property filter A set of [GetTypeSpecsFilter] criteria defining which type specifications to resolve.
 *   Defaults to [GetTypeSpecsFilter.allKeysAllParameters], which resolves all known type specs across
 *   all registered preference screens.
 * @property includeDynamicData Whether to include runtime/dynamic type instances and their resolved
 *   values in the response. If `false`, only static type definitions and metadata are returned.
 */
@Parcelize
data class GetTypeSpecsRequest(
    val filter: Set<GetTypeSpecsFilter> = GetTypeSpecsFilter.allKeysAllParameters(),
    val includeDynamicData: Boolean = false,
) : Parcelable

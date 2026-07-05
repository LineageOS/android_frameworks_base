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

@Parcelize
data class PreferenceDefinition(
	val key: String,
	val parameters: ParametersSchema? = null,
	val purpose: String,
	val permissions: PermissionRequirement,
	val preferenceTarget: PreferenceTarget? = null,
	val preferenceManagementScope: ManagementScope? = null,
	val preconditions: Set<PreconditionRelation>,
	val setPreconditions: Set<PreconditionRelation>,
	val type: TypeSpecReference,
	val isWritable: Boolean,
	val sensitivity: Sensitivity,
	val tags: Set<String> = emptySet(),
	val readPermit: Int? = null,
	val writePermit: Int? = null,
	val readPermissions: PermissionRequirement? = null,
	val writePermissions: PermissionRequirement? = null
) : Parcelable

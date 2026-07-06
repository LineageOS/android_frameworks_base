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
 * Static structural definition and metadata describing a preference or parameter data type specification.
 *
 * @property key The globally unique, stable string key identifying this data type.
 * @property parameters Optional [ParametersSchema] defining parameterization rules for this type (e.g.
 *   units of measurement or filter arguments).
 * @property type The underlying [BasicType] (e.g. boolean, integer, or string) used to represent values.
 * @property description Human-readable documentation explaining what the type represents and its valid options.
 * @property finite Whether this type has a finite, enumerable set of valid options.
 * @property preconditions A set of [Precondition] rules dictating when this type specification is valid or available.
 */
@Parcelize
data class TypeSpecDefinition(
	val key: String,
	val parameters: ParametersSchema? = null,
	val type: BasicType,
	val description: String,
	val finite: Boolean,
	val preconditions: Set<Precondition>
) : Parcelable

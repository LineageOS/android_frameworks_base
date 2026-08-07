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
 * Definition of a Type Spec, specifying its key, type, parameters schema,
 * restrictions, and access constraints.
 *
 * @property typeSpecKey The unique identifier key for the type specification.
 * @property params Optional schema for configuration parameters.
 * @property type The basic type of the associated values.
 * @property description A developer-facing description of what this type spec represents.
 * @property finite Indicates whether the range of possible values for this type is finite.
 * @property preconditions The set of preconditions that must be met to access or modify values of this type.
 * @property permissions Optional permission requirements needed to read or write values.
 * @property intRestrictions Integer range or constraint restrictions, applicable if [type] is numeric.
 * @property unitOfMeasurement Optional string representing the unit of measurement (e.g., "dB", "ms").
 */
data class TypeSpecDefinition(
    val typeSpecKey: String,
    val params: ParametersSchemaMap? = null,
    val type: BasicType,
    val description: String,
    val finite: Boolean,
    val preconditions: Set<PreconditionRelation>,
    val permissions: PermissionRequirement? = null,
    val intRestrictions: IntRestrictions? = null,
    val unitOfMeasurement: String? = null
)

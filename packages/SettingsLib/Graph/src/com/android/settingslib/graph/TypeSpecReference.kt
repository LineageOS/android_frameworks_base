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
 * A reference to a [TypeSpecDefinition] using its key, specifying a relation type and
 * optional parameter values.
 *
 * @property typeSpecKey The unique key of the referenced type specification.
 * @property relationType The type of relation to the referenced type specification.
 * @property parametersMap Optional parameters associated with this reference.
 */
data class TypeSpecReference(
    val typeSpecKey: String,
    val relationType: RelationType = RelationType.ofMatchContainer(),
    val parametersMap: ParametersMap? = null
)
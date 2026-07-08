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
 * Represents the definition of a preference screen.
 *
 * @property key The unique key identifying the screen.
 * @property params The schema defining parameters for parameterized screens.
 * @property purpose The purpose or role of this screen.
 * @property managementScope The user/management scope this screen belongs to.
 * @property permissions The required permission configurations to access this screen.
 * @property preconditions Preconditions relation for accessing this screen.
 * @property elements The list of UI elements contained in the screen.
 * @property sensitivity The sensitivity level of the screen data.
 * @property tags The set of tags categorized under this screen.
 */
data class ScreenDefinition(
    val key: String,
    val params: ParametersSchemaMap? = null,
    val purpose: String,
    val managementScope: ManagementScope? = null,
    val permissions: PermissionRequirement?,
    val preconditions: Set<PreconditionRelation>,
    val elements: List<ScreenElement> = emptyList(),
    val sensitivity: Int = 1, // Sensitivity.LEVEL_LOW
    val tags: Set<String> = emptySet()
) 

/** Represents an element on the screen. */
interface ScreenElement 

/**
 * Relation between preferences and screen parameters.
 *
 * @property key The key of the preference in this relation.
 * @property relationType The type of relationship between the preference and parameters.
 */
data class PreferenceRelation(
    val key: String,
    val relationType: RelationType,
) : ScreenElement


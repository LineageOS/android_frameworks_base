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

import android.content.Intent
import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class ScreenDefinition(
    val key: String,
    val parameters: ParametersSchema? = null,
    val purpose: String,
    val managementScope: ManagementScope? = null,
    val permissions: PermissionRequirement?,
    val preconditions: Set<PreconditionRelation>,
    val elements: List<ScreenElement> = emptyList(),
    val intent: Intent?
) : Parcelable

/** Represents an element on the screen. */
interface ScreenElement : Parcelable

/** Type of relation between preferences. */
interface RelationType : Parcelable {
    val value: String
}

/** Relation between preferences and screen parameters */
@Parcelize
data class PreferenceRelation(
    val key: String,
    val relationType: RelationType,
) : ScreenElement

/** Relation type indicating it matches parent. */
@Parcelize
data class MatchParent(
    override val value: String = "MATCHES_PARENT"
) : RelationType

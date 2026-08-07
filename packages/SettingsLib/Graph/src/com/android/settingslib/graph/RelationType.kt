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
 * Represents the type of relationship.
 *
 * @property type The integer representing the relation type.
 */
data class RelationType(val type: Int)  {
    companion object {
        /** Relation type representing a match container. */
        const val TYPE_MATCH_CONTAINER = 1
        /** Relation type representing that relation is not applicable. */
        const val TYPE_NOT_APPLICABLE = 2
        /** Relation type representing an unknown relation. */
        const val TYPE_UNKNOWN_RELATION = 3

        /** Creates a [RelationType] of match container type. */
        fun ofMatchContainer() = RelationType(TYPE_MATCH_CONTAINER)
        /** Creates a [RelationType] of not applicable type. */
        fun ofNotApplicable() = RelationType(TYPE_NOT_APPLICABLE)
        /** Creates a [RelationType] of unknown type. */
        fun ofUnknown() = RelationType(TYPE_UNKNOWN_RELATION)
    }
}

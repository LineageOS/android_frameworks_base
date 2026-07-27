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
 * Defines the schema and metadata for a preference, including its identity key,
 * purpose, reading/writing preconditions and permissions, data type, read-only status,
 * sensitivity, tags, and user scope.
 */
data class PreferenceDefinition(
    /**
     * Unique key identifying the preference.
     */
    val key: String,

    /**
     * Schema mapping for any dynamic parameters associated with this preference.
     */
    val params: ParametersSchemaMap? = null,

    /**
     * Clear text explaining the purpose of this preference.
     */
    val purpose: String,
    /**
     * Set of preconditions required to read the value of this preference.
     */
    val accessPreconditions: Set<PreconditionRelation>,
    /**
     * Set of preconditions required to read the value of this preference.
     */
    val getPreconditions: Set<PreconditionRelation>,
    /**
     * Set of preconditions required to write/modify the value of this preference.
     */
    val writePreconditions: Set<PreconditionRelation>,

    /**
     * The type specification reference of the preference's value.
     */
    val type: TypeSpecReference,

    /**
     * Whether this preference is read-only.
     */
    val isReadOnly: Boolean,

    /**
     * Sensitivity level of the preference's data (e.g. for privacy/security).
     */
    val sensitivity: Int,

    /**
     * A set of tags associated with this preference for classification or filtering.
     */
    val tags: Set<String> = emptySet(),

    /**
     * Android permission requirements required to read this preference.
     */
    val readPermissions: PermissionRequirement? = null,

    /**
     * Android permission requirements required to write/modify this preference.
     */
    val writePermissions: PermissionRequirement? = null,
    /**
     * The user scope of this preference. Can be one of [USER_SCOPE_UNKNOWN], [USER_SCOPE_DEVICE],
     * [USER_SCOPE_PROFILE_GROUP], or [USER_SCOPE_USER].
     */
    val userScope: Int,
    val setWarning: String? = null
) {
    companion object {
        /**
         * Represents an unknown or unspecified user scope.
         */
        const val USER_SCOPE_UNKNOWN = 0

        /**
         * Represents a preference scoped to the entire device.
         */
        const val USER_SCOPE_DEVICE = 1

        /**
         * Represents a preference scoped to a profile group (e.g. work and personal profiles).
         */
        const val USER_SCOPE_PROFILE_GROUP = 2

        /**
         * Represents a preference scoped to an individual user.
         */
        const val USER_SCOPE_USER = 3
    }
}

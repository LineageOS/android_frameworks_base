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
 * Represents a permission requirement, which can be a single permission,
 * a logical combination of permissions (AND, OR), or unknown.
 */
class PermissionRequirement private constructor(
    /**
     * The type of the permission requirement.
     * Can be one of [TYPE_UNKNOWN], [TYPE_PERMISSION], [TYPE_AND], or [TYPE_OR].
     */
    val type: Int,
    private val permission: String? = null,
    private val first: PermissionRequirement? = null,
    private val second: PermissionRequirement? = null
)  {

    /**
     * Gets the permission string if the type is [TYPE_PERMISSION].
     *
     * @return The permission string.
     * @throws IllegalStateException If the type is not [TYPE_PERMISSION] or if the permission is null.
     */
    fun getPermissions(): String {
        if (type != TYPE_PERMISSION) {
            throw IllegalStateException("Not a single permission requirement")
        }
        return permission ?: throw IllegalStateException("permission is null despite being TYPE_PERMISSION")
    }

    /**
     * Gets the first permission requirement if the type is [TYPE_AND] or [TYPE_OR].
     *
     * @return The first child [PermissionRequirement].
     * @throws IllegalStateException If the type has no children or if the child is null.
     */
    fun getFirst(): PermissionRequirement {
        if (type != TYPE_AND && type != TYPE_OR) {
            throw IllegalStateException("Type $type has no children")
        }
        return first ?: throw IllegalStateException("first is null despite composite type")
    }

    /**
     * Gets the second permission requirement if the type is [TYPE_AND] or [TYPE_OR].
     *
     * @return The second child [PermissionRequirement].
     * @throws IllegalStateException If the type has no children or if the child is null.
     */
    fun getSecond(): PermissionRequirement {
        if (type != TYPE_AND && type != TYPE_OR) {
            throw IllegalStateException("Type $type has no children")
        }
        return second ?: throw IllegalStateException("second is null despite composite type")
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PermissionRequirement) return false
        if (type != other.type) return false
        return when (type) {
            TYPE_UNKNOWN -> true
            TYPE_PERMISSION -> getPermissions() == other.getPermissions()
            TYPE_AND, TYPE_OR -> getFirst() == other.getFirst() && getSecond() == other.getSecond()
            else -> false
        }
    }

    override fun hashCode(): Int {
        return when (type) {
            TYPE_UNKNOWN -> type
            TYPE_PERMISSION -> 31 * type + getPermissions().hashCode()
            TYPE_AND, TYPE_OR -> 31 * type + getFirst().hashCode() + getSecond().hashCode()
            else -> type
        }
    }

    companion object {
        /**
         * Represents an unknown or unspecified permission requirement.
         */
        const val TYPE_UNKNOWN = 0

        /**
         * Represents a single permission requirement.
         */
        const val TYPE_PERMISSION = 1

        /**
         * Represents a logical AND combination of two permission requirements.
         */
        const val TYPE_AND = 2

        /**
         * Represents a logical OR combination of two permission requirements.
         */
        const val TYPE_OR = 3

        /**
         * Creates a [PermissionRequirement] of type [TYPE_UNKNOWN].
         *
         * @return An unknown permission requirement.
         */
        fun ofUnknown() = PermissionRequirement(TYPE_UNKNOWN)

        /**
         * Creates a [PermissionRequirement] of type [TYPE_PERMISSION] for the given [permission].
         *
         * @param permission The required Android permission name.
         * @return A single permission requirement.
         */
        fun ofPermission(permission: String) = PermissionRequirement(TYPE_PERMISSION, permission = permission)

        /**
         * Creates a logical AND combination of two [PermissionRequirement]s.
         *
         * @param a The first permission requirement.
         * @param b The second permission requirement.
         * @return A composite permission requirement requiring both [a] and [b].
         */
        fun and(a: PermissionRequirement, b: PermissionRequirement) = PermissionRequirement(TYPE_AND, first = a, second = b)

        /**
         * Creates a logical OR combination of two [PermissionRequirement]s.
         *
         * @param a The first permission requirement.
         * @param b The second permission requirement.
         * @return A composite permission requirement requiring either [a] or [b].
         */
        fun or(a: PermissionRequirement, b: PermissionRequirement) = PermissionRequirement(TYPE_OR, first = a, second = b)
    }
}

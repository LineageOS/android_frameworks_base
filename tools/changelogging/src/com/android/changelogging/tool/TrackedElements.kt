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

package com.android.changelogging.tool

enum class CollectionType {
    NONE,
    ARRAY,
    LIST,
    SPARSE_ARRAY,
}

enum class TransformType {
    NONE,
    IDENTITY_HASH_CODE,
}

data class TrackedField(
    val containingClassFqn: String,
    val fieldName: String,
    val id: Int,
    val fieldTypeFqn: String,
    val isNested: Boolean = false,
    val collectionType: CollectionType = CollectionType.NONE,
    val proto: List<String> = emptyList(),
    val nullable: Boolean = false,
    val transform: TransformType = TransformType.NONE,
    val isProtoInlined: Boolean = false,
    val isPolymorphic: Boolean = false,
    val isFinal: Boolean = false,
)

sealed interface TrackedParent {
    data object None : TrackedParent

    data class Inlined(val id: Int) : TrackedParent

    data class Proto(val id: Int, val protoPath: List<String>) : TrackedParent
}

data class TrackedType(
    val classFqn: String,
    val parentClassFqn: String? = null,
    val entryPointProto: List<String> = emptyList(),
    val isPolymorphic: Boolean = false,
    val trackedParent: TrackedParent = TrackedParent.None,
)

val TrackedParent.id: Int
    get() =
        when (this) {
            is TrackedParent.Inlined -> id
            is TrackedParent.Proto -> id
            TrackedParent.None -> error("None has no ID")
        }

fun TrackedType.hasTrackedParent(): Boolean = this.trackedParent !is TrackedParent.None

fun CollectionType.getLoopBound(fieldName: String): String =
    when (this) {
        CollectionType.LIST -> "$fieldName.size()"
        CollectionType.ARRAY -> "$fieldName.length"
        CollectionType.SPARSE_ARRAY -> "$fieldName.size()"
        CollectionType.NONE ->
            throw IllegalArgumentException("Collection type cannot be NONE in loop generation")
    }

fun CollectionType.getElementAccess(fieldName: String, indexVar: String): String =
    when (this) {
        CollectionType.LIST -> "$fieldName.get($indexVar)"
        CollectionType.ARRAY -> "$fieldName[$indexVar]"
        CollectionType.SPARSE_ARRAY -> "$fieldName.valueAt($indexVar)"
        CollectionType.NONE ->
            throw IllegalArgumentException("Collection type cannot be NONE in loop generation")
    }

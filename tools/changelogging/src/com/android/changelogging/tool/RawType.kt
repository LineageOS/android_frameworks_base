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

data class RawType(
    val classFqn: String,
    val isExternal: Boolean = false,
    val parentClassFqn: String? = null,
    val entryPointProto: List<String> = emptyList(),
    val isPolymorphic: Boolean = false,
    val identityHashProto: List<String> = emptyList(),
    val parent: Parent = Parent.None,
    val fields: List<Field> = emptyList(),
) {
    data class Field(
        val fieldName: String,
        val fieldTypeFqn: String,
        val isNested: Boolean = false,
        val collectionType: CollectionType = CollectionType.NONE,
        val proto: List<String> = emptyList(),
        val nullable: Boolean = false,
        val transform: TransformType = TransformType.NONE,
        val isProtoInlined: Boolean = false,
        val isFinal: Boolean = false,
    )

    sealed interface Parent {
        data object None : Parent

        data object Inlined : Parent

        data class Proto(val protoPath: List<String>) : Parent
    }

    fun hasTrackedParent(): Boolean = this.parent !is RawType.Parent.None
}

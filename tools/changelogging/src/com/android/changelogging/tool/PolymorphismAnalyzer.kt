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

class PolymorphismAnalyzer {
    fun analyze(graph: TrackedGraph) {
        // Propagate down polymorphism
        val visited = mutableSetOf<TrackedGraph.Type>()
        fun resolveTypePolymorphismRec(type: TrackedGraph.Type): Boolean {
            if (type in visited) {
                return type.isPolymorphic
            }
            visited.add(type)
            val parent = type.trackedParent?.type
            if (parent != null) {
                val isParentPolymorphic = resolveTypePolymorphismRec(parent)
                if (isParentPolymorphic) {
                    type.isPolymorphic = true
                }
            }
            return type.isPolymorphic
        }

        graph.types.forEach { resolveTypePolymorphismRec(it) }

        // Check parent/child type polymorphism is correct
        graph.types.forEach { type ->
            val parent = type.trackedParent?.type ?: return@forEach
            if (type.isPolymorphic && !parent.isPolymorphic) {
                throw IllegalArgumentException(
                    "Invalid polymorphism: tracked type ${type.fqn} is polymorphic, " +
                        "but its tracked parent ${parent.fqn} is not."
                )
            }
        }

        // Infer fields polymorphism
        graph.types.forEach { type ->
            type.fields.forEach { field ->
                val fieldType = field.type
                field.isPolymorphic =
                    if (fieldType is TrackedGraph.FieldType.Nested) {
                        fieldType.type.isPolymorphic
                    } else {
                        false
                    }
            }
        }

        // Check inlineProto consistency
        graph.types.forEach { type ->
            type.fields.forEach { field ->
                if (field.isPolymorphic && field.proto is TrackedGraph.Proto.Inlined) {
                    throw IllegalArgumentException(
                        "Invalid tracked field ${field.toUserFacingString()}: inlined fields cannot be polymorphic."
                    )
                }
            }
        }
    }
}

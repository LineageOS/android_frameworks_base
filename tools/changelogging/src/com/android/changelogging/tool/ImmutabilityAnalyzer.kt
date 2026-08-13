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

class ImmutabilityAnalyzer {
    fun analyze(graph: TrackedGraph) {
        // Build helper lookup maps
        val fieldsOfType = mutableMapOf<TrackedGraph.Type, MutableList<TrackedGraph.Field>>()
        val typesByParent = mutableMapOf<TrackedGraph.Type, MutableList<TrackedGraph.Type>>()
        graph.types.forEach { type ->
            type.trackedParent?.let { parent ->
                typesByParent.getOrPut(parent.type) { mutableListOf() }.add(type)
            }

            type.fields.forEach { field ->
                if (field.type is TrackedGraph.FieldType.Nested) {
                    fieldsOfType.getOrPut(field.type.type) { mutableListOf() }.add(field)
                }
            }
        }

        // Optimistically initialize as immutable all fields, as well as types whose immutability
        // has not been explicitly set yet. Knowledge about immutability of non-instrumentable
        // types or external types is already available from graph construction:
        // - Non-instrumentable types are either immutable or mutable via mutator methods, as
        //   specified in Config.NON_INSTRUMENTABLE_TYPES.
        // - All external types are initialized as mutable. External types in header jars are being
        //   stripped from their private fields, hence trying to infer an external type's
        //   immutability based on its fields would break. So let's defensively assume that any
        //   external type is mutable.
        graph.types
            .filter { it.isInstrumentable }
            .forEach { type ->
                if (!type.isChangeTrackingInitialized) {
                    type.changeTracking = ChangeTracking.Immutable
                }
                type.fields.forEach { field -> field.isImmutable = true }
            }

        // Find "trivial" mutable fields
        val trivialMutableFields =
            graph.types
                .flatMap { it.fields }
                .filter { field ->
                    !field.isFinal ||
                        field.isPolymorphic ||
                        field.collectionType != CollectionType.NONE
                }

        // Find "trivial" mutable types: everything that wasn't initialized as immutable above.
        val trivialMutableTypes = graph.types.filter { !it.isImmutable }

        // Initialize BFS
        val bfsQueue = ArrayDeque<Any>()
        val visited = mutableSetOf<Any>()

        trivialMutableTypes.forEach { type ->
            if (type.isInstrumentable) type.setMutable()
            bfsQueue.addLast(type)
            visited.add(type)
        }
        trivialMutableFields.forEach { field ->
            field.isImmutable = false
            bfsQueue.addLast(field)
            visited.add(field)
        }

        // Find "transitive" mutable fields/types:
        // Run BFS loop that starts from "trivial" mutable fields/types, propagates mutability from
        // a field to the enclosing type T, then to the fields with same type T or to derived types,
        // and so on...
        while (bfsQueue.isNotEmpty()) {
            val current = bfsQueue.removeFirst()
            when (current) {
                is TrackedGraph.Field -> {
                    // Propagate mutability to enclosing type
                    val enclosingType = current.containingClass
                    if (visited.add(enclosingType)) {
                        enclosingType.setMutable()
                        bfsQueue.addLast(enclosingType)
                    }
                }
                is TrackedGraph.Type -> {
                    // Propagate mutability to fields with this type
                    fieldsOfType[current]?.forEach { field ->
                        if (visited.add(field)) {
                            field.isImmutable = false
                            bfsQueue.addLast(field)
                        }
                    }
                    // Propagate mutability to derived types
                    typesByParent[current]?.forEach { derivedType ->
                        if (visited.add(derivedType)) {
                            derivedType.setMutable()
                            bfsQueue.addLast(derivedType)
                        }
                    }
                }
            }
        }
    }
}

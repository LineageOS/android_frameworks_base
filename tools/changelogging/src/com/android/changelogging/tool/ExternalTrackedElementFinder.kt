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

import com.intellij.openapi.project.Project
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.search.GlobalSearchScope
import java.util.ArrayDeque

class ExternalTrackedElementFinder(private val project: Project) : AbstractTrackedElementFinder() {
    fun find(
        internalTypes: List<TrackedType>,
        internalFields: List<TrackedField>,
    ): Pair<List<TrackedType>, List<TrackedField>> {
        val psiFacade = JavaPsiFacade.getInstance(project)
        val searchScope = GlobalSearchScope.allScope(project)

        val externalTypes = mutableMapOf<String, TrackedType>()
        val externalFields = mutableListOf<TrackedField>()

        val visitedTypesFqn = internalTypes.mapTo(mutableSetOf()) { it.classFqn }
        val bfsQueue = ArrayDeque<String>()

        fun enqueueIfNeeded(typeFqn: String) {
            if (typeFqn !in visitedTypesFqn && typeFqn != "java.lang.Object") {
                bfsQueue.addLast(typeFqn)
                visitedTypesFqn.add(typeFqn)
            }
        }

        fun enqueueIfNeeded(field: TrackedField) {
            if (!field.isNested) return
            enqueueIfNeeded(field.fieldTypeFqn)
        }

        // Initialize queue with unresolved field types and parents
        internalFields.forEach { enqueueIfNeeded(it) }
        internalTypes.forEach { it.parentClassFqn?.let { enqueueIfNeeded(it) } }

        // Run BFS loop
        while (bfsQueue.isNotEmpty()) {
            val typeFqn = bfsQueue.removeFirst()

            val trackedFieldsAndType =
                psiFacade.findClass(typeFqn, searchScope)?.let { parseClass(it) }

            if (trackedFieldsAndType == null) {
                FALLBACK_TYPES[typeFqn]?.let {
                    externalTypes[typeFqn] = it.first
                    externalFields.addAll(it.second)
                }
                continue
            }

            val (fields, type) = trackedFieldsAndType
            externalTypes[typeFqn] = type
            externalFields.addAll(fields)

            // Recursively enqueue unresolved types
            fields.forEach { enqueueIfNeeded(it) }
            type.parentClassFqn?.let { enqueueIfNeeded(it) }
        }

        return Pair(externalTypes.values.toList(), externalFields)
    }

    companion object {
        private val FALLBACK_TYPES =
            listOf(
                    // Let's ignore Insets's internal fields as they are immutable, hence we don't
                    // need to track their mutations
                    Pair(TrackedType("android.graphics.Insets"), emptyList()),
                    Pair(
                        TrackedType("android.graphics.Rect"),
                        listOf(
                            TrackedField(
                                containingClassFqn = "android.graphics.Rect",
                                fieldName = "left",
                                fieldTypeFqn = "int",
                                proto =
                                    listOf("android.internal.perfetto.protos.Rect.RectProto.LEFT"),
                            ),
                            TrackedField(
                                containingClassFqn = "android.graphics.Rect",
                                fieldName = "top",
                                fieldTypeFqn = "int",
                                proto =
                                    listOf("android.internal.perfetto.protos.Rect.RectProto.TOP"),
                            ),
                            TrackedField(
                                containingClassFqn = "android.graphics.Rect",
                                fieldName = "right",
                                fieldTypeFqn = "int",
                                proto =
                                    listOf("android.internal.perfetto.protos.Rect.RectProto.RIGHT"),
                            ),
                            TrackedField(
                                containingClassFqn = "android.graphics.Rect",
                                fieldName = "bottom",
                                fieldTypeFqn = "int",
                                proto =
                                    listOf("android.internal.perfetto.protos.Rect.RectProto.BOTTOM"),
                            ),
                        ),
                    ),
                    Pair(
                        TrackedType("android.graphics.Point"),
                        listOf(
                            TrackedField(
                                containingClassFqn = "android.graphics.Point",
                                fieldName = "x",
                                fieldTypeFqn = "int",
                                proto =
                                    listOf("android.internal.perfetto.protos.Point.PointProto.X"),
                            ),
                            TrackedField(
                                containingClassFqn = "android.graphics.Point",
                                fieldName = "y",
                                fieldTypeFqn = "int",
                                proto =
                                    listOf("android.internal.perfetto.protos.Point.PointProto.Y"),
                            ),
                        ),
                    ),
                )
                .associateBy { (type, _) -> type.classFqn }
    }
}

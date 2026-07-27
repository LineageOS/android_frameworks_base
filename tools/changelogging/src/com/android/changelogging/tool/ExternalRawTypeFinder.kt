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

class ExternalRawTypeFinder(private val project: Project) : AbstractRawTypeFinder() {
    fun find(internalTypes: List<RawType>): List<RawType> {
        val psiFacade = JavaPsiFacade.getInstance(project)
        val searchScope = GlobalSearchScope.allScope(project)

        val externalTypes = mutableMapOf<String, RawType>()

        val visitedTypesFqn = internalTypes.mapTo(mutableSetOf()) { it.classFqn }
        val bfsQueue = ArrayDeque<String>()

        fun enqueueIfNeeded(typeFqn: String) {
            if (typeFqn !in visitedTypesFqn && typeFqn != "java.lang.Object") {
                bfsQueue.addLast(typeFqn)
                visitedTypesFqn.add(typeFqn)
            }
        }

        fun enqueueIfNeeded(field: RawType.Field) {
            if (!field.isNested) return
            enqueueIfNeeded(field.fieldTypeFqn)
        }

        // Initialize queue with unresolved field types and parents
        internalTypes.forEach { type ->
            type.fields.forEach { enqueueIfNeeded(it) }
            type.parentClassFqn?.let { enqueueIfNeeded(it) }
        }

        // Run BFS loop
        while (bfsQueue.isNotEmpty()) {
            val typeFqn = bfsQueue.removeFirst()

            val rawType =
                psiFacade.findClass(typeFqn, searchScope)?.let { parseClass(it) }
                    ?: FALLBACK_TYPES[typeFqn]
                    ?: continue

            externalTypes[typeFqn] = rawType

            // Recursively enqueue unresolved types
            rawType.fields.forEach { enqueueIfNeeded(it) }
            rawType.parentClassFqn?.let { enqueueIfNeeded(it) }
        }

        return externalTypes.values.toList()
    }

    companion object {
        private val FALLBACK_TYPES =
            listOf(
                    // Let's ignore Insets's internal fields as they are immutable, hence we don't
                    // need to track their mutations
                    RawType("android.graphics.Insets"),
                    RawType(
                        "android.graphics.Rect",
                        fields =
                            listOf(
                                RawType.Field(
                                    fieldName = "left",
                                    fieldTypeFqn = "int",
                                    proto =
                                        listOf(
                                            "com.android.internal.tracing.winscope.protos.Rect.RectProto.LEFT"
                                        ),
                                ),
                                RawType.Field(
                                    fieldName = "top",
                                    fieldTypeFqn = "int",
                                    proto =
                                        listOf(
                                            "com.android.internal.tracing.winscope.protos.Rect.RectProto.TOP"
                                        ),
                                ),
                                RawType.Field(
                                    fieldName = "right",
                                    fieldTypeFqn = "int",
                                    proto =
                                        listOf(
                                            "com.android.internal.tracing.winscope.protos.Rect.RectProto.RIGHT"
                                        ),
                                ),
                                RawType.Field(
                                    fieldName = "bottom",
                                    fieldTypeFqn = "int",
                                    proto =
                                        listOf(
                                            "com.android.internal.tracing.winscope.protos.Rect.RectProto.BOTTOM"
                                        ),
                                ),
                            ),
                    ),
                    RawType(
                        "android.graphics.Point",
                        fields =
                            listOf(
                                RawType.Field(
                                    fieldName = "x",
                                    fieldTypeFqn = "int",
                                    proto =
                                        listOf(
                                            "com.android.internal.tracing.winscope.protos.Point.PointProto.X"
                                        ),
                                ),
                                RawType.Field(
                                    fieldName = "y",
                                    fieldTypeFqn = "int",
                                    proto =
                                        listOf(
                                            "com.android.internal.tracing.winscope.protos.Point.PointProto.Y"
                                        ),
                                ),
                            ),
                    ),
                )
                .associateBy { it.classFqn }
    }
}

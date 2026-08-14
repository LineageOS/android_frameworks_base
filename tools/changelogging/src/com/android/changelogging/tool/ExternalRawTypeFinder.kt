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

            val clazz = psiFacade.findClass(typeFqn, searchScope)
            val rawType =
                if (clazz != null) {
                    parseClass(clazz, isExternal = true)
                        // Create default type as a fallback in case the parsing fails because the
                        // external tracked type has no @TrackedType and @TrackedField annotations.
                        // For example, this happens when the external type has only private tracked
                        // fields, which get stripped in header jars.
                        ?: createDefaultType(clazz, emptyList(), isExternal = true)
                } else {
                    requireNotNull(FALLBACK_TYPES[typeFqn]) {
                        "Cannot resolve external type '$typeFqn'. Ensure the type is available either in the input files or the classpath passed to the changelogging tool."
                    }
                }

            externalTypes[typeFqn] = rawType

            // Recursively enqueue unresolved types
            rawType.parentClassFqn?.let { enqueueIfNeeded(it) }
        }

        return externalTypes.values.toList()
    }

    companion object {
        // Empty stubs for external types not visible to the tool (types not available in the
        // classpath defined in the build rules). It is ok to use empty stubs at this stage, as
        // later during graph construction they are going to be replaced with the complete
        // information from Config.NON_INSTRUMENTABLE_TYPES.
        private val FALLBACK_TYPES =
            listOf(
                    RawType("android.graphics.Insets", isExternal = true),
                    RawType("android.graphics.Rect", isExternal = true),
                    RawType("android.graphics.Point", isExternal = true),
                )
                .associateBy { it.classFqn }
    }
}

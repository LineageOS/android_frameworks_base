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

class GeneratorIsDirtyMethod {
    fun generateFinalMethod(type: TrackedGraph.Type, bitset: GeneratorBitset?): String {
        val statements = mutableListOf<String>()

        if (bitset != null) {
            statements.add(bitset.generateIsDirtyCheckStatement())
        }

        val trackedParent = type.trackedParent
        if (trackedParent != null && !trackedParent.type.isImmutable) {
            val parentMethod = InjectedNames.isDirtyMethod(trackedParent.type.fqn)
            statements.add("if (super.$parentMethod()) { return true; }")
        }

        for (field in type.fields.sortedBy { it.name }) {
            generateFieldCheck(field)?.let { statements.add(it) }
        }

        val body = statements.joinToString("\n")
        val methodName = InjectedNames.isDirtyMethod(type.fqn)
        return """
            ${InjectedNames.ANNOTATION_GENERATED}
            ${InjectedNames.ANNOTATION_HIDE}
            public final boolean $methodName() {
                $body
                return false;
            }
        """
            .trimIndent()
    }

    fun generatePolymorphicMethod(type: TrackedGraph.Type): String {
        if (type.isImmutable) {
            return """
                ${InjectedNames.ANNOTATION_GENERATED}
                ${InjectedNames.ANNOTATION_HIDE}
                public boolean ${InjectedNames.ENTRYPOINT_IS_DIRTY_METHOD}() {
                    return false;
                }
            """
                .trimIndent()
        }

        return """
            ${InjectedNames.ANNOTATION_GENERATED}
            ${InjectedNames.ANNOTATION_HIDE}
            public boolean ${InjectedNames.ENTRYPOINT_IS_DIRTY_METHOD}() {
                return ${InjectedNames.isDirtyMethod(type.fqn)}();
            }
        """
            .trimIndent()
    }

    private fun generateFieldCheck(field: TrackedGraph.Field): String? {
        if (!field.isNested || field.nestedType?.isImmutable == true) {
            return null
        }

        if (field.collectionType != CollectionType.NONE) {
            val sizeExpr = field.collectionType.getLoopBound(field.name)
            val elemExpr =
                field.collectionType.getElementAccess(field.name, InjectedNames.LOOP_VARIABLE)
            val elemIsDirty = GeneratorUtils.generateIsDirtyMethodCall(field, elemExpr)
            val loop =
                GeneratorUtils.generateForLoop(sizeExpr, "if ($elemIsDirty) { return true; }")
            return """
                if (${field.name} != null) {
                    $loop
                }
            """
                .trimIndent()
        }

        val nestedIsDirty = GeneratorUtils.generateIsDirtyMethodCall(field, field.name)
        if (field.isNullable) {
            return "if (${field.name} != null && $nestedIsDirty) { return true; }"
        }

        return "if ($nestedIsDirty) { return true; }"
    }
}

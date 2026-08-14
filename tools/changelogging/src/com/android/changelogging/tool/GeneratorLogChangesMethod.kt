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

class GeneratorLogChangesMethod {
    fun generateFinalMethod(type: TrackedGraph.Type, bitset: GeneratorBitset?): String {
        val statements = mutableListOf<String>()

        val trackedParent = type.trackedParent
        if (trackedParent != null && !trackedParent.type.isImmutable) {
            val superCall =
                "super.${InjectedNames.logChangesMethod(trackedParent.type.fqn)}(${InjectedNames.WRITER_VARIABLE});"
            val superCallWrapped =
                GeneratorUtils.wrapWithProtoSections(superCall, trackedParent.proto.path)
            statements.add(superCallWrapped)
        }

        for (field in type.fields.sortedBy { it.name }) {
            generateFieldStatement(field, bitset)?.let { statements.add(it) }
        }

        if (bitset != null) {
            statements.add(bitset.generateClearStatement())
        }

        val body = statements.joinToString("\n")
        val methodName = InjectedNames.logChangesMethod(type.fqn)
        return """
            ${InjectedNames.ANNOTATION_GENERATED}
            ${InjectedNames.ANNOTATION_HIDE}
            public final void $methodName(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {
                $body
            }
        """
            .trimIndent()
    }

    fun generatePolymorphicMethod(type: TrackedGraph.Type): String {
        if (type.isImmutable) {
            return """
                ${InjectedNames.ANNOTATION_GENERATED}
                ${InjectedNames.ANNOTATION_HIDE}
                public void ${InjectedNames.ENTRYPOINT_LOG_CHANGES_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {}
            """
                .trimIndent()
        }

        val call = "${InjectedNames.logChangesMethod(type.fqn)}(${InjectedNames.WRITER_VARIABLE});"
        val body = GeneratorUtils.wrapWithProtoSections(call, type.entryPointProto)
        return """
            ${InjectedNames.ANNOTATION_GENERATED}
            ${InjectedNames.ANNOTATION_HIDE}
            public void ${InjectedNames.ENTRYPOINT_LOG_CHANGES_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {
                $body
            }
        """
            .trimIndent()
    }

    private fun generateFieldStatement(
        field: TrackedGraph.Field,
        bitset: GeneratorBitset?,
    ): String? {
        if (field.isImmutable) {
            return null
        }
        if (
            field.isFinal &&
                field.collectionType == CollectionType.NONE &&
                (!field.isNested || field.nestedType?.isImmutable == true)
        ) {
            return null
        }

        if (field.collectionType != CollectionType.NONE) {
            return generateCollectionStatement(field, requireNotNull(bitset))
        }

        if (!field.isNested) {
            val bitCheck =
                requireNotNull(bitset)
                    .generateBitCheckExpression(requireNotNull(field.dirtyBitIndex))
            val logStatement = GeneratorUtils.generateFieldLogStatements(field, field.name)
            return """
                boolean ${field.name}_isDirty = (($bitCheck) != 0);
                if (${field.name}_isDirty) {
                    $logStatement
                }
            """
                .trimIndent()
        }

        return generateNestedFieldStatement(field, bitset)
    }

    private fun generateCollectionStatement(
        field: TrackedGraph.Field,
        bitset: GeneratorBitset,
    ): String {
        val bitCheck = bitset.generateBitCheckExpression(requireNotNull(field.dirtyBitIndex))
        val logAll = GeneratorUtils.generateFieldLogAllStatement(field)

        if (!field.isNested || field.nestedType?.isImmutable == true) {
            return """
                boolean ${field.name}_isDirty = (($bitCheck) != 0);
                if (${field.name}_isDirty) {
                    $logAll
                }
            """
                .trimIndent()
        }

        val sizeExpr = field.collectionType.getLoopBound(field.name)
        val elemExpr =
            field.collectionType.getElementAccess(field.name, InjectedNames.LOOP_VARIABLE)
        val elemIsDirty = GeneratorUtils.generateIsDirtyMethodCall(field, elemExpr)
        val isAnyDirtyVar = "${field.name}_isAnyElementDirty"
        val checkLoop =
            GeneratorUtils.generateForLoop(
                sizeExpr,
                """
                if ($elemIsDirty) {
                    $isAnyDirtyVar = true;
                    break;
                }
                """
                    .trimIndent(),
            )
        val logLoop = GeneratorUtils.generateCollectionLogAllLoop(field)
        val elseStatement =
            if (field.isNullable) {
                "else if (${field.name} != null)"
            } else {
                "else"
            }

        return """
            boolean ${field.name}_isDirty = (($bitCheck) != 0);
            if (${field.name}_isDirty) {
                $logAll
            } $elseStatement {
                boolean $isAnyDirtyVar = false;
                $checkLoop
                if ($isAnyDirtyVar) {
                    $logLoop
                }
            }
        """
            .trimIndent()
    }

    private fun generateNestedFieldStatement(
        field: TrackedGraph.Field,
        bitset: GeneratorBitset?,
    ): String {
        val nestedType = requireNotNull(field.nestedType)

        if (nestedType.isImmutable) {
            val bitCheck =
                requireNotNull(bitset)
                    .generateBitCheckExpression(requireNotNull(field.dirtyBitIndex))
            val logAll = GeneratorUtils.generateFieldLogAllStatement(field)
            return """
                boolean ${field.name}_isDirty = (($bitCheck) != 0);
                if (${field.name}_isDirty) {
                    $logAll
                }
            """
                .trimIndent()
        }

        if (!nestedType.isInstrumentable) {
            val nestedIsDirty = GeneratorUtils.generateIsDirtyMethodCall(field, field.name)
            val logAll = GeneratorUtils.generateFieldLogAllStatement(field)

            if (field.isFinal) {
                val condition =
                    if (field.isNullable) "${field.name} != null && $nestedIsDirty"
                    else nestedIsDirty
                return """
                    if ($condition) {
                        $logAll
                    }
                """
                    .trimIndent()
            }

            val bitCheck =
                requireNotNull(bitset)
                    .generateBitCheckExpression(requireNotNull(field.dirtyBitIndex))
            val dirtyCondition =
                if (field.isNullable) {
                    "(($bitCheck) != 0) || (${field.name} != null && $nestedIsDirty)"
                } else {
                    "(($bitCheck) != 0) || $nestedIsDirty"
                }

            return """
                boolean ${field.name}_isDirty = $dirtyCondition;
                if (${field.name}_isDirty) {
                    $logAll
                }
            """
                .trimIndent()
        }

        val logChangesCall =
            GeneratorUtils.wrapWithProtoSections(
                GeneratorUtils.generateLogChangesMethodCall(field, field.name),
                field.proto.path,
            )

        if (field.isFinal) {
            return if (field.isNullable) {
                """
                if (${field.name} != null) {
                    $logChangesCall
                }
                """
                    .trimIndent()
            } else {
                logChangesCall
            }
        }

        val bitCheck =
            requireNotNull(bitset).generateBitCheckExpression(requireNotNull(field.dirtyBitIndex))
        val logAll = GeneratorUtils.generateFieldLogAllStatement(field)
        val elseBranch =
            if (field.isNullable) {
                """
                else if (${field.name} != null) {
                    $logChangesCall
                }
                """
                    .trimIndent()
            } else {
                """
                else {
                    $logChangesCall
                }
                """
                    .trimIndent()
            }

        return """
            boolean ${field.name}_isDirty = (($bitCheck) != 0);
            if (${field.name}_isDirty) {
                $logAll
            } $elseBranch
        """
            .trimIndent()
    }
}

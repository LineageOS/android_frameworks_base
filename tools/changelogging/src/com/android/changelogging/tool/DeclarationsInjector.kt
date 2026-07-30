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

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiFile
import com.intellij.psi.SyntaxTraverser

class DeclarationsInjector(private val graph: TrackedGraph) {

    fun inject(psiFile: PsiFile): List<CodeChange> {
        val classes = SyntaxTraverser.psiTraverser(psiFile).filter(PsiClass::class.java)

        val codeChanges = mutableListOf<CodeChange>()

        for (clazz in classes) {
            val classFqn = clazz.qualifiedName ?: continue
            val trackedType = graph.getType(classFqn) ?: continue
            if (!trackedType.isInstrumentable) {
                continue
            }

            val injectedCode =
                if (clazz.isInterface) {
                    """
                @android.annotation.Hide
                default boolean ${InjectedNames.ENTRYPOINT_UPDATE_DIRTY_STATE_METHOD}(boolean ${InjectedNames.FORCE_DIRTY_VARIABLE}) { return false; };

                @android.annotation.Hide
                default void ${InjectedNames.ENTRYPOINT_LOG_CHANGES_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {};

                @android.annotation.Hide
                default void ${InjectedNames.ENTRYPOINT_LOG_ALL_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {};
                """
                        .trimIndent()
                } else {
                    generateClassCode(trackedType)
                }

            codeChanges.add(createCodeChange(clazz, injectedCode))
        }

        return codeChanges
    }

    private fun generateClassCode(type: TrackedGraph.Type): String {
        val bitsetIndices = type.fields.mapNotNull { it.dirtyBitIndex }.toMutableList()
        type.trackedParent?.dirtyBitIndex?.let { bitsetIndices.add(it) }
        val bitset =
            if (type.isImmutable || bitsetIndices.isEmpty()) {
                null
            } else {
                BitsetInfo(bitsetIndices)
            }

        val injectedCodeChunks = mutableListOf<String>()

        if (!type.isImmutable) {
            injectedCodeChunks.add(generateUpdateDirtyStateMethod(type, bitset))
        }

        if (!type.isImmutable && type.fields.isNotEmpty()) {
            injectedCodeChunks.add(
                """
                @android.annotation.Hide
                public final void ${InjectedNames.setDirtyMethod(type.fqn)}(int fieldId) {
                    ${InjectedNames.BITSET_VARIABLE} |= 1${requireNotNull(bitset).suffix} << fieldId;
                }
            """
                    .trimIndent()
            )
        }

        injectedCodeChunks.add(generateLogAllMethod(type, bitset))

        if (!type.isImmutable) {
            injectedCodeChunks.add(generateLogChangesMethod(type, bitset))
        }

        if (type.isPolymorphic) {
            injectedCodeChunks.add(generatePolymorphicEntryPointMethods(type))
        }

        if (bitset != null) {
            injectedCodeChunks.add(
                "private ${bitset.type} ${InjectedNames.BITSET_VARIABLE} = ${bitset.setAllMask};"
            )
        }

        return injectedCodeChunks.joinToString("\n")
    }

    private fun generateUpdateDirtyStateMethod(
        type: TrackedGraph.Type,
        bitset: BitsetInfo?,
    ): String {
        val template = { body: String ->
            """
            @android.annotation.Hide
            public final boolean ${InjectedNames.updateDirtyStateMethod(type.fqn)}(boolean ${InjectedNames.FORCE_DIRTY_VARIABLE}) {
               $body
            }
            """
                .trimIndent()
        }

        if (bitset == null) {
            return template("return false;")
        }

        val dirtyChecks = mutableListOf<String>()

        dirtyChecks.add(
            "if (${InjectedNames.FORCE_DIRTY_VARIABLE}) { ${InjectedNames.BITSET_VARIABLE} |= ${bitset.setAllMask}; }"
        )

        val mutableFields =
            type.fields.filter { it.dirtyBitIndex != null }.sortedBy { it.dirtyBitIndex }
        for (field in mutableFields) {
            val dirtyBitIndex = requireNotNull(field.dirtyBitIndex)
            if (field.type.isNestedImmutable) {
                continue
            }
            if (field.isNested && field.transform == TransformType.NONE) {
                val nestedType = (field.type as TrackedGraph.FieldType.Nested).type
                if (field.collectionType == CollectionType.NONE) {
                    val forceDirtyVar = "\$ChangeLog_forceDirty_${field.name}"
                    val localCheck =
                        "((${InjectedNames.BITSET_VARIABLE} & (1${bitset.suffix} << $dirtyBitIndex)) != 0)"
                    dirtyChecks.add(
                        "boolean $forceDirtyVar = ${InjectedNames.FORCE_DIRTY_VARIABLE} || $localCheck;"
                    )
                    val dirtyCall =
                        if (nestedType.isInstrumentable) {
                            val isDirtyExpr =
                                if (field.isPolymorphic) {
                                    "${InjectedNames.ENTRYPOINT_UPDATE_DIRTY_STATE_METHOD}($forceDirtyVar)"
                                } else {
                                    "${InjectedNames.updateDirtyStateMethod(field.type.fqn)}($forceDirtyVar)"
                                }
                            "${field.name}.$isDirtyExpr"
                        } else {
                            "($forceDirtyVar || ${InjectedNames.companionClassIsDirtyMethod(field.type.fqn)}(${field.name}))"
                        }
                    val nullCheck = if (field.isNullable) "${field.name} != null && " else ""
                    dirtyChecks.add(
                        "if ($nullCheck$dirtyCall) { ${InjectedNames.BITSET_VARIABLE} |= (1${bitset.suffix} << $dirtyBitIndex); }"
                    )
                } else {
                    val loopBound = field.collectionType.getLoopBound(field.name)
                    val elementAccess =
                        field.collectionType.getElementAccess(
                            field.name,
                            InjectedNames.LOOP_VARIABLE,
                        )
                    val elementDirtyCheck =
                        if (nestedType.isInstrumentable) {
                            val updateDirtyStateMethodCall =
                                if (field.isPolymorphic) {
                                    "${InjectedNames.ENTRYPOINT_UPDATE_DIRTY_STATE_METHOD}(false)"
                                } else {
                                    "${InjectedNames.updateDirtyStateMethod(field.type.fqn)}(false)"
                                }
                            "$elementAccess.$updateDirtyStateMethodCall"
                        } else {
                            "${InjectedNames.companionClassIsDirtyMethod(field.type.fqn)}($elementAccess)"
                        }
                    val check =
                        """
                    if (${field.name} != null && (${InjectedNames.BITSET_VARIABLE} & (1${requireNotNull(bitset).suffix} << $dirtyBitIndex)) == 0) {
                        for (int ${InjectedNames.LOOP_VARIABLE} = 0; ${InjectedNames.LOOP_VARIABLE} < $loopBound; ++${InjectedNames.LOOP_VARIABLE}) {
                            if ($elementDirtyCheck) {
                                ${InjectedNames.BITSET_VARIABLE} |= (1${requireNotNull(bitset).suffix} << $dirtyBitIndex);
                                break;
                            }
                        }
                    }
                    """
                            .trimIndent()
                    dirtyChecks.add(check)
                }
            }
        }

        type.trackedParent?.let { parent ->
            if (parent.dirtyBitIndex != null) {
                dirtyChecks.add(
                    "if (super.${InjectedNames.updateDirtyStateMethod(parent.type.fqn)}(${InjectedNames.FORCE_DIRTY_VARIABLE})) { ${InjectedNames.BITSET_VARIABLE} |= (1${requireNotNull(bitset).suffix} << ${parent.dirtyBitIndex}); }"
                )
            }
        }

        val checks = dirtyChecks.joinToString(" ")
        val returnStmt = "return ${InjectedNames.BITSET_VARIABLE} != 0;"
        val body = if (checks.isNotEmpty()) "$checks $returnStmt" else returnStmt

        return template(body)
    }

    private fun generateLogAllMethod(type: TrackedGraph.Type, bitset: BitsetInfo?): String {
        val logAllStatements = mutableListOf<String>()
        if (bitset != null) {
            logAllStatements.add("${InjectedNames.BITSET_VARIABLE} = 0;")
        }

        type.trackedParent?.let { parent ->
            val parentLogAll =
                "super.${InjectedNames.logAllMethod(parent.type.fqn)}(${InjectedNames.WRITER_VARIABLE});"
            val parentLogAllWrapped = wrapWithParentProtoSections(parentLogAll, type)
            logAllStatements.add(parentLogAllWrapped)
        }

        for (field in type.fields.sortedBy { it.name }) {
            logAllStatements.add(generateFieldLogBlock(field, isLogAll = true))
        }

        val body = logAllStatements.joinToString(" ")
        return """
            @android.annotation.Hide
            public final void ${InjectedNames.logAllMethod(type.fqn)}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {
                $body
            }
        """
            .trimIndent()
    }

    private fun generateLogChangesMethod(type: TrackedGraph.Type, bitset: BitsetInfo?): String {
        val switchCases = mutableListOf<String>()

        type.trackedParent?.let { parent ->
            val parentDirtyBitIndex = parent.dirtyBitIndex ?: return@let
            val parentLogMethod =
                if (parent.type.isImmutable) {
                    "super.${InjectedNames.logAllMethod(parent.type.fqn)}(${InjectedNames.WRITER_VARIABLE});"
                } else {
                    "super.${InjectedNames.logChangesMethod(parent.type.fqn)}(${InjectedNames.WRITER_VARIABLE});"
                }
            val parentLogWrapped = wrapWithParentProtoSections(parentLogMethod, type)
            switchCases.add("case $parentDirtyBitIndex: $parentLogWrapped break;")
        }

        val mutableFields =
            type.fields.filter { it.dirtyBitIndex != null }.sortedBy { it.dirtyBitIndex }
        for (field in mutableFields) {
            val fieldBlock = generateFieldLogBlock(field, isLogAll = false)
            switchCases.add("case ${requireNotNull(field.dirtyBitIndex)}: $fieldBlock break;")
        }

        val switchBody = switchCases.joinToString(" ")

        val methodBody =
            if (bitset == null) {
                ""
            } else {
                """
            while (${InjectedNames.BITSET_VARIABLE} != 0) {
                int ${'$'}ChangeLog_fieldId = ${bitset.trailingZerosMethod}(${InjectedNames.BITSET_VARIABLE});
                ${InjectedNames.BITSET_VARIABLE} &= (${InjectedNames.BITSET_VARIABLE} - 1);
                switch(${'$'}ChangeLog_fieldId) {
                    $switchBody
                    default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                }
            }
            """
                    .trimIndent()
            }

        return """
            @android.annotation.Hide
            public final void ${InjectedNames.logChangesMethod(type.fqn)}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {
                $methodBody
            }
        """
            .trimIndent()
    }

    private fun generatePolymorphicEntryPointMethods(type: TrackedGraph.Type): String {
        val updateDirtyStateBlock =
            if (type.isImmutable) {
                """return ${InjectedNames.FORCE_DIRTY_VARIABLE};"""
            } else {
                """return ${InjectedNames.updateDirtyStateMethod(type.fqn)}(${InjectedNames.FORCE_DIRTY_VARIABLE});"""
            }

        val logAllBlock =
            wrapWithProtoSections(
                "${InjectedNames.logAllMethod(type.fqn)}(${InjectedNames.WRITER_VARIABLE});",
                type.entryPointProto,
            )

        val logChangesBlock =
            if (type.isImmutable) {
                logAllBlock
            } else {
                wrapWithProtoSections(
                    "${InjectedNames.logChangesMethod(type.fqn)}(${InjectedNames.WRITER_VARIABLE});",
                    type.entryPointProto,
                )
            }

        return """
                @android.annotation.Hide
                public boolean ${InjectedNames.ENTRYPOINT_UPDATE_DIRTY_STATE_METHOD}(boolean ${InjectedNames.FORCE_DIRTY_VARIABLE}) {
                    $updateDirtyStateBlock
                }
                @android.annotation.Hide
                public void ${InjectedNames.ENTRYPOINT_LOG_CHANGES_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {
                    $logChangesBlock
                }
                @android.annotation.Hide
                public void ${InjectedNames.ENTRYPOINT_LOG_ALL_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {
                    $logAllBlock
                }
            """
            .trimIndent()
    }

    private fun generateFieldLogBlock(field: TrackedGraph.Field, isLogAll: Boolean): String {
        val collectionType = field.collectionType

        val logStatement =
            if (collectionType == CollectionType.NONE) {
                generateFieldLogStatement(field, isLogAll, field.name)
            } else {
                val loopBound = collectionType.getLoopBound(field.name)
                val elementAccess =
                    collectionType.getElementAccess(field.name, InjectedNames.LOOP_VARIABLE)
                val innerLog = generateFieldLogStatement(field, isLogAll, elementAccess)
                """
            for (int ${InjectedNames.LOOP_VARIABLE} = 0; ${InjectedNames.LOOP_VARIABLE} < $loopBound; ++${InjectedNames.LOOP_VARIABLE}) {
                $innerLog
            }
            """
                    .trimIndent()
            }

        val needsNullCheck = field.isNullable || collectionType != CollectionType.NONE
        return if (needsNullCheck) {
            """
            if (${field.name} != null) {
                $logStatement
            }
            """
                .trimIndent()
        } else {
            logStatement
        }
    }

    private fun generateFieldLogStatement(
        field: TrackedGraph.Field,
        isLogAll: Boolean,
        valueExpr: String,
    ): String {
        require(
            field.transform == TransformType.NONE ||
                field.transform == TransformType.IDENTITY_HASH_CODE
        ) {
            "Unsupported transform type ${field.transform.name}"
        }

        if (field.transform == TransformType.IDENTITY_HASH_CODE) {
            val transformed = "System.identityHashCode($valueExpr)"
            val lastProto = field.proto.path.last()
            val body = "${InjectedNames.WRITER_VARIABLE}.logChange($lastProto, $transformed);"
            return wrapWithProtoSections(body, field.proto.path.dropLast(1))
        }

        if (field.isNested) {
            val nestedType = (field.type as TrackedGraph.FieldType.Nested).type
            val useLogAll =
                isLogAll || field.collectionType != CollectionType.NONE || nestedType.isImmutable
            val call =
                if (nestedType.isInstrumentable) {
                    val methodName =
                        if (useLogAll) {
                            if (field.isPolymorphic)
                                "${InjectedNames.ENTRYPOINT_LOG_ALL_METHOD}(${InjectedNames.WRITER_VARIABLE})"
                            else
                                "${InjectedNames.logAllMethod(field.type.fqn)}(${InjectedNames.WRITER_VARIABLE})"
                        } else {
                            if (field.isPolymorphic)
                                "${InjectedNames.ENTRYPOINT_LOG_CHANGES_METHOD}(${InjectedNames.WRITER_VARIABLE})"
                            else
                                "${InjectedNames.logChangesMethod(field.type.fqn)}(${InjectedNames.WRITER_VARIABLE})"
                        }
                    "$valueExpr.$methodName;"
                } else {
                    val companionFqn = InjectedNames.companionClassFqn(field.type.fqn)
                    "$companionFqn.logAll($valueExpr, ${InjectedNames.WRITER_VARIABLE});"
                }
            return wrapWithProtoSections(call, field.proto.path)
        }

        // Simple primitive field
        val lastProto = field.proto.path.last()
        val body = "${InjectedNames.WRITER_VARIABLE}.logChange($lastProto, $valueExpr);"
        return wrapWithProtoSections(body, field.proto.path.dropLast(1))
    }

    private fun wrapWithParentProtoSections(body: String, type: TrackedGraph.Type): String {
        val parent = type.trackedParent ?: return body
        val path =
            when (val proto = parent.proto) {
                is TrackedGraph.Proto.Inlined -> emptyList()
                is TrackedGraph.Proto.Path -> proto.path
            }
        return wrapWithProtoSections(body, path)
    }

    private fun wrapWithProtoSections(body: String, protoPath: List<String>): String {
        val writerVar = InjectedNames.WRITER_VARIABLE
        val startSections = protoPath.map { "$writerVar.startSection($it);" }
        val endSections = protoPath.map { "$writerVar.endSection();" }.reversed()
        return (startSections + listOf(body) + endSections).joinToString(" ")
    }

    private fun createCodeChange(clazz: PsiClass, injectedCode: String): CodeChange {
        val comment = findPlaceholderComment(clazz)
        val startOffset = comment.textRange.startOffset
        val endOffset = comment.textRange.endOffset
        return CodeChange(startOffset, endOffset, injectedCode)
    }

    private fun findPlaceholderComment(clazz: PsiClass): PsiComment {
        val comment =
            SyntaxTraverser.psiTraverser(clazz)
                .expand { it === clazz || it !is PsiClass }
                .filter(PsiComment::class.java)
                .find { it.text.contains("[CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]") }
        return requireNotNull(comment) {
            "Placeholder comment not found in class ${clazz.qualifiedName}"
        }
    }

    private class BitsetInfo(indices: List<Int>) {
        private val isLong = (indices.maxOrNull() ?: 0) >= 32

        val type = if (isLong) "long" else "int"
        val suffix = if (isLong) "L" else ""
        val trailingZerosMethod =
            if (isLong) "Long.numberOfTrailingZeros" else "Integer.numberOfTrailingZeros"
        val setAllMask = "0x" + indices.map { 1UL shl it }.sum().toString(16).lowercase() + suffix

        init {
            val maxIndex = indices.maxOrNull() ?: 0
            if (maxIndex >= 64) {
                error("Bitset holding > 64 dirty bits not implemented yet")
            }
        }
    }
}

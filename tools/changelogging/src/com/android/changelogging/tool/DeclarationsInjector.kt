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

class DeclarationsInjector(
    private val allTrackedFields: List<TrackedField>,
    private val allTrackedTypes: List<TrackedType>,
) {

    fun inject(psiFile: PsiFile): List<CodeChange> {
        val classes = SyntaxTraverser.psiTraverser(psiFile).filter(PsiClass::class.java)

        val codeChanges = mutableListOf<CodeChange>()

        for (clazz in classes) {
            val classFqn = clazz.qualifiedName ?: continue
            val classTrackedFields = allTrackedFields.filter { it.containingClassFqn == classFqn }
            val trackedType = allTrackedTypes.find { it.classFqn == classFqn } ?: continue

            val injectedCode =
                if (clazz.isInterface) {
                    """
                /** @hide */ default boolean ${InjectedNames.ENTRYPOINT_UPDATE_DIRTY_STATE_METHOD}(boolean ${InjectedNames.FORCE_DIRTY_VARIABLE}) { return false; };
                /** @hide */ default void ${InjectedNames.ENTRYPOINT_LOG_CHANGES_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {};
                /** @hide */ default void ${InjectedNames.ENTRYPOINT_LOG_ALL_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {};
                """
                        .trimIndent()
                } else {
                    generateClassCode(classFqn, classTrackedFields, trackedType)
                }

            codeChanges.add(createCodeChange(clazz, injectedCode))
        }

        return codeChanges
    }

    private fun generateClassCode(
        classFqn: String,
        trackedFields: List<TrackedField>,
        trackedType: TrackedType,
    ): String {
        val bitsetIndices = trackedFields.map { it.id }.toMutableList()
        if (trackedType.hasTrackedParent()) {
            bitsetIndices.add(trackedType.trackedParent.id)
        }
        val bitset =
            if (bitsetIndices.isNotEmpty()) {
                BitsetInfo(bitsetIndices)
            } else {
                null
            }

        val injectedCodeChunks = mutableListOf<String>()

        injectedCodeChunks.add(
            generateUpdateDirtyStateMethod(classFqn, trackedFields, trackedType, bitset)
        )

        if (trackedFields.isNotEmpty()) {
            injectedCodeChunks.add(
                """
                /** @hide */
                public final void ${InjectedNames.setDirtyMethod(classFqn)}(int fieldId) {
                    ${InjectedNames.BITSET_VARIABLE} |= 1${requireNotNull(bitset).suffix} << fieldId;
                }
            """
                    .trimIndent()
            )
        }

        injectedCodeChunks.add(generateLogAllMethod(classFqn, trackedFields, trackedType, bitset))

        injectedCodeChunks.add(
            generateLogChangesMethod(classFqn, trackedFields, trackedType, bitset)
        )

        if (trackedType.isPolymorphic) {
            injectedCodeChunks.add(generatePolymorphicEntryPointMethods(classFqn, trackedType))
        }

        if (bitset != null) {
            injectedCodeChunks.add(
                "private ${bitset.type} ${InjectedNames.BITSET_VARIABLE} = ${bitset.setAllMask};"
            )
        }

        return injectedCodeChunks.joinToString("\n")
    }

    private fun generateUpdateDirtyStateMethod(
        classFqn: String,
        trackedFields: List<TrackedField>,
        trackedType: TrackedType,
        bitset: BitsetInfo?,
    ): String {
        val template = { body: String ->
            """
            /** @hide */
            public final boolean ${InjectedNames.updateDirtyStateMethod(classFqn)}(boolean ${InjectedNames.FORCE_DIRTY_VARIABLE}) {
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

        for (field in trackedFields.sortedBy { it.id }) {
            if (field.isNested && field.transform == TransformType.NONE) {
                if (field.collectionType == CollectionType.NONE) {
                    val forceDirtyVar = "\$ChangeLog_forceDirty_${field.fieldName}"
                    val localCheck =
                        "((${InjectedNames.BITSET_VARIABLE} & (1${bitset.suffix} << ${field.id})) != 0)"
                    dirtyChecks.add(
                        "boolean $forceDirtyVar = ${InjectedNames.FORCE_DIRTY_VARIABLE} || $localCheck;"
                    )

                    val isDirtyExpr =
                        if (field.isPolymorphic) {
                            "${InjectedNames.ENTRYPOINT_UPDATE_DIRTY_STATE_METHOD}($forceDirtyVar)"
                        } else {
                            "${InjectedNames.updateDirtyStateMethod(field.fieldTypeFqn)}($forceDirtyVar)"
                        }
                    val nullCheck = if (field.nullable) "${field.fieldName} != null && " else ""
                    dirtyChecks.add(
                        "if ($nullCheck${field.fieldName}.$isDirtyExpr) { ${InjectedNames.BITSET_VARIABLE} |= (1${bitset.suffix} << ${field.id}); }"
                    )
                } else {
                    val updateDirtyStateMethodCall =
                        if (field.isPolymorphic) {
                            "${InjectedNames.ENTRYPOINT_UPDATE_DIRTY_STATE_METHOD}(false)"
                        } else {
                            "${InjectedNames.updateDirtyStateMethod(field.fieldTypeFqn)}(false)"
                        }
                    val loopBound = field.collectionType.getLoopBound(field.fieldName)
                    val elementAccess =
                        field.collectionType.getElementAccess(
                            field.fieldName,
                            InjectedNames.LOOP_VARIABLE,
                        )
                    val check =
                        """
                    if (${field.fieldName} != null) {
                        for (int ${InjectedNames.LOOP_VARIABLE} = 0; ${InjectedNames.LOOP_VARIABLE} < $loopBound; ++${InjectedNames.LOOP_VARIABLE}) {
                            if ($elementAccess.$updateDirtyStateMethodCall) {
                                ${InjectedNames.BITSET_VARIABLE} |= (1${requireNotNull(bitset).suffix} << ${field.id});
                            }
                        }
                    }
                    """
                            .trimIndent()
                    dirtyChecks.add(check)
                }
            }
        }

        if (trackedType.hasTrackedParent()) {
            dirtyChecks.add(
                "if (super.${InjectedNames.updateDirtyStateMethod(requireNotNull(trackedType.parentClassFqn))}(${InjectedNames.FORCE_DIRTY_VARIABLE})) { ${InjectedNames.BITSET_VARIABLE} |= (1${requireNotNull(bitset).suffix} << ${trackedType.trackedParent.id}); }"
            )
        }

        val checks = dirtyChecks.joinToString(" ")
        val returnStmt = "return ${InjectedNames.BITSET_VARIABLE} != 0;"
        val body = if (checks.isNotEmpty()) "$checks $returnStmt" else returnStmt

        return template(body)
    }

    private fun generateLogAllMethod(
        classFqn: String,
        trackedFields: List<TrackedField>,
        trackedType: TrackedType,
        bitset: BitsetInfo?,
    ): String {
        val logAllStatements = mutableListOf<String>()
        if (bitset != null) {
            logAllStatements.add("${InjectedNames.BITSET_VARIABLE} = 0;")
        }

        if (trackedType.hasTrackedParent()) {
            val parentLogAll =
                "super.${InjectedNames.logAllMethod(requireNotNull(trackedType.parentClassFqn))}(${InjectedNames.WRITER_VARIABLE});"
            val parentLogAllWrapped = wrapWithParentProtoSections(parentLogAll, trackedType)
            logAllStatements.add(parentLogAllWrapped)
        }

        for (field in trackedFields.sortedBy { it.id }) {
            logAllStatements.add(generateFieldLogBlock(field, isLogAll = true))
        }

        val body = logAllStatements.joinToString(" ")
        return """
            /** @hide */
            public final void ${InjectedNames.logAllMethod(classFqn)}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {
                $body
            }
        """
            .trimIndent()
    }

    private fun generateLogChangesMethod(
        classFqn: String,
        trackedFields: List<TrackedField>,
        trackedType: TrackedType,
        bitset: BitsetInfo?,
    ): String {
        val switchItems = mutableListOf<Pair<Int, String>>()
        for (field in trackedFields) {
            val fieldBlock = generateFieldLogBlock(field, isLogAll = false)
            switchItems.add(Pair(field.id, "case ${field.id}: $fieldBlock break;"))
        }

        if (trackedType.hasTrackedParent()) {
            val parentLogChanges =
                "super.${InjectedNames.logChangesMethod(requireNotNull(trackedType.parentClassFqn))}(${InjectedNames.WRITER_VARIABLE});"
            val parentLogChangesWrapped = wrapWithParentProtoSections(parentLogChanges, trackedType)
            switchItems.add(
                Pair(
                    trackedType.trackedParent.id,
                    "case ${trackedType.trackedParent.id}: $parentLogChangesWrapped break;",
                )
            )
        }

        val sortedCases = switchItems.sortedBy { it.first }.map { it.second }
        val switchBody = sortedCases.joinToString(" ")

        val body =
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
            /** @hide */
            public final void ${InjectedNames.logChangesMethod(classFqn)}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {
                $body
            }
        """
            .trimIndent()
    }

    private fun generatePolymorphicEntryPointMethods(
        classFqn: String,
        trackedType: TrackedType,
    ): String {
        val logChangesBlock =
            wrapWithProtoSections(
                "${InjectedNames.logChangesMethod(classFqn)}(${InjectedNames.WRITER_VARIABLE});",
                trackedType.entryPointProto,
            )

        val logAllBlock =
            wrapWithProtoSections(
                "${InjectedNames.logAllMethod(classFqn)}(${InjectedNames.WRITER_VARIABLE});",
                trackedType.entryPointProto,
            )

        return """
                /** @hide */
                public boolean ${InjectedNames.ENTRYPOINT_UPDATE_DIRTY_STATE_METHOD}(boolean ${InjectedNames.FORCE_DIRTY_VARIABLE}) {
                    return ${InjectedNames.updateDirtyStateMethod(classFqn)}(${InjectedNames.FORCE_DIRTY_VARIABLE});
                }
                /** @hide */
                public void ${InjectedNames.ENTRYPOINT_LOG_CHANGES_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {
                    $logChangesBlock
                }
                /** @hide */
                public void ${InjectedNames.ENTRYPOINT_LOG_ALL_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {
                    $logAllBlock
                }
            """
            .trimIndent()
    }

    private fun generateFieldLogBlock(field: TrackedField, isLogAll: Boolean): String {
        val collectionType = field.collectionType

        val logStatement =
            if (collectionType == CollectionType.NONE) {
                generateFieldLogStatement(field, isLogAll, field.fieldName)
            } else {
                val loopBound = collectionType.getLoopBound(field.fieldName)
                val elementAccess =
                    collectionType.getElementAccess(field.fieldName, InjectedNames.LOOP_VARIABLE)
                val innerLog = generateFieldLogStatement(field, isLogAll, elementAccess)
                """
            for (int ${InjectedNames.LOOP_VARIABLE} = 0; ${InjectedNames.LOOP_VARIABLE} < $loopBound; ++${InjectedNames.LOOP_VARIABLE}) {
                $innerLog
            }
            """
                    .trimIndent()
            }

        val needsNullCheck = field.nullable || collectionType != CollectionType.NONE
        return if (needsNullCheck) {
            """
            if (${field.fieldName} != null) {
                $logStatement
            }
            """
                .trimIndent()
        } else {
            logStatement
        }
    }

    private fun generateFieldLogStatement(
        field: TrackedField,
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
            val lastProto = field.proto.last()
            val body = "${InjectedNames.WRITER_VARIABLE}.logChange($lastProto, $transformed);"
            return wrapWithProtoSections(body, field.proto.dropLast(1))
        }

        if (field.isNested) {
            val useLogAll = isLogAll || field.collectionType != CollectionType.NONE
            val methodName =
                if (useLogAll) {
                    if (field.isPolymorphic)
                        "${InjectedNames.ENTRYPOINT_LOG_ALL_METHOD}(${InjectedNames.WRITER_VARIABLE})"
                    else
                        "${InjectedNames.logAllMethod(field.fieldTypeFqn)}(${InjectedNames.WRITER_VARIABLE})"
                } else {
                    if (field.isPolymorphic)
                        "${InjectedNames.ENTRYPOINT_LOG_CHANGES_METHOD}(${InjectedNames.WRITER_VARIABLE})"
                    else
                        "${InjectedNames.logChangesMethod(field.fieldTypeFqn)}(${InjectedNames.WRITER_VARIABLE})"
                }
            val call = "$valueExpr.$methodName;"
            return wrapWithProtoSections(call, field.proto)
        }

        // Simple primitive field
        val lastProto = field.proto.last()
        val body = "${InjectedNames.WRITER_VARIABLE}.logChange($lastProto, $valueExpr);"
        return wrapWithProtoSections(body, field.proto.dropLast(1))
    }

    private fun wrapWithParentProtoSections(body: String, trackedType: TrackedType): String {
        if (trackedType.trackedParent is TrackedParent.None) {
            return body
        }
        val protoPath =
            when (trackedType.trackedParent) {
                is TrackedParent.Inlined -> emptyList<String>()
                is TrackedParent.Proto -> trackedType.trackedParent.protoPath
                else -> error("Unexpected tracked parent: ${trackedType.trackedParent}")
            }
        return wrapWithProtoSections(body, protoPath)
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

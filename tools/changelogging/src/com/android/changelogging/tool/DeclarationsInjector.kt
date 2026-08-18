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
import com.intellij.psi.PsiFile
import com.intellij.psi.SyntaxTraverser

class DeclarationsInjector(private val graph: TrackedGraph) {
    private val generatorLogAll = GeneratorLogAllMethod()
    private val generatorLogChanges = GeneratorLogChangesMethod()
    private val generatorIsDirty = GeneratorIsDirtyMethod()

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
                    generateInterfaceCode()
                } else {
                    generateClassCode(trackedType)
                }

            codeChanges.add(createCodeChange(clazz, injectedCode))
        }

        return codeChanges
    }

    private fun generateInterfaceCode(): String =
        """
                    ${InjectedNames.ANNOTATION_GENERATED}
                    ${InjectedNames.ANNOTATION_HIDE} default void ${InjectedNames.ENTRYPOINT_LOG_CHANGES_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {}
                    ${InjectedNames.ANNOTATION_GENERATED}
                    ${InjectedNames.ANNOTATION_HIDE} default void ${InjectedNames.ENTRYPOINT_LOG_ALL_METHOD}(${InjectedNames.WRITER_CLASS_FQN} ${InjectedNames.WRITER_VARIABLE}) {}
                    ${InjectedNames.ANNOTATION_GENERATED}
                    ${InjectedNames.ANNOTATION_HIDE} default boolean ${InjectedNames.ENTRYPOINT_IS_DIRTY_METHOD}() { return false; }
                    """
            .trimIndent()

    private fun generateClassCode(type: TrackedGraph.Type): String {
        val bitset = GeneratorBitset.create(type)
        val injectedCodeChunks = mutableListOf<String>()

        if (bitset != null) {
            injectedCodeChunks.add(bitset.generateSetDirtyMethod())
        }

        injectedCodeChunks.add(generatorLogAll.generateFinalMethod(type, bitset))
        injectedCodeChunks.add(generatorLogChanges.generateFinalMethod(type, bitset))
        injectedCodeChunks.add(generatorIsDirty.generateFinalMethod(type, bitset))

        if (type.isPolymorphic && type.entryPointProto.isNotEmpty()) {
            injectedCodeChunks.add(generatePolymorphicEntryPointMethods(type))
        }

        if (bitset != null) {
            injectedCodeChunks.add(bitset.generateBitsetDeclaration())
        }

        return injectedCodeChunks.joinToString("\n")
    }

    private fun generatePolymorphicEntryPointMethods(type: TrackedGraph.Type) =
        """
        ${generatorLogAll.generatePolymorphicMethod(type)}
        ${generatorLogChanges.generatePolymorphicMethod(type)}
        ${generatorIsDirty.generatePolymorphicMethod(type)}
        """
            .trimIndent()

    private fun createCodeChange(clazz: PsiClass, injectedCode: String): CodeChange {
        val closingBrace =
            requireNotNull(clazz.rBrace) {
                "Closing brace not found in class ${clazz.qualifiedName}"
            }
        val offset = closingBrace.textRange.startOffset
        return CodeChange(offset, offset, injectedCode)
    }
}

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
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiStatement
import com.intellij.psi.SyntaxTraverser
import kotlin.collections.flatten

class MutationInstrumentor(private val graph: TrackedGraph) {
    private val fieldInstrumentor = FieldMutationInstrumentor(graph)
    private val methodInstrumentor = MethodMutationInstrumentor(graph)
    private lateinit var counter: InstrumentationCounter

    fun instrument(psiFile: PsiFile): List<CodeChange> {
        counter = InstrumentationCounter()
        val mutations =
            SyntaxTraverser.psiTraverser(psiFile)
                .filter(PsiElement::class.java)
                .filter { isTrackedMutation(it) }
                .filterNot { MutationInstrumentorUtils.isConstructionTimeMutation(it) }
                .toList()

        require(mutations.all { !isInsideNonInstrumentableClass(it) }) {
            "Unexpected tracked field mutation within a non-instrumentable class"
        }

        val enclosingStatementToMutations =
            mutations.groupBy { MutationInstrumentorUtils.getEnclosingStatement(it) }

        val codeChanges =
            enclosingStatementToMutations.map { (enclosingStatement, mutations) ->
                val newText = instrumentMutations(enclosingStatement, mutations)
                val startOffset = enclosingStatement.textRange.startOffset
                val endOffset = enclosingStatement.textRange.endOffset
                CodeChange(startOffset, endOffset, newText)
            }

        return codeChanges
    }

    private fun isInsideNonInstrumentableClass(element: PsiElement): Boolean {
        var current: PsiElement? = element
        while (current != null) {
            if (current is PsiClass) {
                val fqn = current.qualifiedName
                if (fqn != null && graph.getType(fqn)?.isInstrumentable == false) {
                    return true
                }
            }
            current = current.parent
        }
        return false
    }

    private fun instrumentMutations(
        enclosingStatement: PsiStatement,
        mutations: List<PsiElement>,
    ): String {
        val scopeExtractions = mutableListOf<String>()
        val valueBackups = mutableListOf<String>()
        val fieldsSetDirty = mutableSetOf<String>()
        val collectionsSetDirty = mutableSetOf<String>()
        val mutationToScopeVar = mutableMapOf<PsiElement, String>()

        for (mutation in mutations) {
            val fieldRef = MutationInstrumentorUtils.getMutatedField(mutation)
            val fieldQualifier = fieldRef.qualifierExpression
            val trackedField =
                requireNotNull(MutationInstrumentorUtils.tryResolveToTrackedField(graph, fieldRef))

            val isMethodMutation = methodInstrumentor.isTrackedMutation(mutation)
            val instrumented =
                if (isMethodMutation) {
                    require(methodInstrumentor.isValidMutationContext(mutation)) {
                        "Unsupported mutation context: ${mutation.text}"
                    }
                    methodInstrumentor.instrument(fieldQualifier, trackedField, counter)
                } else {
                    require(fieldInstrumentor.isValidMutationContext(mutation)) {
                        "Unsupported mutation context: ${mutation.text}"
                    }
                    fieldInstrumentor.instrument(fieldRef, fieldQualifier, trackedField, counter)
                }

            instrumented.scopeVar?.let { mutationToScopeVar[mutation] = it }
            instrumented.scopeExtractionExpr?.let { scopeExtractions.add(it) }
            instrumented.valueBackupExpr?.let { valueBackups.add(it) }
            instrumented.collectionSetDirtyExpr?.let { collectionsSetDirty.add(it) }
            instrumented.fieldSetDirtyExpr?.let { fieldsSetDirty.add(it) }
        }

        val transformedMutation =
            replaceQualifiersWithScopeVarsAndDropComments(enclosingStatement, mutationToScopeVar)
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ")

        var newText =
            listOf(
                    scopeExtractions,
                    collectionsSetDirty,
                    valueBackups,
                    listOf(transformedMutation),
                    fieldsSetDirty,
                )
                .flatten()
                .joinToString(" ")

        if (MutationInstrumentorUtils.isBodyOfControlStatement(enclosingStatement)) {
            newText = "{ $newText }"
        }

        return newText
    }

    private fun replaceQualifiersWithScopeVarsAndDropComments(
        element: PsiElement,
        mutationToScopeVar: Map<PsiElement, String>,
        currentMutation: PsiElement? = null,
    ): String {
        if (element is PsiComment) {
            return ""
        }

        if (
            currentMutation != null &&
                element == MutationInstrumentorUtils.getMutatedField(currentMutation) &&
                element is PsiReferenceExpression &&
                MutationInstrumentorUtils.requiresScopeExtraction(element.qualifierExpression)
        ) {
            val scopeVar = requireNotNull(mutationToScopeVar[currentMutation])
            return "$scopeVar.${element.referenceName}"
        }

        if (element.children.isEmpty()) {
            return element.text
        }

        val nextMutation = if (isTrackedMutation(element)) element else currentMutation
        return element.children.joinToString("") {
            replaceQualifiersWithScopeVarsAndDropComments(it, mutationToScopeVar, nextMutation)
        }
    }

    private fun isTrackedMutation(element: PsiElement): Boolean {
        return fieldInstrumentor.isTrackedMutation(element) ||
            methodInstrumentor.isTrackedMutation(element)
    }
}

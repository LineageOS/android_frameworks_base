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

import com.intellij.psi.PsiArrayAccessExpression
import com.intellij.psi.PsiAssignmentExpression
import com.intellij.psi.PsiCodeBlock
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiDoWhileStatement
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiExpressionStatement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiForStatement
import com.intellij.psi.PsiIfStatement
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiPostfixExpression
import com.intellij.psi.PsiPrefixExpression
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiStatement
import com.intellij.psi.PsiThisExpression
import com.intellij.psi.PsiWhileStatement
import com.intellij.psi.SyntaxTraverser
import kotlin.collections.flatten

class FieldMutationInstrumentor(private val graph: TrackedGraph) {
    private var counter = 0

    fun instrument(psiFile: PsiFile): List<CodeChange> {
        counter = 0
        val mutations =
            SyntaxTraverser.psiTraverser(psiFile)
                .filter(PsiElement::class.java)
                .filter { isTrackedFieldMutation(it) }
                .filterNot { isConstructionTimeMutation(it) }
                .toList()

        require(mutations.all { !isInsideNonInstrumentableClass(it) }) {
            "Unexpected tracked field mutation within a non-instrumentable class"
        }

        val enclosingStatementToMutations = mutations.groupBy { getEnclosingStatement(it) }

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
            if (current is com.intellij.psi.PsiClass) {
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
            val fieldRef = getMutatedField(mutation)
            val fieldQualifier = fieldRef.qualifierExpression
            val trackedField = requireNotNull(tryResolveToTrackedField(fieldRef))
            val isCollectionMutation = trackedField.collectionType != CollectionType.NONE

            require(isValidMutationContext(mutation, isCollectionMutation)) {
                "Unsupported field mutation context: ${mutation.text}"
            }

            val instrumented =
                if (trackedField.collectionType != CollectionType.NONE) {
                    instrumentCollectionMutation(fieldQualifier, trackedField)
                } else {
                    instrumentFieldMutation(fieldRef, fieldQualifier, trackedField)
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

        if (isBodyOfControlStatement(enclosingStatement)) {
            newText = "{ $newText }"
        }

        return newText
    }

    private fun instrumentCollectionMutation(
        fieldQualifier: PsiExpression?,
        trackedField: TrackedGraph.Field,
    ): MutationInstrumentation {
        val instrumentation = MutationInstrumentation()

        val setDirtyQualifier =
            if (requiresScopeExtraction(fieldQualifier)) {
                instrumentation.scopeVar = InjectedNames.scopeVariable(counter++)
                val type = requireNotNull(fieldQualifier?.type?.canonicalText)
                instrumentation.scopeExtractionExpr =
                    "$type ${instrumentation.scopeVar} = ${fieldQualifier.text};"
                "${instrumentation.scopeVar}."
            } else {
                fieldQualifier?.let { "${it.text}." } ?: ""
            }

        instrumentation.collectionSetDirtyExpr =
            "${setDirtyQualifier}${InjectedNames.setDirtyMethod(trackedField.containingClass.fqn)}(${requireNotNull(trackedField.dirtyBitIndex)});"

        return instrumentation
    }

    private fun instrumentFieldMutation(
        fieldRef: PsiReferenceExpression,
        fieldQualifier: PsiExpression?,
        trackedField: TrackedGraph.Field,
    ): MutationInstrumentation {
        val instrumentation = MutationInstrumentation()

        val refText: String
        val setDirtyQualifier: String

        if (requiresScopeExtraction(fieldQualifier)) {
            instrumentation.scopeVar = InjectedNames.scopeVariable(counter++)
            val type = requireNotNull(fieldQualifier?.type?.canonicalText)
            instrumentation.scopeExtractionExpr =
                "$type ${instrumentation.scopeVar} = ${fieldQualifier.text};"
            refText = "${instrumentation.scopeVar}.${trackedField.name}"
            setDirtyQualifier = "${instrumentation.scopeVar}."
        } else {
            refText = fieldRef.text
            setDirtyQualifier = fieldQualifier?.let { "${it.text}." } ?: ""
        }

        val setDirtyCall =
            "${setDirtyQualifier}${InjectedNames.setDirtyMethod(trackedField.containingClass.fqn)}(${requireNotNull(trackedField.dirtyBitIndex)});"

        instrumentation.fieldSetDirtyExpr =
            if (trackedField.type.fqn in PRIMITIVE_TYPES) {
                val backupVar = InjectedNames.backupVariable(counter++)
                instrumentation.valueBackupExpr = "${trackedField.type.fqn} $backupVar = $refText;"
                "if ($backupVar != $refText) { $setDirtyCall }"
            } else {
                setDirtyCall
            }

        return instrumentation
    }

    /**
     * Determines if the mutation occurs in a context where we can safely insert instrumentation
     * statements (backup, change check, setDirty() call).
     */
    private fun isValidMutationContext(
        expression: PsiElement,
        isCollectionMutation: Boolean,
    ): Boolean {
        // Collection mutation (method call):
        // The enclosing statement (not the direct parent) must be either inside a block, or the
        // direct body of a control statement. This accepts mutations in a return statement, but not
        // in loop control blocks.
        if (isCollectionMutation) {
            val enclosingStatement = getEnclosingStatement(expression)
            return enclosingStatement.parent is PsiCodeBlock ||
                isBodyOfControlStatement(enclosingStatement)
        }

        val parent = expression.parent ?: return false

        // Field mutation as standalone statement:
        // It must be either directly inside a block, or the direct body of a control statement
        // (e.g. if, for, while).
        if (parent is PsiExpressionStatement) {
            return parent.parent is PsiCodeBlock || isBodyOfControlStatement(parent)
        }

        // Field mutation as part of a chained assignment (e.g. target = nested = value):
        // It is valid if the parent assignment is also in a valid context.
        if (parent is PsiAssignmentExpression && parent.operationSign.text == "=") {
            return isValidMutationContext(parent, false)
        }

        // Other contexts (e.g. field in method call arguments, field in return statements,
        // field/collectionin loop control block) are not supported because it is not possible to
        // insert instrumentation in there.
        return false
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
                element == getMutatedField(currentMutation) &&
                element is PsiReferenceExpression &&
                requiresScopeExtraction(element.qualifierExpression)
        ) {
            val scopeVar = requireNotNull(mutationToScopeVar[currentMutation])
            return "$scopeVar.${element.referenceName}"
        }

        if (element.children.isEmpty()) {
            return element.text
        }

        val nextMutation = if (isTrackedFieldMutation(element)) element else currentMutation
        return element.children.joinToString("") {
            replaceQualifiersWithScopeVarsAndDropComments(it, mutationToScopeVar, nextMutation)
        }
    }

    fun isBodyOfControlStatement(element: PsiElement): Boolean {
        val parent = element.parent ?: return false
        return when (parent) {
            is PsiIfStatement -> element == parent.thenBranch || element == parent.elseBranch
            is PsiForStatement -> element == parent.body
            is PsiWhileStatement -> element == parent.body
            is PsiDoWhileStatement -> element == parent.body
            else -> false
        }
    }

    private fun isConstructionTimeMutation(mutation: PsiElement): Boolean {
        fun isInsideConstructor(element: PsiElement): Boolean {
            var current: PsiElement? = element
            while (current != null) {
                if (current is PsiMethod) {
                    return current.isConstructor
                }
                current = current.parent
            }
            return false
        }

        fun qualifierIsThis(mutation: PsiElement): Boolean {
            val qualifier = getMutatedField(mutation).qualifierExpression
            return qualifier == null || qualifier is PsiThisExpression
        }

        return isInsideConstructor(mutation) && qualifierIsThis(mutation)
    }

    private fun isTrackedFieldMutation(element: PsiElement): Boolean {
        return when (element) {
            is PsiAssignmentExpression -> element.isTrackedFieldAssignment()
            is PsiPrefixExpression -> element.isTrackedFieldUnary()
            is PsiPostfixExpression -> element.isTrackedFieldUnary()
            is PsiMethodCallExpression -> element.isTrackedCollectionMutation()
            else -> false
        }
    }

    private fun PsiAssignmentExpression.isTrackedFieldAssignment(): Boolean {
        val fieldRef = getTargetFieldRef(this.lExpression) ?: return false
        val trackedField = tryResolveToTrackedField(fieldRef) ?: return false
        if (this.lExpression is PsiArrayAccessExpression) {
            return trackedField.collectionType == CollectionType.ARRAY
        }
        return trackedField.collectionType == CollectionType.NONE
    }

    private fun PsiPrefixExpression.isTrackedFieldUnary(): Boolean {
        if (this.operationSign.text !in setOf("++", "--")) return false
        val fieldRef = getTargetFieldRef(this.operand) ?: return false
        val trackedField = tryResolveToTrackedField(fieldRef) ?: return false
        if (this.operand is PsiArrayAccessExpression) {
            return trackedField.collectionType == CollectionType.ARRAY
        }
        return trackedField.collectionType == CollectionType.NONE
    }

    private fun PsiPostfixExpression.isTrackedFieldUnary(): Boolean {
        if (this.operationSign.text !in setOf("++", "--")) return false
        val fieldRef = getTargetFieldRef(this.operand) ?: return false
        val trackedField = tryResolveToTrackedField(fieldRef) ?: return false
        if (this.operand is PsiArrayAccessExpression) {
            return trackedField.collectionType == CollectionType.ARRAY
        }
        return trackedField.collectionType == CollectionType.NONE
    }

    private fun PsiMethodCallExpression.isTrackedCollectionMutation(): Boolean {
        val qualifier = this.methodExpression.qualifierExpression ?: return false
        val fieldRef = getTargetFieldRef(qualifier) ?: return false
        val trackedField = tryResolveToTrackedField(fieldRef) ?: return false
        if (
            trackedField.collectionType == CollectionType.NONE ||
                trackedField.collectionType == CollectionType.ARRAY
        ) {
            return false
        }
        val methodName = this.methodExpression.referenceName ?: return false
        val modifyingMethods =
            when (trackedField.collectionType) {
                CollectionType.LIST -> LIST_MODIFYING_METHODS
                CollectionType.SPARSE_ARRAY -> SPARSE_ARRAY_MODIFYING_METHODS
                else -> error("Unexpected collection type ${trackedField.collectionType}")
            }
        return methodName in modifyingMethods
    }

    private fun getEnclosingStatement(mutation: PsiElement): PsiStatement {
        var current: PsiElement = mutation
        while (current !is PsiFile) {
            if (current is PsiStatement) {
                return current
            }
            current = current.parent ?: break
        }
        error { "No enclosing statement found for mutation: ${mutation.text}" }
    }

    private fun getMutatedField(mutation: PsiElement): PsiReferenceExpression {
        return when (mutation) {
            is PsiAssignmentExpression -> requireNotNull(getTargetFieldRef(mutation.lExpression))
            is PsiPrefixExpression -> requireNotNull(getTargetFieldRef(mutation.operand))
            is PsiPostfixExpression -> requireNotNull(getTargetFieldRef(mutation.operand))
            is PsiMethodCallExpression ->
                requireNotNull(getTargetFieldRef(mutation.methodExpression.qualifierExpression))
            else -> error("Unexpected mutation type: ${mutation.text}")
        }
    }

    private fun tryResolveToTrackedField(fieldRef: PsiReferenceExpression): TrackedGraph.Field? {
        val field = fieldRef.resolve() as? PsiField ?: return null
        val fieldName = field.name
        val containingClass = field.containingClass ?: return null
        val containingClassFqn = containingClass.qualifiedName ?: return null
        return graph.getField(containingClassFqn, fieldName)
    }

    private fun getTargetFieldRef(expression: PsiExpression?): PsiReferenceExpression? {
        return when (expression) {
            is PsiReferenceExpression -> expression
            is PsiArrayAccessExpression -> getTargetFieldRef(expression.arrayExpression)
            else -> null
        }
    }

    /**
     * Determines if the field qualifier needs to be extracted to a local variable to avoid double
     * evaluation (e.g. getObject().mField = 10 needs extraction) and ensure we reference the same
     * instance when applying the mutation and marking it dirty.
     */
    private fun requiresScopeExtraction(fieldQualifier: PsiExpression?): Boolean {
        // No expression to extract.
        if (fieldQualifier == null) return false
        // 'this' is always stable and has no side effects.
        if (fieldQualifier is PsiThisExpression) return false
        // Simple unqualified references (e.g., local variables or direct field access)
        // are assumed to be stable and don't need extraction.
        if (fieldQualifier is PsiReferenceExpression && fieldQualifier.qualifierExpression == null)
            return false
        // Complex expressions (e.g., method calls, qualified references) might have side
        // effects or change value, so they must be extracted.
        return true
    }

    private data class MutationInstrumentation(
        var scopeVar: String? = null,
        var scopeExtractionExpr: String? = null,
        var valueBackupExpr: String? = null,
        var collectionSetDirtyExpr: String? = null,
        var fieldSetDirtyExpr: String? = null,
    )

    companion object {
        private val LIST_MODIFYING_METHODS =
            setOf(
                "add",
                "addAll",
                "addFirst",
                "addLast",
                "addAll",
                "clear",
                "iterator",
                "listIterator",
                "remove",
                "removeFirst",
                "removeIf",
                "removeLast",
                "removeAll",
                "replaceAll",
                "retainAll",
                "set",
                "sort",
            )

        private val SPARSE_ARRAY_MODIFYING_METHODS =
            setOf(
                "append",
                "clear",
                "delete",
                "put",
                "remove",
                "removeAt",
                "removeAtRange",
                "removeReturnOld",
                "set",
                "setValueAt",
            )

        private val PRIMITIVE_TYPES =
            setOf("byte", "short", "int", "long", "float", "double", "char", "boolean")
    }
}

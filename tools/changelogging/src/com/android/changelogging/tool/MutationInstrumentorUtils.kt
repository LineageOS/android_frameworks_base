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
import com.intellij.psi.PsiDoWhileStatement
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiExpression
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

object MutationInstrumentorUtils {
    fun getEnclosingStatement(mutation: PsiElement): PsiStatement {
        var current: PsiElement = mutation
        while (current !is PsiFile) {
            if (current is PsiStatement) {
                return current
            }
            current = current.parent ?: break
        }
        error { "No enclosing statement found for mutation: ${mutation.text}" }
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

    fun isConstructionTimeMutation(mutation: PsiElement): Boolean {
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

    fun getMutatedField(mutation: PsiElement): PsiReferenceExpression {
        return when (mutation) {
            is PsiAssignmentExpression -> requireNotNull(getTargetFieldRef(mutation.lExpression))
            is PsiPrefixExpression -> requireNotNull(getTargetFieldRef(mutation.operand))
            is PsiPostfixExpression -> requireNotNull(getTargetFieldRef(mutation.operand))
            is PsiMethodCallExpression ->
                requireNotNull(getTargetFieldRef(mutation.methodExpression.qualifierExpression))
            else -> error("Unexpected mutation type: ${mutation.text}")
        }
    }

    fun tryResolveToTrackedField(
        graph: TrackedGraph,
        fieldRef: PsiReferenceExpression,
    ): TrackedGraph.Field? {
        val field = fieldRef.resolve() as? PsiField ?: return null
        val fieldName = field.name
        val containingClass = field.containingClass ?: return null
        val containingClassFqn = containingClass.qualifiedName ?: return null
        return graph.getField(containingClassFqn, fieldName)
    }

    fun getTargetFieldRef(expression: PsiExpression?): PsiReferenceExpression? {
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
    fun requiresScopeExtraction(fieldQualifier: PsiExpression?): Boolean {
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
}

// Used to generate temporary variables with unique names
class InstrumentationCounter {
    private var counter = 0

    fun next(): Int = counter++
}

class MutationInstrumentation(
    var scopeVar: String? = null,
    var scopeExtractionExpr: String? = null,
    var valueBackupExpr: String? = null,
    var collectionSetDirtyExpr: String? = null,
    var fieldSetDirtyExpr: String? = null,
) {

    /**
     * Extracts the scope of a given qualifier if needed (i.e. to avoid double evaluation) and sets
     * up the current instrumentation state. Returns the prefix to use for calling methods like
     * setDirty (e.g. `scopeVar.` or `this.`).
     */
    fun extractScopeIfNeeded(fieldQualifier: PsiExpression?, counter: InstrumentationCounter) {
        if (!MutationInstrumentorUtils.requiresScopeExtraction(fieldQualifier)) {
            return
        }
        val generatedScopeVar = InjectedNames.scopeVariable(counter.next())
        scopeVar = generatedScopeVar
        val type = requireNotNull(fieldQualifier?.type?.canonicalText)
        scopeExtractionExpr = "$type $generatedScopeVar = ${fieldQualifier.text};"
    }

    fun getQualifierForSetDirtyMethod(fieldQualifier: PsiExpression?) =
        if (scopeVar == null) {
            fieldQualifier?.let { "${it.text}." } ?: ""
        } else {
            "$scopeVar."
        }
}

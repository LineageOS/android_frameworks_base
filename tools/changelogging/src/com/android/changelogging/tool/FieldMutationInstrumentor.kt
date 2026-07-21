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

import com.android.changelogging.tool.MutationInstrumentorUtils as Utils
import com.intellij.psi.PsiArrayAccessExpression
import com.intellij.psi.PsiAssignmentExpression
import com.intellij.psi.PsiCodeBlock
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiExpressionStatement
import com.intellij.psi.PsiPostfixExpression
import com.intellij.psi.PsiPrefixExpression
import com.intellij.psi.PsiReferenceExpression

class FieldMutationInstrumentor(private val graph: TrackedGraph) {
    fun isTrackedMutation(element: PsiElement): Boolean {
        return when (element) {
            is PsiAssignmentExpression -> element.isTrackedFieldAssignment()
            is PsiPrefixExpression -> element.isTrackedFieldUnary()
            is PsiPostfixExpression -> element.isTrackedFieldUnary()
            else -> false
        }
    }

    fun instrument(
        fieldRef: PsiReferenceExpression,
        fieldQualifier: PsiExpression?,
        trackedField: TrackedGraph.Field,
        counter: InstrumentationCounter,
    ): MutationInstrumentation {
        val instrumentation = MutationInstrumentation()

        instrumentation.extractScopeIfNeeded(fieldQualifier, counter)

        val setDirtyCall = getSetDirtyCall(fieldQualifier, trackedField, instrumentation)

        if (trackedField.collectionType == CollectionType.NONE) {
            instrumentation.fieldSetDirtyExpr =
                if (trackedField.type.fqn in PRIMITIVE_TYPES) {
                    val refText =
                        instrumentation.scopeVar?.let { "$it.${trackedField.name}" }
                            ?: fieldRef.text
                    val backupVar = InjectedNames.backupVariable(counter.next())
                    instrumentation.valueBackupExpr =
                        "${trackedField.type.fqn} $backupVar = $refText;"
                    "if ($backupVar != $refText) { $setDirtyCall }"
                } else {
                    setDirtyCall
                }
        } else {
            instrumentation.methodSetDirtyExpr = setDirtyCall
        }

        return instrumentation
    }

    // Check that the mutation occurs in a context where we can safely insert the instrumentation
    // statements
    fun isValidMutationContext(expression: PsiElement): Boolean {
        val parent = expression.parent ?: return false

        // Mutation as standalone statement:
        // It must be either directly inside a block, or the direct body of a control statement
        // (e.g. if, for, while).
        if (parent is PsiExpressionStatement) {
            return parent.parent is PsiCodeBlock || Utils.isBodyOfControlStatement(parent)
        }

        // Mutation as part of a chained assignment (e.g. target = nested = value):
        // It is valid if the parent assignment is also in a valid context.
        if (parent is PsiAssignmentExpression && parent.operationSign.text == "=") {
            return isValidMutationContext(parent)
        }

        // Other contexts (e.g. field in method call arguments, field in return statements,
        // field in loop control block) are not supported because it is not possible to
        // insert instrumentation in there.
        return false
    }

    private fun PsiAssignmentExpression.isTrackedFieldAssignment(): Boolean {
        val fieldRef = Utils.getTargetFieldRef(this.lExpression) ?: return false
        val trackedField = Utils.tryResolveToTrackedField(graph, fieldRef) ?: return false
        if (this.lExpression is PsiArrayAccessExpression) {
            return trackedField.collectionType == CollectionType.ARRAY
        }
        return trackedField.collectionType == CollectionType.NONE
    }

    private fun PsiPrefixExpression.isTrackedFieldUnary(): Boolean {
        if (this.operationSign.text !in setOf("++", "--")) return false
        val fieldRef = Utils.getTargetFieldRef(this.operand) ?: return false
        val trackedField = Utils.tryResolveToTrackedField(graph, fieldRef) ?: return false
        if (this.operand is PsiArrayAccessExpression) {
            return trackedField.collectionType == CollectionType.ARRAY
        }
        return trackedField.collectionType == CollectionType.NONE
    }

    private fun PsiPostfixExpression.isTrackedFieldUnary(): Boolean {
        if (this.operationSign.text !in setOf("++", "--")) return false
        val fieldRef = Utils.getTargetFieldRef(this.operand) ?: return false
        val trackedField = Utils.tryResolveToTrackedField(graph, fieldRef) ?: return false
        if (this.operand is PsiArrayAccessExpression) {
            return trackedField.collectionType == CollectionType.ARRAY
        }
        return trackedField.collectionType == CollectionType.NONE
    }

    private fun getSetDirtyCall(
        fieldQualifier: PsiExpression?,
        trackedField: TrackedGraph.Field,
        instrumentation: MutationInstrumentation,
    ): String {
        return if (trackedField.containingClass.isInstrumentable) {
            "${instrumentation.getQualifierForSetDirtyMethod(fieldQualifier)}${InjectedNames.setDirtyMethod(trackedField.containingClass.fqn)}(${requireNotNull(trackedField.dirtyBitIndex)});"
        } else {
            val targetExpr = instrumentation.scopeVar ?: fieldQualifier?.text ?: "this"
            "${InjectedNames.companionClassSetDirtyMethod(trackedField.containingClass.fqn)}($targetExpr);"
        }
    }

    companion object {
        private val PRIMITIVE_TYPES =
            setOf("byte", "short", "int", "long", "float", "double", "char", "boolean")
    }
}

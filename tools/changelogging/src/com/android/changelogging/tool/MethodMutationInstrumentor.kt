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
import com.intellij.psi.PsiCodeBlock
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiMethodCallExpression

class MethodMutationInstrumentor(private val graph: TrackedGraph) {
    fun isTrackedMutation(element: PsiElement): Boolean {
        return when (element) {
            is PsiMethodCallExpression -> element.isTrackedCollectionMutation()
            else -> false
        }
    }

    fun instrument(
        fieldQualifier: PsiExpression?,
        trackedField: TrackedGraph.Field,
        counter: InstrumentationCounter,
    ): MutationInstrumentation {
        val instrumentation = MutationInstrumentation()
        instrumentation.extractScopeIfNeeded(fieldQualifier, counter)

        instrumentation.collectionSetDirtyExpr =
            "${instrumentation.getQualifierForSetDirtyMethod(fieldQualifier)}${InjectedNames.setDirtyMethod(trackedField.containingClass.fqn)}(${requireNotNull(trackedField.dirtyBitIndex)});"

        return instrumentation
    }

    // Check that the mutation occurs in a context where we can safely insert the instrumentation
    // statements
    fun isValidMutationContext(expression: PsiElement): Boolean {
        // The enclosing statement (not the direct parent) must be either inside a block, or the
        // direct body of a control statement. This accepts mutations in a return statement, but not
        // in loop control blocks.
        val enclosingStatement = Utils.getEnclosingStatement(expression)
        return enclosingStatement.parent is PsiCodeBlock ||
            Utils.isBodyOfControlStatement(enclosingStatement)
    }

    private fun PsiMethodCallExpression.isTrackedCollectionMutation(): Boolean {
        val qualifier = this.methodExpression.qualifierExpression ?: return false
        val fieldRef = Utils.getTargetFieldRef(qualifier) ?: return false
        val trackedField = Utils.tryResolveToTrackedField(graph, fieldRef) ?: return false
        if (
            trackedField.collectionType == CollectionType.NONE ||
                trackedField.collectionType == CollectionType.ARRAY
        ) {
            return false
        }
        val methodName = this.methodExpression.referenceName ?: return false
        val mutatorMethods =
            when (trackedField.collectionType) {
                CollectionType.LIST -> LIST_MUTATOR_METHODS
                CollectionType.SPARSE_ARRAY -> SPARSE_ARRAY_MUTATOR_METHODS
                else -> error("Unexpected collection type ${trackedField.collectionType}")
            }
        return methodName in mutatorMethods
    }

    companion object {
        private val LIST_MUTATOR_METHODS =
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

        private val SPARSE_ARRAY_MUTATOR_METHODS =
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
    }
}

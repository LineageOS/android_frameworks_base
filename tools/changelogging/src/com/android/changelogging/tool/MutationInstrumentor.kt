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

import com.intellij.psi.JavaTokenType
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiCodeBlock
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiConditionalExpression
import com.intellij.psi.PsiDeclarationStatement
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiExpressionStatement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiIfStatement
import com.intellij.psi.PsiPolyadicExpression
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiReturnStatement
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
                .filterNot { isInsideNonInstrumentableClass(it) }
                .toList()

        val enclosingStatementToMutations = mutations.groupBy {
            MutationInstrumentorUtils.getEnclosingStatement(it)
        }

        val codeChanges = enclosingStatementToMutations.flatMap { (enclosingStatement, mutations) ->
            instrumentMutations(enclosingStatement, mutations)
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
    ): List<CodeChange> {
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

            require(isValidMutationContext(enclosingStatement, mutation)) {
                """
                Unsupported mutation context: ${mutation.text}
                Please refactor the mutation of the tracked field "${trackedField.name}" into a simpler statement, so that the changelogging tool can instrument it to detect and record changes.
                """
                    .trimIndent()
            }

            val isMethodMutation = methodInstrumentor.isTrackedMutation(mutation)
            val instrumentation =
                if (isMethodMutation) {
                    methodInstrumentor.instrument(fieldQualifier, trackedField, counter)
                } else {
                    fieldInstrumentor.instrument(fieldRef, fieldQualifier, trackedField, counter)
                }

            instrumentation.scopeVar?.let { mutationToScopeVar[mutation] = it }
            instrumentation.scopeExtractionExpr?.let { scopeExtractions.add(it) }
            instrumentation.valueBackupExpr?.let { valueBackups.add(it) }
            instrumentation.methodSetDirtyExpr?.let { collectionsSetDirty.add(it) }
            instrumentation.fieldSetDirtyExpr?.let { fieldsSetDirty.add(it) }
        }

        val isReturnStatement = enclosingStatement is PsiReturnStatement
        val isIfStatement = enclosingStatement is PsiIfStatement

        val (mutatingExpr, resultVarName, resultType) =
            if (isReturnStatement) {
                val returnExpr = requireNotNull(enclosingStatement.returnValue)
                val varName = InjectedNames.returnVariable(counter.next())
                val type = requireNotNull(returnExpr.type?.canonicalText)
                Triple(returnExpr, varName, type)
            } else if (isIfStatement) {
                val conditionExpr = requireNotNull(enclosingStatement.condition)
                val varName = InjectedNames.conditionVariable(counter.next())
                Triple(conditionExpr, varName, "boolean")
            } else {
                Triple(enclosingStatement, null, null)
            }

        val transformedMutatingExpr =
            replaceQualifiersWithScopeVarsAndDropComments(mutatingExpr, mutationToScopeVar)
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .trim()
                .removeSuffix(";")

        val instrumentationText =
            buildList {
                    add(scopeExtractions)
                    add(collectionsSetDirty)
                    add(valueBackups)
                    if (isReturnStatement || isIfStatement) {
                        add(
                            listOf(
                                "${requireNotNull(resultType)} ${requireNotNull(resultVarName)} = $transformedMutatingExpr;"
                            )
                        )
                    } else {
                        add(listOf("$transformedMutatingExpr;"))
                    }
                    add(fieldsSetDirty)
                    if (isReturnStatement) {
                        add(listOf("return $resultVarName;"))
                    }
                }
                .flatten()
                .joinToString(" ")

        return createCodeChanges(enclosingStatement, instrumentationText, resultVarName)
    }

    private fun createCodeChanges(
        enclosingStatement: PsiStatement,
        instrumentationText: String,
        resultVarName: String?,
    ): List<CodeChange> {
        // True if the enclosing statement is the direct body of a control statement, i.e. it is not
        // wrapped in a { ... } code block.
        val isBodyOfControlStatement =
            MutationInstrumentorUtils.isBodyOfControlStatement(enclosingStatement)

        val isIfStatement = enclosingStatement is PsiIfStatement

        if (isIfStatement) {
            val condition = requireNotNull(enclosingStatement.condition)
            val changes = mutableListOf<CodeChange>()

            var finalInstrumentationText = instrumentationText
            if (isBodyOfControlStatement) {
                // The "if" statement is not wrapped in {...} codeblock. Let's wrap it.
                finalInstrumentationText = "{ $instrumentationText"
                changes.add(
                    CodeChange(
                        enclosingStatement.textRange.endOffset,
                        enclosingStatement.textRange.endOffset,
                        " }",
                    )
                )
            }
            // Insert the instrumentation before the "if"
            changes.add(
                CodeChange(
                    enclosingStatement.textRange.startOffset,
                    enclosingStatement.textRange.startOffset,
                    "$finalInstrumentationText ",
                )
            )
            // Replace the condition expression
            changes.add(
                CodeChange(
                    condition.textRange.startOffset,
                    condition.textRange.endOffset,
                    requireNotNull(resultVarName),
                )
            )

            return changes
        }

        var finalInstrumentationText =
            if (isBodyOfControlStatement) {
                "{ $instrumentationText }"
            } else {
                instrumentationText
            }
        return listOf(
            CodeChange(
                enclosingStatement.textRange.startOffset,
                enclosingStatement.textRange.endOffset,
                finalInstrumentationText,
            )
        )
    }

    /**
     * Checks that the mutation occurs in a context where we can safely insert our instrumentation.
     *
     * The core limitation of the current design is that value backups, scope extractions, and
     * setDirty calls are injected to execute unconditionally before the enclosing statement. As a
     * result, we must reject mutations where the evaluation of the expression is conditional or
     * repeated:
     *
     * 1. Short-circuiting logic (&&, ||, ?:): Given "if (foo() && bar().mTracked = x) { ... }", an
     *    injected scope extraction would execute bar() unconditionally before the statement, even
     *    if foo() returns false, violating the program's original semantics.
     *
     * 2. Loop conditions ("while (mTracked = x)", "for ( ; mTracked = x; )"): executing the
     *    injected instrumentation before these loops breaks their execution semantics, as the
     *    expression is executed repeatedly instead of just once.
     *
     * This limitation has been acceptable so far as it covers all current use cases. If we need to
     * waive this constraint in the future, we will have to implement proper AST "desugaring": an
     * extra pre-processing step that breaks down control flow and logical expressions into simpler
     * sequential statements, which can then be instrumented using the current logic.
     */
    private fun isValidMutationContext(
        enclosingStatement: PsiStatement,
        expression: PsiElement,
    ): Boolean {
        // Traverse upwards from the mutation to the enclosing statement to ensure it is not
        // conditionally executed via short-circuiting logical operators or a ternary operator.
        var current: PsiElement? = expression
        while (current != null && current != enclosingStatement) {
            if (current is PsiConditionalExpression) {
                return false
            }
            if (current is PsiPolyadicExpression) {
                val tokenType = current.operationTokenType
                if (tokenType == JavaTokenType.ANDAND || tokenType == JavaTokenType.OROR) {
                    return false
                }
            }
            current = current.parent
        }

        // Support assignments nested inside a return statement.
        if (enclosingStatement is PsiReturnStatement) {
            return true
        }

        // Support assignments nested inside an "if" statement condition. Reject if it is an
        // "else if".
        if (enclosingStatement is PsiIfStatement) {
            val isElseIf =
                enclosingStatement == (enclosingStatement.parent as? PsiIfStatement)?.elseBranch
            if (isElseIf) {
                return false
            }
            return true
        }

        // Support assignments nested inside standalone expressions (like method calls, standard
        // assignments) or variable declarations ("int a = mTracked = 5;").
        if (
            enclosingStatement is PsiExpressionStatement ||
                enclosingStatement is PsiDeclarationStatement
        ) {
            return enclosingStatement.parent is PsiCodeBlock ||
                MutationInstrumentorUtils.isBodyOfControlStatement(enclosingStatement)
        }

        // We reject mutations inside other control flow structures. E.g. "while (mTracked = x)" or
        // "for (; mTracked = x; )".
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

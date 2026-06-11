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

package com.android.internal.systemui.lint

import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.LintFix
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.intellij.psi.PsiMethod
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UCallableReferenceExpression
import org.jetbrains.uast.ULambdaExpression
import org.jetbrains.uast.visitor.AbstractUastVisitor

/**
 * Detects usages of `mapLatest` where the lambda does not call any suspending functions, and
 * suggests replacing it with `map` or `mapDirect`.
 */
@Suppress("UnstableApiUsage")
class FlowLatestDetector : Detector(), SourceCodeScanner {

    override fun getApplicableMethodNames(): List<String> = listOf("mapLatest")

    override fun visitMethodCall(context: JavaContext, node: UCallExpression, method: PsiMethod) {
        val packageName = context.evaluator.getPackage(method)?.qualifiedName
        if (packageName != "kotlinx.coroutines.flow") return

        val firstArg = node.valueArguments.firstOrNull() ?: return
        val hasSuspend =
            when (firstArg) {
                is ULambdaExpression -> {
                    var hasSuspendCall = false
                    firstArg.body.accept(
                        object : AbstractUastVisitor() {
                            override fun visitCallExpression(node: UCallExpression): Boolean {
                                val resolved = node.resolve()
                                if (resolved != null && context.evaluator.isSuspend(resolved)) {
                                    hasSuspendCall = true
                                }
                                return super.visitCallExpression(node)
                            }
                        }
                    )
                    hasSuspendCall
                }
                is UCallableReferenceExpression -> {
                    val resolved = firstArg.resolve()
                    if (resolved is PsiMethod) {
                        context.evaluator.isSuspend(resolved)
                    } else {
                        true
                    }
                }
                else -> true
            }

        if (!hasSuspend) {
            val fixMapDirect =
                LintFix.create()
                    .replace()
                    .name("Replace with mapDirect")
                    .text("mapLatest")
                    .with("mapDirect")
                    .imports("com.android.systemui.util.kotlin.mapDirect")
                    .shortenNames()
                    .build()

            val fixMap =
                LintFix.create()
                    .replace()
                    .name("Replace with map")
                    .text("mapLatest")
                    .with("map")
                    .build()

            val compositeFix = LintFix.create().alternatives(fixMapDirect, fixMap)

            context.report(
                issue = ISSUE,
                location = context.getNameLocation(node),
                message = EXPLANATION,
                quickfixData = compositeFix,
            )
        }
    }

    companion object {
        private val EXPLANATION =
            """
            This `mapLatest` lambda does not call any suspending functions, so starting and canceling
            coroutines for each emission is unnecessary overhead. Use `mapDirect` if you need conflation
            (e.g. rapidly emitting values are dropped if your collector is too slow in handling them),
            or `map` otherwise.
            """
                .trimIndent()
                .replace(Regex("\\s+"), " ")
                .trim()

        @JvmField
        val ISSUE =
            Issue.create(
                id = "MapLatestUsage",
                briefDescription = "mapLatest lambda does not suspend",
                explanation = EXPLANATION,
                category = Category.PERFORMANCE,
                priority = 8,
                severity = Severity.WARNING,
                implementation =
                    Implementation(FlowLatestDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )
    }
}

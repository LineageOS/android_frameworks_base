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
import kotlinx.coroutines.flow.FlowCollector
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UCallableReferenceExpression
import org.jetbrains.uast.UExpression
import org.jetbrains.uast.ULambdaExpression
import org.jetbrains.uast.visitor.AbstractUastVisitor

/**
 * Detects usages of `mapLatest`, `collectLatest`, and `transformLatest` where the lambda does not
 * call any suspending functions, and suggests replacing them with their non-latest equivalents.
 */
@Suppress("UnstableApiUsage")
class FlowLatestDetector : Detector(), SourceCodeScanner {

    override fun getApplicableMethodNames(): List<String> =
        listOf(METHOD_MAP_LATEST, METHOD_COLLECT_LATEST, METHOD_TRANSFORM_LATEST)

    override fun visitMethodCall(context: JavaContext, node: UCallExpression, method: PsiMethod) {
        val packageName = context.evaluator.getPackage(method)?.qualifiedName
        if (packageName != KOTLINX_COROUTINES_FLOW_PACKAGE) return

        val firstArg = node.valueArguments.firstOrNull() ?: return
        if (hasSuspendCall(firstArg, context)) return

        reportIssue(context, node, method.name)
    }

    private fun hasSuspendCall(arg: UExpression, context: JavaContext): Boolean {
        if (arg is UCallableReferenceExpression) {
            val resolved = arg.resolve()
            return if (resolved is PsiMethod) {
                context.evaluator.isSuspend(resolved)
            } else {
                true
            }
        }

        if (arg !is ULambdaExpression) {
            return true
        }

        var hasSuspend = false
        arg.body.accept(
            object : AbstractUastVisitor() {
                override fun visitCallExpression(node: UCallExpression): Boolean {
                    if (hasSuspend) return true

                    val resolved = node.resolve() ?: return super.visitCallExpression(node)
                    if (!context.evaluator.isSuspend(resolved))
                        return super.visitCallExpression(node)

                    val isEmitCall =
                        resolved.name == METHOD_EMIT &&
                            resolved.containingClass?.qualifiedName == FLOW_COLLECTOR_CLASS
                    if (!isEmitCall) {
                        hasSuspend = true
                    }
                    return super.visitCallExpression(node)
                }
            }
        )
        return hasSuspend
    }

    private fun reportIssue(context: JavaContext, node: UCallExpression, methodName: String) {
        val directName = methodName.replace(SUFFIX_LATEST, SUFFIX_DIRECT)
        val standardName = methodName.replace(SUFFIX_LATEST, "")

        val fixDirect =
            LintFix.create()
                .replace()
                .name("Replace with $directName")
                .text(methodName)
                .with(directName)
                .imports("$DIRECT_IMPORTS_PREFIX$directName")
                .shortenNames()
                .build()

        val fixStandard =
            LintFix.create()
                .replace()
                .name("Replace with $standardName")
                .text(methodName)
                .with(standardName)
                .build()

        val compositeFix = LintFix.create().alternatives(fixDirect, fixStandard)

        val message =
            """
            This `${methodName}` lambda does not call any suspending functions, so starting and canceling
            coroutines for each emission is unnecessary overhead. Use `${directName}` if you need conflation
            (e.g. rapidly emitting values are dropped if your collector is too slow in handling them), or
            `${standardName}` otherwise.
            """
                .trimIndent()

        context.report(
            issue = ISSUE,
            location = context.getNameLocation(node),
            message = message,
            quickfixData = compositeFix,
        )
    }

    companion object {
        private const val KOTLINX_COROUTINES_FLOW_PACKAGE = "kotlinx.coroutines.flow"
        private val FLOW_COLLECTOR_CLASS = FlowCollector::class.java.name
        private const val METHOD_EMIT = "emit"
        private const val SUFFIX_LATEST = "Latest"
        private const val SUFFIX_DIRECT = "Direct"
        private const val METHOD_MAP_LATEST = "mapLatest"
        private const val METHOD_COLLECT_LATEST = "collectLatest"
        private const val METHOD_TRANSFORM_LATEST = "transformLatest"
        private const val DIRECT_IMPORTS_PREFIX = "com.android.systemui.util.kotlin."

        @JvmField
        val ISSUE =
            Issue.create(
                id = "FlowLatestUsage",
                briefDescription = "Flow *Latest lambda does not suspend",
                explanation =
                    """
                    This `*Latest` lambda does not call any suspending functions, so starting and canceling
                    coroutines for each emission is unnecessary overhead. Use the `*Direct` equivalent if you
                    need conflation, or the standard Flow operator otherwise.
                    """
                        .trimIndent(),
                category = Category.PERFORMANCE,
                priority = 8,
                severity = Severity.WARNING,
                implementation =
                    Implementation(FlowLatestDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )
    }
}

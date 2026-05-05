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
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.intellij.psi.PsiMethod
import org.jetbrains.uast.UCallExpression

@Suppress("UnstableApiUsage")
class RenderEffectCreateBlurEffectDetector : Detector(), SourceCodeScanner {

    override fun getApplicableMethodNames(): List<String> {
        return listOf("createBlurEffect")
    }

    override fun visitMethodCall(context: JavaContext, node: UCallExpression, method: PsiMethod) {
        if (context.evaluator.isMemberInClass(method, "android.graphics.RenderEffect")) {
            context.report(
                    issue = ISSUE,
                    location = context.getNameLocation(node),
                    message = "Avoid using `android.graphics.RenderEffect.createBlurEffect` " +
                            "directly. Please use the `RenderEffect` wrapper in " +
                            "`com.android.systemui.blur` package if you care about tracing."
            )
        }
    }

    companion object {
        @JvmField
        val ISSUE: Issue =
            Issue.create(
                    id = "RenderEffectCreateBlurEffect",
                    briefDescription = "Usage of raw RenderEffect.createBlurEffect",
                    explanation = """
                            Using `android.graphics.RenderEffect.createBlurEffect` directly makes \
                            it difficult to trace blur effects properly. Please use the wrapper in \
                            the `com.android.systemui.blur` package instead if you care about tracing.""",
                    category = Category.CORRECTNESS,
                    priority = 5,
                    severity = Severity.WARNING,
                    implementation = Implementation(
                            RenderEffectCreateBlurEffectDetector::class.java,
                            Scope.JAVA_FILE_SCOPE
                    )
            )
    }
}

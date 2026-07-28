/*
 * Copyright (C) 2024 The Android Open Source Project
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
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import org.jetbrains.uast.UReferenceExpression

/** Checks for usages of `UserHandle.USER_CURRENT` and `UserHandle.CURRENT`. */
@Suppress("UnstableApiUsage")
class UserHandleCurrentDetector : Detector(), SourceCodeScanner {

    override fun getApplicableReferenceNames(): List<String> {
        return listOf("USER_CURRENT", "CURRENT")
    }

    override fun visitReference(
        context: JavaContext,
        reference: UReferenceExpression,
        resolved: PsiElement,
    ) {
        if (resolved is PsiField) {
            val containingClass = resolved.containingClass?.qualifiedName
            if (containingClass == "android.os.UserHandle") {
                context.report(
                    issue = ISSUE,
                    location = context.getLocation(reference),
                    message =
                        """
                        USER_CURRENT does not automatically point to the current user, but needs to
                         be resolved by the function called (and it may not). It also does not
                         automatically update underlying systems to track the current user, unless
                         it's coded to do so, like in UserLockedInteractorImpl.
                         Recommend using UserRepository, SelectedUserInteractor, or UserTracker to
                         get the current user at the call site.
                        """
                            .trimIndent(),
                )
            }
        }
    }

    companion object {
        @JvmField
        val ISSUE: Issue =
            Issue.create(
                id = "UserHandleCurrentUsage",
                briefDescription = "Usage of UserHandle.CURRENT or USER_CURRENT",
                explanation =
                    """
                    `USER_CURRENT` does not automatically point to the current user, but needs to be
                     resolved by the function called (and it may not). It also does not
                     automatically update underlying systems to track the current user.
                     Recommend using `UserRepository`, `SelectedUserInteractor`, or `UserTracker`
                     to get the current user at the call site.
                    """
                        .trimIndent(),
                category = Category.CORRECTNESS,
                priority = 8,
                severity = Severity.WARNING,
                implementation =
                    Implementation(UserHandleCurrentDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )
    }
}

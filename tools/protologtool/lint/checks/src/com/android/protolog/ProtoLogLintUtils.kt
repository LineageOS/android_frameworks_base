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

package com.android.protolog

import com.android.tools.lint.detector.api.JavaContext
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiType
import com.intellij.psi.util.InheritanceUtil

fun PsiMethod.isFirstParamThrowable(context: JavaContext): Boolean {
    val parameters = this.parameterList.parameters
    if (parameters.isEmpty()) {
        return false
    }

    val firstParamType: PsiType = parameters[0].type
    if (
        context.evaluator.typeMatches(firstParamType, "java.lang.Throwable") ||
            context.evaluator.typeMatches(firstParamType, "kotlin.Throwable")
    ) {
        return true
    }

    val canonicalText = firstParamType.canonicalText
    if (canonicalText == "java.lang.Throwable" || canonicalText == "kotlin.Throwable") {
        return true
    }

    val psiClass = context.evaluator.getTypeClass(firstParamType) ?: return false

    return InheritanceUtil.isInheritor(psiClass, "java.lang.Throwable") ||
        InheritanceUtil.isInheritor(psiClass, "kotlin.Throwable")
}

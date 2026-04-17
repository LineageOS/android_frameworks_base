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

package com.android.protolog.tool

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiExpressionStatement
import com.intellij.psi.PsiLambdaExpression
import com.intellij.psi.PsiMethodCallExpression

class JavaProtoLogCallParser : ProtoLogCallParser {
    override fun parseLogCall(
        element: PsiElement,
        importState: ProtoLogImportState,
    ): ParsedProtoLogCall? {
        if (element !is PsiMethodCallExpression) {
            return null
        }
        val methodExpr = element.methodExpression
        val methodName = methodExpr.referenceName
        val qualifier = methodExpr.qualifierExpression?.text
        if (methodName !in ProtoLogCallParser.TARGET_METHODS) {
            return null
        }
        val isCall =
            (qualifier == "ProtoLog" && importState.hasProtoLogImport) ||
                (qualifier == null && importState.staticallyImportedMethods.contains(methodName)) ||
                qualifier == "com.android.internal.protolog.ProtoLog"

        if (!isCall) {
            return null
        }

        val arguments = element.argumentList.expressions.toList()
        val targetElement =
            if (element.parent is PsiExpressionStatement) element.parent else element

        val isValid = element.parent !is PsiLambdaExpression
        val errorMessage =
            if (!isValid) {
                "ProtoLog calls inside single-expression lambdas are not supported"
            } else null

        return ParsedProtoLogCall(element, arguments, targetElement, isValid, errorMessage)
    }
}

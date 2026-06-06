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
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression

class KotlinProtoLogCallParser : ProtoLogCallParser {
    override fun parseLogCall(
        element: PsiElement,
        importState: ProtoLogImportState,
    ): ParsedProtoLogCall? {
        if (element !is KtCallExpression) return null
        val callee = element.calleeExpression?.text
        val parent = element.parent
        val dotQualifiedParent = parent as? KtDotQualifiedExpression
        // ProtoLog.d(...) parses as KtDotQualifiedExpression with d(...) as selector.
        val receiver = dotQualifiedParent?.receiverExpression?.text
        if (callee !in ProtoLogCallParser.TARGET_METHODS) return null
        val isCall =
            (receiver == "ProtoLog" && importState.hasProtoLogImport) ||
                (receiver == importState.kotlinClassAlias &&
                    importState.kotlinClassAlias != null) ||
                (receiver == null && importState.staticallyImportedMethods.contains(callee)) ||
                receiver == "com.android.internal.protolog.ProtoLog"

        if (!isCall) return null

        val arguments = element.valueArguments.mapNotNull { it.getArgumentExpression() }
        val targetElement = dotQualifiedParent ?: element
        return ParsedProtoLogCall(element, arguments, targetElement)
    }
}

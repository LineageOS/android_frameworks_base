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

import com.intellij.psi.JavaTokenType
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiPolyadicExpression

class JavaStaticStringResolver : StaticStringResolver {
    override fun resolveValue(expr: PsiElement, context: ParsingContext): String {
        return when (expr) {
            is PsiLiteralExpression -> {
                val value = expr.value
                if (value is String) {
                    value
                } else if (value != null) {
                    if (value is Char) {
                        value.toString()
                    } else if (expr.parent is PsiPolyadicExpression) {
                        value.toString()
                    } else {
                        throw InvalidProtoLogCallException(
                            "ProtoLog message must be a constant string literal. " +
                                "Failed to resolve value for literal: ${expr.text}",
                            context,
                        )
                    }
                } else {
                    "null"
                }
            }
            is PsiPolyadicExpression -> {
                if (expr.operationTokenType != JavaTokenType.PLUS) {
                    throw InvalidProtoLogCallException(
                        "Unsupported operator in string concatenation. Found: ${expr.operationTokenType}.",
                        context,
                    )
                }
                val sb = StringBuilder()
                for (operand in expr.operands) {
                    sb.append(resolveValue(operand, context))
                }
                sb.toString()
            }

            else -> {
                throw InvalidProtoLogCallException(
                    "ProtoLog message must be a fully static string literal or concatenation of " +
                        "literals. Dynamic expressions and variable references are not " +
                        "supported. " +
                        "Found: \"${expr.text}\" of type ${expr.javaClass.simpleName}.",
                    context,
                )
            }
        }
    }
}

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
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockStringTemplateEntry
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtEscapeStringTemplateEntry
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtSimpleNameStringTemplateEntry
import org.jetbrains.kotlin.psi.KtStringTemplateExpression

class KotlinStaticStringResolver : StaticStringResolver {
    /**
     * Resolves the static string value of a Kotlin expression. Supports string literals, raw
     * strings (with implicit trimIndent()), and concatenations.
     */
    override fun resolveValue(expr: PsiElement, context: ParsingContext): String {
        return when (expr) {
            is KtStringTemplateExpression -> {
                val text = expr.text
                if (
                    expr.entries.any {
                        it is KtSimpleNameStringTemplateEntry || it is KtBlockStringTemplateEntry
                    }
                ) {
                    throw InvalidProtoLogCallException(
                        "ProtoLog message must be a fully static string literal. " +
                            "Dynamic expressions and variable references are not supported. " +
                            "Found: \"$text\" of type ${expr.javaClass.simpleName}.",
                        context,
                    )
                } else if (text.startsWith("\"\"\"") && text.endsWith("\"\"\"")) {
                    text.substring(3, text.length - 3).trimIndent()
                } else {
                    val sb = StringBuilder()
                    expr.entries.forEach { entry ->
                        when (entry) {
                            is KtEscapeStringTemplateEntry -> sb.append(entry.unescapedValue)
                            is KtLiteralStringTemplateEntry -> sb.append(entry.text)
                            else ->
                                throw InvalidProtoLogCallException(
                                    "Unexpected string template entry: ${entry.javaClass.simpleName}",
                                    context,
                                )
                        }
                    }
                    sb.toString()
                }
            }
            is KtBinaryExpression -> {
                if (expr.operationToken != KtTokens.PLUS) {
                    throw InvalidProtoLogCallException(
                        "Unsupported operator in string concatenation. Found: ${expr.operationReference.text}.",
                        context,
                    )
                }
                val left =
                    expr.left
                        ?: throw InvalidProtoLogCallException(
                            "Incomplete format string concatenation",
                            context,
                        )
                val right =
                    expr.right
                        ?: throw InvalidProtoLogCallException(
                            "Incomplete format string concatenation",
                            context,
                        )
                resolveValue(left, context) + resolveValue(right, context)
            }
            is KtConstantExpression -> {
                val text = expr.text
                if (text == "null") {
                    "null"
                } else if (text.startsWith("'") && text.endsWith("'") && text.length >= 2) {
                    val unescaped = text.substring(1, text.length - 1)
                    when (unescaped) {
                        "\\n" -> "\n"
                        "\\t" -> "\t"
                        "\\r" -> "\r"
                        "\\b" -> "\b"
                        "\\\\" -> "\\"
                        "\\'" -> "'"
                        "\\\"" -> "\""
                        else -> unescaped
                    }
                } else if (expr.parent is KtBinaryExpression) {
                    text
                } else {
                    throw InvalidProtoLogCallException(
                        "ProtoLog message must be a constant string literal. " +
                            "Failed to resolve value for literal: ${expr.text}",
                        context,
                    )
                }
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

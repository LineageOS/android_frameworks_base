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

import com.google.common.truth.Truth
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiRecursiveElementWalkingVisitor
import java.nio.file.Files
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtTreeVisitorVoid
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Test

class KotlinStaticStringResolverTest {

    companion object {
        private lateinit var uastEnv: com.android.tools.lint.UastEnvironment
        private lateinit var tempFile: java.io.File

        @BeforeClass
        @JvmStatic
        fun setUp() {
            tempFile = Files.createTempFile("Test", ".kt").toFile()
            uastEnv = PsiEnvironmentUtils.createEnvironment(listOf(tempFile), emptyList())
        }

        @AfterClass
        @JvmStatic
        fun tearDown() {
            tempFile.delete()
        }
    }

    private val resolver = KotlinStaticStringResolver()
    private val context = ParsingContext("TestFile.kt", 1)

    private fun dumpPsiTree(element: PsiElement, indent: String = ""): String {
        val sb = StringBuilder()
        sb.append(indent)
            .append(element.javaClass.simpleName)
            .append(": ")
            .append(element.text.take(20).replace("\n", "\\n"))
            .append("\n")
        for (child in element.children) {
            sb.append(dumpPsiTree(child, indent + "  "))
        }
        return sb.toString()
    }

    private fun getExpression(fileText: String): PsiElement {
        val virtualFile = java.io.File(tempFile.parent, "VirtualTest_" + System.nanoTime() + ".kt")
        val psiFile =
            PsiEnvironmentUtils.getPsiFile(uastEnv, virtualFile, fileText)
                ?: throw IllegalStateException("Failed to get PsiFile")
        psiFile.node // Force parsing

        val errors = ArrayList<PsiErrorElement>()
        psiFile.accept(
            object : PsiRecursiveElementWalkingVisitor() {
                override fun visitErrorElement(element: PsiErrorElement) {
                    super.visitErrorElement(element)
                    errors.add(element)
                }
            }
        )
        if (errors.isNotEmpty()) {
            throw IllegalStateException(
                "Parsing errors found: " + errors.map { it.errorDescription }
            )
        }

        val expr = findKotlinExpression(psiFile)
        if (expr == null) {
            throw IllegalStateException("Expression not found. Tree:\n" + dumpPsiTree(psiFile))
        }
        return expr
    }

    private fun findKotlinExpression(psiFile: PsiFile): PsiElement? {
        var result: PsiElement? = null
        psiFile.accept(
            object : KtTreeVisitorVoid() {
                override fun visitStringTemplateExpression(expression: KtStringTemplateExpression) {
                    if (result != null) return
                    result = expression
                    super.visitStringTemplateExpression(expression)
                }

                override fun visitBinaryExpression(expression: KtBinaryExpression) {
                    if (result != null) return
                    result = expression
                    super.visitBinaryExpression(expression)
                }

                override fun visitConstantExpression(expression: KtConstantExpression) {
                    if (result != null) return
                    result = expression
                    super.visitConstantExpression(expression)
                }
            }
        )
        return result
    }

    @Test
    fun resolveValue_literal() {
        val code =
            """
                package android.test
                val s = "Hello World"
            """
                .trimIndent()
        val expr = getExpression(code)
        Truth.assertThat(expr).isInstanceOf(KtStringTemplateExpression::class.java)
        val resolved = resolver.resolveValue(expr, context)
        Truth.assertThat(resolved).isEqualTo("Hello World")
    }

    @Test
    fun resolveValue_rawString() {
        val code =
            """
                package android.test
                val s = ""${'"'}Hello World""${'"'}
            """
                .trimIndent()
        val expr = getExpression(code)
        Truth.assertThat(expr).isInstanceOf(KtStringTemplateExpression::class.java)
        val resolved = resolver.resolveValue(expr, context)
        Truth.assertThat(resolved).isEqualTo("Hello World")
    }

    @Test
    fun resolveValue_rawStringMultiline() {
        val code =
            """
                package android.test
                val s = ""${'"'}
                    Hello
                    World
                ""${'"'}
            """
                .trimIndent()
        val expr = getExpression(code)
        Truth.assertThat(expr).isInstanceOf(KtStringTemplateExpression::class.java)
        val resolved = resolver.resolveValue(expr, context)
        Truth.assertThat(resolved).isEqualTo("Hello\nWorld")
    }

    @Test
    fun resolveValue_concatenation() {
        val code =
            """
                package android.test
                val s = "Hello " + "World"
            """
                .trimIndent()
        val expr = getExpression(code)
        Truth.assertThat(expr).isInstanceOf(KtBinaryExpression::class.java)
        val resolved = resolver.resolveValue(expr, context)
        Truth.assertThat(resolved).isEqualTo("Hello World")
    }

    @Test
    fun resolveValue_templateWithExpression_throws() {
        val code =
            """
                package android.test
                val s = "Hello ${'$'}{1 + 1}"
            """
                .trimIndent()
        val expr = getExpression(code)

        try {
            resolver.resolveValue(expr, context)
            Truth.assert_().withMessage("Expected InvalidProtoLogCallException").fail()
        } catch (e: InvalidProtoLogCallException) {
            Truth.assertThat(e.message)
                .contains("ProtoLog message must be a fully static string literal")
        }
    }

    @Test
    fun resolveValue_concatenation_withLiteral() {
        val code =
            """
                package android.test
                val s = "Hello " + 5
            """
                .trimIndent()
        val expr = getExpression(code)
        Truth.assertThat(expr).isInstanceOf(KtBinaryExpression::class.java)
        val resolved = resolver.resolveValue(expr, context)
        Truth.assertThat(resolved).isEqualTo("Hello 5")
    }

    @Test
    fun resolveValue_concatenation_unsupportedOperator_throws() {
        val code =
            """
                package android.test
                val s = 5 * 5
            """
                .trimIndent()
        val expr = getExpression(code)
        Truth.assertThat(expr).isInstanceOf(KtBinaryExpression::class.java)

        try {
            resolver.resolveValue(expr, context)
            Truth.assert_().withMessage("Expected InvalidProtoLogCallException").fail()
        } catch (e: InvalidProtoLogCallException) {
            Truth.assertThat(e.message).contains("Unsupported operator in string concatenation")
        }
    }

    @Test
    fun resolveValue_withEscapeSequences() {
        val code =
            """
                package android.test
                val s = "Hello\n\t\"World\""
            """
                .trimIndent()
        val expr = getExpression(code)
        Truth.assertThat(expr).isInstanceOf(KtStringTemplateExpression::class.java)
        val resolved = resolver.resolveValue(expr, context)
        Truth.assertThat(resolved).isEqualTo("Hello\n\t\"World\"")
    }

    @Test
    fun resolveValue_withUnicodeEscape() {
        val code =
            """
                package android.test
                val s = "Hello\u0020World"
            """
                .trimIndent()
        val expr = getExpression(code)
        Truth.assertThat(expr).isInstanceOf(KtStringTemplateExpression::class.java)
        val resolved = resolver.resolveValue(expr, context)
        Truth.assertThat(resolved).isEqualTo("Hello World")
    }

    @Test
    fun resolveValue_withBackspaceEscape() {
        val code =
            """
                package android.test
                val s = "Hello\bWorld"
            """
                .trimIndent()
        val expr = getExpression(code)
        Truth.assertThat(expr).isInstanceOf(KtStringTemplateExpression::class.java)
        val resolved = resolver.resolveValue(expr, context)
        Truth.assertThat(resolved).isEqualTo("Hello\bWorld")
    }

    @Test
    fun resolveValue_rawStringWithExpression_throws() {
        val code =
            """
                package android.test
                val s = ""${'"'}Hello ${'$'}{1 + 1}""${'"'}
            """
                .trimIndent()
        val expr = getExpression(code)
        Truth.assertThat(expr).isInstanceOf(KtStringTemplateExpression::class.java)

        try {
            resolver.resolveValue(expr, context)
            Truth.assert_().withMessage("Expected InvalidProtoLogCallException").fail()
        } catch (e: InvalidProtoLogCallException) {
            Truth.assertThat(e.message)
                .contains("ProtoLog message must be a fully static string literal")
        }
    }

    @Test
    fun resolveValue_charLiteral() {
        val code =
            """
                package android.test
                val s = 'A'
            """
                .trimIndent()
        val expr = getExpression(code)
        Truth.assertThat(expr).isInstanceOf(KtConstantExpression::class.java)
        val resolved = resolver.resolveValue(expr, context)
        Truth.assertThat(resolved).isEqualTo("A")
    }

    @Test
    fun resolveValue_charLiteralConcat() {
        val code =
            """
                package android.test
                val s = "Char: " + 'A'
            """
                .trimIndent()
        val expr = getExpression(code)
        Truth.assertThat(expr).isInstanceOf(KtBinaryExpression::class.java)
        val resolved = resolver.resolveValue(expr, context)
        Truth.assertThat(resolved).isEqualTo("Char: A")
    }
}

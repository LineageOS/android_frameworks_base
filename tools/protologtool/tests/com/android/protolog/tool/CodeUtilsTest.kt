/*
 * Copyright (C) 2019 The Android Open Source Project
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

import com.android.internal.protolog.common.LogLevel
import com.github.javaparser.StaticJavaParser
import com.github.javaparser.ast.expr.BinaryExpr
import com.github.javaparser.ast.expr.Expression
import com.github.javaparser.ast.expr.StringLiteralExpr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class CodeUtilsTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun setParserConfig() {
            StaticJavaParser.setConfiguration(ProtoLogTool.PARSER_CONFIG)
        }
    }

    @Test
    fun hash() {
        assertEquals(
            7894231456980679279,
            ProtoLogTool.LogCall("test", LogLevel.DEBUG, "test", "Test.java", 50).hash,
        )
    }

    @Test
    fun hash_changeLocation() {
        assertEquals(
            8000145378918740220,
            ProtoLogTool.LogCall("test2", LogLevel.DEBUG, "test", "Test.java", 10).hash,
        )
    }

    @Test
    fun hash_changeLevel() {
        assertEquals(
            18397027126359778,
            ProtoLogTool.LogCall("test", LogLevel.ERROR, "test", "Test.java", 50).hash,
        )
    }

    @Test
    fun hash_changeMessage() {
        assertEquals(
            2917596034965322370,
            ProtoLogTool.LogCall("test2", LogLevel.DEBUG, "test", "Test.java", 50).hash,
        )
    }

    @Test
    fun hash_changeGroup() {
        assertEquals(
            4537723554800218576,
            ProtoLogTool.LogCall("test2", LogLevel.DEBUG, "test2", "Test.java", 50).hash,
        )
    }

    @Test(expected = IllegalImportException::class)
    fun checkWildcardStaticImported_true() {
        val code =
            """package org.example.test;
            import static org.example.Test.*;
        """
        CodeUtils.checkWildcardStaticImported(StaticJavaParser.parse(code), "org.example.Test", "")
    }

    @Test
    fun checkWildcardStaticImported_notStatic() {
        val code =
            """package org.example.test;
            import org.example.Test.*;
        """
        CodeUtils.checkWildcardStaticImported(StaticJavaParser.parse(code), "org.example.Test", "")
    }

    @Test
    fun checkWildcardStaticImported_differentClass() {
        val code =
            """package org.example.test;
            import static org.example.Test2.*;
        """
        CodeUtils.checkWildcardStaticImported(StaticJavaParser.parse(code), "org.example.Test", "")
    }

    @Test
    fun checkWildcardStaticImported_notWildcard() {
        val code =
            """package org.example.test;
            import org.example.Test.test;
        """
        CodeUtils.checkWildcardStaticImported(StaticJavaParser.parse(code), "org.example.Test", "")
    }

    @Test
    fun isClassImportedOrSamePackage_imported() {
        val code =
            """package org.example.test;
            import org.example.Test;
        """
        assertTrue(
            CodeUtils.isClassImportedOrSamePackage(StaticJavaParser.parse(code), "org.example.Test")
        )
    }

    @Test
    fun isClassImportedOrSamePackage_samePackage() {
        val code =
            """package org.example.test;
        """
        assertTrue(
            CodeUtils.isClassImportedOrSamePackage(
                StaticJavaParser.parse(code),
                "org.example.test.Test",
            )
        )
    }

    @Test
    fun isClassImportedOrSamePackage_false() {
        val code =
            """package org.example.test;
            import org.example.Test;
        """
        assertFalse(
            CodeUtils.isClassImportedOrSamePackage(
                StaticJavaParser.parse(code),
                "org.example.Test2",
            )
        )
    }

    @Test
    fun staticallyImportedMethods_ab() {
        val code =
            """
            import static org.example.Test.a;
            import static org.example.Test.b;
        """
        val imported =
            CodeUtils.staticallyImportedMethods(StaticJavaParser.parse(code), "org.example.Test")
        assertTrue(imported.containsAll(listOf("a", "b")))
        assertEquals(2, imported.size)
    }

    @Test
    fun staticallyImportedMethods_differentClass() {
        val code =
            """
            import static org.example.Test.a;
            import static org.example.Test2.b;
        """
        val imported =
            CodeUtils.staticallyImportedMethods(StaticJavaParser.parse(code), "org.example.Test")
        assertTrue(imported.containsAll(listOf("a")))
        assertEquals(1, imported.size)
    }

    @Test
    fun staticallyImportedMethods_notStatic() {
        val code =
            """
            import static org.example.Test.a;
            import org.example.Test.b;
        """
        val imported =
            CodeUtils.staticallyImportedMethods(StaticJavaParser.parse(code), "org.example.Test")
        assertTrue(imported.containsAll(listOf("a")))
        assertEquals(1, imported.size)
    }

    @Test
    fun concatMultilineString_single() {
        val str = StringLiteralExpr("test")
        val out = CodeUtils.concatMultilineString(str, ParsingContext())
        assertEquals("test", out)
    }

    @Test
    fun concatMultilineString_double() {
        val str =
            """
            "test" + "abc"
        """
        val code = StaticJavaParser.parseExpression<BinaryExpr>(str)
        val out = CodeUtils.concatMultilineString(code, ParsingContext())
        assertEquals("testabc", out)
    }

    @Test
    fun concatMultilineString_multiple() {
        val str =
            """
            "test" + "abc" + "1234" + "test"
        """
        val code = StaticJavaParser.parseExpression<BinaryExpr>(str)
        val out = CodeUtils.concatMultilineString(code, ParsingContext())
        assertEquals("testabc1234test", out)
    }

    @Test
    fun concatMultilineString_singleTextBlock() {
        val expr =
            StaticJavaParser.parseExpression<Expression>(
                """
                    ${"\"\"\""}
                    Line 1
                    Line 2
                    ${"\"\"\""}
                """
                    .trimIndent()
            )
        val out = CodeUtils.concatMultilineString(expr, ParsingContext())
        assertEquals("Line 1\nLine 2\n", out)
    }

    @Test
    fun concatMultilineString_textBlockWithIndentation() {
        val expr =
            StaticJavaParser.parseExpression<Expression>(
                """
                    ${"\"\"\""}
                        Indented Line 1
                            Indented Line 2
                    ${"\"\"\""}
                """
                    .trimIndent()
            )
        val out = CodeUtils.concatMultilineString(expr, ParsingContext())
        assertEquals("    Indented Line 1\n        Indented Line 2\n", out)
    }

    @Test
    fun concatMultilineString_emptyTextBlock() {
        val expr =
            StaticJavaParser.parseExpression<Expression>(
                """
                ${"\"\"\""}${"\"\"\""}
                """
                    .trimIndent()
            )
        val out = CodeUtils.concatMultilineString(expr, ParsingContext())
        assertEquals("", out)
    }

    @Test
    fun concatMultilineString_textBlockWithOnlyNewlines() {
        val expr =
            StaticJavaParser.parseExpression<Expression>(
                """
                ${"\"\"\""}


                ${"\"\"\""}
                """
                    .trimIndent()
            )
        val out = CodeUtils.concatMultilineString(expr, ParsingContext())
        assertEquals("\n\n", out)
    }

    @Test
    fun concatMultilineString_textBlockAndStringLiteral() {
        val expr =
            StaticJavaParser.parseExpression<Expression>(
                """
                ${"\"\"\""}
                Line 1
                ${"\"\"\""} + " StringLiteral"
                """
                    .trimIndent()
            )
        val out = CodeUtils.concatMultilineString(expr, ParsingContext())
        assertEquals("Line 1\n StringLiteral", out)
    }

    @Test
    fun concatMultilineString_StringLiteralAndTextBlock() {
        val expr =
            StaticJavaParser.parseExpression<Expression>(
                """
                "StringLiteral " + ${"\"\"\""}
                Line 1
                ${"\"\"\""}
                """
                    .trimIndent()
            )
        val out = CodeUtils.concatMultilineString(expr, ParsingContext())
        assertEquals("StringLiteral Line 1\n", out)
    }

    @Test
    fun concatMultilineString_twoTextBlocks() {
        val expr =
            StaticJavaParser.parseExpression<Expression>(
                """
                    ${"\"\"\""}
                    Block 1 Line 1
                    ${"\"\"\""} + ${"\"\"\""}
                    Block 2 Line 1
                    ${"\"\"\""}
                """
                    .trimIndent()
            )
        val out = CodeUtils.concatMultilineString(expr, ParsingContext())
        assertEquals("Block 1 Line 1\nBlock 2 Line 1\n", out)
    }

    @Test
    fun concatMultilineString_textBlockWithEscapes() {
        // Note: JavaParser handles the escape sequences in text blocks.
        // \n is a newline, \\ is a backslash, \s is a space.
        val expr =
            StaticJavaParser.parseExpression<Expression>(
                """
                    ${"\"\"\""}
                    First Line\nSecond Line\\Escaped Backslash\sEndSpace
                    ${"\"\"\""}
                """
                    .trimIndent()
            )
        val out = CodeUtils.concatMultilineString(expr, ParsingContext())
        assertEquals("First Line\\nSecond Line\\\\Escaped Backslash\\sEndSpace\n", out)
    }

    @Test
    fun concatMultilineString_complexConcatenation() {
        val expr =
            StaticJavaParser.parseExpression<Expression>(
                """
                "Start " + ${"\"\"\""}
                Block 1
                ${"\"\"\""} + " Middle " + ${"\"\"\""}
                Block 2
                ${"\"\"\""} + " End"
                """
                    .trimIndent()
            )
        val out = CodeUtils.concatMultilineString(expr, ParsingContext())
        assertEquals("Start Block 1\n Middle Block 2\n End", out)
    }

    @Test(expected = InvalidProtoLogCallException::class)
    fun concatMultilineString_invalidExpression() {
        val expr = StaticJavaParser.parseExpression<Expression>("1 + 2")
        CodeUtils.concatMultilineString(expr, ParsingContext())
    }

    @Test(expected = InvalidProtoLogCallException::class)
    fun concatMultilineString_invalidBinaryOp() {
        val expr = StaticJavaParser.parseExpression<Expression>(""""a" - "b"""")
        CodeUtils.concatMultilineString(expr, ParsingContext())
    }

    @Test
    fun getSanitizedFileName() {
        assertEquals("Test", CodeUtils.getSanitizedFileName("/path/to/Test.java"))
        assertEquals("Test_file", CodeUtils.getSanitizedFileName("/path/to/Test file.java"))
        assertEquals("Test_file", CodeUtils.getSanitizedFileName("Test file.java"))
    }

    @Test
    fun resolveGroupName() {
        assertEquals("GROUP_NAME", CodeUtils.resolveGroupName("ProtoLogGroup.GROUP_NAME"))
        assertEquals("GROUP_NAME", CodeUtils.resolveGroupName("ProtoLogGroup . GROUP_NAME"))
        assertEquals("GROUP_NAME", CodeUtils.resolveGroupName("GROUP_NAME"))
    }
}

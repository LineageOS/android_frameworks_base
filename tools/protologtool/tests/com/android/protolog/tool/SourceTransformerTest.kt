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
import com.android.protolog.tool.CodeUtils.getSanitizedFileName
import com.google.common.truth.Truth
import java.nio.file.Files
import org.junit.Test

class SourceTransformerTest {
    private val groups = mapOf("TEST_GROUP" to LogGroup("TEST_GROUP", true, true, "WM_TEST", 1))
    private val transformer = SourceTransformer("android.test.ProtoLogImpl", ProtoLogTool.injector)

    @org.junit.Before
    fun setUp() {
        (ProtoLogTool.injector.processingErrors as? MutableList)?.clear()
        (ProtoLogTool.injector.processingWarnings as? MutableList)?.clear()
    }

    private fun assertTransformation(
        inputCode: String,
        expectedOutputCode: String,
        fileName: String,
        expectedLogCalls: List<ProtoLogTool.LogCall> = emptyList(),
        expectError: Boolean = false,
        expectedError: String? = null,
    ) {
        val processedInput = inputCode.replace(Regex("""\\\n\s*"""), "")
        val processedExpected = expectedOutputCode.replace(Regex("""\\\n\s*"""), "")

        val isKotlin = fileName.endsWith(".kt")
        val tempFile = Files.createTempFile("Test", if (isKotlin) ".kt" else ".java").toFile()
        val mockProtoLog = Files.createTempFile("ProtoLog", ".java").toFile()
        try {
            tempFile.writeText(processedInput)
            mockProtoLog.writeText(
                """
                package com.android.internal.protolog;

                public class ProtoLog {
                    public static void w(Object group, String message, Object... args) {}
                    public static void d(Object group, String message, Object... args) {}
                    public static void i(Object group, String message, Object... args) {}
                    public static void v(Object group, String message, Object... args) {}
                    public static void e(Object group, String message, Object... args) {}
                    public static void wtf(Object group, String message, Object... args) {}
                    public static void w(Throwable tr, Object group, String message, \
                    Object... args) {}
                    public static void d(Throwable tr, Object group, String message, \
                    Object... args) {}
                    public static void i(Throwable tr, Object group, String message, \
                    Object... args) {}
                    public static void v(Throwable tr, Object group, String message, \
                    Object... args) {}
                    public static void e(Throwable tr, Object group, String message, \
                    Object... args) {}
                    public static void wtf(Throwable tr, Object group, String message, \
                    Object... args) {}
                }
                """
                    .trimIndent()
            )
            val uastEnv =
                PsiEnvironmentUtils.createEnvironment(listOf(tempFile, mockProtoLog), emptyList())
            val psiFile = PsiEnvironmentUtils.getPsiFile(uastEnv, tempFile, tempFile.readText())

            val (out, logCalls) =
                transformer.processFile(psiFile!!, processedInput, "android/test/$fileName")

            Truth.assertThat(logCalls).hasSize(expectedLogCalls.size)
            expectedLogCalls.forEachIndexed { index, expected ->
                Truth.assertThat(logCalls[index].messageString).isEqualTo(expected.messageString)
                Truth.assertThat(logCalls[index].logLevel).isEqualTo(expected.logLevel)
                Truth.assertThat(logCalls[index].groupName).isEqualTo(expected.groupName)
            }
            val fileBasename = fileName.substringBeforeLast('.')
            val sanitizedName = fileBasename.replace(Regex("[^a-zA-Z0-9_]"), "_")
            val checkerName = "ProtoLogTypeChecker_$sanitizedName"

            val typeCheckerCode =
                """
                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toLong(n: Int): Long = n.toLong()
                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toLong(n: Long): Long = n
                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toLong(n: Short): Long = n.toLong()
                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toLong(n: Byte): Long = n.toLong()
                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toLong(n: Char): Long = n.toLong()

                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toLong(n: Int?): Long = n?.toLong() ?: 0L
                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toLong(n: Long?): Long = n ?: 0L
                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toLong(n: Short?): Long = n?.toLong() ?: 0L
                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toLong(n: Byte?): Long = n?.toLong() ?: 0L
                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toLong(n: Char?): Long = n?.toLong() ?: 0L

                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toDouble(n: Float): Double = n.toDouble()
                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toDouble(n: Double): Double = n

                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toDouble(n: Float?): Double = n?.toDouble() ?: 0.0
                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toDouble(n: Double?): Double = n ?: 0.0

                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toBoolean(n: Boolean): Boolean = n
                @Suppress("NOTHING_TO_INLINE", "UNUSED")
                private inline fun ${checkerName}_toBoolean(n: Boolean?): Boolean = n ?: false
            """
                    .trimIndent()

            val finalExpected =
                if (isKotlin && expectedLogCalls.isNotEmpty()) {
                    processedExpected.replace("ProtoLogTypeChecker.", checkerName + "_") +
                        "\n" +
                        typeCheckerCode
                } else {
                    processedExpected
                }
            Truth.assertThat(out).isEqualTo(finalExpected)
            if (expectedError != null) {
                Truth.assertThat(ProtoLogTool.injector.processingErrors).isNotEmpty()
                val error = ProtoLogTool.injector.processingErrors.first()
                Truth.assertThat(error.message).contains(expectedError)
            } else if (expectError) {
                Truth.assertThat(ProtoLogTool.injector.processingErrors).isNotEmpty()
            } else {
                Truth.assertThat(ProtoLogTool.injector.processingErrors).isEmpty()
            }
        } finally {
            tempFile.delete()
            mockProtoLog.delete()
        }
    }

    @Test
    fun getSanitizedName_basic() {
        Truth.assertThat(getSanitizedFileName("some/path/File.java")).isEqualTo("File")
        Truth.assertThat(getSanitizedFileName("some/path/File.kt")).isEqualTo("File")
    }

    @Test
    fun getSanitizedName_specialChars() {
        Truth.assertThat(getSanitizedFileName("some/path/File-Name.java")).isEqualTo("File_Name")
        Truth.assertThat(getSanitizedFileName("some/path/File Name.java")).isEqualTo("File_Name")
        Truth.assertThat(getSanitizedFileName("some/path/File.Name.java")).isEqualTo("File_Name")
    }

    @Test
    fun getSanitizedName_noPath() {
        Truth.assertThat(getSanitizedFileName("File.java")).isEqualTo("File")
    }

    @Test
    fun processFile_java_basic() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, "test %d %f", 100, 0.1);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; double protoLogParam1 = 0.1; android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, new Object[] { protoLogParam0, protoLogParam1 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_basic() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP, "test %d %f", 100, 0.1)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(100); val protoLogParam1: Double = ProtoLogTypeChecker.toDouble(0.1); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, protoLogParam0, protoLogParam1) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_noArgs() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, "test");
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test", LogLevel.WARN, "TEST_GROUP", "android/test/Test.java", 6)
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 0L, (Object[]) null); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_noArgs() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP, "test")
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test", LogLevel.WARN, "TEST_GROUP", "android/test/Test.kt", 6)
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { \
                        android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 0L) \
                    }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall("test", LogLevel.WARN, "TEST_GROUP", "android/test/Test.kt", 6)
            ),
        )
    }

    @Test
    fun processFile_preserveMultiline() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP,
                        "test %d %f",
                        100,
                        0.1);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; double protoLogParam1 = 0.1; android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, new Object[] { protoLogParam0, protoLogParam1 }); }



                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_stringConcat() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, "test " + "%d", 100);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 1L, new Object[] { protoLogParam0 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_stringConcat_polyadic() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, "test " + "%d" + " polyadic", 100);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d polyadic",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 1L, new Object[] { protoLogParam0 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d polyadic",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_stringConcat_multiline() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, "test %d " +
                        "multiline", 100);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d multiline",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 1L, new Object[] { protoLogParam0 }); }

                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d multiline",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_stringConcat_with_integer() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, "test " + 100);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test 100",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 0L, (Object[]) null); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test 100",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_stringConcat_nonStatic_fails() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    String message = "dynamic";
                    ProtoLog.w(TEST_GROUP, "test " + message, 100);
                }
            }
            """
                .trimIndent()

        assertTransformation(code, code, "Test.java", listOf(), expectError = true)
    }

    @Test
    fun processFile_java_argLengthMismatch_fails() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, "test %d", 100, 200);
                }
            }
            """
                .trimIndent()

        assertTransformation(code, code, "Test.java", listOf(), expectError = true)
    }

    @Test
    fun processFile_kotlin_argLengthMismatch_fails() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP, "test %d", 100, 200)
                }
            }
            """
                .trimIndent()

        assertTransformation(code, code, "Test.kt", listOf(), expectError = true)
    }

    @Test
    fun processFile_kotlin_skipComment_above() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    // protolog:skip-transform
                    ProtoLog.w(TEST_GROUP, "test %d", 100)
                }
            }
            """
                .trimIndent()

        assertTransformation(code, code, "Test.kt", listOf())
    }

    @Test
    fun processFile_kotlin_skipComment_sameLine() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP, "test again %d", 200) // protolog:skip-transform
                }
            }
            """
                .trimIndent()

        assertTransformation(code, code, "Test.kt", listOf())
    }

    @Test
    fun processFile_java_skipComment_above() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    // protolog:skip-transform
                    ProtoLog.w(TEST_GROUP, "test %d", 100);
                }
            }
            """
                .trimIndent()

        assertTransformation(code, code, "Test.java", listOf())
    }

    @Test
    fun processFile_java_skipComment_sameLine() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, "test again %d", 200); // protolog:skip-transform
                }
            }
            """
                .trimIndent()

        assertTransformation(code, code, "Test.java", listOf())
    }

    @Test
    fun processFile_kotlin_preserveMultiline() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP,
                        "test %d %f",
                        100,
                        0.1)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(100); val protoLogParam1: Double = ProtoLogTypeChecker.toDouble(0.1); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, protoLogParam0, protoLogParam1) }



                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_stringConcat() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP, "test " + "%d", 100)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test %d", LogLevel.WARN, "TEST_GROUP", "android/test/Test.kt", 6)
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(100); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 1L, protoLogParam0) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_stringConcat_polyadic() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP, "test " + "%d" + " polyadic", 100)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d polyadic",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(100); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 1L, protoLogParam0) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d polyadic",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_stringConcat_rawString() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP, ""${'"'}
                        test %d
                        raw
                    ""${'"'}, 100)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d\nraw",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(100); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 1L, protoLogParam0) }



                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d\nraw",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_stringConcat_templateWithVar_fails() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    val message = "dynamic"
                    ProtoLog.w(TEST_GROUP, "test ${'$'}message", 100)
                }
            }
            """
                .trimIndent()

        assertTransformation(code, code, "Test.kt", listOf(), expectError = true)
    }

    @Test
    fun processFile_kotlin_literalDollarSign() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP, "Cost: ${'$'}100")
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "Cost: $100",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 0L) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "Cost: $100",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_stringTemplate_block_fails() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    val message = "dynamic"
                    ProtoLog.w(TEST_GROUP, "test ${'$'}{message.length}", 100)
                }
            }
            """
                .trimIndent()

        assertTransformation(code, code, "Test.kt", listOf(), expectError = true)
    }

    @Test
    fun processFile_java_logLevelDebug() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.d(TEST_GROUP, "test %d", 100);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.DEBUG.ordinal()]) { long protoLogParam0 = 100; android.test.ProtoLogImpl.d(TEST_GROUP, ${hash}L, 1L, new Object[] { protoLogParam0 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_unknownGroup() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(UNKNOWN_GROUP, "test %d", 100);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.WARN,
                    "UNKNOWN_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.UNKNOWN_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; android.test.ProtoLogImpl.w(UNKNOWN_GROUP, ${hash}L, 1L, new Object[] { protoLogParam0 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.WARN,
                    "UNKNOWN_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_emptyFormatString() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, "");
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("", LogLevel.WARN, "TEST_GROUP", "android/test/Test.java", 6).hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 0L, (Object[]) null); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall("", LogLevel.WARN, "TEST_GROUP", "android/test/Test.java", 6)
            ),
        )
    }

    @Test
    fun processFile_java_argsNoSpecifiers_fails() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, "test", 100);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test", LogLevel.WARN, "TEST_GROUP", "android/test/Test.java", 6)
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 0L, new Object[] { 100 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(code, code, "Test.java", listOf(), expectError = true)
    }

    @Test
    fun processFile_java_multicalls() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, "test %d %f", 100, 0.1); /* ProtoLog.w(TEST_GROUP, "test %d %f", 100, 0.1); */ ProtoLog.w(TEST_GROUP, "test %d %f", 100, 0.1);
                    ProtoLog.w(TEST_GROUP, "test %d %f", 100, 0.1);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash
        val hash2 =
            ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    7,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; double protoLogParam1 = 0.1; android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, new Object[] { protoLogParam0, protoLogParam1 }); } if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; double protoLogParam1 = 0.1; android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, new Object[] { protoLogParam0, protoLogParam1 }); }
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; double protoLogParam1 = 0.1; android.test.ProtoLogImpl.w(TEST_GROUP, ${hash2}L, 9L, new Object[] { protoLogParam0, protoLogParam1 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                ),
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                ),
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    7,
                ),
            ),
        )
    }

    @Test
    fun processFile_kotlin_multicalls() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP, "test %d %f", 100, 0.1); /* ProtoLog.w(TEST_GROUP, "test %d %f", 100, 0.1); */ ProtoLog.w(TEST_GROUP, "test %d %f", 100, 0.1)
                    ProtoLog.w(TEST_GROUP, "test %d %f", 100, 0.1)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
                .hash
        val hash2 =
            ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    7,
                )
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(100); val protoLogParam1: Double = ProtoLogTypeChecker.toDouble(0.1); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, protoLogParam0, protoLogParam1) }; /* ProtoLog.w(TEST_GROUP, "test %d %f", 100, 0.1); */ if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(100); val protoLogParam1: Double = ProtoLogTypeChecker.toDouble(0.1); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, protoLogParam0, protoLogParam1) }
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(100); val protoLogParam1: Double = ProtoLogTypeChecker.toDouble(0.1); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash2}L, 9L, protoLogParam0, protoLogParam1) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                ),
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                ),
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    7,
                ),
            ),
        )
    }

    @Test
    fun processFile_java_moreThan16Params() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, "test %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d", 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash
        val mask = 0b0101010101010101010101010101010101010101L

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 1; long protoLogParam1 = 2; long protoLogParam2 = 3; long protoLogParam3 = 4; long protoLogParam4 = 5; long protoLogParam5 = 6; long protoLogParam6 = 7; long protoLogParam7 = 8; long protoLogParam8 = 9; long protoLogParam9 = 10; long protoLogParam10 = 11; long protoLogParam11 = 12; long protoLogParam12 = 13; long protoLogParam13 = 14; long protoLogParam14 = 15; long protoLogParam15 = 16; long protoLogParam16 = 17; long protoLogParam17 = 18; long protoLogParam18 = 19; long protoLogParam19 = 20; android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, ${mask}L, new Object[] { protoLogParam0, protoLogParam1, protoLogParam2, protoLogParam3, protoLogParam4, protoLogParam5, protoLogParam6, protoLogParam7, protoLogParam8, protoLogParam9, protoLogParam10, protoLogParam11, protoLogParam12, protoLogParam13, protoLogParam14, protoLogParam15, protoLogParam16, protoLogParam17, protoLogParam18, protoLogParam19 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_moreThan16Params() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP, "test %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d", 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
                .hash
        val mask = 0b0101010101010101010101010101010101010101L

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(1); val protoLogParam1: Long = ProtoLogTypeChecker.toLong(2); val protoLogParam2: Long = ProtoLogTypeChecker.toLong(3); val protoLogParam3: Long = ProtoLogTypeChecker.toLong(4); val protoLogParam4: Long = ProtoLogTypeChecker.toLong(5); val protoLogParam5: Long = ProtoLogTypeChecker.toLong(6); val protoLogParam6: Long = ProtoLogTypeChecker.toLong(7); val protoLogParam7: Long = ProtoLogTypeChecker.toLong(8); val protoLogParam8: Long = ProtoLogTypeChecker.toLong(9); val protoLogParam9: Long = ProtoLogTypeChecker.toLong(10); val protoLogParam10: Long = ProtoLogTypeChecker.toLong(11); val protoLogParam11: Long = ProtoLogTypeChecker.toLong(12); val protoLogParam12: Long = ProtoLogTypeChecker.toLong(13); val protoLogParam13: Long = ProtoLogTypeChecker.toLong(14); val protoLogParam14: Long = ProtoLogTypeChecker.toLong(15); val protoLogParam15: Long = ProtoLogTypeChecker.toLong(16); val protoLogParam16: Long = ProtoLogTypeChecker.toLong(17); val protoLogParam17: Long = ProtoLogTypeChecker.toLong(18); val protoLogParam18: Long = ProtoLogTypeChecker.toLong(19); val protoLogParam19: Long = ProtoLogTypeChecker.toLong(20); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, ${mask}L, protoLogParam0, protoLogParam1, protoLogParam2, protoLogParam3, protoLogParam4, protoLogParam5, protoLogParam6, protoLogParam7, protoLogParam8, protoLogParam9, protoLogParam10, protoLogParam11, protoLogParam12, protoLogParam13, protoLogParam14, protoLogParam15, protoLogParam16, protoLogParam17, protoLogParam18, protoLogParam19) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d %d",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_nonLiteralParams() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test(int param0, double param1, String param2, Object param3, boolean param4) {
                    ProtoLog.d(TEST_GROUP, "test %d %f %s %s %b", param0, param1, param2, param3, param4);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f %s %s %b",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test(int param0, double param1, String param2, Object param3, boolean param4) {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.DEBUG.ordinal()]) { long protoLogParam0 = param0; double protoLogParam1 = param1; String protoLogParam2 = String.valueOf(param2); String protoLogParam3 = String.valueOf(param3); boolean protoLogParam4 = param4; android.test.ProtoLogImpl.d(TEST_GROUP, ${hash}L, 777L, new Object[] { protoLogParam0, protoLogParam1, protoLogParam2, protoLogParam3, protoLogParam4 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f %s %s %b",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_nonLiteralParams() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test(param0: Int, param1: Double, param2: String, param3: Any, param4: Boolean) {
                    ProtoLog.d(TEST_GROUP, "test %d %f %s %s %b", param0, param1, param2, param3, param4)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f %s %s %b",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test(param0: Int, param1: Double, param2: String, param3: Any, param4: Boolean) {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.DEBUG.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(param0); val protoLogParam1: Double = ProtoLogTypeChecker.toDouble(param1); val protoLogParam2: String = java.lang.String.valueOf(param2); val protoLogParam3: String = java.lang.String.valueOf(param3); val protoLogParam4: Boolean = ProtoLogTypeChecker.toBoolean(param4); android.test.ProtoLogImpl.d(TEST_GROUP, ${hash}L, 777L, protoLogParam0, protoLogParam1, protoLogParam2, protoLogParam3, protoLogParam4) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f %s %s %b",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_textBlocks() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w(TEST_GROUP, ${'\"'}${'\"'}${'\"'}
            test %d %f
            abc %s
            test${'\"'}${'\"'}${'\"'}, 100, 0.1, "test");
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f\nabc %s\ntest",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """package android.test;
import com.android.internal.protolog.ProtoLog;

class Test {
    void test() {
        if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; double protoLogParam1 = 0.1; String protoLogParam2 = String.valueOf("test"); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, new Object[] { protoLogParam0, protoLogParam1, protoLogParam2 }); }



    }
}
"""
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f\nabc %s\ntest",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_rawStrings() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP, ${'\"'}${'\"'}${'\"'}test %d %f
            abc %s
            test${'\"'}${'\"'}${'\"'}, 100, 0.1, "test")
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f\nabc %s\ntest",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
                .hash

        val expected =
            """package android.test
import com.android.internal.protolog.ProtoLog

class Test {
    fun test() {
        if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(100); val protoLogParam1: Double = ProtoLogTypeChecker.toDouble(0.1); val protoLogParam2: String = java.lang.String.valueOf("test"); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, protoLogParam0, protoLogParam1, protoLogParam2) }


    }
}
"""
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f\nabc %s\ntest",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_staticImport() {
        val code =
            """
            package android.test;
            import static com.android.internal.protolog.ProtoLog.w;

            class Test {
                void test() {
                    w(TEST_GROUP, "test %d %f", 100, 0.1);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import static com.android.internal.protolog.ProtoLog.w;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; double protoLogParam1 = 0.1; android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, new Object[] { protoLogParam0, protoLogParam1 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_staticImport() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog.Companion.w

            class Test {
                fun test() {
                    w(TEST_GROUP, "test %d %f", 100, 0.1)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog.Companion.w

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(100); val protoLogParam1: Double = ProtoLogTypeChecker.toDouble(0.1); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, protoLogParam0, protoLogParam1) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_falsePositive_logMessageContainsProtoLog() {
        val code =
            """
            package android.test;
            import android.util.Log;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    Log.i("TAG", "Initializing ProtoLog.");
                }
            }
            """
                .trimIndent()

        val expected = code

        assertTransformation(code, expected, "Test.java", emptyList())
    }

    @Test
    fun processFile_java_staticImport_withWhitespace() {
        val code =
            """
            package android.test;
            import static com.android.internal.protolog.ProtoLog.w;

            class Test {
                void test() {
                    w  (TEST_GROUP, "test %d %f", 100, 0.1);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import static com.android.internal.protolog.ProtoLog.w;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; double protoLogParam1 = 0.1; android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 9L, new Object[] { protoLogParam0, protoLogParam1 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d %f",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_errorOnMalformedCall_fails() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w(TEST_GROUP)
                }
            }
            """
                .trimIndent()

        val tempFile = java.nio.file.Files.createTempFile("Test", ".kt").toFile()
        try {
            tempFile.writeText(code)
            val uastEnv = PsiEnvironmentUtils.createEnvironment(listOf(tempFile), emptyList())
            val psiFile = PsiEnvironmentUtils.getPsiFile(uastEnv, tempFile, tempFile.readText())

            transformer.processFile(psiFile!!, code, "android/test/Test.kt")
            Truth.assertThat(ProtoLogTool.injector.processingErrors).isNotEmpty()
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun processFile_kotlin_commentBetweenMethodAndParenthesis() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    ProtoLog.w /* comment */ (TEST_GROUP, "test %d", 100)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test %d", LogLevel.WARN, "TEST_GROUP", "android/test/Test.kt", 6)
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker.toLong(100); android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 1L, protoLogParam0) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_commentBetweenMethodAndParenthesis() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    ProtoLog.w /* comment */ (TEST_GROUP, "test %d", 100);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) { long protoLogParam0 = 100; android.test.ProtoLogImpl.w(TEST_GROUP, ${hash}L, 1L, new Object[] { protoLogParam0 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_booleanTypeChecking() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test(b: Boolean) {
                    ProtoLog.d(TEST_GROUP, "test %b", b)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test %b", LogLevel.DEBUG, "TEST_GROUP", "android/test/Test.kt", 6)
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test(b: Boolean) {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.DEBUG.ordinal]) { val protoLogParam0: Boolean = ProtoLogTypeChecker_Test_toBoolean(b); android.test.ProtoLogImpl.d(TEST_GROUP, ${hash}L, 3L, protoLogParam0) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %b",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_fullyQualifiedCall() {
        val code =
            """
            package android.test;

            class Test {
                void test() {
                    com.android.internal.protolog.ProtoLog.d(TEST_GROUP, "test %d", 100);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    5,
                )
                .hash

        val expected =
            """
            package android.test;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.DEBUG.ordinal()]) { long protoLogParam0 = 100; android.test.ProtoLogImpl.d(TEST_GROUP, ${hash}L, 1L, new Object[] { protoLogParam0 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    5,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_fullyQualifiedCall() {
        val code =
            """
            package android.test

            class Test {
                fun test() {
                    com.android.internal.protolog.ProtoLog.d(TEST_GROUP, "test %d", 100)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test %d", LogLevel.DEBUG, "TEST_GROUP", "android/test/Test.kt", 5)
                .hash

        val expected =
            """
            package android.test

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.DEBUG.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker_Test_toLong(100); android.test.ProtoLogImpl.d(TEST_GROUP, ${hash}L, 1L, protoLogParam0) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    5,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_importAlias() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog as PL

            class Test {
                fun test() {
                    PL.d(TEST_GROUP, "test %d", 100)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test %d", LogLevel.DEBUG, "TEST_GROUP", "android/test/Test.kt", 6)
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog as PL

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.DEBUG.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker_Test_toLong(100); android.test.ProtoLogImpl.d(TEST_GROUP, ${hash}L, 1L, protoLogParam0) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_wildcardImport() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog.*

            class Test {
                fun test() {
                    d(TEST_GROUP, "test %d", 100)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test %d", LogLevel.DEBUG, "TEST_GROUP", "android/test/Test.kt", 6)
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog.*

            class Test {
                fun test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.DEBUG.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker_Test_toLong(100); android.test.ProtoLogImpl.d(TEST_GROUP, ${hash}L, 1L, protoLogParam0) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_java_wildcardImport() {
        val code =
            """
            package android.test;
            import static com.android.internal.protolog.ProtoLog.*;

            class Test {
                void test() {
                    d(TEST_GROUP, "test %d", 100);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
                .hash

        val expected =
            """
            package android.test;
            import static com.android.internal.protolog.ProtoLog.*;

            class Test {
                void test() {
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.DEBUG.ordinal()]) { long protoLogParam0 = 100; android.test.ProtoLogImpl.d(TEST_GROUP, ${hash}L, 1L, new Object[] { protoLogParam0 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    6,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_callInsideLambda() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    listOf(1).forEach {
                        ProtoLog.d(TEST_GROUP, "test %d", it)
                    }
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test %d", LogLevel.DEBUG, "TEST_GROUP", "android/test/Test.kt", 7)
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    listOf(1).forEach {
                        if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[com.android.internal.protolog.common.LogLevel.DEBUG.ordinal]) { val protoLogParam0: Long = ProtoLogTypeChecker_Test_toLong(it); android.test.ProtoLogImpl.d(TEST_GROUP, ${hash}L, 1L, protoLogParam0) }
                    }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d",
                    LogLevel.DEBUG,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    7,
                )
            ),
        )
    }

    @Test
    fun processFile_java_singleExpressionLambda_fails() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    Runnable r = () -> ProtoLog.d(TEST_GROUP, "test");
                }
            }
            """
                .trimIndent()

        assertTransformation(
            code,
            code,
            "Test.java",
            listOf(),
            expectedError = "ProtoLog calls inside single-expression lambdas are not supported",
        )
    }

    @Test
    fun processFile_java_withThrowable() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    Throwable dummyThrowable = new RuntimeException("Error");
                    ProtoLog.w(dummyThrowable, TEST_GROUP, "test %s", "arg1");
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %s",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    7,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    Throwable dummyThrowable = new RuntimeException("Error");
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[\
                    com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) \
                    { String protoLogParam0 = String.valueOf("arg1"); \
                    android.test.ProtoLogImpl.w(dummyThrowable, TEST_GROUP, \
                    ${hash}L, 0L, new Object[] { protoLogParam0 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %s",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    7,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_withThrowable() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    val dummyThrowable = IllegalArgumentException("Error")
                    ProtoLog.w(dummyThrowable, TEST_GROUP, "test %s", "arg1")
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test %s", LogLevel.WARN, "TEST_GROUP", "android/test/Test.kt", 7)
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    val dummyThrowable = IllegalArgumentException("Error")
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[\
                    com.android.internal.protolog.common.LogLevel.WARN.ordinal]) { \
                    val protoLogParam0: String = java.lang.String.valueOf("arg1"); \
                    android.test.ProtoLogImpl.w(dummyThrowable, TEST_GROUP, ${hash}L, \
                    0L, protoLogParam0) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %s",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    7,
                )
            ),
        )
    }

    @Test
    fun processFile_java_withThrowable_noArgs() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    Throwable dummyThrowable = new RuntimeException("Error");
                    ProtoLog.w(dummyThrowable, TEST_GROUP, "test");
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test", LogLevel.WARN, "TEST_GROUP", "android/test/Test.java", 7)
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    Throwable dummyThrowable = new RuntimeException("Error");
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[\
                    com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) \
                    { android.test.ProtoLogImpl.w(dummyThrowable, TEST_GROUP, ${hash}L, \
                    0L, (Object[]) null); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    7,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_withThrowable_noArgs() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    val dummyThrowable = IllegalArgumentException("Error")
                    ProtoLog.w(dummyThrowable, TEST_GROUP, "test")
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall("test", LogLevel.WARN, "TEST_GROUP", "android/test/Test.kt", 7)
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    val dummyThrowable = IllegalArgumentException("Error")
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[\
                    com.android.internal.protolog.common.LogLevel.WARN.ordinal]) \
                    { android.test.ProtoLogImpl.w(dummyThrowable, TEST_GROUP, ${hash}L, 0L) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall("test", LogLevel.WARN, "TEST_GROUP", "android/test/Test.kt", 7)
            ),
        )
    }

    @Test
    fun processFile_java_withThrowable_polyadic() {
        val code =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    Throwable dummyThrowable = new RuntimeException("Error");
                    ProtoLog.w(dummyThrowable, TEST_GROUP, "test " + "%d" + " polyadic", 100);
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d polyadic",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    7,
                )
                .hash

        val expected =
            """
            package android.test;
            import com.android.internal.protolog.ProtoLog;

            class Test {
                void test() {
                    Throwable dummyThrowable = new RuntimeException("Error");
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[\
                    com.android.internal.protolog.common.LogLevel.WARN.ordinal()]) \
                    { long protoLogParam0 = 100; android.test.ProtoLogImpl.w(dummyThrowable, \
                    TEST_GROUP, ${hash}L, 1L, new Object[] { protoLogParam0 }); }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.java",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d polyadic",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.java",
                    7,
                )
            ),
        )
    }

    @Test
    fun processFile_kotlin_withThrowable_polyadic() {
        val code =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    val dummyThrowable = IllegalArgumentException("Error")
                    ProtoLog.w(dummyThrowable, TEST_GROUP, "test " + "%d" + " polyadic", 100)
                }
            }
            """
                .trimIndent()

        val hash =
            ProtoLogTool.LogCall(
                    "test %d polyadic",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    7,
                )
                .hash

        val expected =
            """
            package android.test
            import com.android.internal.protolog.ProtoLog

            class Test {
                fun test() {
                    val dummyThrowable = IllegalArgumentException("Error")
                    if (android.test.ProtoLogImpl.Cache.TEST_GROUP_enabled[\
                    com.android.internal.protolog.common.LogLevel.WARN.ordinal]) \
                    { val protoLogParam0: Long = ProtoLogTypeChecker_Test_toLong(100); \
                    android.test.ProtoLogImpl.w(dummyThrowable, TEST_GROUP, ${hash}L, 1L, \
                    protoLogParam0) }
                }
            }
        """
                .trimIndent()

        assertTransformation(
            code,
            expected,
            "Test.kt",
            listOf(
                ProtoLogTool.LogCall(
                    "test %d polyadic",
                    LogLevel.WARN,
                    "TEST_GROUP",
                    "android/test/Test.kt",
                    7,
                )
            ),
        )
    }
}

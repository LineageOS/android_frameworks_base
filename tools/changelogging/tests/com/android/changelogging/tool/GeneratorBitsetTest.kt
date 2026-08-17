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

package com.android.changelogging.tool

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GeneratorBitsetTest {
    @Test
    fun bitset32BitsOrLess() {
        val type =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mField0",
                            "int",
                            false,
                            proto = listOf("com.protos.FIELD_0"),
                        ),
                        RawType.Field("mField1", "int", false, proto = listOf("com.protos.FIELD_1")),
                    ),
            )
        val bitset = createBitset(type)

        val expectedSetDirty =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            """
                .trimIndent()

        assertThat(normalizeWhitespace(bitset.generateSetDirtyMethod()))
            .isEqualTo(normalizeWhitespace(expectedSetDirty))

        assertThat(bitset.generateBitsetDeclaration())
            .isEqualTo(
                "@android.tracing.changelogging.Generated private int ${'$'}ChangeLog_bitset = 0x3;"
            )
    }

    @Test
    fun bitsetMoreThan32Bits() {
        val fields =
            (0..32).map {
                RawType.Field("mField$it", "int", false, proto = listOf("com.protos.FIELD_$it"))
            }
        val type = RawType(classFqn = "com.example.MyClass", fields = fields)
        val bitset = createBitset(type)

        val expectedSetDirty =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1L << fieldId;
            }
            """
                .trimIndent()

        assertThat(normalizeWhitespace(bitset.generateSetDirtyMethod()))
            .isEqualTo(normalizeWhitespace(expectedSetDirty))

        assertThat(bitset.generateBitsetDeclaration())
            .isEqualTo(
                "@android.tracing.changelogging.Generated private long ${'$'}ChangeLog_bitset = 0x1ffffffffL;"
            )
    }

    @Test(expected = IllegalStateException::class)
    fun bitsetMoreThan64BitsThrows() {
        val fields =
            (0..64).map {
                RawType.Field("mField$it", "int", false, proto = listOf("com.protos.FIELD_$it"))
            }
        val type = RawType(classFqn = "com.example.MyClass", fields = fields)
        createBitset(type)
    }

    private fun createBitset(rawType: RawType): GeneratorBitset {
        val graph = TrackedGraph(listOf(rawType), emptyList())
        PolymorphismAnalyzer().analyze(graph)
        ImmutabilityAnalyzer().analyze(graph)
        DirtyBitAssigner().assign(graph)
        val type = requireNotNull(graph.getType(rawType.classFqn))
        return requireNotNull(GeneratorBitset.create(type))
    }

    private fun normalizeWhitespace(text: String): String {
        return text.replace(Regex("\\s+"), " ").trim()
    }
}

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

class DeclarationsInjectorTest : TestBase() {
    @Test
    fun injectInterfaceMethods() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyInterface",
                    entryPointProto = listOf("com.protos.MyInterface.ENTRY_POINT"),
                    isPolymorphic = true,
                )
            )

        val originalCode =
            """
            package com.example;

            interface MyInterface {
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            default void changeLoggingLogChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {}
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            default void changeLoggingLogAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {}
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            default boolean changeLoggingIsDirty() { return false; }
            """
                .trimIndent()

        checkGeneratedCode(originalCode, types, expectedGeneratedCode)
    }

    @Test
    fun injectClassMethods() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields =
                        listOf(
                            RawType.Field(
                                "mField0",
                                "int",
                                false,
                                proto = listOf("com.protos.MyClass.FIELD_0"),
                            ),
                            RawType.Field(
                                "mField1",
                                "String",
                                false,
                                proto = listOf("com.protos.MyClass.FIELD_1"),
                            ),
                        ),
                )
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                int mField0;
                String mField1;
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.writeField(com.protos.MyClass.FIELD_0, mField0);
                ${'$'}ChangeLog_writer.writeField(com.protos.MyClass.FIELD_1, mField1);
                ${'$'}ChangeLog_bitset = 0;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mField0_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mField0_isDirty) {
                    ${'$'}ChangeLog_writer.writeField(com.protos.MyClass.FIELD_0, mField0);
                }
                boolean mField1_isDirty = ((${'$'}ChangeLog_bitset & (1 << 1)) != 0);
                if (mField1_isDirty) {
                    ${'$'}ChangeLog_writer.writeField(com.protos.MyClass.FIELD_1, mField1);
                }
                ${'$'}ChangeLog_bitset = 0;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_isDirty() {
                if (${'$'}ChangeLog_bitset != 0) {
                    return true;
                }
                return false;
            }

            @android.tracing.changelogging.Generated
            private int ${'$'}ChangeLog_bitset = 0x3;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, types, expectedGeneratedCode)
    }

    @Test
    fun injectPolymorphicEntryPointMethods() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    entryPointProto = listOf("com.protos.MyClass.ENTRY_POINT"),
                    isPolymorphic = true,
                    fields =
                        listOf(
                            RawType.Field(
                                "mField0",
                                "int",
                                false,
                                proto = listOf("com.protos.MyClass.FIELD_0"),
                            )
                        ),
                )
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                int mField0;
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.writeField(com.protos.MyClass.FIELD_0, mField0);
                ${'$'}ChangeLog_bitset = 0;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mField0_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mField0_isDirty) {
                    ${'$'}ChangeLog_writer.writeField(com.protos.MyClass.FIELD_0, mField0);
                }
                ${'$'}ChangeLog_bitset = 0;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_isDirty() {
                if (${'$'}ChangeLog_bitset != 0) {
                    return true;
                }
                return false;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public void changeLoggingLogAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startMessage(com.protos.MyClass.ENTRY_POINT);
                ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endMessage();
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public void changeLoggingLogChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startMessage(com.protos.MyClass.ENTRY_POINT);
                ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endMessage();
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public boolean changeLoggingIsDirty() {
                return ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_isDirty();
            }

            @android.tracing.changelogging.Generated
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, types, expectedGeneratedCode)
    }

    @Test
    fun injectEmptyStubMethodsForImmutableType() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ImmutableClass",
                    fields =
                        listOf(
                            RawType.Field(
                                "mField0",
                                "int",
                                false,
                                proto = listOf("com.protos.ImmutableClass.FIELD_0"),
                                isFinal = true,
                            )
                        ),
                )
            )

        val originalCode =
            """
            package com.example;

            class ImmutableClass {
                final int mField0;
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ImmutableClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.writeField(com.protos.ImmutableClass.FIELD_0, mField0);
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ImmutableClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}ImmutableClass_isDirty() {
                return false;
            }
            """
                .trimIndent()

        checkGeneratedCode(originalCode, types, expectedGeneratedCode)
    }

    @Test
    fun fileWithMultipleClasses() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.Class1",
                    fields =
                        listOf(
                            RawType.Field(
                                "mField1",
                                "int",
                                false,
                                proto = listOf("com.protos.Class1.FIELD_1"),
                            )
                        ),
                ),
                RawType(
                    classFqn = "com.example.Class2",
                    fields =
                        listOf(
                            RawType.Field(
                                "mField2",
                                "int",
                                false,
                                proto = listOf("com.protos.Class2.FIELD_2"),
                            )
                        ),
                ),
            )

        val originalCode =
            """
            package com.example;

            class Class1 {
                int mField1;
            }

            class Class2 {
                int mField2;
            }
            """
                .trimIndent()

        val expectedGeneratedCodeClass1 =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}Class1_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}Class1_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.writeField(com.protos.Class1.FIELD_1, mField1);
                ${'$'}ChangeLog_bitset = 0;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}Class1_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mField1_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mField1_isDirty) {
                    ${'$'}ChangeLog_writer.writeField(com.protos.Class1.FIELD_1, mField1);
                }
                ${'$'}ChangeLog_bitset = 0;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}Class1_isDirty() {
                if (${'$'}ChangeLog_bitset != 0) {
                    return true;
                }
                return false;
            }

            @android.tracing.changelogging.Generated
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        val expectedGeneratedCodeClass2 =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}Class2_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}Class2_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.writeField(com.protos.Class2.FIELD_2, mField2);
                ${'$'}ChangeLog_bitset = 0;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}Class2_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mField2_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mField2_isDirty) {
                    ${'$'}ChangeLog_writer.writeField(com.protos.Class2.FIELD_2, mField2);
                }
                ${'$'}ChangeLog_bitset = 0;
            }

            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}Class2_isDirty() {
                if (${'$'}ChangeLog_bitset != 0) {
                    return true;
                }
                return false;
            }

            @android.tracing.changelogging.Generated
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        checkGeneratedCode(
            originalCode,
            types,
            listOf(expectedGeneratedCodeClass1, expectedGeneratedCodeClass2),
        )
    }

    @Test
    fun nonInstrumentableClassRemainsUnchanged() {
        val nonInstrumentableType =
            NonInstrumentableType("com.example.MyClass", ChangeTracking.Immutable)
        val type =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mField0",
                            "int",
                            isNested = false,
                            proto = listOf("com.protos.MyClass.FIELD_0"),
                            isFinal = true,
                        )
                    ),
            )

        val originalCode =
            """
            package com.example;
            class MyClass {
                int mField0;
            }
            """
                .trimIndent()

        checkGeneratedCode(
            originalCode,
            listOf(type),
            expectedGeneratedCode = emptyList(),
            nonInstrumentableTypes = listOf(nonInstrumentableType),
        )
    }

    private fun checkGeneratedCode(
        originalCode: String,
        types: List<RawType>,
        expectedGeneratedCode: String,
    ) {
        checkGeneratedCode(originalCode, types, listOf(expectedGeneratedCode))
    }

    private fun checkGeneratedCode(
        originalCode: String,
        types: List<RawType>,
        expectedGeneratedCode: List<String>,
        nonInstrumentableTypes: List<NonInstrumentableType> = emptyList(),
    ) {
        val changes = generateCode(originalCode, types, nonInstrumentableTypes)
        assertThat(changes.size).isEqualTo(expectedGeneratedCode.size)
        changes.forEachIndexed { i, change ->
            val actual = normalizeWhitespace(change.newText)
            val expected = normalizeWhitespace(expectedGeneratedCode[i])
            assertThat(actual).isEqualTo(expected)
        }
    }

    private fun generateCode(
        originalCode: String,
        types: List<RawType>,
        nonInstrumentableTypes: List<NonInstrumentableType> = emptyList(),
    ): List<CodeChange> {
        try {
            val graph = TrackedGraph(types, nonInstrumentableTypes)
            PolymorphismAnalyzer().analyze(graph)
            ImmutabilityAnalyzer().analyze(graph)
            DirtyBitAssigner().assign(graph)
            val psiFile = setUpTestEnvironment(originalCode)
            val changes = DeclarationsInjector(graph).inject(psiFile)
            val sortedChanges = changes.sortedBy { it.startOffset }
            return sortedChanges
        } finally {
            cleanUpTestEnvironment()
        }
    }

    private fun normalizeWhitespace(text: String): String {
        return text.replace(Regex("\\s+"), " ").trim()
    }
}

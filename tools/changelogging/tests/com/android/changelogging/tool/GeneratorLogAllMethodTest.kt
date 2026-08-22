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

class GeneratorLogAllMethodTest {
    @Test
    fun simpleFields() {
        val typeUut =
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
                        RawType.Field(
                            "mField1",
                            "String",
                            false,
                            proto = listOf("com.protos.FIELD_1"),
                        ),
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.writeField(com.protos.FIELD_0, mField0);
                ${'$'}ChangeLog_writer.writeField(com.protos.FIELD_1, mField1);
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut)
    }

    @Test
    fun nestedField() {
        val otherTypes =
            listOf(
                RawType(
                    classFqn = "com.example.NestedClass",
                    fields =
                        listOf(
                            RawType.Field("mVal", "int", false, proto = listOf("com.protos.VAL"))
                        ),
                )
            )
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mNested",
                            "com.example.NestedClass",
                            isNested = true,
                            proto = listOf("com.protos.FIELD_0"),
                            nullable = true,
                        )
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.writeEmptyMessage(com.protos.FIELD_0);
                if (mNested != null) {
                    ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD_0);
                    mNested.${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_logAll(${'$'}ChangeLog_writer);
                    ${'$'}ChangeLog_writer.endMessage();
                }
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
    }

    @Test
    fun nonNullableNestedFieldOmitNullCheck() {
        val otherTypes =
            listOf(
                RawType(
                    classFqn = "com.example.NestedClass",
                    fields =
                        listOf(
                            RawType.Field(
                                "mNested",
                                "int",
                                false,
                                proto = listOf("com.protos.NESTED"),
                            )
                        ),
                )
            )
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mFinalField",
                            "com.example.NestedClass",
                            isNested = true,
                            proto = listOf("com.protos.FIELD_0"),
                            nullable = false,
                            isFinal = false,
                        )
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.writeEmptyMessage(com.protos.FIELD_0);
                ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD_0);
                mFinalField.${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endMessage();
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
    }

    @Test
    fun nonInstrumentableTypeUsesCompanionClass() {
        val nonInstrumentable =
            NonInstrumentableType("com.example.ImmutableClass", ChangeTracking.Immutable)
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mField",
                            "com.example.ImmutableClass",
                            isNested = true,
                            proto = listOf("com.protos.FIELD"),
                            nullable = false,
                        )
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.writeEmptyMessage(com.protos.FIELD);
                ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD);
                com.example.ImmutableClass_ChangeLogCompanion.logAll(mField, ${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endMessage();
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, nonInstrumentableTypes = listOf(nonInstrumentable))
    }

    @Test
    fun transformIdentityHashCode() {
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mObj",
                            "java.lang.Object",
                            false,
                            proto = listOf("com.protos.FIELD"),
                            transform = TransformType.IDENTITY_HASH_CODE,
                        )
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.writeField(com.protos.FIELD, System.identityHashCode(mObj));
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut)
    }

    @Test
    fun typeWithIdentityHashProtoAttribute() {
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                identityHashProto = listOf("com.protos.IDENTIFIER", "com.protos.HASH_CODE"),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startMessage(com.protos.IDENTIFIER);
                ${'$'}ChangeLog_writer.writeField(com.protos.HASH_CODE, System.identityHashCode(this));
                ${'$'}ChangeLog_writer.endMessage();
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut)
    }

    @Test
    fun collectionOfSimpleType() {
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mArray",
                            "int",
                            isNested = false,
                            nullable = true,
                            collectionType = CollectionType.ARRAY,
                            proto = listOf("com.protos.FIELD"),
                        )
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                if (mArray != null && mArray.length > 0) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mArray.length; ++${'$'}ChangeLog_i) {
                        ${'$'}ChangeLog_writer.writeField(com.protos.FIELD, mArray[${'$'}ChangeLog_i]);
                    }
                }
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut)
    }

    @Test
    fun collectionOfNestedType() {
        val otherTypes =
            listOf(
                RawType(
                    classFqn = "com.example.NestedClass",
                    fields =
                        listOf(
                            RawType.Field(
                                "mVal",
                                "int",
                                isNested = false,
                                proto = listOf("com.protos.VAL"),
                            )
                        ),
                )
            )
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mList",
                            "com.example.NestedClass",
                            isNested = true,
                            nullable = true,
                            collectionType = CollectionType.LIST,
                            proto = listOf("com.protos.FIELD"),
                        )
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                if (mList != null && mList.size() > 0) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                        ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD);
                        mList.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_logAll(${'$'}ChangeLog_writer);
                        ${'$'}ChangeLog_writer.endMessage();
                    }
                } else {
                    ${'$'}ChangeLog_writer.writeEmptyMessage(com.protos.FIELD);
                }
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
    }

    @Test
    fun collectionWithIdentityHashTransform() {
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mList",
                            "com.example.NestedClass",
                            isNested = false,
                            nullable = true,
                            collectionType = CollectionType.LIST,
                            transform = TransformType.IDENTITY_HASH_CODE,
                            proto = listOf("com.protos.FIELD"),
                        )
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                if (mList != null && mList.size() > 0) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                        ${'$'}ChangeLog_writer.writeField(com.protos.FIELD, System.identityHashCode(mList.get(${'$'}ChangeLog_i)));
                    }
                }
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut)
    }

    @Test
    fun trackedParent() {
        val otherTypes =
            listOf(
                RawType(
                    classFqn = "com.example.ParentClass",
                    fields =
                        listOf(
                            RawType.Field(
                                "mParentField",
                                "int",
                                false,
                                proto = listOf("com.protos.P_FIELD"),
                            )
                        ),
                )
            )
        val typeUut =
            RawType(
                classFqn = "com.example.ChildClass",
                parentClassFqn = "com.example.ParentClass",
                parent = RawType.Parent.Proto(listOf("com.protos.PARENT_SECTION")),
                fields =
                    listOf(
                        RawType.Field(
                            "mChildField",
                            "int",
                            false,
                            proto = listOf("com.protos.C_FIELD"),
                        )
                    ),
            )

        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startMessage(com.protos.PARENT_SECTION);
                super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endMessage();
                ${'$'}ChangeLog_writer.writeField(com.protos.C_FIELD, mChildField);
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
    }

    @Test
    fun trackedParentImmutable() {
        val otherTypes =
            listOf(
                RawType(
                    classFqn = "com.example.ParentClass",
                    fields =
                        listOf(
                            RawType.Field(
                                "mParentField",
                                "int",
                                false,
                                proto = listOf("com.protos.P_FIELD"),
                                isFinal = true,
                            )
                        ),
                )
            )
        val typeUut =
            RawType(
                classFqn = "com.example.ChildClass",
                parentClassFqn = "com.example.ParentClass",
                parent = RawType.Parent.Proto(listOf("com.protos.PARENT_SECTION")),
                fields =
                    listOf(
                        RawType.Field(
                            "mChildField",
                            "int",
                            false,
                            proto = listOf("com.protos.C_FIELD"),
                        )
                    ),
            )

        // Expect super.logAll() call even if the parent class is immutable,
        // because all fields (including immutable ones) must be written during a full log.
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_logAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startMessage(com.protos.PARENT_SECTION);
                super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endMessage();
                ${'$'}ChangeLog_writer.writeField(com.protos.C_FIELD, mChildField);
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
    }

    @Test
    fun polymorphicEntryPoint() {
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                entryPointProto = listOf("com.protos.ENTRY_POINT"),
                isPolymorphic = true,
                fields =
                    listOf(
                        RawType.Field("mField", "int", false, proto = listOf("com.protos.FIELD"))
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public void changeLoggingLogAll(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startMessage(com.protos.ENTRY_POINT);
                ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endMessage();
            }
            """
                .trimIndent()

        checkPolymorphicMethod(expectedCode, typeUut)
    }

    private fun checkFinalMethod(
        expectedGeneratedCode: String,
        typeUut: RawType,
        otherTypes: List<RawType> = emptyList(),
        nonInstrumentableTypes: List<NonInstrumentableType> = emptyList(),
    ) {
        val allTypes = otherTypes + typeUut
        val graph = buildGraph(allTypes, nonInstrumentableTypes)
        val type = graph.getType(typeUut.classFqn)!!
        val bitset = GeneratorBitset.create(type)
        val actual = GeneratorLogAllMethod().generateFinalMethod(type, bitset)
        assertThat(normalizeWhitespace(actual))
            .isEqualTo(normalizeWhitespace(expectedGeneratedCode))
    }

    private fun checkPolymorphicMethod(
        expectedGeneratedCode: String,
        typeUut: RawType,
        otherTypes: List<RawType> = emptyList(),
    ) {
        val allTypes = otherTypes + typeUut
        val graph = buildGraph(allTypes)
        val type = requireNotNull(graph.getType(typeUut.classFqn))
        val actual = GeneratorLogAllMethod().generatePolymorphicMethod(type)
        assertThat(normalizeWhitespace(actual))
            .isEqualTo(normalizeWhitespace(expectedGeneratedCode))
    }

    private fun buildGraph(
        rawTypes: List<RawType>,
        nonInstrumentableTypes: List<NonInstrumentableType> = emptyList(),
    ): TrackedGraph {
        val graph = TrackedGraph(rawTypes, nonInstrumentableTypes)
        PolymorphismAnalyzer().analyze(graph)
        ImmutabilityAnalyzer().analyze(graph)
        DirtyBitAssigner().assign(graph)
        return graph
    }

    private fun normalizeWhitespace(text: String): String {
        return text.replace(Regex("\\s+"), " ").trim()
    }
}

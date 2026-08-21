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

class GeneratorIsDirtyMethodTest {
    @Test
    fun simpleFields() {
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field("mField0", "int", false, proto = listOf("com.protos.FIELD_0"))
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_isDirty() {
                if (${'$'}ChangeLog_bitset != 0) { return true; } return false;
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
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_isDirty() {
                if (${'$'}ChangeLog_bitset != 0) { return true; }
                if (mNested != null && mNested.${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_isDirty()) { return true; }
                return false;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
    }

    @Test
    fun nestedNonNullableFieldOmitNullCheck() {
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
                            "mFinalNested",
                            "com.example.NestedClass",
                            isNested = true,
                            proto = listOf("com.protos.FIELD_0"),
                            nullable = false,
                            isFinal = true,
                        )
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_isDirty() {
                if (mFinalNested.${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_isDirty()) { return true; }
                return false;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
    }

    @Test
    fun immutableFieldsAreSkipped() {
        val otherTypes =
            listOf(
                RawType(
                    classFqn = "com.example.ImmutableClass",
                    fields =
                        listOf(
                            RawType.Field(
                                "mVal",
                                "int",
                                false,
                                isFinal = true,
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
                            "mImmutableSimple",
                            "int",
                            isNested = false,
                            proto = listOf("com.protos.FIELD_0"),
                            nullable = false,
                            isFinal = true,
                        ),
                        RawType.Field(
                            "mImmutableNested",
                            "com.example.ImmutableClass",
                            isNested = true,
                            proto = listOf("com.protos.FIELD_1"),
                            nullable = false,
                            isFinal = true,
                        ),
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_isDirty() {
                return false;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
    }

    @Test
    fun nonInstrumentableMutableFieldUsesCompanionClass() {
        val nonInstrumentable =
            NonInstrumentableType("com.example.MutableClass", ChangeTracking.DirtySet())
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mField",
                            "com.example.MutableClass",
                            isNested = true,
                            proto = listOf("com.protos.FIELD"),
                            nullable = true,
                        )
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_isDirty() {
                if (${'$'}ChangeLog_bitset != 0) { return true; }
                if (mField != null && com.example.MutableClass_ChangeLogCompanion.isDirty(mField)) { return true; }
                return false;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, nonInstrumentableTypes = listOf(nonInstrumentable))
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
                            collectionType = CollectionType.ARRAY,
                            proto = listOf("com.protos.FIELD"),
                        )
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_isDirty() {
                if (${'$'}ChangeLog_bitset != 0) {
                    return true;
                }
                return false;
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
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_isDirty() {
                if (${'$'}ChangeLog_bitset != 0) {
                    return true;
                }
                if (mList != null) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                        if (mList.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_isDirty()) {
                            return true;
                        }
                    }
                }
                return false;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
    }

    @Test
    fun collectionOfNestedTypeWithIdentityHashTransform() {
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mList",
                            "com.example.NestedClass",
                            isNested = false,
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
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_isDirty() {
                if (${'$'}ChangeLog_bitset != 0) {
                    return true;
                }
                return false;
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
                parent = RawType.Parent.Inlined,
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
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_isDirty() {
                if (${'$'}ChangeLog_bitset != 0) { return true; }
                if (super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_isDirty()) { return true; }
                return false;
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
                parent = RawType.Parent.Inlined,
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

        // Expect no super.isDirty() call because the parent class is immutable
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_isDirty() {
                if (${'$'}ChangeLog_bitset != 0) { return true; }
                return false;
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
                fields =
                    listOf(
                        RawType.Field("mField", "int", false, proto = listOf("com.protos.FIELD"))
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public boolean ${'$'}ChangeLog_isDirty() {
                return ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_isDirty();
            }
            """
                .trimIndent()

        checkPolymorphicMethod(expectedCode, typeUut)
    }

    @Test
    fun polymorphicEntryPointOfImmutableType() {
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mField",
                            "int",
                            false,
                            isFinal = true,
                            proto = listOf("com.protos.FIELD"),
                        )
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public boolean ${'$'}ChangeLog_isDirty() {
                return false;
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
        val type = requireNotNull(graph.getType(typeUut.classFqn))
        val bitset = GeneratorBitset.create(type)
        val actual = GeneratorIsDirtyMethod().generateFinalMethod(type, bitset)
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
        val actual = GeneratorIsDirtyMethod().generatePolymorphicMethod(type)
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

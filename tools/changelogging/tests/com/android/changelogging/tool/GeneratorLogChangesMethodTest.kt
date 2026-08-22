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

class GeneratorLogChangesMethodTest {
    @Test
    fun simpleFields() {
        val typeUut =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            "mFieldInt",
                            "int",
                            false,
                            proto = listOf("com.protos.FIELD_0"),
                        ),
                        RawType.Field(
                            "mFieldString",
                            "String",
                            false,
                            proto = listOf("com.protos.FIELD_1"),
                        ),
                        RawType.Field(
                            "mFieldStringNullable",
                            "String",
                            false,
                            nullable = true,
                            proto = listOf("com.protos.FIELD_1"),
                        ),
                    ),
            )

        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mFieldInt_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mFieldInt_isDirty) {
                    ${'$'}ChangeLog_writer.writeField(com.protos.FIELD_0, mFieldInt);
                }
                boolean mFieldString_isDirty = ((${'$'}ChangeLog_bitset & (1 << 1)) != 0);
                if (mFieldString_isDirty) {
                    ${'$'}ChangeLog_writer.writeField(com.protos.FIELD_1, mFieldString);
                }
                boolean mFieldStringNullable_isDirty = ((${'$'}ChangeLog_bitset & (1 << 2)) != 0);
                if (mFieldStringNullable_isDirty) {
                    ${'$'}ChangeLog_writer.writeField(com.protos.FIELD_1, mFieldStringNullable);
                }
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
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mNested_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mNested_isDirty) {
                    ${'$'}ChangeLog_writer.writeEmptyMessage(com.protos.FIELD_0);
                    if (mNested != null) {
                        ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD_0);
                        mNested.${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_logAll(${'$'}ChangeLog_writer);
                        ${'$'}ChangeLog_writer.endMessage();
                    }
                } else if (mNested != null) {
                    ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD_0);
                    mNested.${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_logChanges(${'$'}ChangeLog_writer);
                    ${'$'}ChangeLog_writer.endMessage();
                }
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
    }

    @Test
    fun finalFieldOfMutableTypeDoesNotUseDirtyBit() {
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
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD_0);
                mFinalNested.${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_logChanges(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endMessage();
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
    }

    @Test
    fun nonInstrumentableMutableField() {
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
                            isFinal = false,
                        ),
                        RawType.Field(
                            "mFinalField",
                            "com.example.MutableClass",
                            isNested = true,
                            proto = listOf("com.protos.FINAL_FIELD"),
                            nullable = false,
                            isFinal = true,
                        ),
                    ),
            )
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mField_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0) || (mField != null && com.example.MutableClass_ChangeLogCompanion.isDirty(mField));
                if (mField_isDirty) {
                    ${'$'}ChangeLog_writer.writeEmptyMessage(com.protos.FIELD);
                    if (mField != null) {
                        ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD);
                        com.example.MutableClass_ChangeLogCompanion.logAll(mField, ${'$'}ChangeLog_writer);
                        ${'$'}ChangeLog_writer.endMessage();
                    }
                }
                if (com.example.MutableClass_ChangeLogCompanion.isDirty(mFinalField)) {
                    ${'$'}ChangeLog_writer.writeEmptyMessage(com.protos.FINAL_FIELD);
                    ${'$'}ChangeLog_writer.startMessage(com.protos.FINAL_FIELD);
                    com.example.MutableClass_ChangeLogCompanion.logAll(mFinalField, ${'$'}ChangeLog_writer);
                    ${'$'}ChangeLog_writer.endMessage();
                }
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, nonInstrumentableTypes = listOf(nonInstrumentable))
    }

    @Test
    fun fieldWithIdentityHashTransform() {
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
                            "mField",
                            "com.example.NestedClass",
                            isNested = false,
                            transform = TransformType.IDENTITY_HASH_CODE,
                            proto = listOf("com.protos.FIELD"),
                            nullable = true,
                            isFinal = false,
                        ),
                        RawType.Field(
                            "mFieldFinal",
                            "com.example.NestedClass",
                            isNested = false,
                            transform = TransformType.IDENTITY_HASH_CODE,
                            proto = listOf("com.protos.FIELD_FINAL"),
                            nullable = false,
                            isFinal = true,
                        ),
                    ),
            )

        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mField_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mField_isDirty) {
                    ${'$'}ChangeLog_writer.writeField(com.protos.FIELD, System.identityHashCode(mField));
                }
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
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
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mArray_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mArray_isDirty) {
                    if (mArray != null && mArray.length > 0) {
                        for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mArray.length; ++${'$'}ChangeLog_i) {
                            ${'$'}ChangeLog_writer.writeField(com.protos.FIELD, mArray[${'$'}ChangeLog_i]);
                        }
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
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mList_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mList_isDirty) {
                    if (mList != null && mList.size() > 0) {
                        for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                            ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD);
                            mList.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_logAll(${'$'}ChangeLog_writer);
                            ${'$'}ChangeLog_writer.endMessage();
                        }
                    } else {
                        ${'$'}ChangeLog_writer.writeEmptyMessage(com.protos.FIELD);
                    }
                } else if (mList != null) {
                    boolean mList_isAnyElementDirty = false;
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                        if (mList.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_isDirty()) {
                            mList_isAnyElementDirty = true;
                            break;
                        }
                    }
                    if (mList_isAnyElementDirty) {
                        for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                            ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD);
                            mList.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_logAll(${'$'}ChangeLog_writer);
                            ${'$'}ChangeLog_writer.endMessage();
                        }
                    }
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
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mList_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mList_isDirty) {
                    if (mList != null && mList.size() > 0) {
                        for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                            ${'$'}ChangeLog_writer.writeField(com.protos.FIELD, System.identityHashCode(mList.get(${'$'}ChangeLog_i)));
                        }
                    }
                }
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut)
    }

    @Test
    fun collectionNonNullable() {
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
                            "mListNonNullable",
                            "com.example.NestedClass",
                            isNested = true,
                            nullable = false,
                            collectionType = CollectionType.LIST,
                            proto = listOf("com.protos.FIELD"),
                        ),
                        RawType.Field(
                            "mListNonReassignable",
                            "com.example.NestedClass",
                            isNested = true,
                            nullable = false,
                            isFinal = true,
                            collectionType = CollectionType.LIST,
                            proto = listOf("com.protos.FIELD"),
                        ),
                    ),
            )

        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mListNonNullable_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mListNonNullable_isDirty) {
                    if (mListNonNullable.size() > 0) {
                        for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mListNonNullable.size(); ++${'$'}ChangeLog_i) {
                            ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD);
                            mListNonNullable.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_logAll(${'$'}ChangeLog_writer);
                            ${'$'}ChangeLog_writer.endMessage();
                        }
                    } else {
                        ${'$'}ChangeLog_writer.writeEmptyMessage(com.protos.FIELD);
                    }
                } else {
                    boolean mListNonNullable_isAnyElementDirty = false;
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mListNonNullable.size(); ++${'$'}ChangeLog_i) {
                        if (mListNonNullable.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_isDirty()) {
                            mListNonNullable_isAnyElementDirty = true;
                            break;
                        }
                    }
                    if (mListNonNullable_isAnyElementDirty) {
                        for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mListNonNullable.size(); ++${'$'}ChangeLog_i) {
                            ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD);
                            mListNonNullable.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_logAll(${'$'}ChangeLog_writer);
                            ${'$'}ChangeLog_writer.endMessage();
                        }
                    }
                }
                boolean mListNonReassignable_isDirty = ((${'$'}ChangeLog_bitset & (1 << 1)) != 0);
                if (mListNonReassignable_isDirty) {
                    if (mListNonReassignable.size() > 0) {
                        for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mListNonReassignable.size(); ++${'$'}ChangeLog_i) {
                            ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD);
                            mListNonReassignable.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_logAll(${'$'}ChangeLog_writer);
                            ${'$'}ChangeLog_writer.endMessage();
                        }
                    } else {
                        ${'$'}ChangeLog_writer.writeEmptyMessage(com.protos.FIELD);
                    }
                } else {
                    boolean mListNonReassignable_isAnyElementDirty = false;
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mListNonReassignable.size(); ++${'$'}ChangeLog_i) {
                        if (mListNonReassignable.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_isDirty()) {
                            mListNonReassignable_isAnyElementDirty = true;
                            break;
                        }
                    }
                    if (mListNonReassignable_isAnyElementDirty) {
                        for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mListNonReassignable.size(); ++${'$'}ChangeLog_i) {
                            ${'$'}ChangeLog_writer.startMessage(com.protos.FIELD);
                            mListNonReassignable.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}NestedClass_logAll(${'$'}ChangeLog_writer);
                            ${'$'}ChangeLog_writer.endMessage();
                        }
                    }
                }
                ${'$'}ChangeLog_bitset = 0;
            }
            """
                .trimIndent()

        checkFinalMethod(expectedCode, typeUut, otherTypes)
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
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startMessage(com.protos.PARENT_SECTION);
                super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logChanges(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endMessage();
                boolean mChildField_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mChildField_isDirty) {
                    ${'$'}ChangeLog_writer.writeField(com.protos.C_FIELD, mChildField);
                }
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

        // Expect no super.logChanges() call because the parent class is immutable
        val expectedCode =
            """
            @android.tracing.changelogging.Generated
            @android.annotation.Hide
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_logChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                boolean mChildField_isDirty = ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mChildField_isDirty) {
                    ${'$'}ChangeLog_writer.writeField(com.protos.C_FIELD, mChildField);
                }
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
            public void changeLoggingLogChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startMessage(com.protos.ENTRY_POINT);
                ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endMessage();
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
                entryPointProto = listOf("com.protos.ENTRY_POINT"),
                isPolymorphic = true,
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
            public void changeLoggingLogChanges(android.tracing.changelogging.ChangeLoggingWriter ${'$'}ChangeLog_writer) {}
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
        val actual = GeneratorLogChangesMethod().generateFinalMethod(type, bitset)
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
        val actual = GeneratorLogChangesMethod().generatePolymorphicMethod(type)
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

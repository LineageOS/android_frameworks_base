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
    fun simpleFields() {
        val types = listOf(TrackedType(classFqn = "com.example.MyClass"))

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mField0",
                    0,
                    "int",
                    false,
                    proto = listOf("com.protos.MyClass.FIELD_0"),
                ),
                TrackedField(
                    "com.example.MyClass",
                    "mField1",
                    1,
                    "String",
                    false,
                    proto = listOf("com.protos.MyClass.FIELD_1"),
                ),
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                int mField0;
                String mField1;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x3; }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_0, mField0);
                ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_1, mField1);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0: ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_0, mField0); break;
                        case 1: ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_1, mField1); break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x3;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun nestedFields() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.MyClass"),
                TrackedType(classFqn = "com.example.AnotherClass"),
            )

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mField2",
                    0,
                    "com.example.AnotherClass",
                    true,
                    proto = listOf("com.protos.MyClass.FIELD_2"),
                    nullable = true,
                ),
                TrackedField(
                    "com.example.AnotherClass",
                    "mAnotherField",
                    0,
                    "int",
                    false,
                    proto = listOf("com.protos.AnotherClass.FIELD_0"),
                ),
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                AnotherClass mField2;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x1; }
                boolean ${'$'}ChangeLog_forceDirty_mField2 = ${'$'}ChangeLog_forceDirty || ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mField2 != null && mField2.${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_updateDirtyState(${'$'}ChangeLog_forceDirty_mField2)) {
                    ${'$'}ChangeLog_bitset |= (1 << 0);
                }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                if (mField2 != null) {
                    ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.FIELD_2);
                    mField2.${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                    ${'$'}ChangeLog_writer.endSection();
                }
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0:
                            if (mField2 != null) {
                                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.FIELD_2);
                                mField2.${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logChanges(${'$'}ChangeLog_writer);
                                ${'$'}ChangeLog_writer.endSection();
                            }
                            break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun immutableField() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.MyClass"),
                TrackedType(classFqn = "com.example.AnotherClass"),
            )

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mImmutableField",
                    0,
                    "com.example.AnotherClass",
                    true,
                    proto = listOf("com.protos.MyClass.FIELD_2"),
                    nullable = false,
                    isFinal = true,
                ),
                TrackedField(
                    "com.example.MyClass",
                    "mMutableField",
                    1,
                    "int",
                    false,
                    proto = listOf("com.protos.MyClass.FIELD_1"),
                    nullable = false,
                    isFinal = false,
                ),
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                AnotherClass mImmutableField;
                int mMutableField;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x3; }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.FIELD_2);
                mImmutableField.${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endSection();
                ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_1, mMutableField);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0:
                            ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.FIELD_2);
                            mImmutableField.${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                            ${'$'}ChangeLog_writer.endSection();
                            break;
                        case 1:
                            ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_1, mMutableField);
                            break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x3;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun immutableType() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.MyClass"),
                TrackedType(classFqn = "com.example.AnotherClass"),
            )

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mImmutableFieldSimple",
                    0,
                    "int",
                    false,
                    proto = listOf("com.protos.MyClass.FIELD_0"),
                    nullable = false,
                    isFinal = true,
                ),
                TrackedField(
                    "com.example.MyClass",
                    "mImmutableFieldNested",
                    1,
                    "com.example.AnotherClass",
                    true,
                    proto = listOf("com.protos.MyClass.FIELD_2"),
                    nullable = false,
                    isFinal = true,
                ),
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                int mImmutableFieldSimple;
                AnotherClass mImmutableFieldNested;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_0, mImmutableFieldSimple);
                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.FIELD_2);
                mImmutableFieldNested.${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endSection();
            }
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun immutablePolymorphicType() {
        // Even if immutable, polymorphic types must still provide all the entry points
        // (updateDirtyState, logChanges, logAll). This ensures that callers holding a reference to
        // the base polymorphic type can invoke these methods, which may be overridden by mutable
        // subclasses. The implementation for the immutable type is a simple pass-through
        // (updateDirtyState returns forceDirty and logChanges delegates to logAll).
        val types = listOf(TrackedType(classFqn = "com.example.MyClass", isPolymorphic = true))

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mImmutableFieldSimple",
                    0,
                    "int",
                    false,
                    proto = listOf("com.protos.MyClass.FIELD_0"),
                    nullable = false,
                    isFinal = true,
                )
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                int mImmutableFieldSimple;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_0, mImmutableFieldSimple);
            }
            /** @hide */
            public boolean ${'$'}ChangeLog_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                return ${'$'}ChangeLog_forceDirty;
            }
            /** @hide */
            public void ${'$'}ChangeLog_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(${'$'}ChangeLog_writer);
            }
            /** @hide */
            public void ${'$'}ChangeLog_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(${'$'}ChangeLog_writer);
            }
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun immutableTrackedParent() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.ParentClass"),
                TrackedType(
                    classFqn = "com.example.ChildClass",
                    parentClassFqn = "com.example.ParentClass",
                    trackedParent = TrackedParent.Inlined(0),
                ),
            )

        val fields =
            listOf(
                TrackedField(
                    "com.example.ParentClass",
                    "mParentField",
                    0,
                    "int",
                    false,
                    proto = listOf("com.protos.ParentClass.FIELD_0"),
                    nullable = false,
                    isFinal = true,
                ),
                TrackedField(
                    "com.example.ChildClass",
                    "mChildField",
                    1,
                    "int",
                    false,
                    proto = listOf("com.protos.ChildClass.FIELD_0"),
                    nullable = false,
                    isFinal = false,
                ),
            )

        val originalCode =
            """
            package com.example;

            class ParentClass {
                int mParentField;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }

            class ChildClass extends ParentClass {
                int mChildField;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedCodeParentClass =
            """
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.logChange(com.protos.ParentClass.FIELD_0, mParentField);
            }
            """
                .trimIndent()

        val expectedCodeChildClass =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x3; }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.logChange(com.protos.ChildClass.FIELD_0, mChildField);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0:
                            super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logAll(${'$'}ChangeLog_writer);
                            break;
                        case 1: ${'$'}ChangeLog_writer.logChange(com.protos.ChildClass.FIELD_0, mChildField); break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x3;
            """
                .trimIndent()

        checkGeneratedCode(
            originalCode,
            fields,
            types,
            listOf(expectedCodeParentClass, expectedCodeChildClass),
        )
    }

    @Test
    fun inlineProtoFields() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.MyClass"),
                TrackedType(classFqn = "com.example.AnotherClass"),
            )

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mField3",
                    0,
                    "com.example.AnotherClass",
                    true,
                    proto = emptyList(),
                    isProtoInlined = true,
                    nullable = true,
                ),
                TrackedField(
                    "com.example.AnotherClass",
                    "mAnotherField",
                    0,
                    "int",
                    false,
                    proto = listOf("com.protos.AnotherClass.FIELD_0"),
                ),
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                AnotherClass mField3;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x1; }
                boolean ${'$'}ChangeLog_forceDirty_mField3 = ${'$'}ChangeLog_forceDirty || ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mField3 != null && mField3.${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_updateDirtyState(${'$'}ChangeLog_forceDirty_mField3)) {
                    ${'$'}ChangeLog_bitset |= (1 << 0);
                }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                if (mField3 != null) {
                    mField3.${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                }
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0:
                            if (mField3 != null) {
                                mField3.${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logChanges(${'$'}ChangeLog_writer);
                            }
                            break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun entryPointProto() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.MyClass"),
                TrackedType(classFqn = "com.example.AnimationAdapter"),
            )

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mAnimation",
                    0,
                    "com.example.AnimationAdapter",
                    true,
                    proto = emptyList(),
                    isPolymorphic = true,
                    nullable = true,
                ),
                TrackedField(
                    "com.example.AnimationAdapter",
                    "mAnotherField",
                    0,
                    "int",
                    false,
                    proto = listOf("com.protos.AnimationAdapter.FIELD_0"),
                ),
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                AnimationAdapter mAnimation;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x1; }
                boolean ${'$'}ChangeLog_forceDirty_mAnimation = ${'$'}ChangeLog_forceDirty || ((${'$'}ChangeLog_bitset & (1 << 0)) != 0);
                if (mAnimation != null && mAnimation.${'$'}ChangeLog_updateDirtyState(${'$'}ChangeLog_forceDirty_mAnimation)) {
                    ${'$'}ChangeLog_bitset |= (1 << 0);
                }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                if (mAnimation != null) {
                    mAnimation.${'$'}ChangeLog_logAll(${'$'}ChangeLog_writer);
                }
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0:
                            if (mAnimation != null) {
                                mAnimation.${'$'}ChangeLog_logChanges(${'$'}ChangeLog_writer);
                            }
                            break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun repeatedFields() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.MyClass"),
                TrackedType(classFqn = "com.example.AnotherClass"),
            )

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mList",
                    0,
                    "com.example.AnotherClass",
                    true,
                    collectionType = CollectionType.LIST,
                    proto = listOf("com.protos.MyClass.LIST"),
                ),
                TrackedField(
                    "com.example.MyClass",
                    "mArray",
                    1,
                    "com.example.AnotherClass",
                    true,
                    collectionType = CollectionType.ARRAY,
                    proto = listOf("com.protos.MyClass.ARRAY"),
                ),
                TrackedField(
                    "com.example.MyClass",
                    "mSparseArray",
                    2,
                    "com.example.AnotherClass",
                    true,
                    collectionType = CollectionType.SPARSE_ARRAY,
                    proto = listOf("com.protos.MyClass.SPARSE_ARRAY"),
                ),
                TrackedField(
                    "com.example.AnotherClass",
                    "mAnotherField",
                    0,
                    "int",
                    false,
                    proto = listOf("com.protos.AnotherClass.FIELD_0"),
                ),
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                java.util.List<AnotherClass> mList;
                AnotherClass[] mArray;
                android.util.SparseArray<AnotherClass> mSparseArray;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x7; }
                if (mList != null) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                        if (mList.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_updateDirtyState(false)) {
                            ${'$'}ChangeLog_bitset |= (1 << 0);
                        }
                    }
                }
                if (mArray != null) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mArray.length; ++${'$'}ChangeLog_i) {
                        if (mArray[${'$'}ChangeLog_i].${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_updateDirtyState(false)) {
                            ${'$'}ChangeLog_bitset |= (1 << 1);
                        }
                    }
                }
                if (mSparseArray != null) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mSparseArray.size(); ++${'$'}ChangeLog_i) {
                        if (mSparseArray.valueAt(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_updateDirtyState(false)) {
                            ${'$'}ChangeLog_bitset |= (1 << 2);
                        }
                    }
                }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                if (mList != null) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                        ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.LIST);
                        mList.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                        ${'$'}ChangeLog_writer.endSection();
                    }
                }
                if (mArray != null) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mArray.length; ++${'$'}ChangeLog_i) {
                        ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.ARRAY);
                        mArray[${'$'}ChangeLog_i].${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                        ${'$'}ChangeLog_writer.endSection();
                    }
                }
                if (mSparseArray != null) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mSparseArray.size(); ++${'$'}ChangeLog_i) {
                        ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.SPARSE_ARRAY);
                        mSparseArray.valueAt(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                        ${'$'}ChangeLog_writer.endSection();
                    }
                }
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0:
                            if (mList != null) {
                                for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                                    ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.LIST);
                                    mList.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                                    ${'$'}ChangeLog_writer.endSection();
                                }
                            }
                            break;
                        case 1:
                            if (mArray != null) {
                                for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mArray.length; ++${'$'}ChangeLog_i) {
                                    ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.ARRAY);
                                    mArray[${'$'}ChangeLog_i].${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                                    ${'$'}ChangeLog_writer.endSection();
                                }
                            }
                            break;
                        case 2:
                            if (mSparseArray != null) {
                                for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mSparseArray.size(); ++${'$'}ChangeLog_i) {
                                    ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.SPARSE_ARRAY);
                                    mSparseArray.valueAt(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                                    ${'$'}ChangeLog_writer.endSection();
                                }
                            }
                            break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x7;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun miscFieldTypes() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.MyClass"),
                TrackedType(classFqn = "com.example.AnotherClass"),
            )

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mField0",
                    0,
                    "int",
                    isNested = false,
                    proto = listOf("com.protos.MyClass.FIELD_0"),
                ),
                TrackedField(
                    "com.example.MyClass",
                    "mField1",
                    1,
                    "String",
                    isNested = false,
                    proto = listOf("com.protos.MyClass.FIELD_1"),
                ),
                TrackedField(
                    "com.example.MyClass",
                    "mField2",
                    2,
                    "com.example.AnotherClass",
                    isNested = true,
                    proto = listOf("com.protos.MyClass.FIELD_2"),
                    nullable = true,
                ),
                TrackedField(
                    "com.example.MyClass",
                    "mList",
                    3,
                    "com.example.AnotherClass",
                    isNested = true,
                    collectionType = CollectionType.LIST,
                    proto = listOf("com.protos.MyClass.LIST"),
                ),
                TrackedField(
                    "com.example.AnotherClass",
                    "mAnotherField",
                    0,
                    "int",
                    false,
                    proto = listOf("com.protos.AnotherClass.FIELD_0"),
                ),
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                int mField0;
                String mField1;
                AnotherClass mField2;
                List<AnotherClass> mList;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0xf; }
                boolean ${'$'}ChangeLog_forceDirty_mField2 = ${'$'}ChangeLog_forceDirty || ((${'$'}ChangeLog_bitset & (1 << 2)) != 0);
                if (mField2 != null && mField2.${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_updateDirtyState(${'$'}ChangeLog_forceDirty_mField2)) {
                    ${'$'}ChangeLog_bitset |= (1 << 2);
                }
                if (mList != null) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                        if (mList.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_updateDirtyState(false)) {
                            ${'$'}ChangeLog_bitset |= (1 << 3);
                        }
                    }
                }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_0, mField0);
                ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_1, mField1);
                if (mField2 != null) {
                    ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.FIELD_2);
                    mField2.${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                    ${'$'}ChangeLog_writer.endSection();
                }
                if (mList != null) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                        ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.LIST);
                        mList.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                        ${'$'}ChangeLog_writer.endSection();
                    }
                }
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0: ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_0, mField0); break;
                        case 1: ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_1, mField1); break;
                        case 2:
                            if (mField2 != null) {
                                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.FIELD_2);
                                mField2.${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logChanges(${'$'}ChangeLog_writer);
                                ${'$'}ChangeLog_writer.endSection();
                            }
                            break;
                        case 3:
                            if (mList != null) {
                                for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mList.size(); ++${'$'}ChangeLog_i) {
                                    ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.LIST);
                                    mList.get(${'$'}ChangeLog_i).${'$'}ChangeLog_com${'$'}example${'$'}AnotherClass_logAll(${'$'}ChangeLog_writer);
                                    ${'$'}ChangeLog_writer.endSection();
                                }
                            }
                            break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0xf;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun outerAndInnerClass() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.MyClass"),
                TrackedType(classFqn = "com.example.MyClass.MyNestedClass"),
            )

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mField",
                    0,
                    "int",
                    isNested = false,
                    proto = listOf("com.protos.MyClass.FIELD"),
                ),
                TrackedField(
                    "com.example.MyClass.MyNestedClass",
                    "mField",
                    0,
                    "int",
                    isNested = false,
                    proto = listOf("com.protos.MyNestedClass.FIELD"),
                ),
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                int mField;

                static class MyNestedClass {
                    int mField;
                    // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
                }

                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedInnerInjectedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass${'$'}MyNestedClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x1; }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass${'$'}MyNestedClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass${'$'}MyNestedClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.logChange(com.protos.MyNestedClass.FIELD, mField);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass${'$'}MyNestedClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0: ${'$'}ChangeLog_writer.logChange(com.protos.MyNestedClass.FIELD, mField); break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        val expectedOuterInjectedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x1; }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD, mField);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0: ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD, mField); break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        checkGeneratedCode(
            originalCode,
            fields,
            types,
            listOf(expectedInnerInjectedCode, expectedOuterInjectedCode),
        )
    }

    @Test
    fun nestedClassOnly() {
        val types = listOf(TrackedType(classFqn = "com.example.MyClass.MyNestedClass"))

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass.MyNestedClass",
                    "mField",
                    0,
                    "int",
                    isNested = false,
                    proto = listOf("com.protos.MyNestedClass.FIELD"),
                )
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                static class MyNestedClass {
                    int mField;
                    // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
                }
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass${'$'}MyNestedClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x1; }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass${'$'}MyNestedClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass${'$'}MyNestedClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.logChange(com.protos.MyNestedClass.FIELD, mField);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass${'$'}MyNestedClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0: ${'$'}ChangeLog_writer.logChange(com.protos.MyNestedClass.FIELD, mField); break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun parentClassWithoutTrackedFields() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.ParentClass"),
                TrackedType(
                    classFqn = "com.example.ChildClass",
                    parentClassFqn = "com.example.ParentClass",
                    entryPointProto = emptyList(),
                    isPolymorphic = false,
                    trackedParent = TrackedParent.Proto(0, listOf("com.protos.ChildClass.PROTO")),
                ),
            )

        val fields = emptyList<TrackedField>()

        val originalCode =
            """
            package com.example;

            class ParentClass {
                int mField0;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
            }
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun parentClassWithTrackedFields() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.ParentClass"),
                TrackedType(
                    classFqn = "com.example.ChildClass",
                    parentClassFqn = "com.example.ParentClass",
                    entryPointProto = emptyList(),
                    isPolymorphic = false,
                    trackedParent = TrackedParent.Proto(0, listOf("com.protos.ChildClass.PROTO")),
                ),
            )

        val fields =
            listOf(
                TrackedField(
                    containingClassFqn = "com.example.ParentClass",
                    fieldName = "mField0",
                    id = 0,
                    fieldTypeFqn = "int",
                    isNested = false,
                    proto = listOf("com.protos.ParentClass.FIELD_0"),
                )
            )

        val originalCode =
            """
            package com.example;

            class ParentClass {
                int mField0;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x1; }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.logChange(com.protos.ParentClass.FIELD_0, mField0);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0: ${'$'}ChangeLog_writer.logChange(com.protos.ParentClass.FIELD_0, mField0); break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun childClassWithoutTrackedFields() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.ParentClass"),
                TrackedType(
                    classFqn = "com.example.ChildClass",
                    parentClassFqn = "com.example.ParentClass",
                    entryPointProto = emptyList(),
                    isPolymorphic = false,
                    trackedParent = TrackedParent.Proto(0, listOf("com.protos.ChildClass.PARENT")),
                ),
            )

        val fields =
            listOf(
                TrackedField(
                    containingClassFqn = "com.example.ParentClass",
                    fieldName = "mParentField",
                    id = 0,
                    fieldTypeFqn = "int",
                    isNested = false,
                    proto = listOf("com.protos.ParentClass.FIELD_0"),
                )
            )

        val originalCode =
            """
            package com.example;

            class ChildClass extends ParentClass {
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x1; }
                if (super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_updateDirtyState(${'$'}ChangeLog_forceDirty)) {
                    ${'$'}ChangeLog_bitset |= (1 << 0);
                }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.startSection(com.protos.ChildClass.PARENT);
                super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endSection();
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0:
                            ${'$'}ChangeLog_writer.startSection(com.protos.ChildClass.PARENT);
                            super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logChanges(${'$'}ChangeLog_writer);
                            ${'$'}ChangeLog_writer.endSection();
                            break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun childClassWithTrackedFields() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.ParentClass"),
                TrackedType(
                    classFqn = "com.example.ChildClass",
                    parentClassFqn = "com.example.ParentClass",
                    entryPointProto = emptyList(),
                    isPolymorphic = false,
                    trackedParent = TrackedParent.Proto(1, listOf("com.protos.ChildClass.PARENT")),
                ),
            )

        val fields =
            listOf(
                TrackedField(
                    containingClassFqn = "com.example.ParentClass",
                    fieldName = "mParentField",
                    id = 0,
                    fieldTypeFqn = "int",
                    isNested = false,
                    proto = listOf("com.protos.ParentClass.FIELD_0"),
                ),
                TrackedField(
                    containingClassFqn = "com.example.ChildClass",
                    fieldName = "mField0",
                    id = 0,
                    fieldTypeFqn = "int",
                    isNested = false,
                    proto = listOf("com.protos.ChildClass.FIELD_0"),
                ),
            )

        val originalCode =
            """
            package com.example;

            class ChildClass extends ParentClass {
                int mField0;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x3; }
                if (super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_updateDirtyState(${'$'}ChangeLog_forceDirty)) {
                    ${'$'}ChangeLog_bitset |= (1 << 1);
                }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.startSection(com.protos.ChildClass.PARENT);
                super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endSection();
                ${'$'}ChangeLog_writer.logChange(com.protos.ChildClass.FIELD_0, mField0);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0: ${'$'}ChangeLog_writer.logChange(com.protos.ChildClass.FIELD_0, mField0); break;
                        case 1:
                            ${'$'}ChangeLog_writer.startSection(com.protos.ChildClass.PARENT);
                            super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logChanges(${'$'}ChangeLog_writer);
                            ${'$'}ChangeLog_writer.endSection();
                            break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x3;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun childClassWithInlineParent() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.ParentClass"),
                TrackedType(
                    classFqn = "com.example.ChildClass",
                    parentClassFqn = "com.example.ParentClass",
                    entryPointProto = emptyList(),
                    isPolymorphic = false,
                    trackedParent = TrackedParent.Inlined(0),
                ),
            )

        val fields =
            listOf(
                TrackedField(
                    containingClassFqn = "com.example.ParentClass",
                    fieldName = "mParentField",
                    id = 0,
                    fieldTypeFqn = "int",
                    isNested = false,
                    proto = listOf("com.protos.ParentClass.FIELD_0"),
                )
            )

        val originalCode =
            """
            package com.example;

            class ChildClass extends ParentClass {
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x1; }
                if (super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_updateDirtyState(${'$'}ChangeLog_forceDirty)) {
                    ${'$'}ChangeLog_bitset |= (1 << 0);
                }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logAll(${'$'}ChangeLog_writer);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ChildClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0:
                            super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logChanges(${'$'}ChangeLog_writer);
                            break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun arrayOfProtoFields() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.ParentClass"),
                TrackedType(
                    classFqn = "com.example.MyClass",
                    parentClassFqn = "com.example.ParentClass",
                    entryPointProto = emptyList(),
                    isPolymorphic = false,
                    trackedParent =
                        TrackedParent.Proto(
                            1,
                            listOf(
                                "com.protos.MyClass.PARENT_WRAP1",
                                "com.protos.MyClass.PARENT_WRAP2",
                            ),
                        ),
                ),
            )

        val fields =
            listOf(
                TrackedField(
                    containingClassFqn = "com.example.ParentClass",
                    fieldName = "mParentField",
                    id = 0,
                    fieldTypeFqn = "int",
                    isNested = false,
                    proto = listOf("com.protos.ParentClass.FIELD_0"),
                ),
                TrackedField(
                    "com.example.MyClass",
                    "mSimpleField0",
                    0,
                    "int",
                    false,
                    proto = listOf("com.protos.MyClass.WRAP", "com.protos.MyClass.FIELD_0"),
                ),
            )

        val code =
            """
            package com.example;
            class MyClass {
                int mSimpleField0;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x3; }
                if (super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_updateDirtyState(${'$'}ChangeLog_forceDirty)) {
                    ${'$'}ChangeLog_bitset |= (1 << 1);
                }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.PARENT_WRAP1);
                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.PARENT_WRAP2);
                super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endSection();
                ${'$'}ChangeLog_writer.endSection();
                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.WRAP);
                ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_0, mSimpleField0);
                ${'$'}ChangeLog_writer.endSection();
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0:
                            ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.WRAP);
                            ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_0, mSimpleField0);
                            ${'$'}ChangeLog_writer.endSection();
                            break;
                        case 1:
                            ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.PARENT_WRAP1);
                            ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.PARENT_WRAP2);
                            super.${'$'}ChangeLog_com${'$'}example${'$'}ParentClass_logChanges(${'$'}ChangeLog_writer);
                            ${'$'}ChangeLog_writer.endSection();
                            ${'$'}ChangeLog_writer.endSection();
                            break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x3;
            """
                .trimIndent()

        checkGeneratedCode(code, fields, types, expectedGeneratedCode)
    }

    @Test
    fun entryPointProtoWithSingleField() {
        val types =
            listOf(
                TrackedType(
                    classFqn = "com.example.MyClass",
                    entryPointProto = listOf("com.protos.MyClass.PROTO"),
                    isPolymorphic = true,
                    trackedParent = TrackedParent.None,
                )
            )

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mField0",
                    0,
                    "int",
                    false,
                    proto = listOf("com.protos.MyClass.FIELD_0"),
                )
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                int mField0;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x1; }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_0, mField0);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0: ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_0, mField0); break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            /** @hide */
            public boolean ${'$'}ChangeLog_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                return ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(${'$'}ChangeLog_forceDirty);
            }
            /** @hide */
            public void ${'$'}ChangeLog_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.PROTO);
                ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endSection();
            }
            /** @hide */
            public void ${'$'}ChangeLog_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.PROTO);
                ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endSection();
            }
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun entryPointProtoWithMultipleFields() {
        val types =
            listOf(
                TrackedType(
                    classFqn = "com.example.MyClass",
                    entryPointProto =
                        listOf(
                            "com.protos.MyClass.PROTO_WRAPPER",
                            "com.protos.MyClass.PROTO_INNER",
                        ),
                    isPolymorphic = true,
                    trackedParent = TrackedParent.None,
                )
            )

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mField0",
                    0,
                    "int",
                    false,
                    proto = listOf("com.protos.MyClass.FIELD_0"),
                )
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                int mField0;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x1; }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_0, mField0);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0: ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.FIELD_0, mField0); break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            /** @hide */
            public boolean ${'$'}ChangeLog_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                return ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(${'$'}ChangeLog_forceDirty);
            }
            /** @hide */
            public void ${'$'}ChangeLog_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.PROTO_WRAPPER);
                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.PROTO_INNER);
                ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endSection();
                ${'$'}ChangeLog_writer.endSection();
            }
            /** @hide */
            public void ${'$'}ChangeLog_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.PROTO_WRAPPER);
                ${'$'}ChangeLog_writer.startSection(com.protos.MyClass.PROTO_INNER);
                ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(${'$'}ChangeLog_writer);
                ${'$'}ChangeLog_writer.endSection();
                ${'$'}ChangeLog_writer.endSection();
            }
            private int ${'$'}ChangeLog_bitset = 0x1;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun interfaceTest() {
        val types =
            listOf(
                TrackedType(
                    classFqn = "com.android.server.wm.ITracked",
                    isPolymorphic = false,
                    trackedParent = TrackedParent.None,
                )
            )

        val originalCode =
            """
            package com.android.server.wm;

            import android.tracing.TrackedType;

            @TrackedType
            interface ITracked {
               // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */ default boolean ${'$'}ChangeLog_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) { return false; };
            /** @hide */ default void ${'$'}ChangeLog_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {};
            /** @hide */ default void ${'$'}ChangeLog_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {};
            """
                .trimIndent()

        checkGeneratedCode(originalCode, emptyList(), types, listOf(expectedGeneratedCode))
    }

    @Test
    fun transformIdentityHashCode() {
        val types = listOf(TrackedType(classFqn = "com.example.MyClass"))

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mObject",
                    0,
                    "com.example.Object",
                    isNested = false,
                    proto = listOf("com.protos.MyClass.OBJECT"),
                    transform = TransformType.IDENTITY_HASH_CODE,
                    nullable = true,
                ),
                TrackedField(
                    "com.example.MyClass",
                    "mArray",
                    1,
                    "com.example.Object",
                    isNested = false,
                    collectionType = CollectionType.ARRAY,
                    proto = listOf("com.protos.MyClass.ARRAY"),
                    transform = TransformType.IDENTITY_HASH_CODE,
                    nullable = true,
                ),
            )

        val originalCode =
            """
            package com.example;

            class MyClass {
                Object mObject;
                Object[] mArray;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val expectedGeneratedCode =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x3; }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                if (mObject != null) {
                    ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.OBJECT, System.identityHashCode(mObject));
                }
                if (mArray != null) {
                    for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mArray.length; ++${'$'}ChangeLog_i) {
                        ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.ARRAY, System.identityHashCode(mArray[${'$'}ChangeLog_i]));
                    }
                }
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}MyClass_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 0:
                            if (mObject != null) {
                                ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.OBJECT, System.identityHashCode(mObject));
                            }
                            break;
                        case 1:
                            if (mArray != null) {
                                for (int ${'$'}ChangeLog_i = 0; ${'$'}ChangeLog_i < mArray.length; ++${'$'}ChangeLog_i) {
                                    ${'$'}ChangeLog_writer.logChange(com.protos.MyClass.ARRAY, System.identityHashCode(mArray[${'$'}ChangeLog_i]));
                                }
                            }
                            break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x3;
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, expectedGeneratedCode)
    }

    @Test
    fun intAndLongBitsetTypes() {
        val types =
            listOf(
                TrackedType(classFqn = "com.example.ClassIntBitset"),
                TrackedType(classFqn = "com.example.ClassLongBitset"),
            )

        val fields =
            listOf(
                TrackedField(
                    "com.example.ClassIntBitset",
                    "mField",
                    31,
                    "int",
                    false,
                    proto = listOf("com.protos.ClassIntBitset.FIELD"),
                ),
                TrackedField(
                    "com.example.ClassLongBitset",
                    "mField",
                    32,
                    "int",
                    false,
                    proto = listOf("com.protos.ClassLongBitset.FIELD"),
                ),
            )

        val originalCode =
            """
            package com.example;

            class ClassIntBitset {
                int mField;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }

            class ClassLongBitset {
                int mField;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        val generatedCodeIntBitset =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}ClassIntBitset_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x80000000; }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ClassIntBitset_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1 << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ClassIntBitset_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.logChange(com.protos.ClassIntBitset.FIELD, mField);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ClassIntBitset_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Integer.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 31: ${'$'}ChangeLog_writer.logChange(com.protos.ClassIntBitset.FIELD, mField); break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private int ${'$'}ChangeLog_bitset = 0x80000000;
            """
                .trimIndent()

        val generatedCodeLongBitset =
            """
            /** @hide */
            public final boolean ${'$'}ChangeLog_com${'$'}example${'$'}ClassLongBitset_updateDirtyState(boolean ${'$'}ChangeLog_forceDirty) {
                if (${'$'}ChangeLog_forceDirty) { ${'$'}ChangeLog_bitset |= 0x100000000L; }
                return ${'$'}ChangeLog_bitset != 0;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ClassLongBitset_setDirty(int fieldId) {
                ${'$'}ChangeLog_bitset |= 1L << fieldId;
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ClassLongBitset_logAll(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                ${'$'}ChangeLog_bitset = 0;
                ${'$'}ChangeLog_writer.logChange(com.protos.ClassLongBitset.FIELD, mField);
            }
            /** @hide */
            public final void ${'$'}ChangeLog_com${'$'}example${'$'}ClassLongBitset_logChanges(android.tracing.ChangeLoggingWriter ${'$'}ChangeLog_writer) {
                while (${'$'}ChangeLog_bitset != 0) {
                    int ${'$'}ChangeLog_fieldId = Long.numberOfTrailingZeros(${'$'}ChangeLog_bitset);
                    ${'$'}ChangeLog_bitset &= (${'$'}ChangeLog_bitset - 1);
                    switch(${'$'}ChangeLog_fieldId) {
                        case 32: ${'$'}ChangeLog_writer.logChange(com.protos.ClassLongBitset.FIELD, mField); break;
                        default: throw new AssertionError("Unknown field: " + ${'$'}ChangeLog_fieldId);
                    }
                }
            }
            private long ${'$'}ChangeLog_bitset = 0x100000000L;
            """
                .trimIndent()

        checkGeneratedCode(
            originalCode,
            fields,
            types,
            listOf(generatedCodeIntBitset, generatedCodeLongBitset),
        )
    }

    @Test(expected = IllegalStateException::class)
    fun bitsetLargerThan64BitsIsNotSupported() {
        val types = listOf(TrackedType(classFqn = "com.example.Class65BitsBitset"))

        val fields =
            listOf(
                TrackedField(
                    "com.example.Class65BitsBitset",
                    "mField",
                    64,
                    "int",
                    false,
                    proto = listOf("com.protos.ClassIntBitset.FIELD"),
                )
            )

        val originalCode =
            """
            package com.example;

            class Class65BitsBitset {
                int mField;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        checkGeneratedCode(originalCode, fields, types, listOf())
    }

    @Test(expected = IllegalArgumentException::class)
    fun missingAutogenPlaceholderCommentThrows() {
        val types = listOf(TrackedType(classFqn = "com.example.MyClass"))

        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mField0",
                    0,
                    "int",
                    isNested = false,
                    proto = listOf("com.protos.MyClass.FIELD_0"),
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

        checkGeneratedCode(originalCode, fields, types, "")
    }

    @Test
    fun nonInstrumentableClassRemainsUnchanged() {
        val types = listOf(TrackedType(classFqn = "com.example.MyClass"))
        val fields =
            listOf(
                TrackedField(
                    "com.example.MyClass",
                    "mField0",
                    0,
                    "int",
                    isNested = false,
                    proto = listOf("com.protos.MyClass.FIELD_0"),
                    isFinal = true,
                )
            )
        val originalCode =
            """
            package com.example;
            class MyClass {
                int mField0;
                // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
            }
            """
                .trimIndent()

        checkGeneratedCode(
            originalCode,
            fields,
            types,
            expectedGeneratedCode = emptyList(),
            nonInstrumentableClasses = listOf("com.example.MyClass"),
        )
    }

    private fun checkGeneratedCode(
        originalCode: String,
        fields: List<TrackedField>,
        types: List<TrackedType>,
        expectedGeneratedCode: String,
    ) {
        checkGeneratedCode(originalCode, fields, types, listOf(expectedGeneratedCode))
    }

    private fun checkGeneratedCode(
        originalCode: String,
        fields: List<TrackedField>,
        types: List<TrackedType>,
        expectedGeneratedCode: List<String>,
        nonInstrumentableClasses: List<String> = emptyList(),
    ) {
        try {
            val psiFile = setUpTestEnvironment(originalCode)

            val graph = TrackedGraph(types, fields, nonInstrumentableClasses)
            ImmutabilityAnalyzer().analyze(graph)
            val changes = DeclarationsInjector(graph).inject(psiFile)
            val sortedChanges = changes.sortedBy { it.startOffset }

            assertThat(sortedChanges.size).isEqualTo(expectedGeneratedCode.size)
            for (i in sortedChanges.indices) {
                val actual = normalizeWhitespace(sortedChanges[i].newText)
                val expected = normalizeWhitespace(expectedGeneratedCode[i])
                assertThat(actual).isEqualTo(expected)
            }
        } finally {
            cleanUpTestEnvironment()
        }
    }

    private fun normalizeWhitespace(text: String): String {
        return text.replace(Regex("\\s+"), " ").trim()
    }
}

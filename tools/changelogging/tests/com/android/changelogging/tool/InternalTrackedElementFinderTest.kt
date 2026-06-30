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
import org.junit.Assert.assertThrows
import org.junit.Test

class InternalTrackedElementFinderTest : TestBase() {
    @Test
    fun simpleField() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.SIMPLE_FIELD_0)
                int mSimpleField0;

                @TrackedField(proto = android.protos.WindowStateProto.SIMPLE_FIELD_1)
                int mSimpleField1;
            }
            """
                .trimIndent()

        val expectedFields =
            listOf(
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mSimpleField0",
                    0,
                    "int",
                    false,
                    proto = listOf("android.protos.WindowStateProto.SIMPLE_FIELD_0"),
                ),
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mSimpleField1",
                    1,
                    "int",
                    false,
                    proto = listOf("android.protos.WindowStateProto.SIMPLE_FIELD_1"),
                ),
            )
        val expectedTypes = listOf(TrackedType(classFqn = "com.android.server.wm.WindowState"))

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun nestedField() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.NESTED_FIELD)
                NestedType mNestedField;
            }
            """
                .trimIndent()

        val expectedFields =
            listOf(
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mNestedField",
                    0,
                    "com.android.server.wm.NestedType",
                    true,
                    proto = listOf("android.protos.WindowStateProto.NESTED_FIELD"),
                    nullable = true,
                )
            )
        val expectedTypes = listOf(TrackedType(classFqn = "com.android.server.wm.WindowState"))

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun detectsFinalAndNotNullableFields() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;
            import android.annotation.NonNull;

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.NESTED_FIELD)
                final NestedType mField0;

                @NonNull
                @TrackedField(proto = android.protos.WindowStateProto.NESTED_FIELD)
                NestedType mField1;
            }
            """
                .trimIndent()

        val expectedFields =
            listOf(
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mField0",
                    0,
                    "com.android.server.wm.NestedType",
                    proto = listOf("android.protos.WindowStateProto.NESTED_FIELD"),
                    isNested = true,
                    nullable = false,
                    isFinal = true,
                ),
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mField1",
                    1,
                    "com.android.server.wm.NestedType",
                    proto = listOf("android.protos.WindowStateProto.NESTED_FIELD"),
                    isNested = true,
                    nullable = false,
                    isFinal = false,
                ),
            )
        val expectedTypes = listOf(TrackedType(classFqn = "com.android.server.wm.WindowState"))

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun fieldWithInnerClassType() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;
            import com.android.server.wm.OuterClass;

            class WindowState {
                @TrackedField(proto = android.proto.WindowStateProto.SCOPED_FIELD)
                OuterClass.InnerClass mScopedField;
            }
            """
                .trimIndent()

        val expectedFields =
            listOf(
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mScopedField",
                    0,
                    "com.android.server.wm.OuterClass.InnerClass",
                    isNested = true,
                    collectionType = CollectionType.NONE,
                    proto = listOf("android.proto.WindowStateProto.SCOPED_FIELD"),
                    nullable = true,
                )
            )
        val expectedTypes = listOf(TrackedType(classFqn = "com.android.server.wm.WindowState"))

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun collections() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;
            import java.util.List;
            import java.util.ArrayList;

            class WindowState {
                @TrackedField(proto = android.proto.WindowStateProto.LIST_OBJECT)
                List<Object> mListObject;

                @TrackedField(proto = android.proto.WindowStateProto.ARRAYLIST_OBJECT)
                ArrayList<Object> mArrayListObject;

                @TrackedField(proto = android.proto.WindowStateProto.ARRAY_INT)
                int[] mArrayInt;

                @TrackedField(proto = android.proto.WindowStateProto.ARRAY_OBJECT)
                Object[] mArrayObject;

                @TrackedField(proto = android.proto.WindowStateProto.SPARSE_ARRAY_OBJECT)
                android.util.SparseArray<Object> mSparseArrayObject;
            }
            """
                .trimIndent()

        val expectedFields =
            listOf(
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mListObject",
                    0,
                    "java.lang.Object",
                    isNested = true,
                    collectionType = CollectionType.LIST,
                    proto = listOf("android.proto.WindowStateProto.LIST_OBJECT"),
                    nullable = true,
                ),
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mArrayListObject",
                    1,
                    "java.lang.Object",
                    isNested = true,
                    collectionType = CollectionType.LIST,
                    proto = listOf("android.proto.WindowStateProto.ARRAYLIST_OBJECT"),
                    nullable = true,
                ),
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mArrayInt",
                    2,
                    "int",
                    isNested = false,
                    collectionType = CollectionType.ARRAY,
                    proto = listOf("android.proto.WindowStateProto.ARRAY_INT"),
                    nullable = true,
                ),
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mArrayObject",
                    3,
                    "java.lang.Object",
                    isNested = true,
                    collectionType = CollectionType.ARRAY,
                    proto = listOf("android.proto.WindowStateProto.ARRAY_OBJECT"),
                    nullable = true,
                ),
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mSparseArrayObject",
                    4,
                    "java.lang.Object",
                    isNested = true,
                    collectionType = CollectionType.SPARSE_ARRAY,
                    proto = listOf("android.proto.WindowStateProto.SPARSE_ARRAY_OBJECT"),
                    nullable = true,
                ),
            )

        val expectedTypes = listOf(TrackedType(classFqn = "com.android.server.wm.WindowState"))

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun genericCollection() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;
            import java.util.List;

            class WindowContainer<E extends WindowContainer> {
                @TrackedField(proto = android.protos.WindowStateProto.FIELD_ID)
                List<E> mCollection;
            }
            """
                .trimIndent()

        val expectedFields =
            listOf(
                TrackedField(
                    "com.android.server.wm.WindowContainer",
                    "mCollection",
                    0,
                    "E",
                    true,
                    nullable = true,
                    collectionType = CollectionType.LIST,
                    proto = listOf("android.protos.WindowStateProto.FIELD_ID"),
                )
            )

        val expectedTypes = listOf(TrackedType(classFqn = "com.android.server.wm.WindowContainer"))

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun fieldWithProtoInlined() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;

            class WindowState {
                @TrackedField(isProtoInlined = true)
                NestedType mField;
            }
            """
                .trimIndent()

        val expectedFields =
            listOf(
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mField",
                    0,
                    "com.android.server.wm.NestedType",
                    true,
                    proto = emptyList(),
                    isProtoInlined = true,
                    nullable = true,
                )
            )

        val expectedTypes = listOf(TrackedType(classFqn = "com.android.server.wm.WindowState"))

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun fieldPolymorphic() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;

            interface AnimationSpec {}

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.ANIMATION_SPEC, isPolymorphic = true)
                AnimationSpec mAnimation1;

                @TrackedField(isPolymorphic = true)
                AnimationSpec mAnimation2;
            }
            """
                .trimIndent()

        val expectedFields =
            listOf(
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mAnimation1",
                    0,
                    "com.android.server.wm.AnimationSpec",
                    true,
                    proto = listOf("android.protos.WindowStateProto.ANIMATION_SPEC"),
                    isPolymorphic = true,
                    nullable = true,
                ),
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mAnimation2",
                    1,
                    "com.android.server.wm.AnimationSpec",
                    true,
                    proto = emptyList(),
                    isPolymorphic = true,
                    nullable = true,
                ),
            )

        val expectedTypes = listOf(TrackedType(classFqn = "com.android.server.wm.WindowState"))

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun fieldWithBothProtoAndInlinedThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;

            class WindowState {
                @TrackedField(isProtoInlined = true, proto = {android.protos.WindowStateProto.SIMPLE_FIELD_0})
                NestedType mInlineField;
            }
            """
                .trimIndent()

        checkThrows(code, "Cannot specify both \"isProtoInlined\" and a proto path")
    }

    @Test
    fun fieldWithBothInlinedAndPolymorphicThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;

            class WindowState {
                @TrackedField(isProtoInlined = true, isPolymorphic = true)
                NestedType mInlineField;
            }
            """
                .trimIndent()

        checkThrows(code, "Cannot specify both \"isProtoInlined\" and \"isPolymorphic\"")
    }

    @Test
    fun trackedType() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedType;

            @TrackedType
            class ClassWithoutParent {}

            @TrackedType(parentProto = android.protos.WindowStateProto.WINDOW_CONTAINER)
            class DerivedClass extends WindowContainer {}

            @TrackedType(isParentProtoInlined = true)
            class DerivedClassWithInlinedParentProto extends WindowContainer {}

            @TrackedType(entryPointProto = android.protos.ENTRY_POINT)
            class ClassWithEntryPointProto {}

            @TrackedType
            interface MyInterface {}

            @TrackedType(isPolymorphic = true)
            class ExplicitPolymorphic {}
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                TrackedType("com.android.server.wm.ClassWithoutParent"),
                TrackedType(
                    "com.android.server.wm.DerivedClass",
                    "com.android.server.wm.WindowContainer",
                    trackedParent =
                        TrackedParent.Proto(
                            0,
                            listOf("android.protos.WindowStateProto.WINDOW_CONTAINER"),
                        ),
                ),
                TrackedType(
                    "com.android.server.wm.DerivedClassWithInlinedParentProto",
                    "com.android.server.wm.WindowContainer",
                    trackedParent = TrackedParent.Inlined(0),
                ),
                TrackedType(
                    "com.android.server.wm.ClassWithEntryPointProto",
                    entryPointProto = listOf("android.protos.ENTRY_POINT"),
                    isPolymorphic = true,
                ),
                TrackedType("com.android.server.wm.MyInterface"),
                TrackedType("com.android.server.wm.ExplicitPolymorphic", isPolymorphic = true),
            )

        check(code, emptyList(), expectedTypes)
    }

    @Test
    fun trackedTypeWithBothParentProtoAndInlinedThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedType;

            @TrackedType(parentProto = android.protos.WindowStateProto.WINDOW_CONTAINER, isParentProtoInlined = true)
            class DerivedClass extends WindowContainer {}
            """
                .trimIndent()

        checkThrows(
            code,
            "Cannot specify \"isParentProtoInlined = true\" and a non-empty \"parentProto\" path",
        )
    }

    @Test
    fun trackedTypeWithParentProtoButNoParentClassThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedType;

            @TrackedType(parentProto = android.protos.WindowStateProto.WINDOW_CONTAINER)
            class NotADerivedClass {}
            """
                .trimIndent()

        checkThrows(
            code,
            "Cannot specify \"parentProto\" or \"isParentProtoInlined\" on a class without parent",
        )
    }

    @Test
    fun trackedTypeWithParentProtoInlinedButNoParentClassThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedType;

            @TrackedType(isParentProtoInlined = true)
            class NotADerivedClass {}
            """
                .trimIndent()

        checkThrows(
            code,
            "Cannot specify \"parentProto\" or \"isParentProtoInlined\" on a class without parent",
        )
    }

    @Test
    fun trackedTypeWithEntryPointProtoAndPolymorphicFalseThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedType;

            @TrackedType(entryPointProto = android.protos.ENTRY_POINT, isPolymorphic = false)
            class InvalidPolymorphism {}
            """
                .trimIndent()

        checkThrows(
            code,
            "Unexpected \"isPolymorphic = false\". Specifying entryPointProto implies \"isPolymorphic = true\"",
        )
    }

    @Test
    fun staticallyImportedProtoFieldId() {
        val code =
            """
            package com.android.server.wm;

            import static android.protos.WindowStateProto.SIMPLE_PROTO_FIELD_0;
            import android.annotation.TrackedField;

            class WindowState {
                @TrackedField(proto = SIMPLE_PROTO_FIELD_0)
                int mSimpleField0;
            }
            """
                .trimIndent()

        val expectedFields =
            listOf(
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mSimpleField0",
                    0,
                    "int",
                    false,
                    proto = listOf("android.protos.WindowStateProto.SIMPLE_PROTO_FIELD_0"),
                )
            )
        val expectedTypes = listOf(TrackedType(classFqn = "com.android.server.wm.WindowState"))

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun inlinedProto() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;

            class WindowState {
                @TrackedField(isProtoInlined = true)
                NestedType mInlineField;
            }
            """
                .trimIndent()

        val expectedFields =
            listOf(
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mInlineField",
                    0,
                    "com.android.server.wm.NestedType",
                    true,
                    proto = emptyList(),
                    isProtoInlined = true,
                    nullable = true,
                )
            )
        val expectedTypes = listOf(TrackedType(classFqn = "com.android.server.wm.WindowState"))

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun missingBothProtoAndInlineProtoThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;

            class WindowState {
                @TrackedField
                NestedType mInlineField;
            }
            """
                .trimIndent()

        checkThrows(
            code,
            "Should specify at least one of \"isProtoInlined\", \"isPolymorphic\" or a proto path",
        )
    }

    @Test
    fun nonNestedFieldWithInlineProtoThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;

            class WindowState {
                @TrackedField(isProtoInlined = true)
                int mInlineField;
            }
            """
                .trimIndent()

        checkThrows(
            code,
            "\"isProtoInlined = true\" is not compatible with primitive (non-nested) types",
        )
    }

    @Test
    fun arrayOfProtoFields() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;

            @TrackedType(entryPointProto = {android.protos.WindowStateProto.ENTRY_WRAP, android.protos.WindowStateProto.ANOTHER_WRAP}, parentProto = {android.protos.WindowStateProto.PARENT_WRAP, android.protos.WindowStateProto.PARENT_FIELD})
            class WindowState extends WindowContainer {
                @TrackedField(proto = {android.protos.WindowStateProto.WRAP, android.protos.WindowStateProto.SIMPLE_FIELD_0})
                int mSimpleField0;
            }
            """
                .trimIndent()

        val expectedFields =
            listOf(
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mSimpleField0",
                    1,
                    "int",
                    false,
                    proto =
                        listOf(
                            "android.protos.WindowStateProto.WRAP",
                            "android.protos.WindowStateProto.SIMPLE_FIELD_0",
                        ),
                )
            )
        val expectedTypes =
            listOf(
                TrackedType(
                    "com.android.server.wm.WindowState",
                    "com.android.server.wm.WindowContainer",
                    entryPointProto =
                        listOf(
                            "android.protos.WindowStateProto.ENTRY_WRAP",
                            "android.protos.WindowStateProto.ANOTHER_WRAP",
                        ),
                    isPolymorphic = true,
                    trackedParent =
                        TrackedParent.Proto(
                            0,
                            listOf(
                                "android.protos.WindowStateProto.PARENT_WRAP",
                                "android.protos.WindowStateProto.PARENT_FIELD",
                            ),
                        ),
                )
            )

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun transformAttribute() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.SIMPLE_FIELD, transform = TrackedField.Transform.IDENTITY_HASH)
                Object mObject;
            }
            """
                .trimIndent()

        val expectedFields =
            listOf(
                TrackedField(
                    "com.android.server.wm.WindowState",
                    "mObject",
                    0,
                    "java.lang.Object",
                    isNested = false,
                    proto = listOf("android.protos.WindowStateProto.SIMPLE_FIELD"),
                    nullable = true,
                    transform = TransformType.IDENTITY_HASH_CODE,
                )
            )
        val expectedTypes = listOf(TrackedType(classFqn = "com.android.server.wm.WindowState"))

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun assignedIdsAreContiguousAndDoNotClash() {
        val code =
            """
            package com.example;

            import android.annotation.TrackedField;
            import android.annotation.TrackedType;

            @TrackedType
            class OuterClass {
                @TrackedField(proto = android.protos.OuterClassProto.FIELD)
                int mOuterField;

                @TrackedType
                public class InnerClass {
                    @TrackedField(proto = android.protos.InnerClassProto.FIELD1)
                    int mInnerField1;

                    @TrackedField(proto = android.protos.InnerClassProto.FIELD2)
                    int mInnerField2;
                }
            }
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                TrackedType(classFqn = "com.example.OuterClass"),
                TrackedType(classFqn = "com.example.OuterClass.InnerClass"),
            )

        val expectedFields =
            listOf(
                TrackedField(
                    "com.example.OuterClass",
                    "mOuterField",
                    0,
                    "int",
                    proto = listOf("android.protos.OuterClassProto.FIELD"),
                ),
                TrackedField(
                    "com.example.OuterClass.InnerClass",
                    "mInnerField1",
                    0,
                    "int",
                    proto = listOf("android.protos.InnerClassProto.FIELD1"),
                ),
                TrackedField(
                    "com.example.OuterClass.InnerClass",
                    "mInnerField2",
                    1,
                    "int",
                    proto = listOf("android.protos.InnerClassProto.FIELD2"),
                ),
            )

        check(code, expectedFields, expectedTypes)
    }

    @Test
    fun unsupportedJavaUtilCollectionThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;
            import java.util.HashSet;

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.FIELD_ID)
                HashSet<String> mCollection;
            }
            """
                .trimIndent()

        checkThrows(code, "Unsupported collection type: java.util.HashSet")
    }

    @Test
    fun unsupportedCustomJavaUtilCollectionThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;
            import java.util.List;

            class MyList<E> implements List<E> {}

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.FIELD_ID)
                MyList<String> mCustomList;
            }
            """
                .trimIndent()

        checkThrows(code, "Unsupported collection type: com.android.server.wm.MyList")
    }

    @Test
    fun unsupportedAndroidUtilCollectionThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;
            import android.util.SparseBooleanArray;

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.FIELD_ID)
                SparseBooleanArray mArray;
            }
            """
                .trimIndent()

        checkThrows(code, "Unsupported collection type: android.util.SparseBooleanArray")
    }

    @Test
    fun unsupportedCustomAndroidUtilCollectionThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;
            import android.util.SparseBooleanArray;

            class MyArray extends SparseBooleanArray {}

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.FIELD_ID)
                MyArray mArray;
            }
            """
                .trimIndent()

        checkThrows(code, "Unsupported collection type: com.android.server.wm.MyArray")
    }

    // Generic fields (simple fields, not collections) are currently not supported. The AST/PSI
    // analysis pass currently extracts the generic type at the declaration site (e.g. "E").
    // However, the "mutation instrumentation" pass, would need the actual type at the mutation
    // site, in order to declare the backup variable.
    @Test
    fun unsupportedGenericFieldThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.annotation.TrackedField;

            class WindowContainer<E extends WindowContainer> {
                @TrackedField(proto = android.protos.WindowStateProto.FIELD_ID)
                E mField;
            }
            """
                .trimIndent()

        checkThrows(code, "Generic types are not supported: E")
    }

    private fun check(
        code: String,
        expectedFields: List<TrackedField> = emptyList(),
        expectedTypes: List<TrackedType> = emptyList(),
    ) {
        try {
            val psiFile = setUpTestEnvironment(code)
            val (actualFields, actualTypes) = InternalTrackedElementFinder().find(psiFile)
            assertThat(actualFields).isEqualTo(expectedFields)
            assertThat(actualTypes).isEqualTo(expectedTypes)
        } finally {
            cleanUpTestEnvironment()
        }
    }

    private fun checkThrows(code: String, expectedMessage: String) {
        try {
            val psiFile = setUpTestEnvironment(code)
            val exception =
                assertThrows(IllegalArgumentException::class.java) {
                    InternalTrackedElementFinder().find(psiFile)
                }
            assertThat(exception).hasMessageThat().contains(expectedMessage)
        } finally {
            cleanUpTestEnvironment()
        }
    }
}

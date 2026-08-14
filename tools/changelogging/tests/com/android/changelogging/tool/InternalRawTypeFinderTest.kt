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

class InternalRawTypeFinderTest : TestBase() {
    @Test
    fun simpleField() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.SIMPLE_FIELD_0)
                int mSimpleField0;

                @TrackedField(proto = android.protos.WindowStateProto.SIMPLE_FIELD_1)
                int mSimpleField1;
            }
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field(
                                "mSimpleField0",
                                "int",
                                false,
                                proto = listOf("android.protos.WindowStateProto.SIMPLE_FIELD_0"),
                            ),
                            RawType.Field(
                                "mSimpleField1",
                                "int",
                                false,
                                proto = listOf("android.protos.WindowStateProto.SIMPLE_FIELD_1"),
                            ),
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun nestedField() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.NESTED_FIELD)
                NestedType mNestedField;
            }
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field(
                                "mNestedField",
                                "com.android.server.wm.NestedType",
                                true,
                                proto = listOf("android.protos.WindowStateProto.NESTED_FIELD"),
                                nullable = true,
                            )
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun detectsFinalAndNotNullableFields() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;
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

        val expectedTypes =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field(
                                "mField0",
                                "com.android.server.wm.NestedType",
                                proto = listOf("android.protos.WindowStateProto.NESTED_FIELD"),
                                isNested = true,
                                nullable = false,
                                isFinal = true,
                            ),
                            RawType.Field(
                                "mField1",
                                "com.android.server.wm.NestedType",
                                proto = listOf("android.protos.WindowStateProto.NESTED_FIELD"),
                                isNested = true,
                                nullable = false,
                                isFinal = false,
                            ),
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun fieldWithInnerClassType() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;
            import com.android.server.wm.OuterClass;

            class WindowState {
                @TrackedField(proto = android.proto.WindowStateProto.SCOPED_FIELD)
                OuterClass.InnerClass mScopedField;
            }
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field(
                                "mScopedField",
                                "com.android.server.wm.OuterClass.InnerClass",
                                isNested = true,
                                collectionType = CollectionType.NONE,
                                proto = listOf("android.proto.WindowStateProto.SCOPED_FIELD"),
                                nullable = true,
                            )
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun collections() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;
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

        val expectedTypes =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field(
                                "mListObject",
                                "java.lang.Object",
                                isNested = true,
                                collectionType = CollectionType.LIST,
                                proto = listOf("android.proto.WindowStateProto.LIST_OBJECT"),
                                nullable = true,
                            ),
                            RawType.Field(
                                "mArrayListObject",
                                "java.lang.Object",
                                isNested = true,
                                collectionType = CollectionType.LIST,
                                proto = listOf("android.proto.WindowStateProto.ARRAYLIST_OBJECT"),
                                nullable = true,
                            ),
                            RawType.Field(
                                "mArrayInt",
                                "int",
                                isNested = false,
                                collectionType = CollectionType.ARRAY,
                                proto = listOf("android.proto.WindowStateProto.ARRAY_INT"),
                                nullable = true,
                            ),
                            RawType.Field(
                                "mArrayObject",
                                "java.lang.Object",
                                isNested = true,
                                collectionType = CollectionType.ARRAY,
                                proto = listOf("android.proto.WindowStateProto.ARRAY_OBJECT"),
                                nullable = true,
                            ),
                            RawType.Field(
                                "mSparseArrayObject",
                                "java.lang.Object",
                                isNested = true,
                                collectionType = CollectionType.SPARSE_ARRAY,
                                proto =
                                    listOf("android.proto.WindowStateProto.SPARSE_ARRAY_OBJECT"),
                                nullable = true,
                            ),
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun genericCollection() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;
            import java.util.List;

            class WindowContainer<E extends WindowContainer> {
                @TrackedField(proto = android.protos.WindowStateProto.FIELD_ID)
                List<E> mCollection;
            }
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowContainer",
                    fields =
                        listOf(
                            RawType.Field(
                                "mCollection",
                                "E",
                                true,
                                nullable = true,
                                collectionType = CollectionType.LIST,
                                proto = listOf("android.protos.WindowStateProto.FIELD_ID"),
                            )
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun fieldWithProtoInlined() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;

            class WindowState {
                @TrackedField(isProtoInlined = true)
                NestedType mField;
            }
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field(
                                "mField",
                                "com.android.server.wm.NestedType",
                                true,
                                proto = emptyList(),
                                isProtoInlined = true,
                                nullable = true,
                            )
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun fieldPolymorphic() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;

            interface AnimationSpec {}

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.ANIMATION_SPEC)
                AnimationSpec mAnimation1;

                @TrackedField
                AnimationSpec mAnimation2;
            }
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field(
                                "mAnimation1",
                                "com.android.server.wm.AnimationSpec",
                                true,
                                proto = listOf("android.protos.WindowStateProto.ANIMATION_SPEC"),
                                nullable = true,
                            ),
                            RawType.Field(
                                "mAnimation2",
                                "com.android.server.wm.AnimationSpec",
                                true,
                                proto = emptyList(),
                                nullable = true,
                            ),
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun fieldWithBothProtoAndInlinedThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;

            class WindowState {
                @TrackedField(isProtoInlined = true, proto = {android.protos.WindowStateProto.SIMPLE_FIELD_0})
                NestedType mInlineField;
            }
            """
                .trimIndent()

        checkThrows(code, "Cannot specify both \"isProtoInlined\" and a proto path")
    }

    @Test
    fun trackedType() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedType;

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
                RawType("com.android.server.wm.ClassWithoutParent"),
                RawType(
                    "com.android.server.wm.DerivedClass",
                    parentClassFqn = "com.android.server.wm.WindowContainer",
                    parent =
                        RawType.Parent.Proto(
                            listOf("android.protos.WindowStateProto.WINDOW_CONTAINER")
                        ),
                ),
                RawType(
                    "com.android.server.wm.DerivedClassWithInlinedParentProto",
                    parentClassFqn = "com.android.server.wm.WindowContainer",
                    parent = RawType.Parent.Inlined,
                ),
                RawType(
                    "com.android.server.wm.ClassWithEntryPointProto",
                    entryPointProto = listOf("android.protos.ENTRY_POINT"),
                    isPolymorphic = true,
                ),
                RawType("com.android.server.wm.MyInterface"),
                RawType("com.android.server.wm.ExplicitPolymorphic", isPolymorphic = true),
            )

        check(code, expectedTypes)
    }

    @Test
    fun trackedTypeWithBothParentProtoAndInlinedThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedType;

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

            import android.tracing.changelogging.TrackedType;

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

            import android.tracing.changelogging.TrackedType;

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

            import android.tracing.changelogging.TrackedType;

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
            import android.tracing.changelogging.TrackedField;

            class WindowState {
                @TrackedField(proto = SIMPLE_PROTO_FIELD_0)
                int mSimpleField0;
            }
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field(
                                "mSimpleField0",
                                "int",
                                false,
                                proto =
                                    listOf("android.protos.WindowStateProto.SIMPLE_PROTO_FIELD_0"),
                            )
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun inlinedProto() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;

            class WindowState {
                @TrackedField(isProtoInlined = true)
                NestedType mInlineField;
            }
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field(
                                "mInlineField",
                                "com.android.server.wm.NestedType",
                                true,
                                proto = emptyList(),
                                isProtoInlined = true,
                                nullable = true,
                            )
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun nonNestedFieldWithInlineProtoThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;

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

            import android.tracing.changelogging.TrackedField;
            import android.tracing.changelogging.TrackedType;

            @TrackedType(entryPointProto = {android.protos.WindowStateProto.ENTRY_WRAP, android.protos.WindowStateProto.ANOTHER_WRAP}, parentProto = {android.protos.WindowStateProto.PARENT_WRAP, android.protos.WindowStateProto.PARENT_FIELD})
            class WindowState extends WindowContainer {
                @TrackedField(proto = {android.protos.WindowStateProto.WRAP, android.protos.WindowStateProto.SIMPLE_FIELD_0})
                int mSimpleField0;
            }
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                RawType(
                    "com.android.server.wm.WindowState",
                    parentClassFqn = "com.android.server.wm.WindowContainer",
                    entryPointProto =
                        listOf(
                            "android.protos.WindowStateProto.ENTRY_WRAP",
                            "android.protos.WindowStateProto.ANOTHER_WRAP",
                        ),
                    isPolymorphic = true,
                    parent =
                        RawType.Parent.Proto(
                            listOf(
                                "android.protos.WindowStateProto.PARENT_WRAP",
                                "android.protos.WindowStateProto.PARENT_FIELD",
                            )
                        ),
                    fields =
                        listOf(
                            RawType.Field(
                                "mSimpleField0",
                                "int",
                                false,
                                proto =
                                    listOf(
                                        "android.protos.WindowStateProto.WRAP",
                                        "android.protos.WindowStateProto.SIMPLE_FIELD_0",
                                    ),
                            )
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun transformAttribute() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;

            class WindowState {
                @TrackedField(proto = android.protos.WindowStateProto.SIMPLE_FIELD, transform = TrackedField.Transform.IDENTITY_HASH)
                Object mObject;
            }
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    fields =
                        listOf(
                            RawType.Field(
                                "mObject",
                                "java.lang.Object",
                                isNested = false,
                                proto = listOf("android.protos.WindowStateProto.SIMPLE_FIELD"),
                                nullable = true,
                                transform = TransformType.IDENTITY_HASH_CODE,
                            )
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun assignedIdsAreContiguousAndDoNotClash() {
        val code =
            """
            package com.example;

            import android.tracing.changelogging.TrackedField;
            import android.tracing.changelogging.TrackedType;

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
                RawType(
                    classFqn = "com.example.OuterClass",
                    fields =
                        listOf(
                            RawType.Field(
                                "mOuterField",
                                "int",
                                proto = listOf("android.protos.OuterClassProto.FIELD"),
                            )
                        ),
                ),
                RawType(
                    classFqn = "com.example.OuterClass.InnerClass",
                    fields =
                        listOf(
                            RawType.Field(
                                "mInnerField1",
                                "int",
                                proto = listOf("android.protos.InnerClassProto.FIELD1"),
                            ),
                            RawType.Field(
                                "mInnerField2",
                                "int",
                                proto = listOf("android.protos.InnerClassProto.FIELD2"),
                            ),
                        ),
                ),
            )

        check(code, expectedTypes)
    }

    @Test
    fun unsupportedJavaUtilCollectionThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedField;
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

            import android.tracing.changelogging.TrackedField;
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

            import android.tracing.changelogging.TrackedField;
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

            import android.tracing.changelogging.TrackedField;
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

            import android.tracing.changelogging.TrackedField;

            class WindowContainer<E extends WindowContainer> {
                @TrackedField(proto = android.protos.WindowStateProto.FIELD_ID)
                E mField;
            }
            """
                .trimIndent()

        checkThrows(code, "Generic types are not supported: E")
    }

    @Test
    fun typeWithIdentityHashProtoAttribute() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedType;

            @TrackedType(
                identityHashProto = {
                    android.protos.WindowStateProto.IDENTIFIER,
                    android.protos.WindowStateProto.HASH_CODE
                }
            )
            class WindowState {
            }
            """
                .trimIndent()

        val expectedTypes =
            listOf(
                RawType(
                    classFqn = "com.android.server.wm.WindowState",
                    identityHashProto =
                        listOf(
                            "android.protos.WindowStateProto.IDENTIFIER",
                            "android.protos.WindowStateProto.HASH_CODE",
                        ),
                )
            )

        check(code, expectedTypes)
    }

    @Test
    fun interfaceWithIdentityHashProtoAttributeThrows() {
        val code =
            """
            package com.android.server.wm;

            import android.tracing.changelogging.TrackedType;

            @TrackedType(identityHashProto = android.protos.WindowStateProto.HASH_CODE)
            interface WindowState {
            }
            """
                .trimIndent()

        checkThrows(
            code,
            "Cannot specify \"identityHashProto\" on an interface: com.android.server.wm.WindowState",
        )
    }

    private fun check(code: String, expectedTypes: List<RawType> = emptyList()) {
        try {
            val psiFile = setUpTestEnvironment(code)
            val actualTypes = InternalRawTypeFinder().find(psiFile)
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
                    InternalRawTypeFinder().find(psiFile)
                }
            assertThat(exception).hasMessageThat().contains(expectedMessage)
        } finally {
            cleanUpTestEnvironment()
        }
    }
}

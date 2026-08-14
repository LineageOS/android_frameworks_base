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

class ImmutabilityAnalyzerTest {
    @Test
    fun classWithoutFieldsIsImmutable() {
        val types = listOf(RawType(classFqn = "com.example.MyClass"))

        val graph = runAnalysis(types)
        val clazz = requireNotNull(graph.getType("com.example.MyClass"))
        assertThat(clazz.isImmutable).isTrue()
    }

    @Test
    fun classWithFinalPrimitiveIsImmutable() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "mField",
                                isNested = false,
                                isFinal = true,
                            )
                        ),
                )
            )

        val graph = runAnalysis(types)

        val clazz = requireNotNull(graph.getType("com.example.MyClass"))
        val field = requireNotNull(graph.getField("com.example.MyClass", "mField"))

        assertThat(clazz.isImmutable).isTrue()
        assertThat(field.isImmutable).isTrue()
    }

    @Test
    fun classWithNonFinalPrimitiveIsMutable() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "mField",
                                isNested = false,
                                isFinal = false,
                            )
                        ),
                )
            )

        val graph = runAnalysis(types)

        val clazz = requireNotNull(graph.getType("com.example.MyClass"))
        val field = requireNotNull(graph.getField("com.example.MyClass", "mField"))

        assertThat(clazz.isImmutable).isFalse()
        assertThat(field.isImmutable).isFalse()
    }

    @Test
    fun classWithImmutableObjectIsImmutable() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ClassA",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ClassB",
                                fieldName = "mFieldA",
                                isNested = true,
                                isFinal = true,
                            )
                        ),
                ),
                RawType(classFqn = "com.example.ClassB"),
            )

        val graph = runAnalysis(types)

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mFieldA"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))

        assertThat(classA.isImmutable).isTrue()
        assertThat(fieldA.isImmutable).isTrue()
        assertThat(classB.isImmutable).isTrue()
    }

    @Test
    fun classWithMutableObjectIsMutable() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ClassA",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ClassB",
                                fieldName = "mFieldA",
                                isNested = true,
                                isFinal = true,
                            )
                        ),
                ),
                RawType(
                    classFqn = "com.example.ClassB",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "mFieldB",
                                isNested = false,
                                isFinal = false,
                            )
                        ),
                ),
            )

        val graph = runAnalysis(types)

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mFieldA"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))
        val fieldB = requireNotNull(graph.getField("com.example.ClassB", "mFieldB"))

        assertThat(classA.isImmutable).isFalse()
        assertThat(fieldA.isImmutable).isFalse()
        assertThat(classB.isImmutable).isFalse()
        assertThat(fieldB.isImmutable).isFalse()
    }

    @Test
    fun classWithDeeplyNestedFinalPrimitiveIsImmutable() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ClassA",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ClassB",
                                fieldName = "mFieldA",
                                isNested = true,
                                isFinal = true,
                            )
                        ),
                ),
                RawType(
                    classFqn = "com.example.ClassB",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "mFieldB",
                                isNested = false,
                                isFinal = true,
                            )
                        ),
                ),
            )

        val graph = runAnalysis(types)

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mFieldA"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))
        val fieldB = requireNotNull(graph.getField("com.example.ClassB", "mFieldB"))

        assertThat(classA.isImmutable).isTrue()
        assertThat(fieldA.isImmutable).isTrue()
        assertThat(classB.isImmutable).isTrue()
        assertThat(fieldB.isImmutable).isTrue()
    }

    @Test
    fun classWithDeeplyNestedNonFinalPrimitiveIsMutable() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ClassA",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ClassB",
                                fieldName = "mFieldA",
                                isNested = true,
                                isFinal = true,
                            )
                        ),
                ),
                RawType(
                    classFqn = "com.example.ClassB",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "mFieldB",
                                isNested = false,
                                isFinal = false,
                            )
                        ),
                ),
            )

        val graph = runAnalysis(types)

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mFieldA"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))
        val fieldB = requireNotNull(graph.getField("com.example.ClassB", "mFieldB"))

        assertThat(classA.isImmutable).isFalse()
        assertThat(fieldA.isImmutable).isFalse()
        assertThat(classB.isImmutable).isFalse()
        assertThat(fieldB.isImmutable).isFalse()
    }

    @Test
    fun classWithCollectionIsMutable() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.MyClass",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "mField",
                                isNested = false,
                                isFinal = true,
                                collectionType = CollectionType.LIST,
                            )
                        ),
                )
            )

        val graph = runAnalysis(types)

        val clazz = requireNotNull(graph.getType("com.example.MyClass"))
        val field = requireNotNull(graph.getField("com.example.MyClass", "mField"))

        assertThat(clazz.isImmutable).isFalse()
        assertThat(field.isImmutable).isFalse()
    }

    @Test
    fun subclassWithImmutableParentIsImmutable() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ParentClass",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "mField",
                                isNested = false,
                                isFinal = true,
                            )
                        ),
                ),
                RawType(
                    classFqn = "com.example.ChildClass",
                    parentClassFqn = "com.example.ParentClass",
                    parent = RawType.Parent.Inlined,
                ),
            )

        val graph = runAnalysis(types)

        val parentClass = requireNotNull(graph.getType("com.example.ParentClass"))
        val childClass = requireNotNull(graph.getType("com.example.ChildClass"))

        assertThat(parentClass.isImmutable).isTrue()
        assertThat(childClass.isImmutable).isTrue()
    }

    @Test
    fun subclassWithMutableParentIsMutable() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ParentClass",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "mField",
                                isNested = false,
                                isFinal = false,
                            )
                        ),
                ),
                RawType(
                    classFqn = "com.example.ChildClass",
                    parentClassFqn = "com.example.ParentClass",
                    parent = RawType.Parent.Inlined,
                ),
            )

        val graph = runAnalysis(types)

        val parentClass = requireNotNull(graph.getType("com.example.ParentClass"))
        val childClass = requireNotNull(graph.getType("com.example.ChildClass"))

        assertThat(parentClass.isImmutable).isFalse()
        assertThat(childClass.isImmutable).isFalse()
    }

    @Test
    fun classWithPolymorphicFieldIsMutable() {
        // For now, polymorphic fields are always considered mutable. However, if needed, we could
        // optimize this to search and analyze all possible concrete types for such field and check
        // whether they are all immutable.

        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ClassA",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.InterfaceB",
                                fieldName = "mField",
                                isNested = true,
                                isFinal = true,
                            )
                        ),
                ),
                RawType(classFqn = "com.example.InterfaceB", isPolymorphic = true),
            )

        val graph = runAnalysis(types)

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mField"))

        assertThat(classA.isImmutable).isFalse()
        assertThat(fieldA.isImmutable).isFalse()
    }

    @Test
    fun classWithImmutableSelfReferenceIsImmutable() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ClassA",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ClassA",
                                fieldName = "mField",
                                isNested = true,
                                isFinal = true,
                            )
                        ),
                )
            )

        val graph = runAnalysis(types)

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mField"))

        assertThat(classA.isImmutable).isTrue()
        assertThat(fieldA.isImmutable).isTrue()
    }

    @Test
    fun classWithMutableSelfReferenceIsMutable() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ClassA",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ClassA",
                                fieldName = "mField",
                                isNested = true,
                                isFinal = false,
                            )
                        ),
                )
            )

        val graph = runAnalysis(types)

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mField"))

        assertThat(classA.isImmutable).isFalse()
        assertThat(fieldA.isImmutable).isFalse()
    }

    @Test
    fun classWithImmutableCycleIsImmutable() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ClassA",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ClassB",
                                fieldName = "mFieldA",
                                isNested = true,
                                isFinal = true,
                            )
                        ),
                ),
                RawType(
                    classFqn = "com.example.ClassB",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ClassA",
                                fieldName = "mFieldB",
                                isNested = true,
                                isFinal = true,
                            )
                        ),
                ),
            )

        val graph = runAnalysis(types)

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mFieldA"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))
        val fieldB = requireNotNull(graph.getField("com.example.ClassB", "mFieldB"))

        assertThat(classA.isImmutable).isTrue()
        assertThat(fieldA.isImmutable).isTrue()
        assertThat(classB.isImmutable).isTrue()
        assertThat(fieldB.isImmutable).isTrue()
    }

    @Test
    fun classWithMutableCycleIsMutable1() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ClassA",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ClassB",
                                fieldName = "mFieldB",
                                isNested = true,
                                isFinal = true,
                            ),
                            RawType.Field(
                                fieldTypeFqn = "int",
                                fieldName = "mFieldMutableInt",
                                isNested = false,
                                isFinal = false,
                            ),
                        ),
                ),
                RawType(
                    classFqn = "com.example.ClassB",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ClassA",
                                fieldName = "mFieldA",
                                isNested = true,
                                isFinal = true,
                            )
                        ),
                ),
            )

        val graph = runAnalysis(types)

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mFieldB"))
        val fieldAMutableInt =
            requireNotNull(graph.getField("com.example.ClassA", "mFieldMutableInt"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))
        val fieldB = requireNotNull(graph.getField("com.example.ClassB", "mFieldA"))

        assertThat(classA.isImmutable).isFalse()
        assertThat(fieldA.isImmutable).isFalse()
        assertThat(fieldAMutableInt.isImmutable).isFalse()
        assertThat(classB.isImmutable).isFalse()
        assertThat(fieldB.isImmutable).isFalse()
    }

    @Test
    fun classWithMutableCycleIsMutable2() {
        val types =
            listOf(
                RawType(
                    classFqn = "com.example.ClassA",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ClassB",
                                fieldName = "mFieldB",
                                isNested = true,
                                isFinal = true,
                            )
                        ),
                ),
                RawType(
                    classFqn = "com.example.ClassB",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ClassA",
                                fieldName = "mFieldA",
                                isNested = true,
                                isFinal = false,
                            )
                        ),
                ),
            )

        val graph = runAnalysis(types)

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mFieldB"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))
        val fieldB = requireNotNull(graph.getField("com.example.ClassB", "mFieldA"))

        assertThat(classA.isImmutable).isFalse()
        assertThat(fieldA.isImmutable).isFalse()
        assertThat(classB.isImmutable).isFalse()
        assertThat(fieldB.isImmutable).isFalse()
    }

    @Test
    fun classContainingNonInstrumentablelImmutableTypeIsImmutable() {
        val nonInstrumentableType =
            NonInstrumentableType("com.example.ImmutableClass", ChangeTracking.Immutable)
        val type =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            fieldTypeFqn = "com.example.ImmutableClass",
                            fieldName = "mField",
                            isNested = true,
                            isFinal = true,
                        )
                    ),
            )

        val graph = runAnalysis(listOf(type), listOf(nonInstrumentableType))

        val classNonInstrumentableImmutable =
            requireNotNull(graph.getType("com.example.ImmutableClass"))
        val clazz = requireNotNull(graph.getType("com.example.MyClass"))
        val field = requireNotNull(graph.getField("com.example.MyClass", "mField"))

        assertThat(classNonInstrumentableImmutable.isImmutable).isTrue()
        assertThat(clazz.isImmutable).isTrue()
        assertThat(field.isImmutable).isTrue()
    }

    @Test
    fun classContainingNonInstrumentableMutableTypeIsMutable() {
        val nonInstrumentableType =
            NonInstrumentableType("com.example.MutableClass", ChangeTracking.DirtySet())
        val type =
            RawType(
                classFqn = "com.example.MyClass",
                fields =
                    listOf(
                        RawType.Field(
                            fieldTypeFqn = "com.example.MutableClass",
                            fieldName = "mField",
                            isNested = true,
                            isFinal = true,
                        )
                    ),
            )

        val graph = runAnalysis(listOf(type), listOf(nonInstrumentableType))

        val classNonInstrumentableMutable =
            requireNotNull(graph.getType("com.example.MutableClass"))
        val clazz = requireNotNull(graph.getType("com.example.MyClass"))
        val field = requireNotNull(graph.getField("com.example.MyClass", "mField"))

        assertThat(classNonInstrumentableMutable.isImmutable).isFalse()
        assertThat(clazz.isImmutable).isFalse()
        assertThat(field.isImmutable).isFalse()
    }

    @Test
    fun externalTypesAreAlwaysConsideredMutable() {
        val types =
            listOf(
                RawType(
                    "com.example.InternalClass",
                    fields =
                        listOf(
                            RawType.Field(
                                fieldTypeFqn = "com.example.ExternalClass",
                                fieldName = "mField",
                                isNested = true,
                                isFinal = true,
                            )
                        ),
                ),
                RawType("com.example.ExternalClass", isExternal = true),
            )

        val graph = runAnalysis(types)

        val internalClass = requireNotNull(graph.getType("com.example.InternalClass"))
        val field = requireNotNull(graph.getField("com.example.InternalClass", "mField"))
        val externalClass = requireNotNull(graph.getType("com.example.ExternalClass"))

        assertThat(externalClass.isImmutable).isFalse()
        assertThat(internalClass.isImmutable).isFalse()
        assertThat(field.isImmutable).isFalse()
    }

    @Test
    fun immutabilityOfNonInstrumentableTypesInConfig() {
        val graph = runAnalysis(emptyList(), Config.NON_INSTRUMENTABLE_TYPES)

        val insets = requireNotNull(graph.getType("android.graphics.Insets"))
        val rect = requireNotNull(graph.getType("android.graphics.Rect"))
        val point = requireNotNull(graph.getType("android.graphics.Point"))

        assertThat(insets.isImmutable).isTrue()
        assertThat(rect.isImmutable).isFalse()
        assertThat(point.isImmutable).isFalse()
    }

    private fun runAnalysis(
        types: List<RawType>,
        nonInstrumentableTypes: List<NonInstrumentableType> = emptyList(),
    ): TrackedGraph {
        val graph = TrackedGraph(types, nonInstrumentableTypes)
        PolymorphismAnalyzer().analyze(graph)
        ImmutabilityAnalyzer().analyze(graph)
        return graph
    }
}

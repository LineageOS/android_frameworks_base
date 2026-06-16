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
        val rawClass = TrackedType(classFqn = "com.example.MyClass")
        val graph = runAnalysis(listOf(rawClass), emptyList())
        val clazz = requireNotNull(graph.getType("com.example.MyClass"))
        assertThat(clazz.isImmutable).isTrue()
    }

    @Test
    fun classWithFinalPrimitiveIsImmutable() {
        val rawClass = TrackedType(classFqn = "com.example.MyClass")
        val rawField =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.MyClass",
                fieldTypeFqn = "int",
                fieldName = "mField",
                isNested = false,
                isFinal = true,
            )

        val graph = runAnalysis(listOf(rawClass), listOf(rawField))

        val clazz = requireNotNull(graph.getType("com.example.MyClass"))
        val field = requireNotNull(graph.getField("com.example.MyClass", "mField"))

        assertThat(clazz.isImmutable).isTrue()
        assertThat(field.isImmutable).isTrue()
    }

    @Test
    fun classWithNonFinalPrimitiveIsMutable() {
        val rawClass = TrackedType(classFqn = "com.example.MyClass")
        val rawField =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.MyClass",
                fieldTypeFqn = "int",
                fieldName = "mField",
                isNested = false,
                isFinal = false,
            )

        val graph = runAnalysis(listOf(rawClass), listOf(rawField))

        val clazz = requireNotNull(graph.getType("com.example.MyClass"))
        val field = requireNotNull(graph.getField("com.example.MyClass", "mField"))

        assertThat(clazz.isImmutable).isFalse()
        assertThat(field.isImmutable).isFalse()
    }

    @Test
    fun classWithImmutableObjectIsImmutable() {
        val rawClassA = TrackedType(classFqn = "com.example.ClassA")
        val rawFieldA =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassA",
                fieldTypeFqn = "com.example.ClassB",
                fieldName = "mField",
                isNested = true,
                isFinal = true,
            )
        val rawClassB = TrackedType(classFqn = "com.example.ClassB")

        val graph = runAnalysis(listOf(rawClassA, rawClassB), listOf(rawFieldA))

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mField"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))

        assertThat(classA.isImmutable).isTrue()
        assertThat(fieldA.isImmutable).isTrue()
        assertThat(classB.isImmutable).isTrue()
    }

    @Test
    fun classWithMutableObjectIsMutable() {
        val rawClassA = TrackedType(classFqn = "com.example.ClassA")
        val rawFieldA =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassA",
                fieldTypeFqn = "com.example.ClassB",
                fieldName = "mField",
                isNested = true,
                isFinal = true,
            )
        val rawClassB = TrackedType(classFqn = "com.example.ClassB")
        val rawFieldB =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassB",
                fieldTypeFqn = "int",
                fieldName = "mField",
                isNested = false,
                isFinal = false,
            )

        val graph = runAnalysis(listOf(rawClassA, rawClassB), listOf(rawFieldA, rawFieldB))

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mField"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))
        val fieldB = requireNotNull(graph.getField("com.example.ClassB", "mField"))

        assertThat(classA.isImmutable).isFalse()
        assertThat(fieldA.isImmutable).isFalse()
        assertThat(classB.isImmutable).isFalse()
        assertThat(fieldB.isImmutable).isFalse()
    }

    @Test
    fun classWithDeeplyNestedFinalPrimitiveIsImmutable() {
        val rawClassA = TrackedType(classFqn = "com.example.ClassA")
        val rawFieldA =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassA",
                fieldTypeFqn = "com.example.ClassB",
                fieldName = "mField",
                isNested = true,
                isFinal = true,
            )
        val rawClassB = TrackedType(classFqn = "com.example.ClassB")
        val rawFieldB =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassB",
                fieldTypeFqn = "int",
                fieldName = "mField",
                isNested = false,
                isFinal = true,
            )

        val graph = runAnalysis(listOf(rawClassA, rawClassB), listOf(rawFieldA, rawFieldB))

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mField"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))
        val fieldB = requireNotNull(graph.getField("com.example.ClassB", "mField"))

        assertThat(classA.isImmutable).isTrue()
        assertThat(fieldA.isImmutable).isTrue()
        assertThat(classB.isImmutable).isTrue()
        assertThat(fieldB.isImmutable).isTrue()
    }

    @Test
    fun classWithDeeplyNestedNonFinalPrimitiveIsMutable() {
        val rawClassA = TrackedType(classFqn = "com.example.ClassA")
        val rawFieldA =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassA",
                fieldTypeFqn = "com.example.ClassB",
                fieldName = "mField",
                isNested = true,
                isFinal = true,
            )
        val rawClassB = TrackedType(classFqn = "com.example.ClassB")
        val rawFieldB =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassB",
                fieldTypeFqn = "int",
                fieldName = "mField",
                isNested = false,
                isFinal = false,
            )

        val graph = runAnalysis(listOf(rawClassA, rawClassB), listOf(rawFieldA, rawFieldB))

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mField"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))
        val fieldB = requireNotNull(graph.getField("com.example.ClassB", "mField"))

        assertThat(classA.isImmutable).isFalse()
        assertThat(fieldA.isImmutable).isFalse()
        assertThat(classB.isImmutable).isFalse()
        assertThat(fieldB.isImmutable).isFalse()
    }

    @Test
    fun classWithCollectionIsMutable() {
        val rawClass = TrackedType(classFqn = "com.example.MyClass")
        val rawField =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.MyClass",
                fieldTypeFqn = "int",
                fieldName = "mField",
                isNested = false,
                isFinal = true,
                collectionType = CollectionType.LIST,
            )

        val graph = runAnalysis(listOf(rawClass), listOf(rawField))

        val clazz = requireNotNull(graph.getType("com.example.MyClass"))
        val field = requireNotNull(graph.getField("com.example.MyClass", "mField"))

        assertThat(clazz.isImmutable).isFalse()
        assertThat(field.isImmutable).isFalse()
    }

    @Test
    fun subclassWithImmutableParentIsImmutable() {
        val rawParent = TrackedType(classFqn = "com.example.ParentClass")
        val rawParentField =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ParentClass",
                fieldTypeFqn = "int",
                fieldName = "mField",
                isNested = false,
                isFinal = true,
            )
        val rawChild =
            TrackedType(
                classFqn = "com.example.ChildClass",
                parentClassFqn = "com.example.ParentClass",
                trackedParent = TrackedParent.Inlined(0),
            )

        val graph = runAnalysis(listOf(rawParent, rawChild), listOf(rawParentField))

        val parentClass = requireNotNull(graph.getType("com.example.ParentClass"))
        val childClass = requireNotNull(graph.getType("com.example.ChildClass"))

        assertThat(parentClass.isImmutable).isTrue()
        assertThat(childClass.isImmutable).isTrue()
    }

    @Test
    fun subclassWithMutableParentIsMutable() {
        val rawParent = TrackedType(classFqn = "com.example.ParentClass")
        val rawParentField =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ParentClass",
                fieldTypeFqn = "int",
                fieldName = "mField",
                isNested = false,
                isFinal = false,
            )
        val rawChild =
            TrackedType(
                classFqn = "com.example.ChildClass",
                parentClassFqn = "com.example.ParentClass",
                trackedParent = TrackedParent.Inlined(0),
            )

        val graph = runAnalysis(listOf(rawParent, rawChild), listOf(rawParentField))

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

        val rawClassA = TrackedType(classFqn = "com.example.ClassA")
        val rawFieldA =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassA",
                fieldTypeFqn = "com.example.InterfaceB",
                fieldName = "mField",
                isNested = true,
                isFinal = true,
                isPolymorphic = true,
            )
        val rawInterfaceB = TrackedType(classFqn = "com.example.InterfaceB")

        val graph = runAnalysis(listOf(rawClassA, rawInterfaceB), listOf(rawFieldA))

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mField"))

        assertThat(classA.isImmutable).isFalse()
        assertThat(fieldA.isImmutable).isFalse()
    }

    @Test
    fun classWithImmutableSelfReferenceIsImmutable() {
        val rawClassA = TrackedType(classFqn = "com.example.ClassA")
        val rawFieldA =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassA",
                fieldTypeFqn = "com.example.ClassA",
                fieldName = "mField",
                isNested = true,
                isFinal = true,
            )

        val graph = runAnalysis(listOf(rawClassA), listOf(rawFieldA))

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mField"))

        assertThat(classA.isImmutable).isTrue()
        assertThat(fieldA.isImmutable).isTrue()
    }

    @Test
    fun classWithMutableSelfReferenceIsMutable() {
        val rawClassA = TrackedType(classFqn = "com.example.ClassA")
        val rawFieldA =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassA",
                fieldTypeFqn = "com.example.ClassA",
                fieldName = "mField",
                isNested = true,
                isFinal = false,
            )

        val graph = runAnalysis(listOf(rawClassA), listOf(rawFieldA))

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mField"))

        assertThat(classA.isImmutable).isFalse()
        assertThat(fieldA.isImmutable).isFalse()
    }

    @Test
    fun classWithImmutableCycleIsImmutable() {
        val rawClassA = TrackedType(classFqn = "com.example.ClassA")
        val rawFieldA =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassA",
                fieldTypeFqn = "com.example.ClassB",
                fieldName = "mFieldB",
                isNested = true,
                isFinal = true,
            )
        val rawClassB = TrackedType(classFqn = "com.example.ClassB")
        val rawFieldB =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassB",
                fieldTypeFqn = "com.example.ClassA",
                fieldName = "mFieldA",
                isNested = true,
                isFinal = true,
            )

        val graph = runAnalysis(listOf(rawClassA, rawClassB), listOf(rawFieldA, rawFieldB))

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mFieldB"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))
        val fieldB = requireNotNull(graph.getField("com.example.ClassB", "mFieldA"))

        assertThat(classA.isImmutable).isTrue()
        assertThat(fieldA.isImmutable).isTrue()
        assertThat(classB.isImmutable).isTrue()
        assertThat(fieldB.isImmutable).isTrue()
    }

    @Test
    fun classWithMutableCycleIsMutable1() {
        val rawClassA = TrackedType(classFqn = "com.example.ClassA")
        val rawFieldA =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassA",
                fieldTypeFqn = "com.example.ClassB",
                fieldName = "mFieldB",
                isNested = true,
                isFinal = true,
            )
        val rawFieldAMutableInt =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassA",
                fieldTypeFqn = "int",
                fieldName = "mFieldMutableInt",
                isNested = false,
                isFinal = false,
            )

        val rawClassB = TrackedType(classFqn = "com.example.ClassB")
        val rawFieldB =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassB",
                fieldTypeFqn = "com.example.ClassA",
                fieldName = "mFieldA",
                isNested = true,
                isFinal = true,
            )

        val graph =
            runAnalysis(
                listOf(rawClassA, rawClassB),
                listOf(rawFieldA, rawFieldAMutableInt, rawFieldB),
            )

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
        val rawClassA = TrackedType(classFqn = "com.example.ClassA")
        val rawFieldA =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassA",
                fieldTypeFqn = "com.example.ClassB",
                fieldName = "mFieldB",
                isNested = true,
                isFinal = true,
            )
        val rawClassB = TrackedType(classFqn = "com.example.ClassB")
        val rawFieldB =
            TrackedField(
                id = 0,
                containingClassFqn = "com.example.ClassB",
                fieldTypeFqn = "com.example.ClassA",
                fieldName = "mFieldA",
                isNested = true,
                isFinal = false,
            )

        val graph = runAnalysis(listOf(rawClassA, rawClassB), listOf(rawFieldA, rawFieldB))

        val classA = requireNotNull(graph.getType("com.example.ClassA"))
        val fieldA = requireNotNull(graph.getField("com.example.ClassA", "mFieldB"))
        val classB = requireNotNull(graph.getType("com.example.ClassB"))
        val fieldB = requireNotNull(graph.getField("com.example.ClassB", "mFieldA"))

        assertThat(classA.isImmutable).isFalse()
        assertThat(fieldA.isImmutable).isFalse()
        assertThat(classB.isImmutable).isFalse()
        assertThat(fieldB.isImmutable).isFalse()
    }

    private fun runAnalysis(types: List<TrackedType>, fields: List<TrackedField>): TrackedGraph {
        val graph = TrackedGraph(types, fields)
        ImmutabilityAnalyzer().analyze(graph)
        return graph
    }
}

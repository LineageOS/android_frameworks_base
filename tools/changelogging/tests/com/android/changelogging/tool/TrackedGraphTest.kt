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

class TrackedGraphTest {

    @Test
    fun emptyInput() {
        val graph = TrackedGraph(emptyList(), emptyList())
        assertThat(graph.types).isEmpty()
    }

    @Test
    fun emptyType() {
        val rawType = TrackedType(classFqn = "com.example.MyClass")
        val graph = TrackedGraph(listOf(rawType), emptyList())

        assertThat(graph.types).hasSize(1)
        val type = requireNotNull(graph.getType("com.example.MyClass"))
        assertThat(type.fqn).isEqualTo("com.example.MyClass")
        assertThat(type.fields).isEmpty()
    }

    @Test
    fun setFieldAndTypeEdges() {
        //   UUT:
        //     ┌──── (fieldA) ──────┐
        //     │                    │
        //     ▼                    │
        //   TypeA ─── (fieldB)───►TypeB
        //     │
        //     │
        //     └── (fieldInt)───►int

        val rawTypeA = TrackedType(classFqn = "com.example.TypeA")
        val rawFieldB =
            TrackedField(
                containingClassFqn = "com.example.TypeA",
                fieldTypeFqn = "com.example.TypeB",
                fieldName = "fieldB",
                id = 0,
                isNested = true,
            )
        val rawFieldInt =
            TrackedField(
                containingClassFqn = "com.example.TypeA",
                fieldTypeFqn = "int",
                fieldName = "fieldInt",
                id = 1,
            )

        val rawTypeB = TrackedType(classFqn = "com.example.TypeB")
        val rawFieldA =
            TrackedField(
                containingClassFqn = "com.example.TypeB",
                fieldTypeFqn = "com.example.TypeA",
                fieldName = "fieldA",
                id = 0,
                isNested = true,
            )

        val graph =
            TrackedGraph(listOf(rawTypeA, rawTypeB), listOf(rawFieldB, rawFieldInt, rawFieldA))

        val typeA = requireNotNull(graph.getType("com.example.TypeA"))
        val typeB = requireNotNull(graph.getType("com.example.TypeB"))
        val fieldB = requireNotNull(graph.getField("com.example.TypeA", "fieldB"))
        val fieldInt = requireNotNull(graph.getField("com.example.TypeA", "fieldInt"))
        val fieldA = requireNotNull(graph.getField("com.example.TypeB", "fieldA"))

        assertThat(typeA.fields).containsExactly(fieldB, fieldInt)
        assertThat(typeB.fields).containsExactly(fieldA)

        assertThat(fieldB.containingClass).isSameInstanceAs(typeA)
        assertThat((fieldB.type as TrackedGraph.FieldType.Nested).type).isSameInstanceAs(typeB)

        assertThat(fieldInt.containingClass).isSameInstanceAs(typeA)

        assertThat(fieldA.containingClass).isSameInstanceAs(typeB)
        assertThat((fieldA.type as TrackedGraph.FieldType.Nested).type).isSameInstanceAs(typeA)
    }

    @Test
    fun setTrackedParentEdge() {
        val rawParent = TrackedType(classFqn = "com.example.Parent")
        val rawChild =
            TrackedType(
                classFqn = "com.example.Child",
                parentClassFqn = "com.example.Parent",
                trackedParent = TrackedParent.Inlined(0),
            )

        val graph = TrackedGraph(listOf(rawParent, rawChild), emptyList())

        val parent = requireNotNull(graph.getType("com.example.Parent"))
        val child = requireNotNull(graph.getType("com.example.Child"))

        assertThat(requireNotNull(child.trackedParent).type).isSameInstanceAs(parent)
    }

    @Test
    fun copyRawElementProperties() {
        val rawType =
            TrackedType(
                classFqn = "com.example.MyClass",
                entryPointProto = listOf("com.protos.MyClass.ENTRY"),
                isPolymorphic = true,
            )

        val rawField =
            TrackedField(
                containingClassFqn = "com.example.MyClass",
                fieldName = "mField",
                id = 42,
                fieldTypeFqn = "int",
                isNested = false,
                collectionType = CollectionType.LIST,
                proto = listOf("com.protos.MyClass.FIELD"),
                nullable = true,
                transform = TransformType.IDENTITY_HASH_CODE,
                isProtoInlined = true,
                isPolymorphic = true,
            )

        val graph = TrackedGraph(listOf(rawType), listOf(rawField))

        val type = requireNotNull(graph.getType("com.example.MyClass"))
        assertThat(type.fqn).isEqualTo(rawType.classFqn)
        assertThat(type.entryPointProto).containsExactlyElementsIn(rawType.entryPointProto)
        assertThat(type.isPolymorphic).isEqualTo(rawType.isPolymorphic)

        val field = type.fields[0]
        assertThat(field.name).isEqualTo(rawField.fieldName)
        assertThat(field.id).isEqualTo(rawField.id)
        assertThat(field.type.fqn).isEqualTo(rawField.fieldTypeFqn)
        assertThat(field.isNested).isEqualTo(rawField.isNested)
        assertThat(field.collectionType).isEqualTo(rawField.collectionType)
        assertThat(field.proto).isSameInstanceAs(TrackedGraph.Proto.Inlined)
        assertThat(field.isNullable).isEqualTo(rawField.nullable)
        assertThat(field.transform).isEqualTo(rawField.transform)
        assertThat(field.isPolymorphic).isEqualTo(rawField.isPolymorphic)
    }
}

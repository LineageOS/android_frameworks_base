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

class PolymorphismAnalyzerTest {

    @Test
    fun inferFieldPolymorphism() {
        val rawTypeContainer = TrackedType(classFqn = "com.example.Container")
        val rawTypePolymorphic =
            TrackedType(classFqn = "com.example.TypePolymorphic", isPolymorphic = true)
        val rawTypeNotPolymorphic =
            TrackedType(classFqn = "com.example.TypeNotPolymorphic", isPolymorphic = false)

        val rawFieldPolymorpic =
            TrackedField(
                containingClassFqn = "com.example.Container",
                fieldName = "mFieldPolymorphic",
                fieldTypeFqn = "com.example.TypePolymorphic",
                isNested = true,
            )
        val rawFieldNotPolymorphic =
            TrackedField(
                containingClassFqn = "com.example.Container",
                fieldName = "mFieldNotPolymorphic",
                fieldTypeFqn = "com.example.TypeNotPolymorphic",
                isNested = true,
                proto = listOf("com.protos.FIELD"),
            )
        val rawFieldPrimitive =
            TrackedField(
                containingClassFqn = "com.example.Container",
                fieldName = "mFieldPrimitive",
                fieldTypeFqn = "int",
                proto = listOf("com.protos.FIELD"),
            )

        val graph =
            buildGraph(
                listOf(rawTypePolymorphic, rawTypeNotPolymorphic, rawTypeContainer),
                listOf(rawFieldPolymorpic, rawFieldNotPolymorphic, rawFieldPrimitive),
            )

        val fieldPolymorphic =
            requireNotNull(graph.getField("com.example.Container", "mFieldPolymorphic"))
        val fieldNotPolymorphic =
            requireNotNull(graph.getField("com.example.Container", "mFieldNotPolymorphic"))
        val fieldPrimitive =
            requireNotNull(graph.getField("com.example.Container", "mFieldPrimitive"))

        assertThat(fieldPolymorphic.isPolymorphic).isTrue()
        assertThat(fieldNotPolymorphic.isPolymorphic).isFalse()
        assertThat(fieldPrimitive.isPolymorphic).isFalse()
    }

    @Test
    fun propagatePolymorphismDownToChildTypes() {
        // Parent (polymorphic) -> Child
        val rawParent = TrackedType(classFqn = "com.example.Parent", isPolymorphic = true)
        val rawChild =
            TrackedType(
                classFqn = "com.example.Child",
                parentClassFqn = "com.example.Parent",
                trackedParent = TrackedParent.Inlined,
            )

        val graph = buildGraph(listOf(rawParent, rawChild), emptyList())

        val parent = requireNotNull(graph.getType("com.example.Parent"))
        val child = requireNotNull(graph.getType("com.example.Child"))

        assertThat(parent.isPolymorphic).isTrue()
        assertThat(child.isPolymorphic).isTrue() // Propagated down
    }

    @Test
    fun invalidParentChildPolymorphismThrows() {
        // Parent (not polymorphic) -> Child (polymorphic)
        val rawParent = TrackedType(classFqn = "com.example.Parent", isPolymorphic = false)
        val rawChild =
            TrackedType(
                classFqn = "com.example.Child",
                parentClassFqn = "com.example.Parent",
                trackedParent = TrackedParent.Inlined,
                isPolymorphic = true,
            )

        val exception =
            assertThrows(IllegalArgumentException::class.java) {
                buildGraph(listOf(rawParent, rawChild), emptyList())
            }
        assertThat(exception)
            .hasMessageThat()
            .contains(
                "tracked type com.example.Child is polymorphic, but its tracked parent com.example.Parent is not."
            )
    }

    @Test
    fun inlineProtoAndPolymorphicThrows() {
        val rawTypeContainer = TrackedType(classFqn = "com.example.Container")
        val rawTypePolymorphic =
            TrackedType(classFqn = "com.example.PolyType", isPolymorphic = true)
        val rawField =
            TrackedField(
                containingClassFqn = "com.example.Container",
                fieldName = "mInlinePolyField",
                fieldTypeFqn = "com.example.PolyType",
                isNested = true,
                isProtoInlined = true,
            )

        val exception =
            assertThrows(IllegalArgumentException::class.java) {
                buildGraph(listOf(rawTypePolymorphic, rawTypeContainer), listOf(rawField))
            }
        assertThat(exception).hasMessageThat().contains("inlined fields cannot be polymorphic")
    }

    private fun buildGraph(
        rawTypes: List<TrackedType>,
        rawFields: List<TrackedField>,
    ): TrackedGraph {
        val graph = TrackedGraph(rawTypes, rawFields)
        PolymorphismAnalyzer().analyze(graph)
        return graph
    }
}

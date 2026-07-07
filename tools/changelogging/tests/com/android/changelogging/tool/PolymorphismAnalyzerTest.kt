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
        val rawTypePolymorphic =
            RawType(classFqn = "com.example.TypePolymorphic", isPolymorphic = true)
        val rawTypeNotPolymorphic =
            RawType(classFqn = "com.example.TypeNotPolymorphic", isPolymorphic = false)

        val rawFieldPolymorphic =
            RawType.Field(
                fieldName = "mFieldPolymorphic",
                fieldTypeFqn = "com.example.TypePolymorphic",
                isNested = true,
            )
        val rawFieldNotPolymorphic =
            RawType.Field(
                fieldName = "mFieldNotPolymorphic",
                fieldTypeFqn = "com.example.TypeNotPolymorphic",
                isNested = true,
                proto = listOf("com.protos.FIELD"),
            )
        val rawFieldPrimitive =
            RawType.Field(
                fieldName = "mFieldPrimitive",
                fieldTypeFqn = "int",
                proto = listOf("com.protos.FIELD"),
            )
        val rawTypeContainer =
            RawType(
                classFqn = "com.example.Container",
                fields = listOf(rawFieldPolymorphic, rawFieldNotPolymorphic, rawFieldPrimitive),
            )

        val graph = buildGraph(listOf(rawTypePolymorphic, rawTypeNotPolymorphic, rawTypeContainer))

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
        val rawParent = RawType(classFqn = "com.example.Parent", isPolymorphic = true)
        val rawChild =
            RawType(
                classFqn = "com.example.Child",
                parentClassFqn = "com.example.Parent",
                parent = RawType.Parent.Inlined,
            )

        val graph = buildGraph(listOf(rawParent, rawChild))

        val parent = requireNotNull(graph.getType("com.example.Parent"))
        val child = requireNotNull(graph.getType("com.example.Child"))

        assertThat(parent.isPolymorphic).isTrue()
        assertThat(child.isPolymorphic).isTrue() // Propagated down
    }

    @Test
    fun invalidParentChildPolymorphismThrows() {
        // Parent (not polymorphic) -> Child (polymorphic)
        val rawParent = RawType(classFqn = "com.example.Parent", isPolymorphic = false)
        val rawChild =
            RawType(
                classFqn = "com.example.Child",
                parentClassFqn = "com.example.Parent",
                parent = RawType.Parent.Inlined,
                isPolymorphic = true,
            )

        val exception =
            assertThrows(IllegalArgumentException::class.java) {
                buildGraph(listOf(rawParent, rawChild))
            }
        assertThat(exception)
            .hasMessageThat()
            .contains(
                "tracked type com.example.Child is polymorphic, but its tracked parent com.example.Parent is not."
            )
    }

    @Test
    fun inlineProtoAndPolymorphicThrows() {
        val rawTypePolymorphic = RawType(classFqn = "com.example.PolyType", isPolymorphic = true)
        val rawField =
            RawType.Field(
                fieldName = "mInlinePolyField",
                fieldTypeFqn = "com.example.PolyType",
                isNested = true,
                isProtoInlined = true,
            )
        val rawTypeContainer =
            RawType(classFqn = "com.example.Container", fields = listOf(rawField))

        val exception =
            assertThrows(IllegalArgumentException::class.java) {
                buildGraph(listOf(rawTypePolymorphic, rawTypeContainer))
            }
        assertThat(exception).hasMessageThat().contains("inlined fields cannot be polymorphic")
    }

    private fun buildGraph(rawTypes: List<RawType>): TrackedGraph {
        val graph = TrackedGraph(rawTypes)
        PolymorphismAnalyzer().analyze(graph)
        return graph
    }
}

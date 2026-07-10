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

class DirtyBitAssignerTest {

    @Test
    fun assignIndicesLexicographically() {
        val rawFieldA = RawType.Field("aField", "int", isFinal = false)
        val rawFieldB = RawType.Field("bField", "int", isFinal = false)
        val rawFieldC = RawType.Field("cField", "int", isFinal = false)
        val rawType =
            RawType(
                classFqn = "com.example.MyClass",
                fields = listOf(rawFieldB, rawFieldA, rawFieldC),
            )

        val graph = runAssigner(listOf(rawType))

        val fieldA = requireNotNull(graph.getField("com.example.MyClass", "aField"))
        val fieldB = requireNotNull(graph.getField("com.example.MyClass", "bField"))
        val fieldC = requireNotNull(graph.getField("com.example.MyClass", "cField"))

        assertThat(fieldA.dirtyBitIndex).isEqualTo(0)
        assertThat(fieldB.dirtyBitIndex).isEqualTo(1)
        assertThat(fieldC.dirtyBitIndex).isEqualTo(2)
    }

    @Test
    fun assignIndexZeroToParentIfMutable() {
        val rawParentField = RawType.Field("parentField", "int", isFinal = false)
        val rawParent =
            RawType(classFqn = "com.example.ParentClass", fields = listOf(rawParentField))
        val rawChildField = RawType.Field("childField", "int", isFinal = false)
        val rawChild =
            RawType(
                classFqn = "com.example.ChildClass",
                parentClassFqn = "com.example.ParentClass",
                parent = RawType.Parent.Proto(listOf("com.protos.ChildClass.PARENT")),
                fields = listOf(rawChildField),
            )

        val graph = runAssigner(listOf(rawParent, rawChild))

        val child = requireNotNull(graph.getType("com.example.ChildClass"))
        val childField = requireNotNull(graph.getField("com.example.ChildClass", "childField"))

        assertThat(requireNotNull(child.trackedParent).dirtyBitIndex).isEqualTo(0)
        assertThat(childField.dirtyBitIndex).isEqualTo(1)
    }

    @Test
    fun doNotAssignIndicesToImmutableFields() {
        val rawFieldMutable = RawType.Field("mMutable", "int", isFinal = false)
        val rawFieldImmutable = RawType.Field("mImmutable", "int", isFinal = true)
        val rawClass =
            RawType(
                classFqn = "com.example.MyClass",
                fields = listOf(rawFieldMutable, rawFieldImmutable),
            )

        val graph = runAssigner(listOf(rawClass))

        val fieldMutable = requireNotNull(graph.getField("com.example.MyClass", "mMutable"))
        val fieldImmutable = requireNotNull(graph.getField("com.example.MyClass", "mImmutable"))

        assertThat(fieldMutable.dirtyBitIndex).isEqualTo(0)
        assertThat(fieldImmutable.dirtyBitIndex).isNull()
    }

    @Test
    fun doNotAssignIndicesToImmutableParent() {
        // Parent is immutable because it has no tracked fields
        val rawParent = RawType(classFqn = "com.example.ParentClass")
        val rawChildField = RawType.Field("childField", "int", isFinal = false)
        val rawChild =
            RawType(
                classFqn = "com.example.ChildClass",
                parentClassFqn = "com.example.ParentClass",
                parent = RawType.Parent.Proto(listOf("com.protos.ChildClass.PARENT")),
                fields = listOf(rawChildField),
            )

        val graph = runAssigner(listOf(rawParent, rawChild))

        val childClass = requireNotNull(graph.getType("com.example.ChildClass"))
        val childField = requireNotNull(graph.getField("com.example.ChildClass", "childField"))

        assertThat(requireNotNull(childClass.trackedParent).dirtyBitIndex).isNull()
        assertThat(childField.dirtyBitIndex).isEqualTo(0)
    }

    private fun runAssigner(types: List<RawType>): TrackedGraph {
        val graph = TrackedGraph(types)
        PolymorphismAnalyzer().analyze(graph)
        ImmutabilityAnalyzer().analyze(graph)
        DirtyBitAssigner().assign(graph)
        return graph
    }
}

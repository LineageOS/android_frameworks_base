/*
 * Copyright (C) 2023 The Android Open Source Project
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
package com.android.hoststubgen.asm

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.objectweb.asm.Opcodes.ACC_PRIVATE
import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.Opcodes.ACC_PROTECTED
import org.objectweb.asm.Opcodes.ACC_PUBLIC
import org.objectweb.asm.Opcodes.ACC_STATIC

class AsmUtilsTest {
    @Test
    fun testVisibility() {
        fun test(access: Int, expected: Visibility) {
            assertThat(Visibility.fromAccess(access)).isEqualTo(expected)
        }

        test(ACC_PUBLIC or ACC_STATIC, Visibility.PUBLIC)
        test(ACC_PRIVATE or ACC_STATIC, Visibility.PRIVATE)
        test(ACC_PROTECTED or ACC_STATIC, Visibility.PROTECTED)
        test(ACC_STATIC, Visibility.PACKAGE_PRIVATE)
    }

    @Test
    fun testToHumanReadableMethodSignature() {
        assertThat(toHumanReadableMethodSignature("myMethod", "()V"))
            .isEqualTo("void myMethod()")
        assertThat(toHumanReadableMethodSignature("myMethod", "(IILjava/lang/String;)Z"))
            .isEqualTo("boolean myMethod(int, int, java.lang.String)")
        assertThat(toHumanReadableMethodSignature("com/example/Foo", "myMethod", "(IILjava/lang/String;)Z"))
            .isEqualTo("boolean com.example.Foo.myMethod(int, int, java.lang.String)")
        assertThat(toHumanReadableMethodSignature("com.example.Bar", "otherMethod", "([I[Ljava/lang/String;)V"))
            .isEqualTo("void com.example.Bar.otherMethod(int[], java.lang.String[])")
    }

    @Test
    fun testAddParams_scalarAndListValues() {
        // Verifies that addParams correctly visits both scalar annotation values
        // and List values (which should trigger visitArray and visit each element).
        val node = AnnotationNode("Lcom/example/TestAnnotation;")
        val params = listOf(
            NameValue("targetClass", "Lcom/example/Target;"),
            NameValue("targetArguments", listOf("Ljava/lang/String;", "I"))
        )

        with(UnifiedVisitor) {
            node.addParams(params)
        }

        // AnnotationNode stores pairs of [name, value] sequentially in `values`.
        // List parameters visited via visitArray are stored as [name, List<Any>].
        assertThat(node.values).isNotNull()
        assertThat(node.values).containsExactly(
            "targetClass",
            "Lcom/example/Target;",
            "targetArguments",
            listOf("Ljava/lang/String;", "I")
        ).inOrder()
    }
}
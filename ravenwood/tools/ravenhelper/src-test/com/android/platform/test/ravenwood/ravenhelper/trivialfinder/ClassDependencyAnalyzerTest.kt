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

/**
 * Unit tests for ClassDependencyAnalyzer.
 *
 * Verifies dependency extraction, native method detection, unsafe <clinit> detection,
 * and confirms that annotations are completely ignored during dependency scanning.
 */
package com.android.platform.test.ravenwood.ravenhelper.trivialfinder

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.FieldNode
import org.objectweb.asm.tree.InsnList
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.TypeInsnNode

class ClassDependencyAnalyzerTest {

    private fun createBaseClass(name: String): ClassNode {
        val cn = ClassNode()
        cn.name = name
        cn.superName = "java/lang/Object"
        cn.access = Opcodes.ACC_PUBLIC
        cn.fields = mutableListOf()
        cn.methods = mutableListOf()
        return cn
    }

    @Test
    fun testPureJavaClassAnalysis() {
        val cn = createBaseClass("com/example/SimpleData")
        cn.fields.add(FieldNode(Opcodes.ACC_PRIVATE, "count", "I", null, null))
        cn.fields.add(FieldNode(Opcodes.ACC_PRIVATE, "name", "Ljava/lang/String;", null, null))

        val ctor = MethodNode(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;I)V", null, null)
        ctor.instructions = InsnList().apply {
            add(MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false))
        }
        cn.methods.add(ctor)

        val result = ClassDependencyAnalyzer.analyze(cn)

        assertThat(result.hasNativeMethods).isFalse()
        assertThat(result.hasUnsafeClinit).isFalse()
        assertThat(result.referencedClasses).containsExactly("java/lang/Object", "java/lang/String")
    }

    @Test
    fun testNativeMethodDetection() {
        val cn = createBaseClass("com/example/NativeHelper")
        val nativeMethod =
            MethodNode(Opcodes.ACC_PUBLIC or Opcodes.ACC_NATIVE, "nativeCompute", "()I", null, null)
        cn.methods.add(nativeMethod)

        val result = ClassDependencyAnalyzer.analyze(cn)

        assertThat(result.hasNativeMethods).isTrue()
    }

    @Test
    fun testUnsafeClinitDetection() {
        val cn = createBaseClass("com/example/NativeLoader")
        val clinit = MethodNode(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null)
        clinit.instructions = InsnList().apply {
            add(MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/System", "loadLibrary", "(Ljava/lang/String;)V", false))
        }
        cn.methods.add(clinit)

        val result = ClassDependencyAnalyzer.analyze(cn)

        assertThat(result.hasUnsafeClinit).isTrue()
    }

    @Test
    fun testAnnotationsIgnored() {
        val cn = createBaseClass("com/example/AnnotatedClass")
        cn.visibleAnnotations = mutableListOf(
            AnnotationNode("Landroid/annotation/NonNull;"),
            AnnotationNode("Lcom/example/CustomAnnotation;")
        )

        val method = MethodNode(Opcodes.ACC_PUBLIC, "doWork", "()V", null, null)
        method.visibleAnnotations = mutableListOf(AnnotationNode("Landroid/annotation/Nullable;"))
        cn.methods.add(method)

        val result = ClassDependencyAnalyzer.analyze(cn)

        // Annotations MUST NOT appear in referenced classes
        assertThat(result.referencedClasses).doesNotContain("android/annotation/NonNull")
        assertThat(result.referencedClasses).doesNotContain("com/example/CustomAnnotation")
        assertThat(result.referencedClasses).doesNotContain("android/annotation/Nullable")
        assertThat(result.referencedClasses).containsExactly("java/lang/Object")
    }

    @Test
    fun testInstructionDependenciesExtracted() {
        val cn = createBaseClass("com/example/Consumer")
        val method = MethodNode(Opcodes.ACC_PUBLIC, "process", "()V", null, null)
        method.instructions = InsnList().apply {
            add(TypeInsnNode(Opcodes.NEW, "android/util/ArraySet"))
            add(MethodInsnNode(Opcodes.INVOKESPECIAL, "android/util/ArraySet", "<init>", "()V", false))
            add(FieldInsnNode(Opcodes.GETSTATIC, "android/os/Bundle", "EMPTY", "Landroid/os/Bundle;"))
        }
        cn.methods.add(method)

        val result = ClassDependencyAnalyzer.analyze(cn)

        assertThat(result.referencedClasses).contains("android/util/ArraySet")
        assertThat(result.referencedClasses).contains("android/os/Bundle")
    }

    @Test
    fun testExceptionHierarchyDetection() {
        val cn = createBaseClass("com/example/MyCustomException")
        cn.superName = "java/lang/Exception"

        val result = ClassDependencyAnalyzer.analyze(cn)
        assertThat(result.isException).isTrue()

        val nonEx = createBaseClass("com/example/RegularClass")
        val nonExResult = ClassDependencyAnalyzer.analyze(nonEx)
        assertThat(nonExResult.isException).isFalse()
    }
}

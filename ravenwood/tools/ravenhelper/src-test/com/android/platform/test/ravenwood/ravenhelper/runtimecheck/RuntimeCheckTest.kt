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
package com.android.platform.test.ravenwood.ravenhelper.runtimecheck

import com.android.hoststubgen.asm.ClassNodes
import com.android.hoststubgen.hosthelper.HostStubGenProcessedAsRedirect
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.Test
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodNode

class RuntimeCheckTest {

    private fun createClass(name: String): ClassNode {
        val cn = ClassNode()
        cn.name = name
        cn.access = Opcodes.ACC_PUBLIC
        cn.methods = mutableListOf()
        return cn
    }

    private fun addHostStubGenProcessedAsRedirect(cn: ClassNode) {
        if (cn.visibleAnnotations == null) {
            cn.visibleAnnotations = mutableListOf()
        }
        val an = AnnotationNode(RuntimeCheckHandler.HOST_STUB_GEN_PROCESSED_AS_REDIRECT_DESC)
        cn.visibleAnnotations.add(an)
    }

    private fun addHostStubGenProcessedAsRedirect(
        mn: MethodNode,
        targetClass: String,
        targetMethod: String,
        targetDesc: String,
    ) {
        if (mn.visibleAnnotations == null) {
            mn.visibleAnnotations = mutableListOf()
        }
        val an = AnnotationNode(RuntimeCheckHandler.HOST_STUB_GEN_PROCESSED_AS_REDIRECT_DESC)
        an.values = listOf(
            HostStubGenProcessedAsRedirect.TARGET_CLASS_FIELD, Type.getObjectType(targetClass),
            HostStubGenProcessedAsRedirect.TARGET_METHOD_FIELD, targetMethod,
            HostStubGenProcessedAsRedirect.TARGET_ARGS_FIELD, listOf(*Type.getArgumentTypes(targetDesc)),
            HostStubGenProcessedAsRedirect.TARGET_RETURN_TYPE_FIELD, Type.getReturnType(targetDesc),
        )
        mn.visibleAnnotations.add(an)
    }

    @Test
    fun testValidRedirection() {
        val allClasses = ClassNodes()

        val mainClass = createClass("com/example/Foo")
        addHostStubGenProcessedAsRedirect(mainClass)

        val staticMethod =
            MethodNode(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "staticFunc", "()V", null, null)
        addHostStubGenProcessedAsRedirect(staticMethod, "com/example/Foo_ravenwood", "staticFunc", "()V")
        mainClass.methods.add(staticMethod)

        val instanceMethod = MethodNode(Opcodes.ACC_PUBLIC, "instanceFunc", "(I)Z", null, null)
        addHostStubGenProcessedAsRedirect(instanceMethod, "com/example/Foo_ravenwood", "instanceFunc", "(Lcom/example/Foo;I)Z")
        mainClass.methods.add(instanceMethod)

        val targetClass = createClass("com/example/Foo_ravenwood")
        val targetStatic =
            MethodNode(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "staticFunc", "()V", null, null)
        targetClass.methods.add(targetStatic)

        val targetInstance =
            MethodNode(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "instanceFunc", "(Lcom/example/Foo;I)Z", null, null)
        targetClass.methods.add(targetInstance)

        allClasses.addClass(mainClass)
        allClasses.addClass(targetClass)

        val errors = ConcurrentLinkedQueue<String>()
        val handler = RuntimeCheckHandler()
        handler.checkClass(mainClass, allClasses, errors)

        assertThat(errors).isEmpty()
    }

    @Test
    fun testMissingTargetClass() {
        val allClasses = ClassNodes()

        val mainClass = createClass("com/example/Bar")
        val method = MethodNode(Opcodes.ACC_PUBLIC, "someFunc", "()V", null, null)
        addHostStubGenProcessedAsRedirect(method, "com/example/MissingTarget", "someFunc", "()V")
        mainClass.methods.add(method)

        allClasses.addClass(mainClass)

        val errors = ConcurrentLinkedQueue<String>()
        val handler = RuntimeCheckHandler()
        handler.checkClass(mainClass, allClasses, errors)

        assertThat(errors).hasSize(1)
        assertThat(errors.first()).contains("does not exist")
    }

    @Test
    fun testMissingTargetMethod() {
        val allClasses = ClassNodes()

        val mainClass = createClass("com/example/Baz")
        val method = MethodNode(Opcodes.ACC_PUBLIC, "someFunc", "()V", null, null)
        addHostStubGenProcessedAsRedirect(method, "com/example/Baz_ravenwood", "missingFunc", "()V")
        mainClass.methods.add(method)

        val targetClass = createClass("com/example/Baz_ravenwood")

        allClasses.addClass(mainClass)
        allClasses.addClass(targetClass)

        val errors = ConcurrentLinkedQueue<String>()
        val handler = RuntimeCheckHandler()
        handler.checkClass(mainClass, allClasses, errors)

        assertThat(errors).hasSize(1)
        assertThat(errors.first()).contains("was not found in class")
    }

    @Test
    fun testNonStaticTargetMethod() {
        val allClasses = ClassNodes()

        val mainClass = createClass("com/example/Qux")
        val method = MethodNode(Opcodes.ACC_PUBLIC, "someFunc", "()V", null, null)
        addHostStubGenProcessedAsRedirect(method, "com/example/Qux_ravenwood", "someFunc", "()V")
        mainClass.methods.add(method)

        val targetClass = createClass("com/example/Qux_ravenwood")
        val nonStaticTarget = MethodNode(Opcodes.ACC_PUBLIC, "someFunc", "()V", null, null)
        targetClass.methods.add(nonStaticTarget)

        allClasses.addClass(mainClass)
        allClasses.addClass(targetClass)

        val errors = ConcurrentLinkedQueue<String>()
        val handler = RuntimeCheckHandler()
        handler.checkClass(mainClass, allClasses, errors)

        assertThat(errors).hasSize(1)
        assertThat(errors.first()).contains("must be static")
    }

    @Test
    fun testPrivateTargetMethod() {
        val allClasses = ClassNodes()

        val mainClass = createClass("com/example/PrivateTarget")
        val method = MethodNode(Opcodes.ACC_PUBLIC, "someFunc", "()V", null, null)
        addHostStubGenProcessedAsRedirect(method, "com/example/PrivateTarget_ravenwood", "someFunc", "()V")
        mainClass.methods.add(method)

        val targetClass = createClass("com/example/PrivateTarget_ravenwood")
        val privateTarget =
            MethodNode(Opcodes.ACC_PRIVATE or Opcodes.ACC_STATIC, "someFunc", "()V", null, null)
        targetClass.methods.add(privateTarget)

        allClasses.addClass(mainClass)
        allClasses.addClass(targetClass)

        val errors = ConcurrentLinkedQueue<String>()
        val handler = RuntimeCheckHandler()
        handler.checkClass(mainClass, allClasses, errors)

        assertThat(errors).hasSize(1)
        assertThat(errors.first()).contains("must not be private")
    }

    @Test
    fun testSortInJarsByClasspathFile() {
        val tempFile = java.io.File.createTempFile("ravenwood-classpath", ".txt")
        tempFile.deleteOnExit()
        tempFile.writeText(
            """
            # Comment
            first.jar
            second.jar
            third.jar
            {TEST_JARS}
            """.trimIndent()
        )

        val inJars = listOf(
            "/path/to/third.jar",
            "/path/to/first.jar",
            "/path/to/second.jar",
        )

        val sorted = sortInJarsByClasspathFile(inJars, tempFile.absolutePath)

        assertThat(sorted).containsExactly(
            "/path/to/first.jar",
            "/path/to/second.jar",
            "/path/to/third.jar",
        ).inOrder()
    }

    @Test
    fun testSortInJarsByClasspathFileMissingJarFails() {
        val tempFile = java.io.File.createTempFile("ravenwood-classpath", ".txt")
        tempFile.deleteOnExit()
        tempFile.writeText(
            """
            first.jar
            second.jar
            """.trimIndent()
        )

        val inJars = listOf(
            "/path/to/first.jar",
            "/path/to/unknown.jar",
        )

        val e = org.junit.Assert.assertThrows(com.android.hoststubgen.GeneralUserErrorException::class.java) {
            sortInJarsByClasspathFile(inJars, tempFile.absolutePath)
        }
        assertThat(e.message).contains("unknown.jar")
        assertThat(e.message).contains("not present in classpath file")
    }
}

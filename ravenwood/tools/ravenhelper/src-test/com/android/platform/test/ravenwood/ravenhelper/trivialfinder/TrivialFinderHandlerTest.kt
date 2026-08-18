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
 * End-to-end integration tests for TrivialFinderHandler.
 *
 * Creates synthetic JAR files using ASM ClassWriter and tests CLI options,
 * reporting formats, and policy generation.
 */
package com.android.platform.test.ravenwood.ravenhelper.trivialfinder

import com.android.hoststubgen.HostStubGenErrors
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TrivialFinderHandlerTest {

    private fun createSyntheticJar(classes: Map<String, ByteArray>): File {
        val tempJar = File.createTempFile("synthetic-classes", ".jar")
        tempJar.deleteOnExit()

        ZipOutputStream(FileOutputStream(tempJar)).use { zos ->
            for ((name, bytes) in classes) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return tempJar
    }

    private fun createClassBytes(
        name: String,
        superName: String = "java/lang/Object",
        interfaces: Array<String>? = null,
    ): ByteArray {
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, interfaces)
        val mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null)
        mv.visitCode()
        mv.visitVarInsn(Opcodes.ALOAD, 0)
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false)
        mv.visitInsn(Opcodes.RETURN)
        mv.visitMaxs(1, 1)
        mv.visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }

    @Test
    fun testEndToEndPolicyGeneration() {
        val class1Bytes = createClassBytes("com/android/model/UserDto")
        val class2Bytes = createClassBytes("com/android/model/ConfigData")
        val class3Bytes =
            createClassBytes("com/android/model/CustomException", superName = "java/lang/Exception")

        val jarFile = createSyntheticJar(mapOf(
            "com/android/model/UserDto.class" to class1Bytes,
            "com/android/model/ConfigData.class" to class2Bytes,
            "com/android/model/CustomException.class" to class3Bytes,
        ))

        val tempPolicyOut = File.createTempFile("generated-policy", ".txt")
        tempPolicyOut.deleteOnExit()

        val tempReportOut = File.createTempFile("report", ".txt")
        tempReportOut.deleteOnExit()

        val handler = TrivialFinderHandler()
        val errors = HostStubGenErrors()

        handler.handle(
            listOf(
                "--in-jar", jarFile.absolutePath,
                "--generate-policy", tempPolicyOut.absolutePath,
                "--out", tempReportOut.absolutePath,
                "--max-tier", "1",
            ),
            errors
        )

        val policyContent = tempPolicyOut.readText()
        assertThat(policyContent).contains("class com.android.model.UserDto keepclass # Tier 0")
        assertThat(policyContent).contains("class com.android.model.ConfigData keepclass # Tier 0")
        assertThat(policyContent).contains("class com.android.model.CustomException keepclass # Tier 0 - exception")

        val reportContent = tempReportOut.readText()
        assertThat(reportContent).contains("Total classes analyzed: 3")
        assertThat(reportContent).contains("Tier 0")
    }

    @Test
    fun testPackageFiltering() {
        val class1Bytes = createClassBytes("com/example/included/GoodClass")
        val class2Bytes = createClassBytes("com/example/excluded/BadClass")

        val jarFile = createSyntheticJar(mapOf(
            "com/example/included/GoodClass.class" to class1Bytes,
            "com/example/excluded/BadClass.class" to class2Bytes,
        ))

        val tempReportOut = File.createTempFile("report", ".txt")
        tempReportOut.deleteOnExit()

        val handler = TrivialFinderHandler()
        val errors = HostStubGenErrors()

        handler.handle(
            listOf(
                "--in-jar", jarFile.absolutePath,
                "--include-package", "com.example.included",
                "--out", tempReportOut.absolutePath,
                "--out-format", "list",
            ),
            errors
        )

        val reportContent = tempReportOut.readText().trim()
        assertThat(reportContent).contains("com.example.included.GoodClass")
        assertThat(reportContent).doesNotContain("com.example.excluded.BadClass")
    }

    @Test
    fun testTurbineHeaderStubJarRejected() {
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/example/StubClass", null, "java/lang/Object", null)
        val mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null)
        mv.visitEnd()
        cw.visitEnd()
        val stubBytes = cw.toByteArray()

        val jarFile = createSyntheticJar(mapOf("com/example/StubClass.class" to stubBytes))
        val handler = TrivialFinderHandler()
        val errors = HostStubGenErrors()

        org.junit.Assert.assertThrows(com.android.hoststubgen.GeneralUserErrorException::class.java) {
            handler.handle(
                listOf(
                    "--in-jar", jarFile.absolutePath,
                ),
                errors
            )
        }
    }

    @Test
    fun testBlankLineInjectionInOutput() {
        val classABytes = createClassBytes("com/android/pkg1/ClassA")
        val classANestedBytes = createClassBytes("com/android/pkg1/ClassA\$Nested")
        val classBBytes = createClassBytes("com/android/pkg1/ClassB")
        val classCBytes = createClassBytes("com/android/pkg2/ClassC")

        val jarFile = createSyntheticJar(mapOf(
            "com/android/pkg1/ClassA.class" to classABytes,
            "com/android/pkg1/ClassA\$Nested.class" to classANestedBytes,
            "com/android/pkg1/ClassB.class" to classBBytes,
            "com/android/pkg2/ClassC.class" to classCBytes,
        ))

        val tempPolicyOut = File.createTempFile("generated-policy", ".txt")
        tempPolicyOut.deleteOnExit()

        val handler = TrivialFinderHandler()
        val errors = HostStubGenErrors()

        handler.handle(
            listOf(
                "--in-jar", jarFile.absolutePath,
                "--generate-policy", tempPolicyOut.absolutePath,
                "--max-tier", "1",
            ),
            errors
        )

        val policyContent = tempPolicyOut.readText()
        val expectedPolicy = """
            # Package com.android.pkg1
            class com.android.pkg1.ClassA keepclass # Tier 0
            class com.android.pkg1.ClassA${'$'}Nested keepclass # Tier 0

            class com.android.pkg1.ClassB keepclass # Tier 0

            # Package com.android.pkg2
            class com.android.pkg2.ClassC keepclass # Tier 0
        """.trimIndent()

        assertThat(policyContent).contains(expectedPolicy)
    }

    @Test
    fun testSortOrderByTierThenPackage() {
        // Class in pkg1 references Parcelable (Tier 1)
        val classTier1Bytes = createClassBytes(
            "com/android/pkg1/Tier1Class",
            interfaces = arrayOf("android/os/Parcelable")
        )
        // Class in pkg2 is pure Java (Tier 0)
        val classTier0Bytes = createClassBytes("com/android/pkg2/Tier0Class")

        val jarFile = createSyntheticJar(mapOf(
            "com/android/pkg1/Tier1Class.class" to classTier1Bytes,
            "com/android/pkg2/Tier0Class.class" to classTier0Bytes,
        ))

        val tempPolicyOut = File.createTempFile("generated-policy", ".txt")
        tempPolicyOut.deleteOnExit()

        val handler = TrivialFinderHandler()
        val errors = HostStubGenErrors()

        handler.handle(
            listOf(
                "--in-jar", jarFile.absolutePath,
                "--generate-policy", tempPolicyOut.absolutePath,
                "--max-tier", "1",
            ),
            errors
        )

        val policyContent = tempPolicyOut.readText()
        val expectedPolicy = """
            # Package com.android.pkg2
            class com.android.pkg2.Tier0Class keepclass # Tier 0

            # Package com.android.pkg1
            class com.android.pkg1.Tier1Class keepclass # Tier 1
        """.trimIndent()

        assertThat(policyContent).contains(expectedPolicy)
    }
}

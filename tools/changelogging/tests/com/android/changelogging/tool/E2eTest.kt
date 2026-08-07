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
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class E2eTest {
    @get:Rule val tempFolder = TemporaryFolder()

    private lateinit var inputSrcJar: File
    private lateinit var outputSrcJar: File

    private val originalFileContent =
        """
        package com.example;

        import android.tracing.changelogging.TrackedField;
        import com.android.changelogging.tool.E2eTestProtos;

        public class MyClass {
            @TrackedField(proto = E2eTestProtos.MY_FIELD)
            private int myField;

            public void setMyField(int value) {
                this.myField = value;
            }

            // [CHANGELOGGING_AUTOGEN_V1-PLACEHOLDER]
        }
        """
            .trimIndent()

    @Before
    fun setUp() {
        inputSrcJar = tempFolder.newFile("input.srcjar")
        outputSrcJar = File(tempFolder.root, "output.srcjar")
        ZipOutputStream(FileOutputStream(inputSrcJar)).use { zos ->
            zos.putNextEntry(ZipEntry("com/example/MyClass.java"))
            zos.write(originalFileContent.toByteArray())
            zos.closeEntry()

            for ((path, content) in TestFixtures.E2E_FIXTURES) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray())
                zos.closeEntry()
            }
        }
    }

    @Test
    fun normalMode() {
        val newFileContent = runChangeLoggingTool()

        // Expect injected setDirty() declaration
        assertThat(newFileContent)
            .contains("\$ChangeLog_com\$example\$MyClass_setDirty(int fieldId)")

        // Expect field assignment instrumented with setDirty() call
        assertThat(newFileContent).contains("\$ChangeLog_com\$example\$MyClass_setDirty(0)")
    }

    @Test
    fun noopMode() {
        val newFileContent = runChangeLoggingTool("--noop")
        assertThat(newFileContent).isEqualTo(originalFileContent)
    }

    @Test
    fun emitCompanionClassesMode() {
        runChangeLoggingTool("--emit-companion-classes")

        val zip = ZipFile(outputSrcJar)
        assertThat(zip.getEntry("android/graphics/ChangeLog_Insets.java")).isNotNull()
        assertThat(zip.getEntry("android/graphics/ChangeLog_Point.java")).isNotNull()
        assertThat(zip.getEntry("android/graphics/ChangeLog_Rect.java")).isNotNull()
        assertThat(zip.getEntry("android/graphics/ChangeLog_DirtySet.java")).isNotNull()
    }

    @Test(expected = IllegalArgumentException::class)
    fun packagesAllowListGuardrailThrowsOnSkippedAnnotatedFile() {
        // originalFileContent in com.example has @TrackedField. If we restrict packages to
        // com.other, the guardrail must throw.
        runChangeLoggingTool("--packages", "com.other")
    }

    private fun runChangeLoggingTool(vararg extraArgs: String): String {
        val classpath = System.getProperty("java.class.path")

        val args = mutableListOf<String>()
        args.addAll(extraArgs)
        args.addAll(
            listOf(
                "--out-srcjar",
                outputSrcJar.absolutePath,
                "--classpath",
                classpath,
                inputSrcJar.absolutePath,
            )
        )

        ChangeLoggingTool.run(args.toTypedArray())

        assertThat(outputSrcJar.exists()).isTrue()

        val zip = ZipFile(outputSrcJar)
        val entry = zip.getEntry("com/example/MyClass.java")
        assertThat(entry).isNotNull()

        val newFileContent = zip.getInputStream(entry).bufferedReader().use { it.readText() }
        return newFileContent
    }
}

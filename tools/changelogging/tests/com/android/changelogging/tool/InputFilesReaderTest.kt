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
import java.util.zip.ZipOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InputFilesReaderTest {

    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun testSingleSrcJar() {
        val srcJarFile = tempFolder.newFile("input.srcjar")
        createZipFile(
            srcJarFile,
            mapOf("A.java" to "class A {}", "B.kt" to "class B {}", "C.txt" to "some text"),
        )

        val reader = InputFilesReader(listOf(srcJarFile))
        val files = reader.files

        assertThat(files).hasSize(3)
        val fileA = requireNotNull(files.find { it.path.name == "A.java" })
        assertThat(fileA.fileOnDisk.readText()).isEqualTo("class A {}")

        val fileB = requireNotNull(files.find { it.path.name == "B.kt" })
        assertThat(fileB.fileOnDisk.readText()).isEqualTo("class B {}")

        val fileC = requireNotNull(files.find { it.path.name == "C.txt" })
        assertThat(fileC.fileOnDisk.readText()).isEqualTo("some text")

        val fileADisk = fileA.fileOnDisk
        val fileBDisk = fileB.fileOnDisk
        val fileCDisk = fileC.fileOnDisk

        reader.close()

        assertThat(fileADisk.exists()).isFalse()
        assertThat(fileBDisk.exists()).isFalse()
        assertThat(fileCDisk.exists()).isFalse()
    }

    @Test
    fun testSingleJavaFile() {
        val fileA = tempFolder.newFile("A.java").apply { writeText("class A {}") }

        val reader = InputFilesReader(listOf(fileA))
        val files = reader.files

        assertThat(files).hasSize(1)
        val extractedFile = requireNotNull(files.find { it.path == fileA })
        assertThat(extractedFile.fileOnDisk).isEqualTo(fileA)
        assertThat(extractedFile.fileOnDisk.readText()).isEqualTo("class A {}")

        reader.close()

        assertThat(fileA.exists()).isTrue()
    }

    @Test
    fun testMultipleJavaFiles() {
        val fileA = tempFolder.newFile("A.java").apply { writeText("class A {}") }
        val fileB = tempFolder.newFile("B.java").apply { writeText("class B {}") }

        val reader = InputFilesReader(listOf(fileA, fileB))
        val files = reader.files

        assertThat(files).hasSize(2)
        val extractedA = requireNotNull(files.find { it.path == fileA })
        assertThat(extractedA.fileOnDisk).isEqualTo(fileA)
        assertThat(extractedA.fileOnDisk.readText()).isEqualTo("class A {}")

        val extractedB = requireNotNull(files.find { it.path == fileB })
        assertThat(extractedB.fileOnDisk).isEqualTo(fileB)
        assertThat(extractedB.fileOnDisk.readText()).isEqualTo("class B {}")

        reader.close()

        assertThat(fileA.exists()).isTrue()
        assertThat(fileB.exists()).isTrue()
    }

    private fun createZipFile(file: File, entries: Map<String, String>) {
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            for ((name, content) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray())
                zos.closeEntry()
            }
        }
    }
}

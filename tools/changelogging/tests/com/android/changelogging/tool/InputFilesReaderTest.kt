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
            mapOf("A.java" to CONTENT_FILE_A, "B.kt" to CONTENT_FILE_B, "C.txt" to "some text"),
        )

        InputFilesReader(listOf(srcJarFile)).use { reader ->
            val files = reader.files

            assertThat(files).hasSize(3)
            val fileA = requireNotNull(files.find { it.path.name == "A.java" })
            assertThat(fileA.fileOnDisk.readText()).isEqualTo(CONTENT_FILE_A)

            val fileB = requireNotNull(files.find { it.path.name == "B.kt" })
            assertThat(fileB.fileOnDisk.readText()).isEqualTo(CONTENT_FILE_B)

            val fileC = requireNotNull(files.find { it.path.name == "C.txt" })
            assertThat(fileC.fileOnDisk.readText()).isEqualTo("some text")
        }
    }

    @Test
    fun testSingleJavaFile() {
        val fileA = tempFolder.newFile("A.java").apply { writeText(CONTENT_FILE_A) }

        InputFilesReader(listOf(fileA)).use { reader ->
            val files = reader.files

            assertThat(files).hasSize(1)
            val extractedFile = files[0]
            assertThat(extractedFile.fileOnDisk).isEqualTo(fileA)
            assertThat(extractedFile.path.path)
                .isEqualTo("com${File.separator}example${File.separator}A.java")
            assertThat(extractedFile.pkg).isEqualTo("com.example")
        }
    }

    @Test
    fun testMultipleJavaFiles() {
        val fileA = tempFolder.newFile("A.java").apply { writeText(CONTENT_FILE_A) }
        val fileB = tempFolder.newFile("B.java").apply { writeText(CONTENT_FILE_B) }

        InputFilesReader(listOf(fileA, fileB)).use { reader ->
            val files = reader.files

            assertThat(files).hasSize(2)
            val extractedA = requireNotNull(files.find { it.fileOnDisk == fileA })
            assertThat(extractedA.fileOnDisk).isEqualTo(fileA)
            assertThat(extractedA.path.path).isEqualTo("com/example/A.java")
            assertThat(extractedA.pkg).isEqualTo("com.example")

            val extractedB = requireNotNull(files.find { it.fileOnDisk == fileB })
            assertThat(extractedB.fileOnDisk).isEqualTo(fileB)
            assertThat(extractedB.path.path).isEqualTo("com/example/B.java")
            assertThat(extractedB.pkg).isEqualTo("com.example")
        }
    }

    @Test
    fun testMixedSrcJarAndJavaFiles() {
        val srcJarFile = tempFolder.newFile("input.srcjar")
        createZipFile(srcJarFile, mapOf("com/example/A.java" to CONTENT_FILE_A))
        val fileB = tempFolder.newFile("B.java").apply { writeText(CONTENT_FILE_B) }

        InputFilesReader(listOf(srcJarFile, fileB)).use { reader ->
            val files = reader.files

            assertThat(files).hasSize(2)
            val extractedA = requireNotNull(files.find { it.path.path == "com/example/A.java" })
            assertThat(extractedA.pkg).isEqualTo("com.example")
            assertThat(extractedA.fileOnDisk.readText()).isEqualTo(CONTENT_FILE_A)

            val extractedB = requireNotNull(files.find { it.fileOnDisk == fileB })
            assertThat(extractedB.path.path).isEqualTo("com/example/B.java")
            assertThat(extractedB.pkg).isEqualTo("com.example")
            assertThat(extractedB.fileOnDisk.readText()).isEqualTo(CONTENT_FILE_B)
        }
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

    companion object {
        val CONTENT_FILE_A =
            """
            package com.example;
            class A {}
            """
                .trimIndent()

        val CONTENT_FILE_B =
            """
            package com.example;
            class B {}
            """
                .trimIndent()
    }
}

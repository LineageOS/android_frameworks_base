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

import java.io.File
import java.util.zip.ZipFile

class InputFilesReader(private val inputFiles: List<File>) : AutoCloseable {
    data class ExtractedFile(val path: File, val fileOnDisk: File)

    private var srcJar: ZipFile? = null
    private var tempDir: File? = null
    val files: List<ExtractedFile>

    init {
        if (inputFiles.size == 1 && inputFiles[0].name.endsWith(".srcjar")) {
            srcJar = ZipFile(inputFiles[0])
            tempDir = java.nio.file.Files.createTempDirectory("changelogging_sources").toFile()

            files =
                requireNotNull(srcJar)
                    .entries()
                    .asSequence()
                    .filter { !it.isDirectory }
                    .map { entry ->
                        val path = File(entry.name)
                        val fileOnDisk = File(requireNotNull(tempDir), path.path)
                        fileOnDisk.parentFile.mkdirs()
                        requireNotNull(srcJar).getInputStream(entry).use { input ->
                            fileOnDisk.outputStream().use { output -> input.copyTo(output) }
                        }
                        ExtractedFile(path, fileOnDisk)
                    }
                    .toList()
        } else {
            files = inputFiles.map { file -> ExtractedFile(file, file) }
        }
    }

    override fun close() {
        srcJar?.close()
        srcJar = null
        tempDir?.deleteRecursively()
    }
}

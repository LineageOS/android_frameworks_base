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
    data class ExtractedFile(val path: File, val fileOnDisk: File, val pkg: String)

    private var tempDir: File? = null
    val files: List<ExtractedFile>

    init {
        val extractedFiles = mutableListOf<ExtractedFile>()
        for (inputFile in inputFiles) {
            if (inputFile.name.endsWith(".srcjar")) {
                extractedFiles.addAll(processArchive(inputFile))
            } else {
                extractedFiles.add(processFile(inputFile, inputFile))
            }
        }
        files = extractedFiles
    }

    override fun close() {
        tempDir?.deleteRecursively()
    }

    private fun processArchive(archive: File): List<ExtractedFile> {
        if (tempDir == null) {
            tempDir = java.nio.file.Files.createTempDirectory("changelogging_sources").toFile()
        }
        val dir = requireNotNull(tempDir)
        return ZipFile(archive).use { zipFile ->
            zipFile
                .entries()
                .asSequence()
                .filter { !it.isDirectory }
                .map { entry ->
                    val path = File(entry.name)
                    val fileOnDisk = File(dir, path.path)
                    require(fileOnDisk.canonicalPath.startsWith("${dir.canonicalPath}/")) {
                        "Zip entry has invalid path: $path"
                    }
                    fileOnDisk.parentFile.mkdirs()
                    zipFile.getInputStream(entry).use { input ->
                        fileOnDisk.outputStream().use { output -> input.copyTo(output) }
                    }
                    processFile(fileOnDisk, path)
                }
                .toList()
        }
    }

    private fun processFile(fileOnDisk: File, originalPath: File): ExtractedFile {
        val pkg =
            if (fileOnDisk.name.endsWith(".java")) {
                readPackageDeclaration(fileOnDisk)
            } else {
                ""
            }
        val path =
            if (pkg.isNotEmpty()) {
                File(pkg.replace('.', File.separatorChar), fileOnDisk.name)
            } else {
                originalPath
            }
        return ExtractedFile(path, fileOnDisk, pkg)
    }

    companion object {
        private fun readPackageDeclaration(file: File): String {
            file.useLines { lines ->
                lines.forEach { line ->
                    val trimmed = line.trim()
                    if (trimmed.startsWith("package ")) {
                        return trimmed.removePrefix("package ").removeSuffix(";").trim()
                    }
                }
            }
            return ""
        }
    }
}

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
import java.io.FileOutputStream
import java.util.jar.JarOutputStream
import java.util.zip.ZipEntry

class SrcJarWriter(path: File) : AutoCloseable {
    private val jarOut: JarOutputStream

    init {
        path.parentFile?.mkdirs()
        jarOut = JarOutputStream(FileOutputStream(path))
    }

    fun write(path: File, content: String) {
        val entry = ZipEntry(path.toString())
        jarOut.putNextEntry(entry)
        jarOut.write(content.toByteArray())
        jarOut.closeEntry()
    }

    fun write(path: String, content: ByteArray) {
        val entry = ZipEntry(path)
        jarOut.putNextEntry(entry)
        jarOut.write(content)
        jarOut.closeEntry()
    }

    override fun close() {
        jarOut.close()
    }
}

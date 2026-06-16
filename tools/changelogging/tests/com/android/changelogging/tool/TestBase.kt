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

import com.android.tools.lint.UastEnvironment
import com.intellij.psi.PsiFile
import java.io.File
import java.nio.file.Files

open class TestBase {
    private var tempDir: File? = null
    private var uastEnv: UastEnvironment? = null

    protected fun setUpTestEnvironment(uutCode: String): PsiFile {
        assert(tempDir == null)
        assert(uastEnv == null)
        tempDir = Files.createTempDirectory("test_src").toFile()
        writeFixtures()
        val uutFile = writeJavaFile("Test.java", uutCode)
        val files = requireNotNull(tempDir).walk().filter { it.isFile }.toList()
        uastEnv = PsiUtils.createEnvironment(files, getHostClasspath(), getJdkHome())
        return PsiUtils.getPsiFile(requireNotNull(uastEnv), uutFile)
    }

    protected fun cleanUpTestEnvironment() {
        uastEnv?.dispose()
        uastEnv = null
        tempDir?.deleteRecursively()
        tempDir = null
    }

    private fun getHostClasspath(): List<File> {
        return System.getProperty("java.class.path").split(File.pathSeparator).map { File(it) }
    }

    private fun getJdkHome(): File {
        return File(System.getProperty("java.home"))
    }

    private fun writeFixtures() {
        TestFixtures.UNIT_FIXTURES.forEach { filename, content -> writeJavaFile(filename, content) }
    }

    private fun writeJavaFile(relativePath: String, content: String): File {
        val file = File(tempDir, relativePath)
        file.parentFile.mkdirs()
        file.writeText(content.trimIndent())
        return file
    }
}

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
import javax.tools.ToolProvider

open class TestBase {
    private lateinit var internalSourceDir: File
    private lateinit var externalSourceDir: File
    private lateinit var externalClassDir: File
    private lateinit var uastEnv: UastEnvironment

    protected fun setUpTestEnvironment(
        uutCode: String,
        externalCode: List<String> = emptyList(),
    ): PsiFile {
        internalSourceDir = Files.createTempDirectory("internal_tmp_dir").toFile()
        externalSourceDir = Files.createTempDirectory("external_src").toFile()
        externalClassDir = Files.createTempDirectory("external_classes").toFile()

        writeFixtures(internalSourceDir)
        val uutFile = writeJavaFile(internalSourceDir, "Test.java", uutCode)

        if (externalCode.isNotEmpty()) {
            externalCode.forEach { code ->
                val className = getClassName(code)
                val packagePath = getPackagePath(code)
                val relativePath =
                    if (packagePath.isEmpty()) "$className.java" else "$packagePath/$className.java"
                writeJavaFile(externalSourceDir, relativePath, code)
            }
            compileJavaFiles(externalSourceDir, externalClassDir)
        }

        val internalFiles = internalSourceDir.walk().filter { it.isFile }.toList()
        val classpath = getHostClasspath() + listOf(externalClassDir)
        uastEnv = PsiUtils.createEnvironment(internalFiles, classpath, getJdkHome())
        return PsiUtils.getPsiFile(uastEnv, uutFile)
    }

    protected fun cleanUpTestEnvironment() {
        uastEnv.dispose()
        internalSourceDir.deleteRecursively()
        externalSourceDir.deleteRecursively()
        externalClassDir.deleteRecursively()
    }

    private fun compileJavaFiles(sourceDir: File, destDir: File) {
        val sources = sourceDir.walk().filter { it.isFile && it.extension == "java" }.toList()
        if (sources.isEmpty()) return

        val compiler =
            requireNotNull(ToolProvider.getSystemJavaCompiler()) {
                "No system Java compiler available"
            }
        val fileManager = compiler.getStandardFileManager(null, null, null)
        fileManager.use { fm ->
            val compilationUnits = fm.getJavaFileObjectsFromFiles(sources)
            val classpath =
                (getHostClasspath() + listOf(internalSourceDir)).joinToString(File.pathSeparator) {
                    it.absolutePath
                }
            val options = listOf("-d", destDir.absolutePath, "-classpath", classpath)

            val task = compiler.getTask(null, fm, null, options, null, compilationUnits)
            val success = task.call()
            require(success) { "Compilation of external files failed" }
        }
    }

    private fun writeFixtures(dir: File) {
        TestFixtures.UNIT_FIXTURES.forEach { filename, content ->
            writeJavaFile(dir, filename, content)
        }
    }

    private fun writeJavaFile(tempDir: File, relativePath: String, content: String): File {
        val file = File(tempDir, relativePath)
        file.parentFile.mkdirs()
        file.writeText(content.trimIndent())
        return file
    }

    private fun getClassName(code: String): String {
        val publicMatch = Regex("""public\s+(?:class|interface)\s+(\w+)""").find(code)
        if (publicMatch != null) return publicMatch.groupValues[1]

        val match = Regex("""(?:class|interface)\s+(\w+)""").find(code)
        return match?.groupValues?.get(1) ?: "Test"
    }

    private fun getPackagePath(code: String): String {
        val match = Regex("""package\s+([\w.]+);""").find(code)
        val packageName = match?.groupValues?.get(1) ?: ""
        return packageName.replace('.', '/')
    }

    private fun getHostClasspath(): List<File> {
        return System.getProperty("java.class.path").split(File.pathSeparator).map { File(it) }
    }

    private fun getJdkHome(): File {
        return File(System.getProperty("java.home"))
    }
}

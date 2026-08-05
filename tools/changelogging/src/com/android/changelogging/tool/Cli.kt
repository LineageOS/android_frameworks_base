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

class InvalidCliArgsException(message: String) : Exception(message)

data class CliArgs(
    val inputFiles: List<File>,
    val classpathFiles: List<File>,
    val outputSrcJar: File,
    val noop: Boolean,
    val packages: List<String> = emptyList(),
    val emitCompanionClasses: Boolean = false,
)

class Cli {
    fun parseArgs(args: Array<String>): CliArgs {
        var classpathFiles = emptyList<File>()
        var outputSrcJar: File? = null
        var noop = false
        val inputFiles = mutableListOf<File>()
        val packages = mutableListOf<String>()
        var emitCompanionClasses = false

        var i = 0
        while (i < args.size) {
            when (val arg = args[i]) {
                "--emit-companion-classes" -> {
                    emitCompanionClasses = true
                    i += 1
                }
                "--classpath" -> {
                    requireArgs(i + 1 < args.size) { "Missing value for $arg" }
                    val cpString = args[i + 1]
                    classpathFiles = cpString.split(File.pathSeparator).map { File(it) }
                    i += 2
                }
                "--out-srcjar" -> {
                    requireArgs(i + 1 < args.size) { "Missing value for $arg" }
                    outputSrcJar = File(args[i + 1])
                    i += 2
                }
                "--packages" -> {
                    requireArgs(i + 1 < args.size) { "Missing value for $arg" }
                    packages.addAll(
                        args[i + 1].split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    )
                    i += 2
                }
                "--noop" -> {
                    noop = true
                    i += 1
                }
                else -> {
                    inputFiles.add(File(arg))
                    i += 1
                }
            }
        }

        requireArgs(outputSrcJar != null) { "Missing required argument --out-srcjar" }

        requireArgs(requireNotNull(outputSrcJar).name.endsWith(".srcjar")) {
            "Output file must be a .srcjar file"
        }
        requireArgs(!inputFiles.isEmpty()) { "No input files provided" }

        if (inputFiles.size == 1) {
            val inputFile = inputFiles[0]
            requireArgs(inputFile.name.endsWith(".srcjar") || inputFile.name.endsWith(".java")) {
                "Input file must be a .srcjar or .java file"
            }
        } else {
            inputFiles.forEach { file ->
                requireArgs(file.name.endsWith(".java")) {
                    "Input file $file must be a .java file when multiple input files are provided"
                }
            }
        }

        return CliArgs(
            inputFiles,
            classpathFiles,
            requireNotNull(outputSrcJar),
            noop,
            packages,
            emitCompanionClasses,
        )
    }

    fun printUsage() {
        println(
            "Usage: changelogging [--classpath <paths>] [--out-srcjar <output.srcjar>] [--packages <pkg1,pkg2,...>] [--emit-companion-classes] [--noop] <input.srcjar>"
        )
        println(
            "Usage: changelogging [--classpath <paths>] [--out-srcjar <output.srcjar>] [--packages <pkg1,pkg2,...>] [--emit-companion-classes] [--noop] [<input.java>, ...]"
        )
    }

    private inline fun requireArgs(value: Boolean, lazyMessage: () -> Any) {
        if (!value) {
            throw InvalidCliArgsException(lazyMessage().toString())
        }
    }
}

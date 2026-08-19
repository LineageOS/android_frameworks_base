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
 * Resolver for Soong module dependencies and output JAR paths.
 *
 * Parses "out/soong/module_bp_java_deps.json" to locate compiled JAR files
 * and dependency metadata for specified Soong modules.
 */
package com.android.platform.test.ravenwood.ravenhelper.trivialfinder

import com.android.hoststubgen.GeneralUserErrorException
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.File
import java.io.FileReader

data class SoongModuleInfo(
    val name: String,
    val moduleType: String = "",
    val dependencies: List<String> = emptyList(),
    val staticLibs: List<String> = emptyList(),
    val jars: List<String> = emptyList(),
    val srcs: List<String> = emptyList(),
    val path: List<String> = emptyList(),
)

class SoongDepsResolver(
    private val depsJsonFile: File,
    private val buildTop: File = File(System.getenv("ANDROID_BUILD_TOP") ?: "."),
) {

    /**
     * Resolves the given Soong module names to their compiled JAR file paths.
     */
    fun resolveModuleJars(moduleNames: Collection<String>): List<File> {
        val requested = moduleNames.toSet()
        if (requested.isEmpty()) {
            return emptyList()
        }

        val moduleMap = loadModules(requested)
        val missingModules = requested - moduleMap.keys
        if (missingModules.isNotEmpty()) {
            throw GeneralUserErrorException(
                "Soong module(s) not found in '${depsJsonFile.path}': " +
                        missingModules.joinToString(", ") +
                        ". Run 'refreshmod' or build the module."
            )
        }

        val resolvedFiles = mutableListOf<File>()
        val missingFiles = mutableListOf<String>()

        for (moduleName in moduleNames) {
            val info = moduleMap[moduleName] ?: continue
            val implJar = findImplementationJarForModule(moduleName, info, moduleMap)
            if (implJar != null) {
                resolvedFiles.add(implJar)
            } else {
                val nonStubJars = info.jars.filterNot { isHeaderStubPath(it) }
                if (nonStubJars.isNotEmpty()) {
                    for (jar in nonStubJars) {
                        val file = resolvePath(jar)
                        if (!file.exists()) {
                            missingFiles.add("${file.path} (from module '$moduleName')")
                        }
                    }
                } else {
                    missingFiles.add("Implementation JAR for module '$moduleName' (found only header/stub JARs or missing intermediate)")
                }
            }
        }

        if (missingFiles.isNotEmpty()) {
            throw GeneralUserErrorException(
                "The following output JAR file(s) do not exist on disk:\n  - " +
                        missingFiles.joinToString("\n  - ") +
                        "\nRun 'm <module-name>' to build the intermediate JARs before running trivial-finder."
            )
        }

        return resolvedFiles
    }

    private fun isHeaderStubPath(path: String): Boolean {
        val lower = path.lowercase()
        return lower.contains("/turbine/") || lower.contains("/turbine-combined/") || lower.contains("-headers/")
    }

    private fun findImplementationJarForModule(
        moduleName: String,
        info: SoongModuleInfo,
        moduleMap: Map<String, SoongModuleInfo>,
    ): File? {
        // 1. Check direct jars in info.jars that are NOT turbine/stub jars
        val directImplJars = info.jars
            .filterNot { isHeaderStubPath(it) }
            .map { resolvePath(it) }
            .filter { it.exists() }
        if (directImplJars.isNotEmpty()) {
            return directImplJars.first()
        }

        // 2. Look for intermediate combined/javac jars in out/soong/.intermediates for this module
        val directCandidate = findIntermediateJarOnDisk(moduleName, info.path.firstOrNull())
        if (directCandidate != null) {
            return directCandidate
        }

        // 3. Search static_libs (e.g. framework-minus-apex for framework-minus-apex-for-host)
        for (staticLib in info.staticLibs) {
            val staticInfo = moduleMap[staticLib] ?: loadModules(setOf(staticLib))[staticLib] ?: continue
            val staticDirect = staticInfo.jars
                .filterNot { isHeaderStubPath(it) }
                .map { resolvePath(it) }
                .filter { it.exists() }
            if (staticDirect.isNotEmpty()) {
                return staticDirect.first()
            }
            val staticOnDisk = findIntermediateJarOnDisk(staticLib, staticInfo.path.firstOrNull())
            if (staticOnDisk != null) {
                return staticOnDisk
            }
        }

        return null
    }

    private fun findIntermediateJarOnDisk(moduleName: String, modulePath: String?): File? {
        val basePath = if (!modulePath.isNullOrEmpty()) {
            File(buildTop, "out/soong/.intermediates/$modulePath/$moduleName")
        } else {
            File(buildTop, "out/soong/.intermediates/$moduleName")
        }
        if (!basePath.exists()) return null

        val searchCandidates = listOf(
            File(basePath, "android_common/combined/framework.jar"),
            File(basePath, "android_common/combined/$moduleName.jar"),
            File(basePath, "android_common/javac/$moduleName.jar"),
            File(basePath, "linux_glibc_common/combined/$moduleName.jar"),
            File(basePath, "linux_glibc_common/javac/$moduleName.jar"),
        )
        return searchCandidates.firstOrNull { it.exists() }
    }

    /**
     * Streams through the JSON file to parse only the requested modules, or all if requested is empty.
     */
    fun loadModules(targetModules: Set<String> = emptySet()): Map<String, SoongModuleInfo> {
        val result = mutableMapOf<String, SoongModuleInfo>()
        if (!depsJsonFile.exists()) {
            throw GeneralUserErrorException(
                "Soong dependencies JSON file not found at '${depsJsonFile.path}'. " +
                        "Specify with --soong-deps-json or build the tree."
            )
        }

        JsonReader(FileReader(depsJsonFile)).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                val moduleName = reader.nextName()
                if (targetModules.isEmpty() || moduleName in targetModules) {
                    val info = parseModuleInfo(reader, moduleName)
                    result[moduleName] = info
                } else {
                    reader.skipValue()
                }
            }
            reader.endObject()
        }

        return result
    }

    private fun parseModuleInfo(reader: JsonReader, moduleName: String): SoongModuleInfo {
        var moduleType = ""
        val dependencies = mutableListOf<String>()
        val staticLibs = mutableListOf<String>()
        val jars = mutableListOf<String>()
        val srcs = mutableListOf<String>()
        val path = mutableListOf<String>()

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "module_type" -> moduleType = reader.nextString()
                "dependencies" -> readStringArray(reader, dependencies)
                "static_libs" -> readStringArray(reader, staticLibs)
                "jars" -> readStringArray(reader, jars)
                "srcs" -> readStringArray(reader, srcs)
                "path" -> readStringArray(reader, path)
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        return SoongModuleInfo(
            name = moduleName,
            moduleType = moduleType,
            dependencies = dependencies,
            staticLibs = staticLibs,
            jars = jars,
            srcs = srcs,
            path = path,
        )
    }

    private fun readStringArray(reader: JsonReader, out: MutableList<String>) {
        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
            reader.beginArray()
            while (reader.hasNext()) {
                if (reader.peek() == JsonToken.STRING) {
                    out.add(reader.nextString())
                } else {
                    reader.skipValue()
                }
            }
            reader.endArray()
        } else {
            reader.skipValue()
        }
    }

    private fun resolvePath(pathStr: String): File {
        val f = File(pathStr)
        if (f.isAbsolute) {
            return f
        }
        val relativeToTop = File(buildTop, pathStr)
        if (relativeToTop.exists()) {
            return relativeToTop
        }
        return f
    }

    companion object {
        /**
         * Locate module_bp_java_deps.json using standard search paths.
         */
        fun findDefaultDepsJson(explicitPath: String? = null): File {
            if (!explicitPath.isNullOrEmpty()) {
                return File(explicitPath)
            }
            val candidates = listOf(
                File("out/soong/module_bp_java_deps.json"),
                File(System.getenv("ANDROID_BUILD_TOP") ?: "", "out/soong/module_bp_java_deps.json"),
                File(System.getenv("OUT_DIR") ?: "", "soong/module_bp_java_deps.json"),
            )
            for (candidate in candidates) {
                if (candidate.exists()) {
                    return candidate
                }
            }
            // Return default path even if non-existent so error mentions standard location
            return File("out/soong/module_bp_java_deps.json")
        }
    }
}

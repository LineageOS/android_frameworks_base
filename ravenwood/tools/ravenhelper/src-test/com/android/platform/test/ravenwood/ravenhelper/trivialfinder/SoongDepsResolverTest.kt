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
 * Unit tests for SoongDepsResolver.
 *
 * Verifies JSON dependency parsing, module lookup, JAR path resolution,
 * and error handling for missing modules and files.
 */
package com.android.platform.test.ravenwood.ravenhelper.trivialfinder

import com.android.hoststubgen.GeneralUserErrorException
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class SoongDepsResolverTest {

    @Test
    fun testParseModuleDepsJson() {
        val tempJson = File.createTempFile("module_bp_java_deps", ".json")
        tempJson.deleteOnExit()
        tempJson.writeText(
            """
            {
                "framework-minus-apex-for-host": {
                    "module_type": "java_library",
                    "dependencies": ["core-lambda-stubs", "ext"],
                    "jars": ["out/soong/framework-minus-apex-for-host.jar"],
                    "path": ["frameworks/base"],
                    "static_libs": ["framework-minus-apex"]
                },
                "other-module": {
                    "module_type": "android_ravenwood_test",
                    "dependencies": [],
                    "jars": ["out/soong/other-module.jar"]
                }
            }
            """.trimIndent()
        )

        val resolver = SoongDepsResolver(tempJson)
        val modules = resolver.loadModules()

        assertThat(modules).containsKey("framework-minus-apex-for-host")
        assertThat(modules).containsKey("other-module")

        val info = modules["framework-minus-apex-for-host"]!!
        assertThat(info.moduleType).isEqualTo("java_library")
        assertThat(info.dependencies).containsExactly("core-lambda-stubs", "ext").inOrder()
        assertThat(info.jars).containsExactly("out/soong/framework-minus-apex-for-host.jar")
        assertThat(info.staticLibs).containsExactly("framework-minus-apex")
    }

    @Test
    fun testResolveModuleJarsSuccess() {
        val tempJar = File.createTempFile("test-output", ".jar")
        tempJar.deleteOnExit()

        val tempJson = File.createTempFile("module_bp_java_deps", ".json")
        tempJson.deleteOnExit()
        tempJson.writeText(
            """
            {
                "target-module": {
                    "module_type": "java_library",
                    "jars": ["${tempJar.absolutePath}"]
                }
            }
            """.trimIndent()
        )

        val resolver = SoongDepsResolver(tempJson)
        val resolved = resolver.resolveModuleJars(listOf("target-module"))

        assertThat(resolved).containsExactly(tempJar)
    }

    @Test
    fun testResolveMissingModuleThrows() {
        val tempJson = File.createTempFile("module_bp_java_deps", ".json")
        tempJson.deleteOnExit()
        tempJson.writeText("{}")

        val resolver = SoongDepsResolver(tempJson)
        val e = assertThrows(GeneralUserErrorException::class.java) {
            resolver.resolveModuleJars(listOf("non-existent-module"))
        }

        assertThat(e.message).contains("non-existent-module")
        assertThat(e.message).contains("Soong module(s) not found")
    }

    @Test
    fun testResolveMissingJarFileThrows() {
        val tempJson = File.createTempFile("module_bp_java_deps", ".json")
        tempJson.deleteOnExit()
        tempJson.writeText(
            """
            {
                "target-module": {
                    "module_type": "java_library",
                    "jars": ["/path/to/non_existent_output_file.jar"]
                }
            }
            """.trimIndent()
        )

        val resolver = SoongDepsResolver(tempJson)
        val e = assertThrows(GeneralUserErrorException::class.java) {
            resolver.resolveModuleJars(listOf("target-module"))
        }

        assertThat(e.message).contains("non_existent_output_file.jar")
        assertThat(e.message).contains("do not exist on disk")
    }
}

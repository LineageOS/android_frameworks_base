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
import org.junit.Test

class CliTest {
    @Test
    fun validSingleSrcJar() {
        val parsed = Cli().parseArgs(arrayOf("--out-srcjar", "output.srcjar", "input.srcjar"))

        assertThat(parsed.inputFiles).hasSize(1)
        assertThat(parsed.inputFiles[0].path).isEqualTo("input.srcjar")
        assertThat(parsed.outputSrcJar.path).isEqualTo("output.srcjar")
        assertThat(parsed.noop).isFalse()
        assertThat(parsed.classpathFiles).isEmpty()
    }

    @Test
    fun validMultipleJavaFiles() {
        val parsed = Cli().parseArgs(arrayOf("--out-srcjar", "output.srcjar", "A.java", "B.java"))

        assertThat(parsed.inputFiles).hasSize(2)
        assertThat(parsed.inputFiles[0].path).isEqualTo("A.java")
        assertThat(parsed.inputFiles[1].path).isEqualTo("B.java")
        assertThat(parsed.outputSrcJar.path).isEqualTo("output.srcjar")
        assertThat(parsed.noop).isFalse()
        assertThat(parsed.classpathFiles).isEmpty()
    }

    @Test
    fun validMixedSrcJarAndJavaFiles() {
        val parsed =
            Cli()
                .parseArgs(
                    arrayOf(
                        "--out-srcjar",
                        "output.srcjar",
                        "input1.srcjar",
                        "input2.java",
                        "input3.srcjar",
                        "input4.java",
                    )
                )

        assertThat(parsed.inputFiles).hasSize(4)
        assertThat(parsed.inputFiles[0].path).isEqualTo("input1.srcjar")
        assertThat(parsed.inputFiles[1].path).isEqualTo("input2.java")
        assertThat(parsed.inputFiles[2].path).isEqualTo("input3.srcjar")
        assertThat(parsed.inputFiles[3].path).isEqualTo("input4.java")
        assertThat(parsed.outputSrcJar.path).isEqualTo("output.srcjar")
    }

    @Test
    fun withNoopFlag() {
        val parsed =
            Cli().parseArgs(arrayOf("--out-srcjar", "output.srcjar", "--noop", "input.srcjar"))

        assertThat(parsed.noop).isTrue()
    }

    @Test
    fun withClasspathFlag() {
        val classpath = "cpA.jar${File.pathSeparator}cpB.jar"
        val parsed =
            Cli()
                .parseArgs(
                    arrayOf(
                        "--classpath",
                        classpath,
                        "--out-srcjar",
                        "output.srcjar",
                        "input.srcjar",
                    )
                )

        assertThat(parsed.classpathFiles).hasSize(2)
        assertThat(parsed.classpathFiles[0].path).isEqualTo("cpA.jar")
        assertThat(parsed.classpathFiles[1].path).isEqualTo("cpB.jar")
    }

    @Test
    fun withEmitCompanionClassesFlag() {
        val parsed =
            Cli()
                .parseArgs(
                    arrayOf(
                        "--emit-companion-classes",
                        "--out-srcjar",
                        "output.srcjar",
                        "input.srcjar",
                    )
                )

        assertThat(parsed.emitCompanionClasses).isTrue()
    }

    @Test(expected = InvalidCliArgsException::class)
    fun missingOutSrcJarThrows() {
        Cli().parseArgs(arrayOf("input.java"))
    }

    @Test(expected = InvalidCliArgsException::class)
    fun outputFileNotSrcJarThrows() {
        Cli().parseArgs(arrayOf("--out-srcjar", "output.jar", "input.java"))
    }

    @Test(expected = InvalidCliArgsException::class)
    fun noInputFilesThrows() {
        Cli().parseArgs(arrayOf("--out-srcjar", "output.srcjar"))
    }

    @Test(expected = InvalidCliArgsException::class)
    fun singleInputInvalidExtensionThrows() {
        Cli().parseArgs(arrayOf("--out-srcjar", "output.srcjar", "input.txt"))
    }

    @Test(expected = InvalidCliArgsException::class)
    fun multipleInputsInvalidExtensionThrows() {
        Cli().parseArgs(arrayOf("--out-srcjar", "output.srcjar", "A.java", "B.txt"))
    }

    @Test(expected = InvalidCliArgsException::class)
    fun missingClasspathArgThrows() {
        Cli().parseArgs(arrayOf("--classpath"))
    }

    @Test
    fun withPackagesFlagSingle() {
        val parsed =
            Cli()
                .parseArgs(
                    arrayOf(
                        "--packages",
                        "com.android.server.wm",
                        "--out-srcjar",
                        "output.srcjar",
                        "input.srcjar",
                    )
                )

        assertThat(parsed.packages).containsExactly("com.android.server.wm")
    }

    @Test
    fun withPackagesFlagCommaSeparated() {
        val parsed =
            Cli()
                .parseArgs(
                    arrayOf(
                        "--packages",
                        "com.android.server.wm, com.android.server.display",
                        "--out-srcjar",
                        "output.srcjar",
                        "input.srcjar",
                    )
                )

        assertThat(parsed.packages)
            .containsExactly("com.android.server.wm", "com.android.server.display")
            .inOrder()
    }

    @Test(expected = InvalidCliArgsException::class)
    fun missingPackagesArgThrows() {
        Cli().parseArgs(arrayOf("--packages"))
    }
}

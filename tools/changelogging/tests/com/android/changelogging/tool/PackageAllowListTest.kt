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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PackageAllowListTest {
    @get:Rule val tempFolder = TemporaryFolder()
    private lateinit var file: File

    @Before
    fun setUp() {
        file = tempFolder.newFile("MyClass.java")
    }

    @Test
    fun packageIsAllowed() {
        file.writeText(
            """
            package com.package;

            public class MyClass {}
            """
                .trimIndent()
        )

        val allowList = PackageAllowList(listOf("com.package"))
        val extracted = InputFilesReader(listOf(file)).files[0]
        assertThat(allowList.check(extracted)).isTrue()
    }

    @Test
    fun subpackageIsAllowed() {
        file.writeText(
            """
            package com.package.subpackage;

            public class MyClass {}
            """
                .trimIndent()
        )

        val allowList = PackageAllowList(listOf("com.package"))
        val extracted = InputFilesReader(listOf(file)).files[0]
        assertThat(allowList.check(extracted)).isTrue()
    }

    @Test
    fun emptyAllowedPackagesAllowsAll() {
        file.writeText(
            """
            package com.anything;

            public class MyClass {}
            """
                .trimIndent()
        )

        val allowList = PackageAllowList(emptyList())
        val extracted = InputFilesReader(listOf(file)).files[0]
        assertThat(allowList.check(extracted)).isTrue()
    }

    @Test
    fun packageNotAllowedAndNoChangeLoggingAnnotations() {
        file.writeText(
            """
            package com.notallowed;

            public class MyClass {}
            """
                .trimIndent()
        )

        val allowList = PackageAllowList(listOf("com.package"))
        val extracted = InputFilesReader(listOf(file)).files[0]
        assertThat(allowList.check(extracted)).isFalse()
    }

    @Test(expected = IllegalArgumentException::class)
    fun packageNotAllowedWithChangeLoggingAnnotationsThrows() {
        file.writeText(
            """
            package com.notallowed;

            import android.tracing.changelogging.TrackedField;

            public class MyClass {
                @TrackedField
                private int myField;
            }
            """
                .trimIndent()
        )

        val allowList = PackageAllowList(listOf("com.package"))
        val extracted = InputFilesReader(listOf(file)).files[0]
        allowList.check(extracted)
    }

    @Test
    fun nonJavaFileReturnsFalse() {
        val nonJavaFile = tempFolder.newFile("readme.txt")
        nonJavaFile.writeText(
            """
            package com.example.wm;
            """
                .trimIndent()
        )

        val allowList = PackageAllowList(listOf("com.package"))
        val extracted = InputFilesReader(listOf(file)).files[0]
        assertThat(allowList.check(extracted)).isFalse()
    }
}

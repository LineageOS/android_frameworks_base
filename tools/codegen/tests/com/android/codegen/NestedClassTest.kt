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

package com.android.codegen

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertTrue
import org.junit.Test

class NestedClassTest {

    @Test
    fun testNestedClassCanonicalName() {
        val tempDir = Files.createTempDirectory("codegen_test").toFile()
        val tempFile = File(tempDir, "TestOuter.java")
        tempFile.writeText("""
            package com.example;

            import com.android.internal.util.DataClass;

            public class TestOuter {
                @DataClass(genBuilder = true)
                public static class TestInner implements android.os.Parcelable {
                    int myField;
                    public static final android.os.Parcelable.Creator<TestInner> CREATOR = null;
                }
            }
        """.trimIndent())

        try {
            val fileInfo = FileInfo(tempFile.readLines(), arrayOf(), tempFile)
            fileInfo.main()
            val generatedCode = fileInfo.stringBuilder.toString()

            // Verify inputSignatures metadata contains fully qualified name for CREATOR
            assertTrue(
                "Expected fully qualified name in inputSignatures metadata for CREATOR",
                    generatedCode.contains(
                        "android.os.Parcelable.Creator<com.example.TestOuter.TestInner> CREATOR"
                    )
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

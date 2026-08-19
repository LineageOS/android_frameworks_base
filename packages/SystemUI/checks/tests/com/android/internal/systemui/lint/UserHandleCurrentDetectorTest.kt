/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.internal.systemui.lint

import com.android.tools.lint.checks.infrastructure.TestFiles
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue
import org.junit.Test

@Suppress("UnstableApiUsage")
class UserHandleCurrentDetectorTest : SystemUILintDetectorTest() {

    override fun getDetector(): Detector = UserHandleCurrentDetector()

    override fun getIssues(): List<Issue> = listOf(UserHandleCurrentDetector.ISSUE)

    @Test
    fun testUserHandleCurrent() {
        lint()
            .files(
                TestFiles.java(
                        """
                    package test.pkg;
                    import android.os.UserHandle;

                    public class TestClass1 {
                        public void foo() {
                            int user = UserHandle.USER_CURRENT;
                        }
                    }
                """
                    )
                    .indented(),
                *androidStubs,
            )
            .issues(UserHandleCurrentDetector.ISSUE)
            .run()
            .expectWarningCount(1)
            .expectContains("USER_CURRENT does not automatically point to the current user")
    }

    @Test
    fun testUserHandleCurrentHandle() {
        lint()
            .files(
                TestFiles.java(
                        """
                    package test.pkg;
                    import android.os.UserHandle;

                    public class TestClass1 {
                        public void foo() {
                            UserHandle user = UserHandle.CURRENT;
                        }
                    }
                """
                    )
                    .indented(),
                *androidStubs,
            )
            .issues(UserHandleCurrentDetector.ISSUE)
            .run()
            .expectWarningCount(1)
            .expectContains("USER_CURRENT does not automatically point to the current user")
    }

    @Test
    fun testUserHandleCurrentInKotlin() {
        lint()
            .files(
                TestFiles.kotlin(
                        """
                    package test.pkg
                    import android.os.UserHandle

                    class TestClass1 {
                        fun foo() {
                            val user = UserHandle.USER_CURRENT
                        }
                    }
                """
                    )
                    .indented(),
                *androidStubs,
            )
            .issues(UserHandleCurrentDetector.ISSUE)
            .run()
            .expectWarningCount(1)
            .expectContains("USER_CURRENT does not automatically point to the current user")
    }
}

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

package com.google.android.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.checks.infrastructure.TestLintTask
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue
import org.junit.Test

class PackageSettingRebootTestDetectorTest : LintDetectorTest() {

    override fun getDetector(): Detector = PackageSettingRebootTestDetector()

    override fun getIssues(): List<Issue> = listOf(PackageSettingRebootTestDetector.ISSUE)

    override fun lint(): TestLintTask = super.lint().allowMissingSdk(true)

    @Test
    fun testPackageSettingFieldChangeTriggersWarning() {
        lint()
            .files(
                java(
                    "src/com/android/server/pm/PackageSetting.java",
                    """
                    package com.android.server.pm;
                    public class PackageSetting {
                        private String mName = "newName";
                    }
                    """
                ).indented()
            )
            .run()
            .expectWarningCount(1)
            .expectContains(
                "Field mName was added or modified. Any change to a field" +
                " in this class requires a corresponding hostside CTS" +
                " test that involves rebooting the device and verifying" +
                " that the changes are preserved after reboot. This" +
                " warning will not go away. Please acknowledge that this" +
                " has been done by adding a comment with the added tests" +
                " or by including details in the TEST= tag in your" +
                " commit message.")
    }

    fun testPackageSettingMethodOnlyDoesNotTrigger() {
        lint()
            .files(
                java(
                    "src/com/android/server/pm/PackageSetting.java",
                    """
                    package com.android.server.pm;
                    public class PackageSetting {
                        public void doSomething() {}
                    }
                    """
                ).indented()
            )
            .run()
            .expectClean()
    }

    @Test
    fun testPackageSettingSuppressLintDoesNotTrigger() {
        lint()
            .files(
                java(
                    "src/com/android/server/pm/PackageSetting.java",
                    """
                    package com.android.server.pm;
                    @SuppressLint("PackageSettingRebootTest")
                    public class PackageSetting {
                        private String mName;
                    }
                    """
                ).indented()
            )
            .run()
            .expectClean()
    }
}

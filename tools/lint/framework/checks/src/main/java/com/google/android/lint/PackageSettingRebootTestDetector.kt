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

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import org.jetbrains.uast.UClass

/**
 * A custom lint check to remind developers that field changes in
 * `PackageSetting` have been tested with a hostside CTS reboot test.
 */
class PackageSettingRebootTestDetector : Detector(), SourceCodeScanner {

    override fun getApplicableUastTypes() = listOf(UClass::class.java)

    override fun createUastHandler(context: JavaContext): UElementHandler =
        PackageSettingHandler(context)

    private inner class PackageSettingHandler(val context: JavaContext) :
        UElementHandler() {
        override fun visitClass(node: UClass) {
            val isPackageSetting =
                node.qualifiedName == "com.android.server.pm.PackageSetting" ||
                    (node.name == "PackageSetting"
                    && context.file.name == "PackageSetting.java")
            if (isPackageSetting) {
                for (field in node.fields) {
                    context.report(
                        ISSUE,
                        field,
                        context.getNameLocation(field),
                        "Field `${field.name}` was added or modified. Any" +
                        " change to a field in this class requires a" +
                        " corresponding hostside CTS test that involves" +
                        " rebooting the device and verifying that the changes" +
                        " are preserved after reboot. This warning will not" +
                        " go away. Please acknowledge that this has been done" +
                        " by adding a comment with the added tests or by" +
                        " including details in the TEST= tag in your commit" +
                        " message.",
                    )
                }
            }
        }
    }

    companion object {
        private val explanation =
            """
            Any changes made to `PackageSetting.java` require a corresponding \
            hostside CTS test that involves rebooting the device and checking \
            that the changes made to the package data structures are still \
            preserved.
            """
                .trimIndent()

        @JvmField
        val ISSUE =
            Issue.create(
                id = "PackageSettingRebootTest",
                briefDescription =
                    "PackageSetting change requires a reboot test.",
                explanation = explanation,
                category = Category.CORRECTNESS,
                priority = 6,
                severity = Severity.WARNING,
                implementation =
                    Implementation(
                        PackageSettingRebootTestDetector::class.java,
                        Scope.JAVA_FILE_SCOPE,
                    ),
            )
    }
}

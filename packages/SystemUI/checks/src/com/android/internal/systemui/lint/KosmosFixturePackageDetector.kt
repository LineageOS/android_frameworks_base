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

package com.android.internal.systemui.lint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UFile

/**
 * Detects if a Kosmos fixture is created in a different package than the object it initializes.
 * Heuristic: Checks if a file named `FooKosmos.kt` imports `Foo`.
 */
@Suppress("UnstableApiUsage")
class KosmosFixturePackageDetector : Detector(), Detector.UastScanner {

    override fun getApplicableUastTypes(): List<Class<out UElement>> {
        return listOf(UFile::class.java)
    }

    override fun createUastHandler(context: JavaContext): UElementHandler {
        return object : UElementHandler() {
            override fun visitFile(node: UFile) {
                val fileName = context.file.name
                if (!fileName.endsWith("Kosmos.kt")) {
                    return
                }

                val objectName = fileName.removeSuffix("Kosmos.kt")
                if (objectName.isEmpty()) {
                    return
                }

                node.imports.forEach { importStatement ->
                    val importText =
                        importStatement.importReference?.asSourceString() ?: return@forEach
                    if (importText == objectName || importText.endsWith(".$objectName")) {
                        context.report(
                            issue = ISSUE,
                            scope = importStatement,
                            location = context.getLocation(importStatement),
                            message =
                                "Kosmos fixtures should live in the same package as the object they're initializing. " +
                                    "Found import of $objectName in $fileName.",
                        )
                    }
                }
            }
        }
    }

    companion object {
        @JvmStatic
        val ISSUE =
            Issue.create(
                id = "KosmosFixturePackageViolation",
                briefDescription = "Kosmos fixture in wrong package.",
                explanation =
                    """
                Kosmos fixtures in SystemUI should live in the same package as the object they're initializing.
                If a file named `FooKosmos.kt` imports `Foo`, it implies they are in different packages.
                Please move the Kosmos file to the same package as the object it initializes.
            """,
                category = Category.TESTING,
                priority = 8,
                severity = Severity.WARNING,
                implementation =
                    Implementation(KosmosFixturePackageDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )
    }
}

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

import com.android.tools.lint.checks.infrastructure.TestFiles
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue
import org.junit.Test

class KosmosFixturePackageDetectorTest : SystemUILintDetectorTest() {

    override fun getDetector(): Detector = KosmosFixturePackageDetector()

    override fun getIssues(): List<Issue> = listOf(KosmosFixturePackageDetector.ISSUE)

    @Test
    fun fileImportsTargetObject_triggersWarning() {
        lint()
            .allowCompilationErrors()
            .files(
                TestFiles.kotlin(
                        """
                    package com.android.systemui.kosmos

                    import com.android.systemui.foo.Foo
                    import com.android.systemui.kosmos.Kosmos.Fixture

                    val foo by Fixture {
                      Foo()
                    }
                    """
                    )
                    .to("src/com/android/systemui/kosmos/FooKosmos.kt")
                    .indented()
            )
            .issues(KosmosFixturePackageDetector.ISSUE)
            .run()
            .expectWarningCount(1)
            .expect(
                """
                src/src/com/android/systemui/kosmos/FooKosmos.kt:3: Warning: Kosmos fixtures should live in the same package as the object they're initializing. Found import of Foo in FooKosmos.kt. [KosmosFixturePackageViolation]
                import com.android.systemui.foo.Foo
                ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                0 errors, 1 warnings
                """
            )
    }

    @Test
    fun fileDoesNotImportTargetObject_noWarning() {
        lint()
            .allowCompilationErrors()
            .files(
                TestFiles.kotlin(
                        """
                    package com.android.systemui.foo

                    // No import of Foo because it's in the same package
                    import com.android.systemui.kosmos.Kosmos.Fixture

                    val foo by Fixture {
                      Foo()
                    }
                    """
                    )
                    .to("src/com/android/systemui/foo/FooKosmos.kt")
                    .indented()
            )
            .issues(KosmosFixturePackageDetector.ISSUE)
            .run()
            .expectWarningCount(0)
    }

    @Test
    fun fileImportsDifferentObjectWithSamePrefix_noWarning() {
        lint()
            .allowCompilationErrors()
            .files(
                TestFiles.kotlin(
                        """
                    package com.android.systemui.kosmos

                    import com.android.systemui.foo.FooBar
                    import com.android.systemui.kosmos.Kosmos.Fixture

                    val foo by Fixture {
                      Foo(fooBar = FooBar())
                    }
                    """
                    )
                    .to("src/com/android/systemui/kosmos/FooKosmos.kt")
                    .indented()
            )
            .issues(KosmosFixturePackageDetector.ISSUE)
            .run()
            .expectWarningCount(0)
    }

    @Test
    fun fileWithPrefixNameImportsBaseObject_noWarning() {
        lint()
            .allowCompilationErrors()
            .files(
                TestFiles.kotlin(
                        """
                    package com.android.systemui.kosmos

                    import com.android.systemui.foo.Foo
                    import com.android.systemui.kosmos.Kosmos.Fixture

                    val fooBar by Fixture {
                      FooBar(foo = Foo())
                    }
                    """
                    )
                    .to("src/com/android/systemui/kosmos/FooBarKosmos.kt")
                    .indented()
            )
            .issues(KosmosFixturePackageDetector.ISSUE)
            .run()
            .expectWarningCount(0)
    }

    @Test
    fun nonKosmosFile_noWarning() {
        lint()
            .allowCompilationErrors()
            .files(
                TestFiles.kotlin(
                        """
                    package com.android.systemui.foo

                    import com.android.systemui.bar.Foo

                    class FooBar
                    """
                    )
                    .to("src/com/android/systemui/foo/FooBar.kt")
                    .indented()
            )
            .issues(KosmosFixturePackageDetector.ISSUE)
            .run()
            .expectWarningCount(0)
    }
}

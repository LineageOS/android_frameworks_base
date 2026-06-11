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

class FlowLatestDetectorTest : SystemUILintDetectorTest() {

    override fun getDetector(): Detector = FlowLatestDetector()

    override fun getIssues(): List<Issue> = listOf(FlowLatestDetector.ISSUE)

    @Test
    fun mapLatestWithNonSuspendingLambda_flagsWarning() {
        lint()
            .files(
                TestFiles.kotlin(
                    """
                    package test.pkg

                    import kotlinx.coroutines.flow.Flow
                    import kotlinx.coroutines.flow.mapLatest

                    fun test(flow: Flow<Int>) {
                        flow.mapLatest { value ->
                            value * 2
                        }
                    }
                    """
                        .trimIndent()
                ),
                *androidStubs,
            )
            .run()
            .expect(
                """
                src/test/pkg/test.kt:7: Warning: This mapLatest lambda does not call any suspending functions, so starting and canceling coroutines for each emission is unnecessary overhead. Use mapDirect if you need conflation (e.g. rapidly emitting values are dropped if your collector is too slow in handling them), or map otherwise. [MapLatestUsage]
                    flow.mapLatest { value ->
                         ~~~~~~~~~
                0 errors, 1 warnings
                """
                    .trimIndent()
            )
            .expectFixDiffs(
                """
                Fix for src/test/pkg/test.kt line 7: Replace with mapDirect:
                @@ -2,0 +3 @@
                +import com.android.systemui.util.kotlin.mapDirect
                @@ -7 +8 @@
                -    flow.mapLatest { value ->
                +    flow.mapDirect { value ->
                Fix for src/test/pkg/test.kt line 7: Replace with map:
                @@ -7 +7 @@
                -    flow.mapLatest { value ->
                +    flow.map { value ->
                """
                    .trimIndent()
            )
    }

    @Test
    fun mapLatestWithSuspendingLambda_doesNotFlag() {
        lint()
            .files(
                TestFiles.kotlin(
                    """
                    package test.pkg

                    import kotlinx.coroutines.flow.Flow
                    import kotlinx.coroutines.flow.mapLatest
                    import kotlinx.coroutines.delay

                    fun test(flow: Flow<Int>) {
                        flow.mapLatest { value ->
                            delay(100)
                            value * 2
                        }
                    }
                    """
                        .trimIndent()
                ),
                *androidStubs,
            )
            .run()
            .expectClean()
    }

    @Test
    fun mapLatestWithNonSuspendingCallableReference_flagsWarning() {
        lint()
            .files(
                TestFiles.kotlin(
                    """
                    package test.pkg

                    import kotlinx.coroutines.flow.Flow
                    import kotlinx.coroutines.flow.mapLatest

                    fun transform(value: Int): Int = value * 2

                    fun test(flow: Flow<Int>) {
                        flow.mapLatest(::transform)
                    }
                    """
                        .trimIndent()
                ),
                *androidStubs,
            )
            .run()
            .expect(
                """
                src/test/pkg/test.kt:9: Warning: This mapLatest lambda does not call any suspending functions, so starting and canceling coroutines for each emission is unnecessary overhead. Use mapDirect if you need conflation (e.g. rapidly emitting values are dropped if your collector is too slow in handling them), or map otherwise. [MapLatestUsage]
                    flow.mapLatest(::transform)
                         ~~~~~~~~~
                0 errors, 1 warnings
                """
                    .trimIndent()
            )
    }

    @Test
    fun mapLatestWithSuspendingCallableReference_doesNotFlag() {
        lint()
            .files(
                TestFiles.kotlin(
                    """
                    package test.pkg

                    import kotlinx.coroutines.flow.Flow
                    import kotlinx.coroutines.flow.mapLatest

                    suspend fun transform(value: Int): Int = value * 2

                    fun test(flow: Flow<Int>) {
                        flow.mapLatest(::transform)
                    }
                    """
                        .trimIndent()
                ),
                *androidStubs,
            )
            .run()
            .expectClean()
    }
}

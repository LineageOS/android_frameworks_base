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

package com.android.systemui.coroutine

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.advanceUntilIdle
import com.android.systemui.kosmos.assertWithMessageBuilder
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.google.common.truth.Truth.assertWithMessage
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.withTimeoutOrNull

private val Kosmos.coroutineCounter by Fixture { CoroutineCounter() }

/**
 * Returns a [Kosmos] instance with and attached [coroutineCounter] in the `CoroutineContext` of its
 * [TestScope] such that [assertCoroutineCount] can be used later.
 */
fun Kosmos.withCoroutineCounter(): Kosmos {
    testScope = TestScope(testDispatcher + coroutineCounter)
    return this
}

/**
 * Counts the number of coroutine jobs seen after running [block] and returns that number.
 *
 * If [includeCurrentJobs] is overridden to `true`, the actual count will include coroutine jobs
 * that are already present _before_ [block] finished running. If [includeCurrentJobs] is left as
 * `false`, a baseline will be taken before [block] is run and all coroutine jobs active before
 * [block] is run will be skipped in the count (but new child jobs added to the subtrees of those
 * jobs _will_ be counted).
 *
 * [waitForStableCountTimeout] controls the maximum amount of time spent waiting for the number of
 * coroutine jobs to stabilize both _before_ [block] and _after_ block is run.
 *
 * [withCoroutineCounter] must have been called before this function is called.
 */
suspend fun Kosmos.countCoroutines(
    includeCurrentJobs: Boolean = false,
    waitForStableCountTimeout: Duration = 5.seconds,
    block: suspend Kosmos.() -> Unit = {},
): Int {
    check(testScope.coroutineContext[CoroutineCounter.Key] != null) {
        "To count coroutines, the testScope must have a CoroutineCounter in its CoroutineContext." +
            " Use withCoroutineCounter early in your test to set that up!"
    }

    if (!includeCurrentJobs) {
        assertWithMessage(
                "Timed out while waiting for the number of coroutines to stabilize" +
                    " before running the logic"
            )
            .that(waitForStableCount(timeout = waitForStableCountTimeout))
            .isTrue()
        coroutineCounter.captureBaseline()
    }
    return try {
        block()

        assertWithMessage(
                "Timed out while waiting for the number of coroutines to stabilize" +
                    " after running the logic"
            )
            .that(waitForStableCount(timeout = waitForStableCountTimeout))
            .isTrue()

        coroutineCounter.jobCount
    } finally {
        if (!includeCurrentJobs) {
            coroutineCounter.clearBaseline()
        }
    }
}

/**
 * Asserts that the number of coroutine jobs seen after running [block] is the same as [expected].
 *
 * If [includeCurrentJobs] is overridden to `true`, the actual count will include coroutine jobs
 * that are already present _before_ [block] finished running. If [includeCurrentJobs] is left as
 * `false`, a baseline will be taken before [block] is run and all coroutine jobs active before
 * [block] is run will be skipped in the count (but new child jobs added to the subtrees of those
 * jobs _will_ be counted).
 *
 * [waitForStableCountTimeout] controls the maximum amount of time spent waiting for the number of
 * coroutine jobs to stabilize both _before_ [block] and _after_ block is run.
 *
 * [withCoroutineCounter] must have been called before this function is called.
 */
suspend fun Kosmos.assertCoroutineCount(
    expected: Int,
    includeCurrentJobs: Boolean = false,
    waitForStableCountTimeout: Duration = 5.seconds,
    block: suspend Kosmos.() -> Unit = {},
) {
    val actual =
        countCoroutines(
            includeCurrentJobs = includeCurrentJobs,
            waitForStableCountTimeout = waitForStableCountTimeout,
            block = block,
        )

    assertWithMessageBuilder {
            buildString {
                append("Coroutine job count mismatch.")
                append(" expected=$expected, actual=$actual.")
                if (actual > expected) {
                    append(
                        " The new number is higher than expected. Since coroutine jobs can" +
                            " have non-negligible overhead, this test failure might be" +
                            " detecting a possible performance or system health regression."
                    )
                } else {
                    append(
                        " The new number is lower than expected. Since coroutine jobs can" +
                            " have non-negligible overhead, this test failure might be" +
                            " detecting a possible performance or system health IMPROVEMENT." +
                            " It might also actually be catching a functional regression if" +
                            " your changes didn't mean to reduce the amount of work the code" +
                            " executes, so before you fix the expected value, think whether" +
                            " this is expected."
                    )
                }
                append(
                    " If this change is expected, change the expected amount to match the" +
                        " actual amount for this test."
                )
            }
        }
        .that(actual)
        .isEqualTo(expected)
}

/**
 * Keeps running until either the timeout occurs or until the number of coroutine jobs becomes
 * stable.
 *
 * @param timeout The maximum amount of time to wait for the coroutine job count to stabilize
 * @return `true` if the coroutine count stabilized; `false` if it didn't, and we timed out while
 *   waiting for it
 */
private suspend fun Kosmos.waitForStableCount(timeout: Duration): Boolean {
    return withTimeoutOrNull(timeout) {
        var countStable = false
        var latestCount = coroutineCounter.jobCount
        while (!countStable) {
            advanceUntilIdle()
            runCurrent()
            val countAfterRunCurrent = coroutineCounter.jobCount
            if (countAfterRunCurrent == latestCount) {
                countStable = true
            } else {
                latestCount = countAfterRunCurrent
            }
        }
    } != null
}

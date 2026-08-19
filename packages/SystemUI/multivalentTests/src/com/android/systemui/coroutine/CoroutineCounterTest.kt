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

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmos
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class CoroutineCounterTest : SysuiTestCase() {

    private val kosmos = testKosmos().withCoroutineCounter()

    @Test fun count_startsAtZero() = kosmos.runTest { assertCoroutineCount(expected = 0) {} }

    @Test
    fun count_withSingleJob() = kosmos.runTest {
        assertCoroutineCount(expected = 1) { launchJob() }
    }

    @Test
    fun count_withThreeJobs() = kosmos.runTest {
        assertCoroutineCount(expected = 3) { launchJobs(3) }
    }

    @Test
    fun count_whenThreeJobsTwoCancelled() = kosmos.runTest {
        assertCoroutineCount(expected = 1) {
            val jobs = launchJobs(3)
            jobs[0].cancel()
            jobs[2].cancel()
        }
    }

    @Test
    fun count_withSingleJobCancelled() = kosmos.runTest {
        assertCoroutineCount(expected = 0) {
            val job = launchJob()
            job.cancel()
        }
    }

    @Test
    fun count_withJobWithTwoChildren() = kosmos.runTest {
        assertCoroutineCount(expected = 3) { launchJob { launchJobs(2) } }
    }

    @Test
    fun count_withJobWithTwoChildrenIsCancelled() = kosmos.runTest {
        assertCoroutineCount(expected = 0) {
            val job = launchJob { launchJobs(2) }
            job.cancel()
        }
    }

    @Test
    fun count_complexTree() = kosmos.runTest {
        assertCoroutineCount(expected = 10) {
            launchJobs(4) { index ->
                if (index % 2 == 0) {
                    launchJob { launchJobs(2) }
                }
            }
        }
    }

    @Test
    fun count_withTwoTrees_oneRootedInBaseline() = kosmos.runTest {
        // This job is set up to only add 5 child jobs to its subtree when "deferred" completes.
        // Because we launch this job before we call assertCoroutineCount below, this job will
        // be
        // added to the captured baseline and will not be counted. That said, its children will
        // be
        // added after the baseline is captured so they will be counted.
        val deferred = CompletableDeferred<Unit>()
        launchJob {
            deferred.await()
            launchJob()
            launchJob { launchJobs(2) }
            launchJob()
        }

        assertCoroutineCount(expected = 11) {
            // Add a second subtree that is entirely added after the baseline was captured; it
            // has 6
            // jobs.
            launchJob {
                launchJob()
                launchJob { launchJobs(2) }
                launchJob()
            }

            // Make the original subtree now expand to 6 jobs too. The original job added before
            // the
            // baseline was captured will not count.
            deferred.complete(Unit)
        }
    }

    private fun Kosmos.launchJobs(count: Int, block: suspend (index: Int) -> Unit = {}): List<Job> {
        return buildList { repeat(count) { index -> add(launchJob { block(index) }) } }
    }

    private fun Kosmos.launchJob(block: suspend () -> Unit = {}): Job {
        return testScope.backgroundScope.launch {
            block()
            awaitCancellation()
        }
    }
}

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

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CopyableThreadContextElement
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job

/**
 * [CoroutineContext] element meant for counting coroutines that get added to a context in test
 * environments.
 *
 * To use, add it to the context used by the `TestScope` of your tests. See [withCoroutineCounter]
 * which does it for you. Then, use [captureBaseline] to remember the jobs that are already there
 * before you start counting (running tests already has some active coroutines so you'd want to
 * ignore them) and [clearBaseline] when done. See [assertCoroutineCount] that does it for you.
 *
 * Because this is meant for test environment, this class assumes single threaded access and is,
 * therefore, not thread safe. Do not use in production!
 */
@OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
class CoroutineCounter : CopyableThreadContextElement<Unit> {

    /** Number of _active_ jobs added since the last call to [captureBaseline]. */
    val jobCount: Int
        get() {
            var result = 0
            val inactiveJobs = mutableSetOf<Job>()
            jobs.forEach { job ->
                val countForThisJob = job.countJobs(ignored = baselineJobs)
                if (countForThisJob == 0) {
                    inactiveJobs.add(job)
                }
                result += countForThisJob
            }
            jobs.removeAll(inactiveJobs)
            return result
        }

    override val key: CoroutineContext.Key<*>
        get() = Key

    /**
     * Stores the [Job] instances that were already present when [captureBaseline] was last called.
     */
    private val baselineJobs = mutableSetOf<Job>()
    private var baselineCaptured = false

    /** Stores the _active_ [Job] instances that were added since the last baseline was captured. */
    private val jobs = mutableSetOf<Job>()

    /**
     * Captures and saves the collection of all active jobs in the [CoroutineContext] that this
     * [CoroutineCounter] is in.
     *
     * Reads of [jobCount] will not include any [Job] instances that are present in the baseline.
     *
     * Call [clearBaseline] to clear it and reset it. Subsequent calls to [captureBaseline] will
     * fail if [clearBaseline] isn't called in between them.
     */
    fun captureBaseline() {
        assert(!baselineCaptured) {
            "Can't capture a new baseline when there's already a baseline. Call clearBaseline!"
        }

        jobs.forEach { job -> baselineJobs.addAll(job.flattenTree(ignored = emptySet())) }

        baselineCaptured = true
    }

    /** Clears any baseline captured by [captureBaseline]. */
    fun clearBaseline() {
        assert(baselineCaptured) {
            "Can't clear a captured baseline if no baseline was captured. Call captureBaseline!s"
        }
        baselineJobs.clear()
        baselineCaptured = false
    }

    @OptIn(DelicateCoroutinesApi::class)
    override fun copyForChild(): CopyableThreadContextElement<Unit> {
        return this
    }

    override fun mergeForChild(overwritingElement: CoroutineContext.Element): CoroutineContext {
        return overwritingElement
    }

    override fun updateThreadContext(context: CoroutineContext) {
        val job = context[Job]
        if (job != null && job !in jobs) {
            jobs.add(job)
        }
    }

    override fun restoreThreadContext(context: CoroutineContext, oldState: Unit) {}

    /**
     * Returns a set of [Job] instances that are active and not in the [ignored] set, in the subtree
     * rooted at [this] [Job].
     */
    private fun Job.flattenTree(ignored: Set<Job>): Set<Job> {
        val result = mutableSetOf<Job>()
        visitSubtree(ignored) { job -> result.add(job) }
        return result
    }

    /**
     * Returns the number of active jobs not in the [ignored] set, in the subtree rooted at [this]
     * [Job].
     */
    private fun Job.countJobs(ignored: Set<Job>): Int {
        var result = 0
        visitSubtree(ignored) { result++ }
        return result
    }

    /**
     * Visits (e.g. runs the [visitor] logic on) each [Job] instance, in the subtree rooted at
     * [this] [Job].
     *
     * [Job] instances that are in the [ignored] set are not visited but their subtrees are.
     *
     * [Job] instances that are inactive are not visited and their subtrees are also skipped.
     */
    private fun Job.visitSubtree(ignored: Set<Job>, visitor: (Job) -> Unit) {
        if (!isActive) return

        if (this !in ignored) {
            visitor(this)
        }

        children.forEach { child -> child.visitSubtree(ignored, visitor) }
    }

    companion object Key : CoroutineContext.Key<CoroutineCounter>
}

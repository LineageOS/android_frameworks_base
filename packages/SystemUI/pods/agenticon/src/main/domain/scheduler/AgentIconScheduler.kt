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

package com.android.systemui.agenticon.domain.scheduler

import com.android.systemui.Dumpable
import com.android.systemui.agenticon.domain.scheduler.model.InsertionBehavior
import com.android.systemui.agenticon.domain.scheduler.model.InterruptionBehavior
import com.android.systemui.agenticon.domain.scheduler.model.ItemCategory
import com.android.systemui.agenticon.domain.scheduler.model.QueuePolicy
import com.android.systemui.agenticon.domain.scheduler.model.SchedulableItem
import com.android.systemui.agenticon.domain.scheduler.model.ScheduledEntry
import com.android.systemui.agenticon.domain.scheduler.model.SchedulerState
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import java.io.PrintWriter
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Scheduler for Agent Icon UI events. Allows callers to [schedule] events and emits an
 * [activeState] that represents the currently active element. It supports priority arbitration,
 * configurable durations, timeouts, and customizable behaviors.
 *
 * It supports adding new [SchedulableItem]s and defining their behaviors declaratively. This makes
 * understanding, maintaining, and extending the events easy without needing to understand or modify
 * the internal scheduler engine. The [AgentIconScheduler] code should never branch on any specific
 * event model directly; instead, all behaviors should be configurable through either properties or
 * declared behaviors.
 *
 * Internally, the events are kept in per-category queues that have a priority order and other
 * customization. Per-category customization can be done on [ItemCategory].
 *
 * @see SchedulableItem
 * @see ItemCategory
 */
class AgentIconScheduler(
    logBuffer: LogBuffer,
    private val timeSource: TimeSource,
    private val backgroundScope: CoroutineScope,
    private val backgroundDispatcher: CoroutineDispatcher,

    /**
     * When this flow emits true, all events whose [QueuePolicy.allowsSuppression] is true will be
     * interrupted or deferred. Events that do not allow suppression will continue to be scheduled
     * normally. When suppression ends, previously suppressed events might be processed in order of
     * priority again.
     */
    private val isSuppressedFlow: Flow<Boolean>,
) : Dumpable {
    private val _activeState = MutableStateFlow<SchedulerState>(SchedulerState.Idle)

    /**
     * Observable flow representing the current scheduler state.
     *
     * When all queues are empty, it will emit [SchedulerState.Idle]. Otherwise, emits the currently
     * active state [SchedulerState.Active] which holds the originally scheduled [SchedulableItem].
     */
    val activeState: StateFlow<SchedulerState> = _activeState.asStateFlow()

    private val logger = Logger(logBuffer, "Scheduler")

    private val bucketQueue = BucketQueue()

    private var activeEntry: ScheduledEntry? = null
    private var activeTimerJob: Job? = null
    private var activeStartedAt: TimeMark? = null
    private var isSuppressed: Boolean = false

    fun start() {
        backgroundScope.launch(backgroundDispatcher) {
            isSuppressedFlow.collect { suppressed -> onSuppressionChanged(suppressed) }
        }
    }

    /**
     * Schedules [event] on the AgentIcon UI.
     *
     * The resulting active event can be observed on [activeState]. The event behavior is configured
     * via [SchedulableItem] properties.
     *
     * @return A [Deferred] that completes with whether the event was displayed on screen for its
     *   minimum required duration. Guaranteed to complete within [SchedulableItem.timeout].
     */
    suspend fun schedule(event: SchedulableItem): Deferred<Boolean> =
        withContext(backgroundDispatcher) {
            if (event.insertionBehavior == InsertionBehavior.REPLACE_CATEGORY) {
                clearQueuedEntries { it.category == event.category }
            }

            val result = CompletableDeferred<Boolean>()
            val entry = ScheduledEntry(event, enqueuedAt = timeSource.markNow(), result = result)

            launchTimeoutWatchdog(entry)

            logger.v({ "Enqueued $str1 with behavior=$str2" }) {
                str1 = entry.item.toString()
                str2 = event.insertionBehavior.name
            }

            val atStart = event.insertionBehavior != InsertionBehavior.END
            bucketQueue.enqueue(entry, atStart = atStart) { evicted ->
                logger.d({ "Evicted $str1 due to bucket capacity overflow" }) {
                    str1 = evicted.item.toString()
                }
                evicted.complete()
            }

            scheduleNext()
            return@withContext result
        }

    /**
     * Clears queued and/or active entries matching [predicate] (or all entries if null).
     *
     * The [Deferred] results returned from calls to [schedule] for these events will be completed
     * and all timers are cancelled.
     */
    suspend fun clear(predicate: ((SchedulableItem) -> Boolean)? = null) =
        withContext(backgroundDispatcher) {
            logger.d({ "Clearing scheduler entries (hasPredicate=$bool1)" }) {
                bool1 = predicate != null
            }

            activeEntry?.let {
                if (predicate == null || predicate(it.item)) {
                    cancelActiveEntry()
                }
            }

            clearQueuedEntries(predicate)
            scheduleNext()
        }

    private fun clearQueuedEntries(predicate: ((SchedulableItem) -> Boolean)? = null) {
        val removed = bucketQueue.removeAll(predicate)
        removed.forEach { it.complete() }
    }

    private fun launchTimeoutWatchdog(entry: ScheduledEntry) {
        val watchdogJob =
            backgroundScope.launch(backgroundDispatcher) {
                delay(entry.item.timeout)
                logger.d({ "Watchdog expired for $str1 after ${long1}ms" }) {
                    str1 = entry.item.toString()
                    long1 = entry.item.timeout.inWholeMilliseconds
                }

                if (activeEntry == entry) {
                    finishActiveEntry()
                } else {
                    bucketQueue.remove(entry)
                    entry.complete()
                    scheduleNext()
                }
            }
        entry.result.invokeOnCompletion { watchdogJob.cancel() }
    }

    private fun scheduleNext() {
        checkAndInterruptActiveEntry()
        if (activeEntry != null) return

        val nextEntry = bucketQueue.pollHighestPriority(isSuppressed)
        if (nextEntry == null) {
            transitionToIdle()
            return
        }

        if (handleExpiredEntry(nextEntry)) {
            return
        }

        activate(nextEntry)
    }

    private fun handleExpiredEntry(entry: ScheduledEntry): Boolean {
        if (entry.enqueuedAt.elapsedNow() < entry.item.timeout) return false
        val timeInQueue = entry.enqueuedAt.elapsedNow()
        logger.d({ "Entry $str1 expired in queue after ${long1}ms" }) {
            str1 = entry.item.toString()
            long1 = timeInQueue.inWholeMilliseconds
        }
        entry.complete()
        scheduleNext()
        return true
    }

    private fun checkAndInterruptActiveEntry() {
        val nextHighest = bucketQueue.peekHighestPriority(isSuppressed)
        val current = activeEntry

        if (
            nextHighest != null &&
                current != null &&
                shouldInterruptActiveEntry(nextHighest, current)
        ) {
            interruptActiveEntry(nextHighest)
        }
    }

    private fun transitionToIdle() {
        if (_activeState.value !is SchedulerState.Idle) {
            logger.d("[Active -> Idle] Queue empty")
            _activeState.value = SchedulerState.Idle
        }
    }

    private fun shouldInterruptActiveEntry(next: ScheduledEntry, current: ScheduledEntry): Boolean {
        if (next.priority > current.priority) {
            return true
        }
        if (next.priority < current.priority) {
            return false
        }

        return next.item.insertionBehavior == InsertionBehavior.IMMEDIATE ||
            next.item.insertionBehavior == InsertionBehavior.REPLACE_CATEGORY
    }

    private fun interruptActiveEntry(interruptingEntry: ScheduledEntry?) {
        activeTimerJob?.cancel()
        activeTimerJob = null
        val entry = activeEntry ?: return
        activeEntry = null

        recordActiveDuration(entry)

        logger.d({
            "[Active -> Interrupted] $str1 interrupted, interruption=$str2, resumption=$str3"
        }) {
            str1 = entry.item.toString()
            str2 = entry.item.interruptionBehavior.name
            str3 = entry.item.resumptionBehavior.toString()
        }
        if (interruptingEntry != null && interruptingEntry.category == entry.category) {
            entry.complete()
        } else {
            handleInterruptedEntry(entry)
        }
    }

    private fun handleInterruptedEntry(entry: ScheduledEntry) {
        when (entry.item.interruptionBehavior) {
            InterruptionBehavior.DROP -> entry.complete()
            InterruptionBehavior.REQUEUE_START -> handleRequeueOnInterruption(entry, atStart = true)
            InterruptionBehavior.REQUEUE_END -> handleRequeueOnInterruption(entry, atStart = false)
        }
    }

    private fun handleRequeueOnInterruption(entry: ScheduledEntry, atStart: Boolean) {
        if (entry.computeNextDisplayDuration() > Duration.ZERO) {
            bucketQueue.enqueue(entry, atStart = atStart) { evicted ->
                logger.d({ "Evicted $str1 due to bucket capacity overflow on requeue" }) {
                    str1 = evicted.item.toString()
                }
                evicted.complete()
            }
        } else {
            entry.complete()
        }
    }

    private fun activate(entry: ScheduledEntry) {
        entry.wasActivated = true
        activeEntry = entry
        activeStartedAt = timeSource.markNow()

        val duration = entry.computeNextDisplayDuration()
        if (duration <= Duration.ZERO) {
            logger.d({
                "[Dropped] $str1 on activation (displayed=${long1}ms, remaining=${long2}ms)"
            }) {
                str1 = entry.item.toString()
                long1 = entry.totalActiveDuration.inWholeMilliseconds
                long2 = entry.remainingDuration.inWholeMilliseconds
            }
            finishActiveEntry()
            return
        }

        logger.d({ "[Idle -> Active] $str1 for ${long1}ms" }) {
            str1 = entry.item.toString()
            long1 = duration.inWholeMilliseconds
        }
        _activeState.value = SchedulerState.Active(entry.item)
        startActiveTimer(entry, duration)
    }

    private fun startActiveTimer(entry: ScheduledEntry, duration: Duration) {
        activeTimerJob?.cancel()
        activeTimerJob =
            backgroundScope.launch(backgroundDispatcher) {
                val signal = entry.item.onAnimationCompleted
                if (signal != null) {
                    // Add a buffer because until everything propagates up to the UI it might take a
                    // moment until the actual animation starts. The repository running the
                    // animation should still enforce the actual duration without buffer but this
                    // acts as a fallback.
                    withTimeoutOrNull(duration + AgentIconConfig.Icon.animationSafetyBuffer) {
                        signal.await()
                    }
                } else {
                    delay(duration)
                }
                finishActiveEntry()
            }
    }

    private fun onSuppressionChanged(suppressed: Boolean) {
        if (isSuppressed == suppressed) return
        isSuppressed = suppressed

        if (suppressed) {
            handleSuppression()
        } else {
            scheduleNext()
        }
    }

    private fun handleSuppression() {
        val entry = activeEntry ?: return
        if (!entry.queuePolicy.allowsSuppression) return

        activeTimerJob?.cancel()
        activeTimerJob = null
        activeEntry = null

        logger.d({ "[Suppressed] Active $str1 paused, displayedSoFar=${long1}ms" }) {
            str1 = entry.item.toString()
            long1 = entry.totalActiveDuration.inWholeMilliseconds
        }
        recordActiveDuration(entry)
        handleRequeueOnInterruption(entry, atStart = true)
        _activeState.value = SchedulerState.Idle
        scheduleNext()
    }

    private fun finishActiveEntry() {
        cancelActiveEntry()
        scheduleNext()
    }

    private fun cancelActiveEntry() {
        activeTimerJob?.cancel()
        activeTimerJob = null
        val entry = activeEntry ?: return
        activeEntry = null

        recordActiveDuration(entry)
        logger.d({ "[Active -> Idle] Finished $str1 (wasShown=$bool1, displayed=${long1}ms)" }) {
            str1 = entry.item.toString()
            bool1 = entry.isConsideredShown
            long1 = entry.totalActiveDuration.inWholeMilliseconds
        }
        entry.complete()
    }

    private fun recordActiveDuration(entry: ScheduledEntry) {
        activeStartedAt?.let {
            entry.totalActiveDuration += it.elapsedNow()
            activeStartedAt = null
        }
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.println("AgentIconScheduler:")
        pw.println("  activeState: ${_activeState.value}")
        pw.println("  isSuppressed: $isSuppressed")
        val current = activeEntry
        if (current != null) {
            pw.println(
                "  activeEntry: ${current.item} (displayed=" +
                    "${current.totalActiveDuration.inWholeMilliseconds}ms)"
            )
        } else {
            pw.println("  activeEntry: null")
        }
        pw.println("  queuedBuckets:")
        ItemCategory.entries.forEach { category ->
            val size = bucketQueue.getBucketSize(category)
            pw.println("    $category: $size waiting")
        }
    }
}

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

package com.android.systemui.agenticon.domain.scheduler.model

import com.android.systemui.agenticon.domain.scheduler.AgentIconScheduler
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlinx.coroutines.CompletableDeferred

/**
 * Internal tracking wrapper for an active or queued [SchedulableItem].
 *
 * This class holds per-event details that are relevant for the [AgentIconScheduler].
 *
 * It keeps track of timing and holds the result that must be completed when this entry leaves the
 * scheduler.
 */
data class ScheduledEntry(
    val item: SchedulableItem,
    val enqueuedAt: TimeMark,
    val result: CompletableDeferred<Boolean>,
    var totalActiveDuration: Duration = Duration.ZERO,
    var wasActivated: Boolean = false,
) {
    val category: ItemCategory
        get() = item.category

    val priority: Int
        get() = item.category.queuePolicy.priority

    val queuePolicy: QueuePolicy
        get() = item.category.queuePolicy

    val isConsideredShown: Boolean
        get() {
            val isAnimationCompleted = item.onAnimationCompleted?.isCompleted == true
            val hasMetMinActiveDuration =
                wasActivated && totalActiveDuration >= item.minActiveDurationToBeConsideredShown
            return isAnimationCompleted || hasMetMinActiveDuration
        }

    val remainingDuration: Duration
        get() = item.duration - totalActiveDuration

    fun computeNextDisplayDuration(): Duration =
        when (val resumption = item.resumptionBehavior) {
            is ResumptionBehavior.Never ->
                if (totalActiveDuration == Duration.ZERO) item.duration else Duration.ZERO

            is ResumptionBehavior.Remaining ->
                if (remainingDuration > resumption.minRemainingDuration) remainingDuration
                else Duration.ZERO

            is ResumptionBehavior.Restart -> {
                val remainingBudget = resumption.maxActiveDuration - totalActiveDuration
                val canRestart =
                    totalActiveDuration < resumption.maxActiveDuration &&
                        remainingDuration >= resumption.minRemainingDuration

                if (canRestart) minOf(item.duration, remainingBudget) else Duration.ZERO
            }
        }

    fun complete() {
        result.complete(isConsideredShown)
    }
}

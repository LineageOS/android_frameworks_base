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

import kotlin.time.Duration

/** How a new event is inserted into the scheduler. */
enum class InsertionBehavior {
    /** Appends to the end of its category bucket. */
    END,

    /**
     * Prepends to the start of its category bucket, activating next when the current active item
     * finishes.
     */
    START,

    /**
     * Interrupts the active item and becomes active immediately (if its priority is greater than or
     * equal to the current active item).
     */
    IMMEDIATE,

    /**
     * Clears all queued or active items of its own category, then is queued as single item in its
     * category.
     */
    REPLACE_CATEGORY,
}

/** Defines what happens to an active item when interrupted by another event. */
enum class InterruptionBehavior {
    /** The event is dropped and completed immediately upon interruption. */
    DROP,

    /** Requeues at the start of its category bucket. */
    REQUEUE_START,

    /** Requeues at the end of its category bucket. */
    REQUEUE_END,
}

/** Defines how an interrupted or suppressed event is handled upon resuming. */
sealed interface ResumptionBehavior {
    /** The item is never resumed. */
    data object Never : ResumptionBehavior

    /**
     * Restarts the event for its original duration. To prevent perpetual interruption/resumption
     * loops, the total active time is capped at [maxActiveDuration], and it is dropped if less than
     * [minRemainingDuration] remains.
     *
     * @property maxActiveDuration The maximal cumulative time that the event can be active.
     * @property minRemainingDuration The minimum remaining time needed to resume.
     */
    data class Restart(val maxActiveDuration: Duration, val minRemainingDuration: Duration) :
        ResumptionBehavior

    /**
     * Resumes the event for its remaining duration ([SchedulableItem.duration] -
     * totalActiveDuration), but drops it if less than [minRemainingDuration] remains.
     *
     * @property minRemainingDuration The minimum remaining time needed to resume.
     */
    data class Remaining(val minRemainingDuration: Duration) : ResumptionBehavior
}

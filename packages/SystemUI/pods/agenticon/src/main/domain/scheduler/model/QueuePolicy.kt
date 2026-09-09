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
import com.android.systemui.agenticon.domain.scheduler.BucketQueue
import com.android.systemui.agenticon.shared.model.AvailableUi

/**
 * Per-category customization for internal [AgentIconScheduler] / [BucketQueue] queues.
 *
 * While [SchedulableItem] is a per-event specification, this class serves as the configuration for
 * the category queues themselves.
 */
enum class ItemCategory(val queuePolicy: QueuePolicy) {
    TASK_WHISPER(QueuePolicy(priority = 100, capacity = 1, requiredUi = AvailableUi.SHORT_WHISPER)),
    CONTEXTUAL_WHISPER(
        QueuePolicy(priority = 50, capacity = 1, requiredUi = AvailableUi.SHORT_WHISPER)
    ),
    STATE_ICON(QueuePolicy(priority = 10, capacity = 9, requiredUi = AvailableUi.ICON)),
}

/**
 * Policy defining queue capacity, priority, overflow strategy, and minimum required UI capability
 * for a specific event category bucket.
 */
data class QueuePolicy(
    val priority: Int,
    val capacity: Int,
    val onOverflow: OverflowBehavior = OverflowBehavior.DROP_START,
    val requiredUi: AvailableUi,
)

/** Overflow strategy when a bucket exceeds its capacity limit. */
enum class OverflowBehavior {
    /** Drops the oldest queued entry (head/start of the bucket) to make room. */
    DROP_START,

    /** Drops the newest entry (tail/end of the bucket). */
    DROP_END,
}

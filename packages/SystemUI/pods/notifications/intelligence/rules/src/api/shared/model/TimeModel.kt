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

package com.android.systemui.notifications.intelligence.rules.shared.model

import android.annotation.IntRange
import java.time.DayOfWeek

/**
 * Represents a time entry for a notification rule. Equivalent to
 * [android.app.NotificationRule.Condition.CONDITION_TYPE_TIME].
 */
sealed interface TimeModel {
    /**
     * Represents a recurring time period.
     *
     * @param days must be non-empty.
     * @param startTime must be smaller than [endTime].
     */
    data class Recurring(
        val days: List<DayOfWeek>,
        val startTime: TimeOfDay,
        val endTime: TimeOfDay,
    ) : TimeModel {
        init {
            check(days.isNotEmpty()) { "TimeModel.Recurring must apply to at least 1 day" }
            check(startTime.isBefore(endTime)) { "startTime must be earlier than endTime" }
        }
    }
}

/** Represents a time during the day, from 00:00 to 23:59. */
data class TimeOfDay(
    @IntRange(from = 0, to = 23) val hour: Int,
    @IntRange(from = 0, to = 59) val minute: Int,
) {
    fun isBefore(other: TimeOfDay): Boolean {
        return (this.hour < other.hour) || (this.hour == other.hour && this.minute < other.minute)
    }
}

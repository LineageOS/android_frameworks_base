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

package com.android.systemui.notifications.intelligence.rules.data.repository

import android.app.NotificationRule
import android.app.NotificationRule.Condition.CONDITION_TYPE_TIME
import com.android.systemui.notifications.intelligence.rules.shared.model.ConditionsModel
import com.android.systemui.notifications.intelligence.rules.shared.model.TimeModel
import com.android.systemui.notifications.intelligence.rules.shared.model.TimeOfDay
import java.time.DayOfWeek
import java.util.Calendar

/**
 * Helper object for converting between the external and internal model representations of rule
 * conditions.
 */
object NotificationRuleTimeConditionConversionHelper {
    fun List<NotificationRule.Condition>.toInternalModel(): ConditionsModel? {
        val validTimeConditions = this.mapNotNull { it.toInternalTimeModel() }
        return if (validTimeConditions.isNotEmpty()) {
            ConditionsModel(times = validTimeConditions)
        } else {
            null
        }
    }

    private fun NotificationRule.Condition.toInternalTimeModel(): TimeModel? {
        return when (this.conditionType) {
            CONDITION_TYPE_TIME -> {
                val validDays = this.days.mapNotNull { it.toDayOfWeek() }
                val startTime = TimeOfDay(hour = this.startHour, minute = this.startMinute)
                val endTime = TimeOfDay(hour = this.endHour, minute = this.endMinute)
                if (validDays.isNotEmpty() && startTime.isBefore(endTime)) {
                    TimeModel.Recurring(days = validDays, startTime = startTime, endTime = endTime)
                } else {
                    null
                }
            }

            // TODO: b/478225883 - Support the other condition types.
            else -> null
        }
    }

    fun ConditionsModel?.toExternalModel(): List<NotificationRule.Condition>? {
        return this?.times?.map { time ->
            when (time) {
                is TimeModel.Recurring ->
                    NotificationRule.Condition.createTimeCondition(
                        time.days.map { it.toCalendarInt() },
                        time.startTime.hour,
                        time.startTime.minute,
                        time.endTime.hour,
                        time.endTime.minute,
                    )
            }
        }
    }

    private fun DayOfWeek.toCalendarInt(): Int {
        return when (this) {
            DayOfWeek.MONDAY -> Calendar.MONDAY
            DayOfWeek.TUESDAY -> Calendar.TUESDAY
            DayOfWeek.WEDNESDAY -> Calendar.WEDNESDAY
            DayOfWeek.THURSDAY -> Calendar.THURSDAY
            DayOfWeek.FRIDAY -> Calendar.FRIDAY
            DayOfWeek.SATURDAY -> Calendar.SATURDAY
            DayOfWeek.SUNDAY -> Calendar.SUNDAY
        }
    }

    private fun Int.toDayOfWeek(): DayOfWeek? {
        return when (this) {
            Calendar.MONDAY -> DayOfWeek.MONDAY
            Calendar.TUESDAY -> DayOfWeek.TUESDAY
            Calendar.WEDNESDAY -> DayOfWeek.WEDNESDAY
            Calendar.THURSDAY -> DayOfWeek.THURSDAY
            Calendar.FRIDAY -> DayOfWeek.FRIDAY
            Calendar.SATURDAY -> DayOfWeek.SATURDAY
            Calendar.SUNDAY -> DayOfWeek.SUNDAY
            else -> null
        }
    }
}

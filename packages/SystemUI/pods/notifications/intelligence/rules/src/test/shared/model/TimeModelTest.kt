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

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import java.time.DayOfWeek
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class TimeModelTest : SysuiTestCase() {
    @Test
    fun recurring_valid() {
        val recurring =
            TimeModel.Recurring(
                days = listOf(DayOfWeek.MONDAY),
                startTime = TimeOfDay(9, 0),
                endTime = TimeOfDay(17, 0),
            )

        assertThat(recurring.days).containsExactly(DayOfWeek.MONDAY)
        assertThat(recurring.startTime).isEqualTo(TimeOfDay(9, 0))
        assertThat(recurring.endTime).isEqualTo(TimeOfDay(17, 0))
    }

    @Test
    fun recurring_emptyDays_throws() {
        assertThrows(IllegalStateException::class.java) {
            TimeModel.Recurring(
                days = emptyList(),
                startTime = TimeOfDay(9, 0),
                endTime = TimeOfDay(17, 0),
            )
        }
    }

    @Test
    fun recurring_startTimeEqualsEndTime_throws() {
        assertThrows(IllegalStateException::class.java) {
            TimeModel.Recurring(
                days = listOf(DayOfWeek.MONDAY),
                startTime = TimeOfDay(9, 0),
                endTime = TimeOfDay(9, 0),
            )
        }
    }

    @Test
    fun recurring_startTimeAfterEndTime_throws() {
        assertThrows(IllegalStateException::class.java) {
            TimeModel.Recurring(
                days = listOf(DayOfWeek.MONDAY),
                startTime = TimeOfDay(17, 0),
                endTime = TimeOfDay(9, 0),
            )
        }
    }

    @Test
    fun isBefore_hourIsEarlier_returnsTrue() {
        assertThat(TimeOfDay(9, 0).isBefore(TimeOfDay(17, 0))).isTrue()
    }

    @Test
    fun isBefore_hourIsLater_returnsFalse() {
        assertThat(TimeOfDay(17, 0).isBefore(TimeOfDay(9, 0))).isFalse()
    }

    @Test
    fun isBefore_sameTime_returnsFalse() {
        assertThat(TimeOfDay(9, 0).isBefore(TimeOfDay(9, 0))).isFalse()
    }

    @Test
    fun isBefore_sameHour_minuteIsEarlier_returnsTrue() {
        assertThat(TimeOfDay(9, 0).isBefore(TimeOfDay(9, 1))).isTrue()
    }

    @Test
    fun isBefore_sameHour_minuteIsLater_returnsFalse() {
        assertThat(TimeOfDay(9, 1).isBefore(TimeOfDay(9, 0))).isFalse()
    }
}

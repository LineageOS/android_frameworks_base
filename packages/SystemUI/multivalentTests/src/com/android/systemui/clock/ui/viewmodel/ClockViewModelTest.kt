/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.clock.ui.viewmodel

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.broadcast.broadcastDispatcher
import com.android.systemui.clock.domain.interactor.clockInteractor
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.testKosmos
import com.android.systemui.util.time.dateFormatUtil
import com.android.systemui.util.time.fakeSystemClock
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import java.util.TimeZone
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class ClockViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val underTest by lazy { kosmos.clockViewModel }

    private val defaultLocale: Locale = Locale.getDefault()
    private val defaultTimeZone: TimeZone = TimeZone.getDefault()

    @After
    fun tearDown() {
        Locale.setDefault(defaultLocale)
        TimeZone.setDefault(defaultTimeZone)
    }

    @Before
    fun setup() {
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @Test
    fun is24HourFormatTrue_clockText_equalsCurrentTime() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(true)
        underTest.activateIn(testScope)

        assertThat(underTest.clockTexts.clockText).isEqualTo("23:12")
    }

    @Test
    fun is24HourFormatFalse_clockText_equalsCurrentTime() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(false)
        underTest.activateIn(testScope)

        assertThat(underTest.clockTexts.clockText).isEqualTo("11:12\u202FPM")
    }

    @Test
    fun clockText_updatesWhenTimeTick() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(true)
        underTest.activateIn(testScope)

        assertThat(underTest.clockTexts.clockText).isEqualTo("23:12")

        fakeSystemClock.advanceTime(2.minutes.inWholeMilliseconds)
        broadcastDispatcher.sendIntentToMatchingReceiversOnly(
            context,
            Intent(Intent.ACTION_TIME_TICK),
        )

        assertThat(underTest.clockTexts.clockText).isEqualTo("23:14")
    }

    @Test
    fun clockText_updatesWhenTimeChanged() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(true)
        underTest.activateIn(testScope)

        assertThat(underTest.clockTexts.clockText).isEqualTo("23:12")

        fakeSystemClock.advanceTime(2.minutes.inWholeMilliseconds)
        broadcastDispatcher.sendIntentToMatchingReceiversOnly(
            context,
            Intent(Intent.ACTION_TIME_CHANGED),
        )

        assertThat(underTest.clockTexts.clockText).isEqualTo("23:14")
    }

    @Test
    fun clockText_amPmStyleGone() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(false)
        val viewModel =
            ClockViewModel(
                clockInteractor = clockInteractor,
                backgroundDispatcher = kosmos.testDispatcher,
                amPmStyle = AmPmStyle.Gone,
            )
        viewModel.activateIn(testScope)

        assertThat(viewModel.clockTexts.clockText).isEqualTo("11:12")
    }

    @Test
    fun clockText_amPmStyleShown() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(false)
        val viewModel =
            ClockViewModel(
                clockInteractor = clockInteractor,
                backgroundDispatcher = kosmos.testDispatcher,
                amPmStyle = AmPmStyle.Shown,
            )
        viewModel.activateIn(testScope)

        assertThat(viewModel.clockTexts.clockText).isEqualTo("11:12\u202FPM")
    }

    @Test
    fun clockText_amPmStyleSmall_marksAmPmSuffixAsSmall() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(false)
        val viewModel =
            ClockViewModel(
                clockInteractor = clockInteractor,
                backgroundDispatcher = kosmos.testDispatcher,
                amPmStyle = AmPmStyle.Small,
            )
        viewModel.activateIn(testScope)

        assertThat(viewModel.clockTexts)
            .isEqualTo(ClockTexts(clockText = "11:12\u202FPM", smallSuffixLength = 3))
    }

    @Test
    fun clockText_amPmStyleSmall_is24HourFormat_hasNoSmallSuffix() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(true)
        val viewModel =
            ClockViewModel(
                clockInteractor = clockInteractor,
                backgroundDispatcher = kosmos.testDispatcher,
                amPmStyle = AmPmStyle.Small,
            )
        viewModel.activateIn(testScope)

        assertThat(viewModel.clockTexts).isEqualTo(ClockTexts(clockText = "23:12"))
    }

    @Test
    fun shorterDateText_updatesWhenTimeTicks() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        underTest.activateIn(testScope)

        assertThat(underTest.dateTexts.shorterDateText).isEqualTo("May 8")

        fakeSystemClock.advanceTime(2.days.inWholeMilliseconds)
        broadcastDispatcher.sendIntentToMatchingReceiversOnly(
            context,
            Intent(Intent.ACTION_TIME_TICK),
        )

        assertThat(underTest.dateTexts.shorterDateText).isEqualTo("May 10")
    }

    @Test
    fun longerDateText_updatesWhenTimeTicks() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        underTest.activateIn(testScope)

        assertThat(underTest.dateTexts.longerDateText).isEqualTo("Wed, May 8")

        fakeSystemClock.advanceTime(2.days.inWholeMilliseconds)
        broadcastDispatcher.sendIntentToMatchingReceiversOnly(
            context,
            Intent(Intent.ACTION_TIME_TICK),
        )

        assertThat(underTest.dateTexts.longerDateText).isEqualTo("Fri, May 10")
    }

    @Test
    fun initialValues_areFormattedOnStartup() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(true)

        // Don't call underTest.activateIn to check initial values of the StateFlows.

        assertThat(underTest.clockTexts.clockText).isEqualTo("23:12")
        assertThat(underTest.dateTexts.longerDateText).isEqualTo("Wed, May 8")
        assertThat(underTest.dateTexts.shorterDateText).isEqualTo("May 8")
    }

    companion object {
        private const val CURRENT_TIME_MILLIS = 16641673939408L
    }
}

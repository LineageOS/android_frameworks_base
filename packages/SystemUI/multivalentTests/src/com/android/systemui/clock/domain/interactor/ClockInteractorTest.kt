/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.clock.domain.interactor

import android.content.Intent
import android.platform.test.annotations.EnableFlags
import android.provider.AlarmClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.broadcast.broadcastDispatcher
import com.android.systemui.clock.ClockModernization
import com.android.systemui.clock.data.repository.ClockRepositoryImpl
import com.android.systemui.common.ui.data.repository.fakeConfigurationRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.collectValues
import com.android.systemui.kosmos.runTest
import com.android.systemui.plugins.activityStarter
import com.android.systemui.shared.settings.data.repository.secureSettingsRepository
import com.android.systemui.testKosmosNew
import com.android.systemui.util.time.dateFormatUtil
import com.android.systemui.util.time.fakeSystemClock
import com.google.common.truth.Truth.assertThat
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class ClockInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()
    private val Kosmos.underTest by Kosmos.Fixture { clockInteractor }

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
    fun is24HourFormatTrue_formattedClockTexts_equalsCurrentTime() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(true)

        val formattedClockTexts by collectLastValue(underTest.formattedClockTexts)
        val clockTexts = checkNotNull(formattedClockTexts)

        assertThat(clockTexts.clockTextAmPmShown).isEqualTo("23:12")
        assertThat(clockTexts.clockTextAmPmGone).isEqualTo("23:12")
    }

    @Test
    fun is24HourFormatFalse_formattedClockTexts_equalsCurrentTime() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(false)

        val formattedClockTexts by collectLastValue(underTest.formattedClockTexts)
        val clockTexts = checkNotNull(formattedClockTexts)

        assertThat(clockTexts.clockTextAmPmShown).isEqualTo("11:12\u202FPM")
        assertThat(clockTexts.clockTextAmPmGone).isEqualTo("11:12")
    }

    @Test
    fun formattedClockTexts_updatesWhenTimeTick() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(true)

        val formattedClockTexts by collectLastValue(underTest.formattedClockTexts)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("23:12")

        fakeSystemClock.advanceTime(2.minutes.inWholeMilliseconds)
        sendIntentActionBroadcast(Intent.ACTION_TIME_TICK)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("23:14")
    }

    @Test
    fun formattedClockTexts_updatesWhenTimeChanged() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(true)

        val formattedClockTexts by collectLastValue(underTest.formattedClockTexts)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("23:12")

        fakeSystemClock.advanceTime(2.minutes.inWholeMilliseconds)
        sendIntentActionBroadcast(Intent.ACTION_TIME_CHANGED)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("23:14")
    }

    @Test
    fun formattedClockTexts_updatesWhenTimezoneChanged() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(true)

        val formattedClockTexts by collectLastValue(underTest.formattedClockTexts)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("23:12")

        TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of("Asia/Tokyo")))
        sendIntentActionBroadcast(Intent.ACTION_TIMEZONE_CHANGED)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("8:12")
    }

    @Test
    fun formattedClockTexts_updatesWhenLocaleChanged_traditionalChinese() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)

        val formattedClockTexts by collectLastValue(underTest.formattedClockTexts)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("11:12\u202FPM")

        Locale.setDefault(Locale.TRADITIONAL_CHINESE)
        kosmos.fakeConfigurationRepository.onAnyConfigurationChange()

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("11:12\u202F下午")
    }

    @Test
    fun formattedClockTexts_updatesWhenLocaleChanged_burmese() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)

        val formattedClockTexts by collectLastValue(underTest.formattedClockTexts)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("11:12\u202FPM")

        Locale.setDefault(Locale.Builder().setLanguage("my").build())
        kosmos.fakeConfigurationRepository.onAnyConfigurationChange()

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("၁၁:၁၂\u202Fညနေ")
    }

    @Test
    fun formattedClockTexts_updatesWhenConfigurationChanged_12To24() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(false)

        val formattedClockTexts by collectLastValue(underTest.formattedClockTexts)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("11:12\u202FPM")

        whenever(dateFormatUtil.is24HourFormat).thenReturn(true)
        kosmos.fakeConfigurationRepository.onAnyConfigurationChange()

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("23:12")
    }

    @Test
    @EnableFlags(ClockModernization.FLAG_NAME)
    fun showSeconds_is24HourFormatTrue_formattedClockTextsUpdates() = kosmos.runTest {
        val secureSettings = kosmos.secureSettingsRepository
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(true)

        val formattedClockTexts by collectLastValue(underTest.formattedClockTexts)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("23:12")

        secureSettings.setInt(ClockRepositoryImpl.CLOCK_SECONDS_TUNER_KEY, 1)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("23:12:19")

        secureSettings.setInt(ClockRepositoryImpl.CLOCK_SECONDS_TUNER_KEY, 0)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("23:12")
    }

    @Test
    @EnableFlags(ClockModernization.FLAG_NAME)
    fun showSeconds_is24HourFormatFalse_formattedClockTextsUpdates() = kosmos.runTest {
        val secureSettings = kosmos.secureSettingsRepository
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(false)

        val formattedClockTexts by collectLastValue(underTest.formattedClockTexts)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("11:12\u202FPM")

        secureSettings.setInt(ClockRepositoryImpl.CLOCK_SECONDS_TUNER_KEY, 1)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("11:12:19\u202FPM")

        secureSettings.setInt(ClockRepositoryImpl.CLOCK_SECONDS_TUNER_KEY, 0)

        assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("11:12\u202FPM")
    }

    @Test
    fun shorterDateText_updatesWhenTimeTicks() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)

        val formattedDateTexts by collectLastValue(underTest.formattedDateTexts)

        assertThat(formattedDateTexts?.shorterDate).isEqualTo("May 8")

        fakeSystemClock.advanceTime(2.days.inWholeMilliseconds)
        sendIntentActionBroadcast(Intent.ACTION_TIME_TICK)

        assertThat(formattedDateTexts?.shorterDate).isEqualTo("May 10")
    }

    @Test
    fun longerDateText_updatesWhenTimeTicks() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)

        val formattedDateTexts by collectLastValue(underTest.formattedDateTexts)

        assertThat(formattedDateTexts?.longerDate).isEqualTo("Wed, May 8")

        fakeSystemClock.advanceTime(2.days.inWholeMilliseconds)
        sendIntentActionBroadcast(Intent.ACTION_TIME_TICK)

        assertThat(formattedDateTexts?.longerDate).isEqualTo("Fri, May 10")
    }

    @Test
    fun formattedDateTexts_updatesWhenTimezoneChanged() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)

        val formattedDateTexts by collectLastValue(underTest.formattedDateTexts)

        assertThat(formattedDateTexts?.shorterDate).isEqualTo("May 8")
        assertThat(formattedDateTexts?.longerDate).isEqualTo("Wed, May 8")

        TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of("Asia/Tokyo")))
        sendIntentActionBroadcast(Intent.ACTION_TIMEZONE_CHANGED)

        assertThat(formattedDateTexts?.shorterDate).isEqualTo("May 9")
        assertThat(formattedDateTexts?.longerDate).isEqualTo("Thu, May 9")
    }

    @Test
    fun formattedTexts_updatesWhenTimezoneChangedWithExtraTimezoneWithoutDefaultChange() =
        kosmos.runTest {
            fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
            whenever(dateFormatUtil.is24HourFormat).thenReturn(true)

            val formattedClockTexts by collectLastValue(underTest.formattedClockTexts)
            val formattedDateTexts by collectLastValue(underTest.formattedDateTexts)

            assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("23:12")
            assertThat(formattedDateTexts?.shorterDate).isEqualTo("May 8")
            assertThat(formattedDateTexts?.longerDate).isEqualTo("Wed, May 8")

            // Do not call TimeZone.setDefault(), simulating a race where ACTION_TIMEZONE_CHANGED
            // arrives before IApplicationThread.updateTimeZone() clears TimeZone.getDefault().
            broadcastDispatcher.sendIntentToMatchingReceiversOnly(
                context,
                Intent(Intent.ACTION_TIMEZONE_CHANGED).apply {
                    putExtra(Intent.EXTRA_TIMEZONE, "Asia/Tokyo")
                },
            )

            assertThat(formattedClockTexts?.clockTextAmPmShown).isEqualTo("8:12")
            assertThat(formattedDateTexts?.shorterDate).isEqualTo("May 9")
            assertThat(formattedDateTexts?.longerDate).isEqualTo("Thu, May 9")
        }

    @Test
    fun initialValues_areFormattedOnStartup() = kosmos.runTest {
        fakeSystemClock.setCurrentTimeMillis(CURRENT_TIME_MILLIS)
        whenever(dateFormatUtil.is24HourFormat).thenReturn(true)

        // Direct check of the StateFlow value (initialValue)
        assertThat(underTest.formattedClockTexts.value.clockTextAmPmShown).isEqualTo("23:12")
        assertThat(underTest.formattedDateTexts.value.longerDate).isEqualTo("Wed, May 8")
        assertThat(underTest.formattedDateTexts.value.shorterDate).isEqualTo("May 8")
    }

    @Test
    fun launchClockActivity_default() = kosmos.runTest {
        underTest.launchClockActivity()
        verify(activityStarter)
            .postStartActivityDismissingKeyguard(
                argThat { intent: Intent? -> intent?.action == AlarmClock.ACTION_SHOW_ALARMS },
                any<Int>(),
            )
    }

    @Test
    fun onTimeFormatChange_formattingIntents_emits() = kosmos.runTest {
        val formatChanges by collectValues(underTest.onTimeFormatChange)

        assertThat(formatChanges).hasSize(1)

        sendIntentActionBroadcast(Intent.ACTION_TIMEZONE_CHANGED)
        kosmos.fakeConfigurationRepository.onAnyConfigurationChange()
        sendIntentActionBroadcast(Intent.ACTION_USER_SWITCHED)

        // 1 (initial) + 3 (changes) = 4
        assertThat(formatChanges).hasSize(4)
    }

    @Test
    fun currentTime_initialTime() = kosmos.runTest {
        assertThat(underTest.currentTime.value).isEqualTo(Date(fakeSystemClock.currentTimeMillis()))
    }

    @Test
    fun currentTime_timeChanged() = kosmos.runTest {
        val currentTime by collectLastValue(underTest.currentTime)

        sendIntentActionBroadcast(Intent.ACTION_TIME_CHANGED)
        val earlierTime = checkNotNull(currentTime)

        fakeSystemClock.advanceTime(3.seconds.inWholeMilliseconds)

        sendIntentActionBroadcast(Intent.ACTION_TIME_CHANGED)
        val laterTime = checkNotNull(currentTime)

        assertThat(differenceBetween(laterTime, earlierTime)).isEqualTo(3.seconds)
    }

    @Test
    fun currentTime_timeTicked() = kosmos.runTest {
        val currentTime by collectLastValue(underTest.currentTime)

        sendIntentActionBroadcast(Intent.ACTION_TIME_TICK)
        val earlierTime = checkNotNull(currentTime)

        fakeSystemClock.advanceTime(7.seconds.inWholeMilliseconds)

        sendIntentActionBroadcast(Intent.ACTION_TIME_TICK)
        val laterTime = checkNotNull(currentTime)

        assertThat(differenceBetween(laterTime, earlierTime)).isEqualTo(7.seconds)
    }

    private fun differenceBetween(date1: Date, date2: Date): Duration {
        return (date1.time - date2.time).milliseconds
    }

    private fun Kosmos.sendIntentActionBroadcast(intentAction: String) {
        broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, Intent(intentAction))
    }

    companion object {
        private const val CURRENT_TIME_MILLIS = 16641673939408L
    }
}

/*
 * Copyright (C) 2024 The Android Open Source Project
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

import android.content.Context
import android.content.Intent
import android.icu.text.DateFormat
import android.icu.text.DisplayContext
import android.icu.util.TimeZone as TimeZoneIcu
import android.provider.AlarmClock
import com.android.systemui.clock.data.repository.ClockRepository
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.util.settings.repository.LineageSystemSettingsRepository
import com.android.systemui.util.time.DateFormatUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import lineageos.providers.LineageSettings

@SysUISingleton
class ClockInteractor
@Inject
constructor(
    @param:ShadeDisplayAware private val context: Context,
    private val clockRepository: ClockRepository,
    private val activityStarter: ActivityStarter,
    private val dateFormatUtil: DateFormatUtil,
    @param:Background private val backgroundScope: CoroutineScope,
    @param:Background private val backgroundDispatcher: CoroutineDispatcher,
    lineageSystemSettingsRepository: LineageSystemSettingsRepository,
) {
    private val longerDateFormatString =
        context.getString(R.string.abbrev_wday_month_day_no_year_alarm)
    private val shorterDateFormatString = context.getString(R.string.abbrev_month_day_no_year)

    private val currentTimeZone: StateFlow<TimeZone> = clockRepository.currentTimeZone

    val onTimeFormatChange: Flow<Unit> = clockRepository.onTimeFormatChange
    val currentTime: StateFlow<Date> = clockRepository.currentTime
    val showSeconds: StateFlow<Boolean> = clockRepository.showSeconds

    /** [LineageSettings.System.STATUS_BAR_AM_PM] of the current user. */
    val statusBarAmPmStyle: Flow<Int> =
        lineageSystemSettingsRepository.intSetting(
            LineageSettings.System.STATUS_BAR_AM_PM,
            AM_PM_STYLE_GONE,
        )

    fun launchClockActivity() {
        val nextAlarmIntentValue = clockRepository.nextAlarmIntent.value
        if (nextAlarmIntentValue != null) {
            activityStarter.postStartActivityDismissingKeyguard(nextAlarmIntentValue)
        } else {
            activityStarter.postStartActivityDismissingKeyguard(
                Intent(AlarmClock.ACTION_SHOW_ALARMS),
                0,
            )
        }
    }

    /** The current formatters that can turn a current time into texts to be used on the UI. */
    private val formatters: StateFlow<ClockFormatters> =
        combine(onTimeFormatChange, showSeconds, currentTimeZone) { _, showSeconds, timeZone ->
                createFormatters(showSeconds, timeZone)
            }
            .flowOn(backgroundDispatcher)
            .stateIn(
                scope = backgroundScope,
                started = SharingStarted.Eagerly,
                initialValue = createFormatters(showSeconds.value, currentTimeZone.value),
            )

    /** The current value of the texts to be used for the time on the UI. */
    val formattedClockTexts: StateFlow<FormattedClockTexts> =
        combine(formatters, currentTime) { formatters, currentTime ->
                createFormattedClockTexts(formatters, currentTime)
            }
            .flowOn(backgroundDispatcher)
            .stateIn(
                scope = backgroundScope,
                started = SharingStarted.Eagerly,
                initialValue = createFormattedClockTexts(formatters.value, currentTime.value),
            )

    /** The current value of the texts to be used for the date on the UI. */
    val formattedDateTexts: StateFlow<FormattedDateTexts> =
        combine(formatters, currentTime) { formatters, currentTime ->
                createFormattedDateTexts(formatters, currentTime)
            }
            .flowOn(backgroundDispatcher)
            .stateIn(
                scope = backgroundScope,
                started = SharingStarted.Eagerly,
                initialValue = createFormattedDateTexts(formatters.value, currentTime.value),
            )

    // Formats [currentTime] with the formatters from [formatters] that output the current time.
    // This function is not thread-safe because the formatters are not thread-safe.
    private fun createFormattedClockTexts(
        formatters: ClockFormatters,
        currentTime: Date,
    ): FormattedClockTexts {
        return FormattedClockTexts(
            clockTextAmPmShown = formatters.clockTextAmPmShown.format(currentTime),
            clockTextAmPmGone = formatters.clockTextAmPmGone.format(currentTime),
        )
    }

    // Formats [currentTime] with the formatters from [formatters] that output the current date.
    // This function is not thread-safe because the formatters are not thread-safe.
    private fun createFormattedDateTexts(
        formatters: ClockFormatters,
        currentTime: Date,
    ): FormattedDateTexts {
        val res =
            FormattedDateTexts(
                longerDate = formatters.longerDate.format(currentTime),
                shorterDate = formatters.shorterDate.format(currentTime),
            )
        return res
    }

    private fun createFormatters(showSeconds: Boolean, timeZone: TimeZone): ClockFormatters {
        return ClockFormatters(
            clockTextAmPmShown =
                createSimpleDateFormat(
                    getClockTextFormatString(showSeconds = showSeconds, amPmShown = true),
                    timeZone,
                ),
            clockTextAmPmGone =
                createSimpleDateFormat(
                    getClockTextFormatString(showSeconds = showSeconds, amPmShown = false),
                    timeZone,
                ),
            longerDate = createDateFormat(longerDateFormatString, timeZone),
            shorterDate = createDateFormat(shorterDateFormatString, timeZone),
        )
    }

    private fun getClockTextFormatString(showSeconds: Boolean, amPmShown: Boolean): String {
        var formatString =
            if (dateFormatUtil.is24HourFormat) {
                "H:mm"
            } else {
                "h:mm"
            }

        if (showSeconds) {
            formatString += ":ss"
        }

        if (amPmShown && !dateFormatUtil.is24HourFormat) {
            // Note that we always put the AM/PM marker at the end of the string, and this could be
            // wrong for certain languages.
            formatString += "\u202Fa"
        }

        return formatString
    }

    private fun createSimpleDateFormat(formatString: String, timeZone: TimeZone): SimpleDateFormat {
        return SimpleDateFormat(formatString, Locale.getDefault()).apply {
            this.timeZone = timeZone
        }
    }

    private fun createDateFormat(formatString: String?, timeZone: TimeZone): DateFormat {
        val icuTimeZone =
            TimeZoneIcu.getFrozenTimeZone(timeZone.id).takeIf { it != TimeZoneIcu.UNKNOWN_ZONE }
                ?: TimeZoneIcu.getDefault()
        return DateFormat.getInstanceForSkeleton(formatString, Locale.getDefault()).apply {
            setContext(DisplayContext.CAPITALIZATION_FOR_STANDALONE)
            this.timeZone = icuTimeZone
        }
    }

    companion object {
        const val AM_PM_STYLE_NORMAL = 0
        const val AM_PM_STYLE_SMALL = 1
        const val AM_PM_STYLE_GONE = 2
    }
}

/**
 * Holds the "formatter" objects that can be used to turn a current time instant into texts that
 * should be used on the UI.
 *
 * Note that ALL OF THESE are not thread-safe:
 * - https://developer.android.com/reference/kotlin/android/icu/text/DateFormat#synchronization
 * - https://docs.oracle.com/javase/8/docs/api/java/text/SimpleDateFormat.html
 */
private data class ClockFormatters(
    /** Formats the visible text on the clock, with AM/PM shown. */
    val clockTextAmPmShown: SimpleDateFormat,

    /** Formats the visible text on the clock, with AM/PM gone. */
    val clockTextAmPmGone: SimpleDateFormat,

    /** Formats a longer representation of the current date. */
    val longerDate: DateFormat,

    /** Formats a shorter representation of the current date. */
    val shorterDate: DateFormat,
)

/** Holds texts to be used for the time on the UI. */
data class FormattedClockTexts(val clockTextAmPmShown: String, val clockTextAmPmGone: String)

/** Holds texts to be used for the date part on the UI. */
data class FormattedDateTexts(val longerDate: String, val shorterDate: String)

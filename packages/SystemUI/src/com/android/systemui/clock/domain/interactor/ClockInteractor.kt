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
import android.icu.text.DateTimePatternGenerator
import android.icu.text.DisplayContext
import android.provider.AlarmClock
import com.android.systemui.clock.data.repository.ClockRepository
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.util.time.DateFormatUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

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
) {
    private val longerDateFormatString =
        context.getString(R.string.abbrev_wday_month_day_no_year_alarm)
    private val shorterDateFormatString = context.getString(R.string.abbrev_month_day_no_year)

    val onTimeFormatChange: Flow<Unit> = clockRepository.onTimeFormatChange
    val currentTime: StateFlow<Date> = clockRepository.currentTime
    val showSeconds: StateFlow<Boolean> = clockRepository.showSeconds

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
    val formatters: StateFlow<ClockFormatters> =
        combine(onTimeFormatChange, showSeconds) { _, showSeconds -> createFormatters(showSeconds) }
            .flowOn(backgroundDispatcher)
            .stateIn(
                scope = backgroundScope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = createFormatters(showSeconds.value),
            )

    private fun createFormatters(showSeconds: Boolean): ClockFormatters {
        return ClockFormatters(
            clockTextAmPmShown =
                createSimpleDateFormat(
                    getClockTextFormatString(showSeconds = showSeconds, amPmShown = true)
                ),
            clockTextAmPmGone =
                createSimpleDateFormat(
                    getClockTextFormatString(showSeconds = showSeconds, amPmShown = false)
                ),
            contentDescription =
                createSimpleDateFormat(getContentDescriptionFormatString(showSeconds)),
            longerDate = createDateFormat(longerDateFormatString),
            shorterDate = createDateFormat(shorterDateFormatString),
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

    private fun getContentDescriptionFormatString(showSeconds: Boolean): String {
        // For content description, we use `DateTimePatternGenerator` to generate the best time
        // format
        // for all the locales. For clock time, since we want to utilize removing AM/PM marker for
        // `AmPmStyle.Gone`, we will just use `SimpleDateFormat` instead.
        val dateTimePatternGenerator = DateTimePatternGenerator.getInstance(Locale.getDefault())

        var formatSkeleton = if (dateFormatUtil.is24HourFormat) "Hm" else "hm"
        if (showSeconds) {
            formatSkeleton += "s"
        }

        return dateTimePatternGenerator.getBestPattern(formatSkeleton)
    }

    private fun createSimpleDateFormat(formatString: String): SimpleDateFormat {
        return SimpleDateFormat(formatString, Locale.getDefault())
    }

    private fun createDateFormat(formatString: String?): DateFormat {
        return DateFormat.getInstanceForSkeleton(formatString, Locale.getDefault()).apply {
            setContext(DisplayContext.CAPITALIZATION_FOR_STANDALONE)
        }
    }
}

/**
 * Holds the "formatter" objects that can be used to turn a current time instant into texts that
 * should be used on the UI.
 */
data class ClockFormatters(
    /** Formats the visible text on the clock, with AM/PM shown. */
    val clockTextAmPmShown: SimpleDateFormat,

    /** Formats the visible text on the clock, with AM/PM gone. */
    val clockTextAmPmGone: SimpleDateFormat,

    /** Formats the `contentDescription` of the clock. */
    val contentDescription: SimpleDateFormat,

    /** Formats a longer representation of the current date. */
    val longerDate: DateFormat,

    /** Formats a shorter representation of the current date. */
    val shorterDate: DateFormat,
)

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

package com.android.systemui.notifications.intelligence.rules.ui.viewmodel

import android.content.res.Resources
import android.icu.text.ListFormatter
import android.text.Spanned
import android.text.TextUtils
import com.android.systemui.log.core.Logger
import com.android.systemui.notifications.intelligence.rules.shared.model.TimeModel
import com.android.systemui.notifications.intelligence.rules.shared.model.TimeOfDay
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

object RuleTimesTextHelper {
    /**
     * Creates the times field sub-string that will be used as part of the full rule definition
     * string.
     *
     * @param times must be non-empty.
     */
    internal fun createTimesFieldText(
        times: List<TimeModel>,
        onClick: (() -> Unit)?,
        resources: Resources,
        locale: Locale,
        logger: Logger,
    ): TextModel.SingleFieldTextModel<TimeModel> {
        check(times.isNotEmpty())
        val first = times.first()

        val spanned =
            when (first) {
                is TimeModel.Recurring -> {
                    val template =
                        resources.getQuantityText(
                            ItemTextStringConstants.recurringTimesText,
                            times.size,
                        )
                    TextUtils.expandTemplate(
                        template,
                        createDaysOfWeekListText(first.days, locale),
                        first.startTime.toFormattedTime(locale),
                        first.endTime.toFormattedTime(locale),
                        (times.size - 1).toString(),
                    ) as Spanned
                }
            }

        return createFieldText(
            spanned = spanned,
            firstItem = first,
            firstItemIconId = null,
            onClick = onClick,
            isAmbiguous = false,
            logger = logger,
        )
    }

    /** Formats all days of the week into a localized list. Day names are abbreviated. */
    fun createDaysOfWeekListText(daysOfWeek: List<DayOfWeek>, locale: Locale): String {
        val listFormatter =
            ListFormatter.getInstance(locale, ListFormatter.Type.AND, ListFormatter.Width.SHORT)
        return listFormatter.format(
            daysOfWeek.map { it.getDisplayName(TextStyle.SHORT_STANDALONE, locale) }
        )
    }

    /** Transforms the given time of day into a localized, formatted time. */
    fun TimeOfDay.toFormattedTime(locale: Locale): String {
        return LocalTime.of(this.hour, this.minute)
            .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
    }
}

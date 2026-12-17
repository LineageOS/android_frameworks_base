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

import androidx.compose.runtime.getValue
import com.android.systemui.clock.domain.interactor.ClockInteractor
import com.android.systemui.clock.domain.interactor.FormattedClockTexts
import com.android.systemui.clock.domain.interactor.FormattedDateTexts
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.lifecycle.HydratedActivatable
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** AM/PM styling for the clock UI */
enum class AmPmStyle {
    Shown,
    Small,
    Gone,
}

/** Models UI state for the clock. */
@OptIn(ExperimentalCoroutinesApi::class)
class ClockViewModel
@AssistedInject
constructor(
    private val clockInteractor: ClockInteractor,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Assisted private val amPmStyle: AmPmStyle,
) : HydratedActivatable() {
    /** The current value of the texts to be used for the time on the UI. */
    val clockTexts: ClockTexts by
        clockInteractor.formattedClockTexts
            .map { formatted -> toClockTexts(formatted) }
            .flowOn(backgroundDispatcher)
            .hydratedStateOf(initialValue = toClockTexts(clockInteractor.formattedClockTexts.value))

    /** The current value of the texts to be used for the date on the UI. */
    val dateTexts: DateTexts by
        clockInteractor.formattedDateTexts
            .map { formatted -> toDateTexts(formatted) }
            .flowOn(backgroundDispatcher)
            .hydratedStateOf(initialValue = toDateTexts(clockInteractor.formattedDateTexts.value))

    private fun toClockTexts(formatted: FormattedClockTexts): ClockTexts {
        return when (amPmStyle) {
            AmPmStyle.Shown -> ClockTexts(clockText = formatted.clockTextAmPmShown)
            AmPmStyle.Small ->
                ClockTexts(
                    clockText = formatted.clockTextAmPmShown,
                    smallSuffixLength = formatted.amPmSuffixLength(),
                )
            AmPmStyle.Gone -> ClockTexts(clockText = formatted.clockTextAmPmGone)
        }
    }

    private fun FormattedClockTexts.amPmSuffixLength(): Int =
        if (clockTextAmPmShown.startsWith(clockTextAmPmGone)) {
            clockTextAmPmShown.length - clockTextAmPmGone.length
        } else {
            0
        }

    private fun toDateTexts(formatted: FormattedDateTexts): DateTexts {
        return DateTexts(
            longerDateText = formatted.longerDate,
            shorterDateText = formatted.shorterDate,
        )
    }

    @AssistedFactory
    interface Factory {
        fun create(amPmStyle: AmPmStyle): ClockViewModel
    }
}

/** Holds texts to be used for the time on the UI. */
data class ClockTexts(val clockText: String, val smallSuffixLength: Int = 0)

/** Holds texts to be used for the date part on the UI. */
data class DateTexts(val longerDateText: String, val shorterDateText: String)

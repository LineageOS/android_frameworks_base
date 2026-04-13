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

package com.android.systemui.notifications.intelligence.rules.ui.composable.time

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.util.fastForEach
import java.time.DayOfWeek
import java.time.format.TextStyle

/**
 * Renders a picker that lets users select days of the week.
 *
 * @param onDaysChanged invoked whenever the user changes the set of selected days.
 */
@Composable
fun DayOfWeekPicker(
    startingDays: List<DayOfWeek>,
    onDaysChanged: (List<DayOfWeek>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedDays =
        remember(startingDays) { mutableStateListOf<DayOfWeek>().apply { addAll(startingDays) } }
    val onDaySelectionToggled = { day: DayOfWeek, isSelected: Boolean ->
        if (isSelected) {
            if (!selectedDays.contains(day)) {
                selectedDays.add(day)
            }
        } else {
            selectedDays.remove(day)
        }
        onDaysChanged(selectedDays)
    }

    Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceBetween) {
        // TODO: b/478225883 - Order the days correctly based on Calendar.WeekData.
        DayOfWeek.entries.fastForEach { day ->
            val isSelected = selectedDays.contains(day)
            DayItem(
                day = day,
                isSelected = isSelected,
                onDaySelectionToggled = onDaySelectionToggled,
            )
        }
    }
}

/** Renders an individual day of the week as a clickable element. */
@Composable
private fun DayItem(
    day: DayOfWeek,
    isSelected: Boolean,
    onDaySelectionToggled: (DayOfWeek, isSelected: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .clip(CircleShape)
                .background(
                    if (isSelected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.1f)
                    }
                )
                .clickable { onDaySelectionToggled(day, !isSelected) },
    ) {
        Text(
            text = day.getDisplayName(TextStyle.NARROW_STANDALONE, locale),
            color =
                if (isSelected) {
                    MaterialTheme.colorScheme.surface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            style = MaterialTheme.typography.bodyMedium,
            modifier =
                // TODO: b/478225883 - Verify days of week fit even at large display sizes.
                Modifier.minimumInteractiveComponentSize().semantics {
                    contentDescription = day.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                },
        )
    }
}

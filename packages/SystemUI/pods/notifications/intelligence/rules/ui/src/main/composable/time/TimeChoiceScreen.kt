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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.compose.PlatformButton
import com.android.compose.PlatformOutlinedButton
import com.android.systemui.notifications.intelligence.rules.shared.model.TimeModel
import com.android.systemui.notifications.intelligence.rules.shared.model.TimeOfDay
import com.android.systemui.notifications.intelligence.rules.ui.composable.FloatingSaveButton
import com.android.systemui.notifications.intelligence.rules.ui.composable.Header
import com.android.systemui.notifications.intelligence.rules.ui.composable.SelectedItems
import com.android.systemui.notifications.intelligence.rules.ui.composable.SelectionHandler
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.RuleTimesTextHelper.createDaysOfWeekListText
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.RuleTimesTextHelper.toFormattedTime
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.RulesScreenViewState
import com.android.systemui.res.R
import java.time.DayOfWeek

/** A screen that allows the user to select one or more time periods for a notification rule. */
@Composable
fun TimeChoiceScreen(
    viewState: RulesScreenViewState.EditField.Time,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // TODO: b/478225883 - Support non-recurring times.
    val initialSelection =
        viewState.viewModel.rule.conditions.times.filterIsInstance<TimeModel.Recurring>()
    val selectedTimePeriods =
        remember(viewState, initialSelection) {
            mutableStateListOf<TimeModel.Recurring>().apply { this.addAll(initialSelection) }
        }
    val selectionHandler =
        SelectionHandler<TimeModel.Recurring> { timePeriod, isSelected ->
            if (isSelected) {
                if (!selectedTimePeriods.contains(timePeriod)) {
                    selectedTimePeriods.add(timePeriod)
                }
            } else {
                selectedTimePeriods.remove(timePeriod)
            }
        }

    Box(modifier = modifier) {
        Column {
            Header(
                title = stringResource(R.string.notification_rules_field_time),
                onDismissRequest = onDismissRequest,
            )

            CreateNewRecurringTimePeriod(
                onTimePeriodAdded = { newTimePeriod ->
                    if (!selectedTimePeriods.contains(newTimePeriod)) {
                        selectedTimePeriods.add(newTimePeriod)
                    }
                }
            )

            Spacer(Modifier.height(20.dp))

            SelectedTimePeriods(
                selectedTimePeriods = selectedTimePeriods,
                selectionHandler = selectionHandler,
                onClearSelection = { selectedTimePeriods.clear() },
            )
        }

        FloatingSaveButton(
            currentSelection = selectedTimePeriods,
            onSelectionSaved = { viewState.onTimesSaved(selectedTimePeriods) },
            sortKey = { it.toString() },
        )
    }
}

/**
 * Displays an edit UI for creating a new recurring time period for a notification rule.
 *
 * @param onTimePeriodAdded invoked when the user saves their edits to the time period.
 */
@Composable
private fun CreateNewRecurringTimePeriod(
    onTimePeriodAdded: (TimeModel.Recurring) -> Unit,
    modifier: Modifier = Modifier,
) {
    var resetCount by remember { mutableIntStateOf(0) }
    var days by remember(resetCount) { mutableStateOf(StartingDays) }
    var startTime by remember(resetCount) { mutableStateOf(StartingStartTime) }
    var endTime by remember(resetCount) { mutableStateOf(StartingEndTime) }
    var isErrorSavingVisible by remember(resetCount) { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.large,
                )
                .padding(16.dp),
    ) {
        DayOfWeekPicker(
            startingDays = days,
            onDaysChanged = { newDays ->
                days = newDays
                isErrorSavingVisible = false
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.notification_rules_start_time),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TimeOfDayPicker(
                time = startTime,
                onTimeChanged = { newTime ->
                    startTime = newTime
                    isErrorSavingVisible = false
                },
                textStyle = MaterialTheme.typography.titleLargeEmphasized,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.notification_rules_end_time),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TimeOfDayPicker(
                time = endTime,
                onTimeChanged = { newTime ->
                    endTime = newTime
                    isErrorSavingVisible = false
                },
                textStyle = MaterialTheme.typography.titleLargeEmphasized,
            )
        }

        NewTimePeriodButtons(
            onTimePeriodSaved = {
                try {
                    val timePeriod =
                        TimeModel.Recurring(
                            days = days.toList(),
                            startTime = startTime,
                            endTime = endTime,
                        )
                    onTimePeriodAdded(timePeriod)
                } catch (_: IllegalStateException) {
                    // TODO: b/478225883 - Be more specific with the error message.
                    isErrorSavingVisible = true
                }
            },
            onTimePeriodReset = { resetCount++ },
        )

        if (isErrorSavingVisible) {
            TimeSaveErrorMessage()
        }
    }
}

@Composable
private fun NewTimePeriodButtons(
    onTimePeriodSaved: () -> Unit,
    onTimePeriodReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier) {
        PlatformButton(onClick = { onTimePeriodSaved() }) {
            Icon(
                Icons.Default.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp).padding(end = 8.dp),
            )
            Text(
                text = stringResource(R.string.notification_rules_add_time),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        PlatformOutlinedButton(onClick = { onTimePeriodReset() }) {
            Text(
                text = stringResource(R.string.notification_rules_reset),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun TimeSaveErrorMessage(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.notification_rules_time_save_error),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onErrorContainer,
        modifier =
            modifier
                .background(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                )
                .padding(8.dp),
    )
}

@Composable
private fun SelectedTimePeriods(
    selectedTimePeriods: List<TimeModel.Recurring>,
    selectionHandler: SelectionHandler<TimeModel.Recurring>,
    onClearSelection: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]

    SelectedItems(
        currentSelection = selectedTimePeriods,
        selectionHandler = selectionHandler,
        onClearSelection = onClearSelection,
        uniqueId = { it.toString() },
        icon = null,
        itemTitle = { timePeriod -> createDaysOfWeekListText(timePeriod.days, locale) },
        itemSubtitle = { timePeriod ->
            stringResource(
                R.string.notification_rules_time_range,
                timePeriod.startTime.toFormattedTime(locale),
                timePeriod.endTime.toFormattedTime(locale),
            )
        },
    )
}

private val StartingDays = emptyList<DayOfWeek>()
private val StartingStartTime = TimeOfDay(hour = 0, minute = 0)
private val StartingEndTime = TimeOfDay(hour = 23, minute = 59)

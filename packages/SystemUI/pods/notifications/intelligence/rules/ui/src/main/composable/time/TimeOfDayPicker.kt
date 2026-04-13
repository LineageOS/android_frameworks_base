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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.android.systemui.notifications.intelligence.rules.shared.model.TimeOfDay
import com.android.systemui.res.R
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Renders a picker that lets users edit a time.
 *
 * @param onTimeChanged invoked whenever the user saves a new time
 */
@Composable
fun TimeOfDayPicker(
    time: TimeOfDay,
    onTimeChanged: (TimeOfDay) -> Unit,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    var isTimePickerShowing by remember(time) { mutableStateOf(false) }

    Text(
        text = time.toFormattedTime(),
        style = textStyle,
        modifier = modifier.clickable { isTimePickerShowing = true },
    )

    val onDismissTimePicker = { isTimePickerShowing = false }

    if (isTimePickerShowing) {
        CustomTimePickerDialog(
            time = time,
            onTimeSaved = { newTime ->
                onTimeChanged(newTime)
                onDismissTimePicker()
            },
            onDismissRequest = onDismissTimePicker,
        )
    }
}

/** Renders a dialog letting the user pick any time of day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomTimePickerDialog(
    time: TimeOfDay,
    onTimeSaved: (TimeOfDay) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute)
    TimePickerDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            TextButton(
                onClick = { onTimeSaved(TimeOfDay(hour = state.hour, minute = state.minute)) }
            ) {
                Text(stringResource(R.string.save))
            }
        },
        title = {
            Text(
                stringResource(R.string.notification_rules_set_time),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        },
        modifier = modifier,
        dismissButton = {
            TextButton(onClick = { onDismissRequest() }) { Text(stringResource(R.string.cancel)) }
        },
    ) {
        TimePicker(state)
    }
}

/** Transforms the given time of day into a localized, formatted time. */
fun TimeOfDay.toFormattedTime(): String {
    return LocalTime.of(this.hour, this.minute)
        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
}

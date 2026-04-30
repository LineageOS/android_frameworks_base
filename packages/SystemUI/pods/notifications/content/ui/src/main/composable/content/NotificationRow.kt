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

package com.android.systemui.notifications.content.ui.composable.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Lays out a notification row with a header consisting of a start icon, two lines ([firstLine] and
 * optional [secondLine], assumed to be some kind of text composable), an optional end icon and an
 * optional button. The [content], if present, is laid out below this header.
 *
 * The row should lay things out nicely when any optional element is missing. When there's no end
 * icon, the [firstLine] must be aligned with the button. When there's no [secondLine], the
 * [firstLine] must be vertically centered to the icon(s).
 */
@Composable
internal fun NotificationRow(
    startIcon: @Composable () -> Unit,
    firstLine: @Composable () -> Unit,
    secondLine: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    endIcon: (@Composable () -> Unit)? = null,
    endButton: (@Composable () -> Unit)? = null,
    content: (@Composable () -> Unit)? = null,
) {
    Row(modifier.padding(vertical = 12.dp, horizontal = 16.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 4.dp, bottom = 4.dp, end = 16.dp)) { startIcon() }
        Column(Modifier.weight(1f)) {
            if (endIcon != null) {
                HeaderWithEndIcon(firstLine, secondLine, endIcon, endButton)
            } else {
                HeaderWithoutEndIcon(firstLine, secondLine, endButton)
            }
            content?.invoke()
        }
    }
}

@Composable
private fun HeaderWithEndIcon(
    firstLine: @Composable () -> Unit,
    secondLine: @Composable () -> Unit,
    endIcon: @Composable () -> Unit,
    endButton: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth()) {
        Column(
            // The text container has a min height in order to align correctly to the app icon when
            // there's only one line of text, or the font size is smaller.
            modifier = Modifier.weight(1f).padding(vertical = 4.dp).heightIn(min = 40.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            firstLine()
            secondLine()
        }
        Box(Modifier.padding(start = 16.dp)) { endIcon() }
        endButton?.let { Box(Modifier.padding(top = 4.dp, start = 8.dp)) { it() } }
    }
}

@Composable
private fun HeaderWithoutEndIcon(
    firstLine: @Composable () -> Unit,
    secondLine: @Composable () -> Unit,
    endButton: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        // The text container has a min height in order to align correctly to the app icon when
        // there's only one line of text, or the font size is smaller.
        modifier.padding(vertical = 4.dp).fillMaxWidth().heightIn(min = 40.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        if (endButton != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { firstLine() }
                Box(Modifier.padding(start = 8.dp)) { endButton() }
            }
        } else {
            firstLine()
        }
        secondLine()
    }
}

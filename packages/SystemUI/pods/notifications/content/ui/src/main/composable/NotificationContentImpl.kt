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

package com.android.systemui.notifications.content.ui.composable

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.android.systemui.notifications.content.ui.composable.component.Expander
import com.android.systemui.notifications.content.ui.composable.component.LargeIcon
import com.android.systemui.notifications.content.ui.composable.component.NotificationIcon
import com.android.systemui.notifications.content.ui.composable.component.TextContent
import com.android.systemui.notifications.content.ui.composable.component.Title
import com.android.systemui.notifications.content.ui.composable.component.TopLineText
import com.android.systemui.notifications.content.ui.composable.content.NotificationRow
import com.android.systemui.notifications.content.ui.viewmodel.NotificationContentViewModel
import javax.inject.Inject

class NotificationContentImpl @Inject constructor() : NotificationContent {
    @Composable
    override fun Expanded(viewModel: NotificationContentViewModel, modifier: Modifier) {
        NotificationRow(
            startIcon = { NotificationIcon(viewModel.icon) },
            firstLine = {
                TopLineText(
                    modifier = Modifier.padding(vertical = 2.dp),
                    appNameText = viewModel.appName(expanded = true),
                    headerTextSecondary = viewModel.headerTextSecondary,
                    headerText = viewModel.headerText,
                    // TODO: b/431222735 - Implement time/chronometer logic.
                    timeText = "now",
                    verificationIcon = viewModel.verificationIcon,
                    verificationText = viewModel.verificationText,
                )
            },
            // TODO: b/431222735 - Consider showing the expanded text here when there is no title.
            //  This would require a mechanism for getting the text to wrap around the large icon.
            secondLine = { Title(viewModel.title(expanded = true) ?: "") },
            endIcon =
                viewModel.largeIcon?.let {
                    { LargeIcon(it, maxAspectRatio = viewModel.maxLargeIconAspectRatio) }
                },
            endButton = { Expander(expanded = true) },
            modifier = modifier.heightIn(max = 358.dp.fontScaled()),
        ) {
            viewModel.text(expanded = true)?.let {
                TextContent(it, maxLines = viewModel.maxContentLines(expanded = true))
            }
        }
    }

    @Composable
    override fun Collapsed(viewModel: NotificationContentViewModel, modifier: Modifier) {
        NotificationRow(
            startIcon = { NotificationIcon(viewModel.icon) },
            firstLine = {
                TopLineText(
                    modifier = Modifier.padding(vertical = 2.dp),
                    title = viewModel.title(expanded = false),
                    appNameText = viewModel.appName(expanded = false),
                    headerTextSecondary = viewModel.headerTextSecondary,
                    headerText = viewModel.headerText,
                    // TODO: b/431222735 - Implement time/chronometer logic.
                    timeText = "now",
                    verificationIcon = viewModel.verificationIcon,
                    verificationText = viewModel.verificationText,
                )
            },
            secondLine = {
                viewModel.text(expanded = false)?.let {
                    TextContent(it, maxLines = viewModel.maxContentLines(expanded = false))
                }
            },
            endIcon =
                viewModel.largeIcon?.let {
                    { LargeIcon(it, maxAspectRatio = viewModel.maxLargeIconAspectRatio) }
                },
            endButton = { Expander(expanded = false) },
            modifier = modifier.heightIn(max = 72.dp.fontScaled()),
        )
    }

    @Composable
    override fun Preview(viewModel: NotificationContentViewModel, modifier: Modifier) {
        NotificationRow(
            startIcon = { NotificationIcon(viewModel.icon) },
            firstLine = {
                TopLineText(
                    modifier = Modifier.padding(vertical = 2.dp),
                    title = viewModel.title(expanded = false),
                    appNameText = viewModel.appName(expanded = false),
                    headerTextSecondary = viewModel.headerTextSecondary,
                    headerText = viewModel.headerText,
                    // Previews don't have a timestamp.
                    timeText = null,
                    verificationIcon = viewModel.verificationIcon,
                    verificationText = viewModel.verificationText,
                )
            },
            secondLine = {
                viewModel.text(expanded = false)?.let {
                    TextContent(it, maxLines = viewModel.maxContentLines(expanded = false))
                }
            },
            endIcon =
                viewModel.largeIcon?.let {
                    { LargeIcon(it, maxAspectRatio = viewModel.maxLargeIconAspectRatio) }
                },
            // Previews don't have an expand button.
            endButton = null,
            modifier = modifier.heightIn(max = 72.dp.fontScaled()),
        )
    }
}

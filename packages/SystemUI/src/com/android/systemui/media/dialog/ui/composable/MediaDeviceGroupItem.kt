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

package com.android.systemui.media.dialog.ui.composable

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.systemui.media.dialog.ui.model.MediaItem
import com.android.systemui.res.R

/** A Composable that renders the active group master row in the Output Switcher list. */
@Composable
fun MediaDeviceGroupItem(groupItem: MediaItem.DeviceGroupMediaItem, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val groupIcon =
        remember(context) {
            context.getDrawable(com.android.settingslib.R.drawable.ic_media_group_device)
        }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(
                    vertical =
                        dimensionResource(R.dimen.media_output_item_content_vertical_margin_active)
                )
    ) {
        Row(
            modifier =
                Modifier.fillMaxWidth().minimumInteractiveComponentSize().heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = groupItem.title ?: stringResource(R.string.media_output_dialog_group),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MediaOutputTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        MediaOutputVolumeSlider(
            volume = groupItem.currentVolume,
            maxVolume = groupItem.maxVolume,
            onVolumeChange = { /* TODO(b/541119452): Implement group volume change callback */ },
            deviceIcon = groupIcon,
            modifier = Modifier.padding(vertical = 3.dp),
        )
    }
}

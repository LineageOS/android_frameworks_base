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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.dp
import com.android.systemui.media.dialog.ui.model.MediaItem.DeviceGroupMediaItem
import com.android.systemui.media.dialog.ui.model.MediaItem.DeviceMediaItem
import com.android.systemui.media.dialog.ui.model.MediaItem.SectionTitleMediaItem
import com.android.systemui.media.dialog.ui.model.MediaOutputUiState
import com.android.systemui.media.dialog.ui.model.QuickAccessAction
import com.android.systemui.res.R

/**
 * Main entry point for the Media Output Switcher Dialog Compose UI.
 *
 * This composable renders the layout for the Media Output Switcher, which allows users to route
 * audio to different devices and control media volume. It is hosted within a
 * [com.android.systemui.statusbar.phone.SystemUIDialog] for proper window management.
 *
 * @param uiState The state holding available routing devices, the active session info, and volume.
 * @param modifier Optional modifier to be applied to the root layout.
 */
@Composable
fun MediaOutputDialogContent(
    uiState: MediaOutputUiState,
    onQuickAccessButtonClick: (QuickAccessAction) -> Unit,
    onGroupExpandClick: () -> Unit = {},
    onOngoingSessionClick: (DeviceMediaItem) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MediaOutputTheme.colorScheme.surfaceContainer,
        shape =
            RoundedCornerShape(dimensionResource(id = R.dimen.media_output_dialog_corner_radius)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            MediaMetadataSection(
                metadata = uiState.metadata,
                modifier =
                    Modifier.padding(
                        horizontal =
                            dimensionResource(id = R.dimen.media_output_dialog_margin_horizontal)
                    ),
            )

            MediaOutputQuickAccessShelf(
                buttons = uiState.quickAccessShelfButtonList,
                onButtonClick = onQuickAccessButtonClick,
            )

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding =
                    PaddingValues(
                        horizontal =
                            dimensionResource(id = R.dimen.media_output_dialog_margin_horizontal)
                    ),
            ) {
                items(
                    items = uiState.mediaItemList,
                    key = { item ->
                        when (item) {
                            is DeviceMediaItem -> item.id
                            is DeviceGroupMediaItem -> "MediaDeviceGroup"
                            is SectionTitleMediaItem -> "Section_${item.titleResId}"
                        }
                    },
                ) { item ->
                    when (item) {
                        is SectionTitleMediaItem -> {
                            SectionTitle(item = item, onExpandClick = onGroupExpandClick)
                        }
                        is DeviceMediaItem -> {
                            MediaDeviceItem(
                                deviceItem = item,
                                onOngoingSessionClick = onOngoingSessionClick,
                            )
                        }
                        is DeviceGroupMediaItem -> {
                            MediaDeviceGroupItem(groupItem = item)
                        }
                    }
                }
            }
        }
    }
}

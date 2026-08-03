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

package com.android.systemui.display.wireless.ui.composable

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.Tablet
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.app.displaylib.wireless.shared.model.WirelessDisplay
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus.CONNECTED
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus.CONNECTING
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus.DISCONNECTED
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus.FAILED
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayType
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayType.ANDROID_LAPTOP
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayType.ANDROID_TABLET
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayType.TV
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayType.UNKNOWN
import com.android.compose.dialog.AlertDialogContent
import com.android.systemui.display.wireless.ui.viewmodel.WirelessDisplaysTileDetailsUiState
import com.android.systemui.display.wireless.ui.viewmodel.WirelessDisplaysViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R

@Composable
fun WirelessConnectedDisplaysTileDialogContent(
    viewModelFactory: WirelessDisplaysViewModel.Factory,
    modifier: Modifier = Modifier,
    onDoneClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    val viewModel =
        rememberViewModel(traceName = "WirelessConnectedDisplaysTileDialogContent") {
            viewModelFactory.create()
        }
    WirelessConnectedDisplaysTileDialogContent(
        uiState = viewModel.uiState,
        modifier = modifier,
        onItemClick = { viewModel.clickOnDisplay(it) },
        onDoneClick = onDoneClick,
        onSettingsClick = onSettingsClick,
    )
}

@Composable
fun WirelessConnectedDisplaysTileDialogContent(
    uiState: WirelessDisplaysTileDetailsUiState,
    onItemClick: (WirelessDisplay) -> Unit,
    modifier: Modifier = Modifier,
    onDoneClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    AlertDialogContent(
        contentTopPadding = 16.dp,
        contentBottomPadding = 0.dp,
        modifier = modifier,
        title = { Text(stringResource(R.string.quick_settings_wireless_connected_displays_label)) },
        positiveButton = {
            Button(onClick = onDoneClick) {
                Text(
                    stringResource(R.string.quick_settings_wireless_connected_displays_button_done)
                )
            }
        },
        neutralButton = {
            OutlinedButton(onClick = onSettingsClick) {
                Text(
                    stringResource(
                        R.string.quick_settings_wireless_connected_displays_button_settings
                    )
                )
            }
        },
        content = {
            Column {
                Text(
                    text =
                        stringResource(
                            R.string.quick_settings_wireless_connected_displays_description
                        ),
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                WirelessConnectedDisplaysListContent(
                    uiState = uiState,
                    onClick = onItemClick,
                    itemBackgroundColors =
                        ItemBackgroundColors(
                            disconnected = Color.Unspecified,
                            connected = Color.Unspecified,
                        ),
                    itemBackgroundShapes =
                        ItemBackgroundShapes(
                            connected = RectangleShape,
                            singleton = RectangleShape,
                            top = RectangleShape,
                            middle = RectangleShape,
                            bottom = RectangleShape,
                        ),
                    itemTitleColors =
                        ItemTitleColors(
                            disconnected = MaterialTheme.colorScheme.onSurface,
                            connected = MaterialTheme.colorScheme.onSurface,
                        ),
                    itemSubtitleColors =
                        ItemSubtitleColors(
                            disconnected = MaterialTheme.colorScheme.onSurface,
                            connected = MaterialTheme.colorScheme.onSurface,
                        ),
                    itemPaddings = PaddingValues(vertical = 8.dp),
                    itemGroupLabelPaddings = PaddingValues(vertical = 14.dp),
                )
            }
        },
    )
}

@Composable
fun WirelessConnectedDisplaysTileDetailsContent(
    viewModelFactory: WirelessDisplaysViewModel.Factory,
    modifier: Modifier = Modifier,
) {
    val viewModel =
        rememberViewModel("wirelessConnectedDisplaysTileDetailsContent") {
            viewModelFactory.create()
        }
    WirelessConnectedDisplaysTileDetailsContent(
        uiState = viewModel.uiState,
        onClick = { viewModel.clickOnDisplay(it) },
        modifier = modifier,
    )
}

@Composable
fun WirelessConnectedDisplaysTileDetailsContent(
    uiState: WirelessDisplaysTileDetailsUiState,
    onClick: (WirelessDisplay) -> Unit,
    modifier: Modifier = Modifier,
) {
    WirelessConnectedDisplaysListContent(
        uiState = uiState,
        onClick = onClick,
        itemBackgroundColors =
            ItemBackgroundColors(
                disconnected = MaterialTheme.colorScheme.surface.copy(alpha = 0.54f),
                connected = MaterialTheme.colorScheme.primary,
            ),
        itemBackgroundShapes =
            ItemBackgroundShapes(
                connected = RoundedCornerShape(20.dp),
                singleton = RoundedCornerShape(20.dp),
                top =
                    RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = 2.dp,
                        bottomEnd = 2.dp,
                    ),
                bottom =
                    RoundedCornerShape(
                        topStart = 2.dp,
                        topEnd = 2.dp,
                        bottomStart = 20.dp,
                        bottomEnd = 20.dp,
                    ),
                middle = RoundedCornerShape(2.dp),
            ),
        itemTitleColors =
            ItemTitleColors(
                disconnected = MaterialTheme.colorScheme.onSurface,
                connected = MaterialTheme.colorScheme.onPrimary,
            ),
        itemSubtitleColors =
            ItemSubtitleColors(
                disconnected = MaterialTheme.colorScheme.onSurfaceVariant,
                connected = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.83f),
            ),
        itemPaddings = PaddingValues(start = 22.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        itemGroupLabelPaddings = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        modifier = modifier.padding(16.dp),
    )
}

@Composable
private fun WirelessConnectedDisplaysListContent(
    uiState: WirelessDisplaysTileDetailsUiState,
    onClick: (WirelessDisplay) -> Unit,
    itemBackgroundColors: ItemBackgroundColors,
    itemBackgroundShapes: ItemBackgroundShapes,
    itemTitleColors: ItemTitleColors,
    itemSubtitleColors: ItemSubtitleColors,
    itemPaddings: PaddingValues,
    itemGroupLabelPaddings: PaddingValues,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(
        targetState = uiState,
        label = "WirelessConnectedDisplaysContentFade",
        contentKey = { state -> state::class },
        modifier = modifier,
    ) { state ->
        when (state) {
            is WirelessDisplaysTileDetailsUiState.Loading -> {
                WirelessConnectedDisplaysTileDetailsContentLoading(
                    Modifier.fillMaxWidth().heightIn(200.dp)
                )
            }
            is WirelessDisplaysTileDetailsUiState.Loaded -> {
                WirelessConnectedDisplaysTileDetailsContentLoaded(
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                    loadedState = state,
                    onClick = onClick,
                    itemBackgroundColors = itemBackgroundColors,
                    itemBackgroundShapes = itemBackgroundShapes,
                    itemTitleColors = itemTitleColors,
                    itemSubtitleColors = itemSubtitleColors,
                    itemPaddings = itemPaddings,
                    itemGroupLabelPaddings = itemGroupLabelPaddings,
                )
            }
        }
    }
}

@Composable
private fun WirelessConnectedDisplaysTileDetailsContentLoading(modifier: Modifier = Modifier) {
    Box(modifier) { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
}

@Composable
private fun WirelessConnectedDisplaysTileDetailsContentLoaded(
    loadedState: WirelessDisplaysTileDetailsUiState.Loaded,
    onClick: (WirelessDisplay) -> Unit,
    itemBackgroundColors: ItemBackgroundColors,
    itemBackgroundShapes: ItemBackgroundShapes,
    itemTitleColors: ItemTitleColors,
    itemSubtitleColors: ItemSubtitleColors,
    itemPaddings: PaddingValues,
    itemGroupLabelPaddings: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val suggestedLabel = stringResource(R.string.wireless_display_suggested)
    val otherLabel = stringResource(R.string.wireless_display_other)

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        DisplaysGroup(
            displays = loadedState.connectedDisplays,
            onClick = onClick,
            itemBackgroundColors = itemBackgroundColors,
            itemBackgroundShapes = itemBackgroundShapes,
            itemTitleColors = itemTitleColors,
            itemSubtitleColors = itemSubtitleColors,
            itemPaddings = itemPaddings,
            itemGroupLabelPaddings = itemGroupLabelPaddings,
        )
        DisplaysGroup(
            groupLabel = suggestedLabel,
            displays = loadedState.suggestedDisplays,
            onClick = onClick,
            itemBackgroundColors = itemBackgroundColors,
            itemBackgroundShapes = itemBackgroundShapes,
            itemTitleColors = itemTitleColors,
            itemSubtitleColors = itemSubtitleColors,
            itemPaddings = itemPaddings,
            itemGroupLabelPaddings = itemGroupLabelPaddings,
        )
        DisplaysGroup(
            groupLabel = otherLabel,
            displays = loadedState.otherDisplays,
            onClick = onClick,
            itemBackgroundColors = itemBackgroundColors,
            itemBackgroundShapes = itemBackgroundShapes,
            itemTitleColors = itemTitleColors,
            itemSubtitleColors = itemSubtitleColors,
            itemPaddings = itemPaddings,
            itemGroupLabelPaddings = itemGroupLabelPaddings,
        )
    }
}

@Composable
private fun DisplaysGroup(
    displays: List<WirelessDisplay>,
    onClick: (WirelessDisplay) -> Unit,
    itemBackgroundColors: ItemBackgroundColors,
    itemBackgroundShapes: ItemBackgroundShapes,
    itemTitleColors: ItemTitleColors,
    itemSubtitleColors: ItemSubtitleColors,
    itemPaddings: PaddingValues,
    itemGroupLabelPaddings: PaddingValues,
    groupLabel: String? = null,
) {
    if (displays.isEmpty()) return

    if (groupLabel != null) {
        DisplaysGroupHeader(label = groupLabel, itemGroupLabelPaddings = itemGroupLabelPaddings)
    }

    displays.forEachIndexed { index, device ->
        val isConnected = device.connectionStatus == CONNECTED
        WirelessDisplayListItem(
            type = device.type,
            title = device.name,
            onClick = { onClick(device) },
            connectionStatus = device.connectionStatus,
            shape =
                if (isConnected) {
                    itemBackgroundShapes.connected
                } else if (displays.size == 1) {
                    itemBackgroundShapes.singleton
                } else if (index == 0) {
                    itemBackgroundShapes.top
                } else if (index == displays.lastIndex) {
                    itemBackgroundShapes.bottom
                } else {
                    itemBackgroundShapes.middle
                },
            itemBackgroundColors = itemBackgroundColors,
            itemTitleColors = itemTitleColors,
            itemSubtitleColors = itemSubtitleColors,
            itemPaddings = itemPaddings,
        )
    }
}

@Composable
private fun DisplaysGroupHeader(label: String, itemGroupLabelPaddings: PaddingValues) {
    Text(
        modifier = Modifier.fillMaxWidth().padding(itemGroupLabelPaddings),
        text = label,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun WirelessDisplayListItem(
    type: WirelessDisplayType,
    title: String,
    onClick: () -> Unit,
    connectionStatus: WirelessDisplayConnectionStatus,
    shape: Shape,
    itemBackgroundColors: ItemBackgroundColors,
    itemTitleColors: ItemTitleColors,
    itemSubtitleColors: ItemSubtitleColors,
    itemPaddings: PaddingValues,
) {
    val isConnected = connectionStatus == CONNECTED
    val isConnecting = connectionStatus == CONNECTING
    val backgroundColor =
        if (isConnected) {
            itemBackgroundColors.connected
        } else {
            itemBackgroundColors.disconnected
        }

    val titleColor =
        if (isConnected) {
            itemTitleColors.connected
        } else {
            itemTitleColors.disconnected
        }

    val subtitleColor =
        if (isConnected) {
            itemSubtitleColors.connected
        } else {
            itemSubtitleColors.disconnected
        }

    val subTitleText =
        when (connectionStatus) {
            CONNECTED -> stringResource(R.string.wireless_display_extending)
            CONNECTING -> stringResource(R.string.wireless_display_connecting)
            FAILED -> stringResource(R.string.wireless_display_failed)
            DISCONNECTED -> null
        }

    val icon =
        when (type) {
            ANDROID_LAPTOP -> Icons.Default.Laptop
            ANDROID_TABLET -> Icons.Default.Tablet
            TV -> Icons.Default.Tv
            UNKNOWN -> Icons.Default.Devices
        }

    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(color = backgroundColor, shape = shape)
            .clip(shape)
            .clickable(onClick = onClick, role = Role.Button)
            .padding(itemPaddings)
    ) {
        Image(
            modifier = Modifier.width(24.dp).height(24.dp).align(Alignment.CenterVertically),
            imageVector = icon,
            contentDescription = null,
            colorFilter = ColorFilter.tint(titleColor),
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f).align(Alignment.CenterVertically)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subTitleText != null) {
                Text(
                    text = subTitleText,
                    style = MaterialTheme.typography.labelMedium,
                    color = subtitleColor,
                )
            }
        }
        if (isConnecting) {
            Spacer(Modifier.width(8.dp))
            CircularProgressIndicator(
                modifier = Modifier.width(16.dp).height(16.dp).align(Alignment.CenterVertically),
                strokeWidth = 1.5.dp,
                color = titleColor,
            )
        }
        Spacer(Modifier.width(8.dp))
    }
}

private data class ItemBackgroundColors(val disconnected: Color, val connected: Color)

private data class ItemBackgroundShapes(
    val connected: Shape,
    val singleton: Shape,
    val top: Shape,
    val middle: Shape,
    val bottom: Shape,
)

private data class ItemTitleColors(val disconnected: Color, val connected: Color)

private data class ItemSubtitleColors(val disconnected: Color, val connected: Color)

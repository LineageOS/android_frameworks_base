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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.Tablet
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import com.android.systemui.display.wireless.ui.viewmodel.WirelessDisplaysTileDetailsUiState
import com.android.systemui.display.wireless.ui.viewmodel.WirelessDisplaysTileDetailsViewModel
import com.android.systemui.res.R

@Composable
fun WirelessConnectedDisplaysTileDetailsContent(
    tileDetailsViewModel: WirelessDisplaysTileDetailsViewModel,
    modifier: Modifier = Modifier,
) {
    WirelessConnectedDisplaysTileDetailsContent(
        uiState = tileDetailsViewModel.uiState,
        onClick = { tileDetailsViewModel.clickOnDisplay(it) },
        modifier = modifier,
    )
}

@Composable
fun WirelessConnectedDisplaysTileDetailsContent(
    uiState: WirelessDisplaysTileDetailsUiState,
    onClick: (WirelessDisplay) -> Unit,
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
                WirelessConnectedDisplaysTileDetailsContentLoading()
            }
            is WirelessDisplaysTileDetailsUiState.Loaded -> {
                WirelessConnectedDisplaysTileDetailsContentLoaded(
                    loadedState = state,
                    onClick = onClick,
                )
            }
        }
    }
}

@Composable
fun WirelessConnectedDisplaysTileDetailsContentLoading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().heightIn(200.dp)) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun WirelessConnectedDisplaysTileDetailsContentLoaded(
    loadedState: WirelessDisplaysTileDetailsUiState.Loaded,
    onClick: (WirelessDisplay) -> Unit,
    modifier: Modifier = Modifier,
) {
    val suggestedLabel = stringResource(R.string.wireless_display_suggested)
    val otherLabel = stringResource(R.string.wireless_display_other)

    LazyColumn(
        modifier = modifier.fillMaxWidth().wrapContentHeight(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        userScrollEnabled = false,
    ) {
        displaysGroup(
            groupKey = "connected",
            displays = loadedState.connectedDisplays,
            onClick = onClick,
        )
        displaysGroup(
            groupKey = "suggested",
            groupLabel = suggestedLabel,
            displays = loadedState.suggestedDisplays,
            onClick = onClick,
        )
        displaysGroup(
            groupKey = "other",
            groupLabel = otherLabel,
            displays = loadedState.otherDisplays,
            onClick = onClick,
        )
    }
}

private fun LazyListScope.displaysGroup(
    groupKey: String,
    displays: List<WirelessDisplay>,
    onClick: (WirelessDisplay) -> Unit,
    modifier: Modifier = Modifier,
    groupLabel: String? = null,
) {
    if (displays.isEmpty()) return

    if (groupLabel != null) {
        item(key = "header_${groupKey}") {
            DisplaysGroupHeader(label = groupLabel, modifier = modifier.animateItem())
        }
    }

    itemsIndexed(items = displays, key = { _, item -> "${groupKey}_${item.id}" }) { index, device ->
        val isConnected = device.connectionStatus == CONNECTED
        WirelessDisplayListItem(
            type = device.type,
            title = device.name,
            onClick = { onClick(device) },
            connectionStatus = device.connectionStatus,
            modifier = modifier.animateItem(),
            shape =
                if (isConnected || (index == 0 && displays.lastIndex == 0)) {
                    RoundedCornerShape(20.dp)
                } else if (index == 0) {
                    RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = 2.dp,
                        bottomEnd = 2.dp,
                    )
                } else if (index == displays.lastIndex) {
                    RoundedCornerShape(
                        topStart = 2.dp,
                        topEnd = 2.dp,
                        bottomStart = 20.dp,
                        bottomEnd = 20.dp,
                    )
                } else {
                    RoundedCornerShape(2.dp)
                },
        )
    }
}

@Composable
private fun DisplaysGroupHeader(label: String, modifier: Modifier = Modifier) {
    Text(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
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
    modifier: Modifier = Modifier,
    shape: Shape,
) {
    val isConnected = connectionStatus == CONNECTED
    val isConnecting = connectionStatus == CONNECTING
    val backgroundColor =
        if (isConnected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.54f)
        }

    val textColor =
        if (isConnected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        }

    val subtitleColor =
        if (isConnected) {
            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.83f)
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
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
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(color = backgroundColor, shape = shape)
            .clip(shape)
            .clickable(onClick = onClick, role = Role.Button)
            .padding(start = 22.dp, end = 14.dp, top = 8.dp, bottom = 8.dp)
    ) {
        Image(
            modifier = Modifier.width(24.dp).height(24.dp).align(Alignment.CenterVertically),
            imageVector = icon,
            contentDescription = null,
            colorFilter = ColorFilter.tint(textColor),
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f).align(Alignment.CenterVertically)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = textColor,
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
                color = textColor,
            )
        }
        Spacer(Modifier.width(8.dp))
    }
}

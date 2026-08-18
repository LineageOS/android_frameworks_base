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

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.media.dialog.ui.model.ConnectionState
import com.android.systemui.media.dialog.ui.model.GroupButtonState
import com.android.systemui.media.dialog.ui.model.MediaItem
import com.android.systemui.res.R

/** A Composable that renders a single media device item in the Output Switcher list. */
@Composable
fun MediaDeviceItem(deviceItem: MediaItem.DeviceMediaItem, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val disabledAlpha =
        remember(context) { context.resources.getFloat(R.dimen.media_output_item_disabled_alpha) }
    val rowAlpha = if (deviceItem.isDisabled) disabledAlpha else 1f
    val iconSize = dimensionResource(R.dimen.media_output_item_icon_size)
    val iconPadding = dimensionResource(R.dimen.media_output_item_icon_padding)

    val isSelected = deviceItem.connectionState == ConnectionState.CONNECTED
    val isConnectedWithFixedVolume = isSelected && !deviceItem.isVolumeControlAllowed

    val backgroundColor =
        if (isConnectedWithFixedVolume) {
            MediaOutputTheme.colorScheme.primary
        } else {
            Color.Transparent
        }

    val showSlider = isSelected && deviceItem.isVolumeControlAllowed
    val internalVerticalPadding =
        dimensionResource(
            if (showSlider) {
                R.dimen.media_output_item_content_vertical_margin_active
            } else {
                R.dimen.media_output_item_content_vertical_margin
            }
        )

    // TODO(b/541119452): Make row clickable and implement transfer/cancel mute-await/launch routing
    // intent
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(color = backgroundColor, shape = RoundedCornerShape(20.dp))
                .padding(vertical = internalVerticalPadding)
                .animateContentSize()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement =
                Arrangement.spacedBy(dimensionResource(R.dimen.media_output_item_horizontal_gap)),
            modifier = Modifier.fillMaxWidth().heightIn(min = iconSize),
        ) {
            if (!showSlider) {
                val iconTint =
                    if (isConnectedWithFixedVolume) {
                        MediaOutputTheme.colorScheme.onPrimary
                    } else {
                        MediaOutputTheme.colorScheme.onSurface
                    }
                Image(
                    painter = rememberDrawablePainter(deviceItem.icon),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(iconTint),
                    modifier = Modifier.size(iconSize).padding(iconPadding).alpha(rowAlpha),
                )
            }

            Column(
                modifier = Modifier.weight(1f).alpha(rowAlpha),
                verticalArrangement = Arrangement.Center,
            ) {
                val titleColor =
                    if (isConnectedWithFixedVolume) {
                        MediaOutputTheme.colorScheme.onPrimary
                    } else {
                        MediaOutputTheme.colorScheme.onSurface
                    }

                Text(
                    text = deviceItem.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!deviceItem.subtitle.isNullOrEmpty()) {
                    val subtitleColor =
                        if (isConnectedWithFixedVolume) {
                            MediaOutputTheme.colorScheme.onPrimary
                        } else {
                            MediaOutputTheme.colorScheme.onSurfaceVariant
                        }

                    Text(
                        text = deviceItem.subtitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (deviceItem.connectionState == ConnectionState.CONNECTING) {
                val indicatorColor =
                    if (isConnectedWithFixedVolume) {
                        MediaOutputTheme.colorScheme.onPrimary
                    } else {
                        MediaOutputTheme.colorScheme.onSurfaceVariant
                    }
                CircularProgressIndicator(
                    modifier =
                        Modifier.size(iconSize)
                            .padding(iconPadding)
                            .testTag("MediaDeviceItemLoadingIndicator"),
                    color = indicatorColor,
                    strokeWidth = 2.dp,
                )
            }

            val buttonTint =
                if (isConnectedWithFixedVolume) {
                    MediaOutputTheme.colorScheme.onPrimary
                } else {
                    MediaOutputTheme.colorScheme.onSurface
                }

            if (deviceItem.statusIconResId != null) {
                Icon(
                    painter = painterResource(id = deviceItem.statusIconResId),
                    contentDescription = null,
                    tint = buttonTint,
                    modifier =
                        Modifier.size(iconSize)
                            .padding(iconPadding)
                            .alpha(rowAlpha)
                            .testTag("MediaDeviceItemStatusIcon"),
                )
            }

            if (
                deviceItem.groupButtonState != GroupButtonState.NONE &&
                    deviceItem.connectionState == ConnectionState.DISCONNECTED
            ) {
                Spacer(
                    modifier =
                        Modifier.width(1.dp)
                            .height(40.dp)
                            .background(color = MediaOutputTheme.colorScheme.outline)
                            .testTag("MediaDeviceItemDivider")
                )
            }

            when (deviceItem.groupButtonState) {
                GroupButtonState.ADD -> {
                    GroupActionButton(
                        iconResId = R.drawable.ic_add_circle_rounded,
                        contentDescription =
                            stringResource(
                                R.string.accessibility_add_device_to_group_with_name,
                                deviceItem.title,
                            ),
                        tint = buttonTint,
                        onClick = {
                            // TODO(b/541119452): Implement add device to group session
                            // callback
                        },
                    )
                }

                GroupButtonState.REMOVE -> {
                    GroupActionButton(
                        iconResId = R.drawable.ic_check_circle_filled,
                        contentDescription =
                            stringResource(
                                R.string.accessibility_remove_device_from_group_with_name,
                                deviceItem.title,
                            ),
                        tint = buttonTint,
                        onClick = {
                            // TODO(b/541119452): Implement remove device from group session
                            // callback
                        },
                    )
                }

                GroupButtonState.NONE -> {
                    /* Show nothing */
                }
            }
        }

        if (showSlider) {
            MediaOutputVolumeSlider(
                volume = deviceItem.currentVolume,
                maxVolume = deviceItem.maxVolume,
                onVolumeChange = {}, // TODO (b/499023592) - will implement slider change impact
                deviceIcon = deviceItem.icon,
                isInputDevice = deviceItem.isInputDevice,
                modifier = Modifier.testTag("MediaDeviceVolumeSlider"),
            )
        }
    }
}

@Composable
private fun GroupActionButton(
    iconResId: Int,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            painter = painterResource(id = iconResId),
            contentDescription = contentDescription,
            tint = tint,
        )
    }
}

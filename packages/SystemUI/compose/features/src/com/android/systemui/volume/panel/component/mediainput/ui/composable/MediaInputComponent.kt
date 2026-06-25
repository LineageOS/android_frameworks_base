/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.volume.panel.component.mediainput.ui.composable

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalRippleThemeConfiguration
import androidx.compose.material3.RippleDefaults.InsetFocusRingRippleThemeConfiguration
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.android.compose.animation.Expandable
import com.android.systemui.Flags
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.TileDetailsEntryTightCornerRadius
import com.android.systemui.res.R
import com.android.systemui.volume.panel.component.mediainput.ui.viewmodel.MediaInputViewModel
import com.android.systemui.volume.panel.component.mediastream.ui.composable.MediaStreamStyle
import com.android.systemui.volume.panel.ui.composable.ComposeVolumePanelUiComponent
import com.android.systemui.volume.panel.ui.composable.VolumePanelComposeScope
import javax.inject.Inject
import kotlinx.coroutines.delay

class MediaInputComponent
@Inject
constructor(private val viewModelFactory: MediaInputViewModel.Factory) :
    ComposeVolumePanelUiComponent {

    @Composable
    override fun VolumePanelComposeScope.Content(modifier: Modifier) {
        val context = LocalContext.current
        val viewModel =
            rememberViewModel("MediaInputComponent-viewModel") { viewModelFactory.create() }
        val deviceName = viewModel.connectedDeviceName

        // The live region is intentionally disabled during the initial grace period to avoid
        // unnecessarily verbose screen reader announcements upon panel opening.
        // After the grace period, the live region is permanently enabled starting from
        // the moment a genuine device change occurs, which naturally triggers screen
        // readers to announce the newly connected device.
        var isA11yInitialMutePeriodOver by remember { mutableStateOf(false) }
        val shouldEnableLiveRegion = remember(deviceName) { isA11yInitialMutePeriodOver }

        LaunchedEffect(Unit) {
            delay(A11Y_INITIAL_STATE_MUTE_DURATION_MS)
            isA11yInitialMutePeriodOver = true
        }

        if (!viewModel.hasInputDevice) {
            return
        }

        val clickLabel = stringResource(R.string.volume_panel_enter_media_output_settings)
        val style = MediaStreamStyle.style(isExpandedAudioTileDetailsView = true)
        val interactionSource = remember { MutableInteractionSource() }
        val shape = RoundedCornerShape(TileDetailsEntryTightCornerRadius)

        // TODO(b/507561771): The M3 focus ring config will be removed after the flag is enabled
        CompositionLocalProvider(
            LocalRippleThemeConfiguration provides InsetFocusRingRippleThemeConfiguration
        ) {
            Expandable(
                modifier =
                    modifier
                        .fillMaxWidth()
                        // In most cases the height is expected to be equal to the height
                        // dimension's value, but it is set as the minimum here so that the tile can
                        // resize if necessary for larger font or display sizes.
                        .heightIn(min = dimensionResource(R.dimen.volume_panel_audio_tile_height))
                        .clip(shape)
                        .indication(interactionSource, ripple(focusRingShape = shape))
                        .semantics {
                            role = Role.Button
                            if (shouldEnableLiveRegion) {
                                liveRegion = LiveRegionMode.Polite
                            }
                            this.onClick(label = clickLabel) {
                                if (Flags.mediaOutputDialogUseDisplayContext()) {
                                    viewModel.onBarClick(context = context)
                                } else {
                                    viewModel.onBarClick(context = null)
                                }
                                true
                            }
                        },
                color = style.backgroundColor,
                shape = shape,
                useModifierBasedImplementation = true,
                interactionSource = interactionSource,
                onClick = {
                    if (Flags.mediaOutputDialogUseDisplayContext()) {
                        viewModel.onBarClick(context = context, expandable = it)
                    } else {
                        viewModel.onBarClick(context = null, expandable = it)
                    }
                },
            ) { _ ->
                Row(
                    modifier = Modifier.wrapContentHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    deviceName?.let {
                        ConnectedDeviceText(
                            it,
                            Modifier.weight(1f).padding(start = style.paddingStart),
                            style,
                        )
                    }

                    ConnectedDeviceIcon(icon = viewModel.connectedDeviceIcon, style = style)
                }
            }
        }
    }

    @Composable
    private fun ConnectedDeviceText(
        deviceName: String,
        modifier: Modifier = Modifier,
        style: MediaStreamStyle,
    ) {
        val currentDeviceLabel = stringResource(R.string.quick_settings_audio_current_input)

        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                modifier = Modifier.basicMarquee(),
                text = currentDeviceLabel,
                style = style.labelTextStyle,
                maxLines = 1,
            )
            Text(
                modifier = Modifier.basicMarquee(),
                text = deviceName,
                style = style.deviceNameTextStyle,
                maxLines = 1,
            )
        }
    }

    @Composable
    private fun ConnectedDeviceIcon(
        icon: Icon,
        modifier: Modifier = Modifier,
        style: MediaStreamStyle,
    ) {
        Box(modifier = modifier.size(56.dp), contentAlignment = Alignment.Center) {
            Icon(icon = icon, tint = style.deviceIconColor, modifier = Modifier.size(24.dp))
        }
    }
}

private const val A11Y_INITIAL_STATE_MUTE_DURATION_MS = 300L


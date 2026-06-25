/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.volume.panel.component.mediaoutput.ui.composable

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.derivedStateOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.Expandable
import com.android.systemui.Flags
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.common.ui.compose.toColor
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.TileDetailsEntryTightCornerRadius
import com.android.systemui.res.R
import com.android.systemui.volume.panel.component.mediaoutput.ui.viewmodel.ConnectedDeviceViewModel
import com.android.systemui.volume.panel.component.mediaoutput.ui.viewmodel.DeviceIconViewModel
import com.android.systemui.volume.panel.component.mediaoutput.ui.viewmodel.MediaOutputViewModel
import com.android.systemui.volume.panel.component.mediastream.ui.composable.MediaStreamStyle
import com.android.systemui.volume.panel.dagger.scope.VolumePanelScope
import com.android.systemui.volume.panel.ui.composable.ComposeVolumePanelUiComponent
import com.android.systemui.volume.panel.ui.composable.VolumePanelComposeScope
import com.google.common.annotations.VisibleForTesting
import java.util.Objects
import javax.inject.Inject
import kotlinx.coroutines.delay
import platform.test.motion.compose.values.MotionTestValueKey
import platform.test.motion.compose.values.motionTestValues

@VolumePanelScope
class MediaOutputComponent @Inject constructor(private val viewModel: MediaOutputViewModel) :
    ComposeVolumePanelUiComponent {

    @Composable
    override fun VolumePanelComposeScope.Content(modifier: Modifier) {
        val context = LocalContext.current
        val connectedDeviceViewModel: ConnectedDeviceViewModel? by
            viewModel.connectedDeviceViewModel.collectAsStateWithLifecycle()
        val deviceIconViewModel: DeviceIconViewModel? by
            viewModel.deviceIconViewModel.collectAsStateWithLifecycle()

        // The live region is intentionally disabled during the initial grace period to avoid
        // unnecessarily verbose screen reader announcements upon panel opening.
        // After the grace period, the live region is permanently enabled starting from
        // the moment a genuine device change occurs, which naturally triggers screen
        // readers to announce the newly connected device.
        var isA11yInitialMutePeriodOver by remember { mutableStateOf(false) }
        val shouldEnableLiveRegion = remember(connectedDeviceViewModel) { isA11yInitialMutePeriodOver }

        LaunchedEffect(Unit) {
            delay(A11Y_INITIAL_STATE_MUTE_DURATION_MS)
            isA11yInitialMutePeriodOver = true
        }

        val clickLabel = stringResource(R.string.volume_panel_enter_media_output_settings)
        val enabled: Boolean by viewModel.enabled.collectAsStateWithLifecycle()
        val style = MediaStreamStyle.style(isExpandedAudioTileDetailsView)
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
                onClick =
                    if (enabled) {
                        {
                            if (Flags.mediaOutputDialogUseDisplayContext()) {
                                viewModel.onBarClick(context = context, expandable = it)
                            } else {
                                viewModel.onBarClick(context = null, expandable = it)
                            }
                        }
                    } else {
                        null
                    },
            ) { _ ->
                Row(
                    modifier = Modifier.wrapContentHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    connectedDeviceViewModel?.let {
                        ConnectedDeviceText(
                            it,
                            Modifier.weight(1f).padding(start = style.paddingStart),
                            style,
                        )
                    }

                    deviceIconViewModel?.let { ConnectedDeviceIcon(it) }
                }
            }
        }
    }

    @Composable
    private fun ConnectedDeviceText(
        connectedDeviceViewModel: ConnectedDeviceViewModel,
        modifier: Modifier = Modifier,
        style: MediaStreamStyle,
    ) {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                modifier = Modifier.basicMarquee(),
                text = connectedDeviceViewModel.label.toString(),
                style = style.labelTextStyle,
                color = connectedDeviceViewModel.labelColor.toColor(),
                maxLines = 1,
            )
            connectedDeviceViewModel.deviceName?.let {
                Text(
                    modifier = Modifier.basicMarquee(),
                    text = it.toString(),
                    style = style.deviceNameTextStyle,
                    color = connectedDeviceViewModel.deviceNameColor.toColor(),
                    maxLines = 1,
                )
            }
        }
    }

    @Composable
    private fun ConnectedDeviceIcon(
        deviceIconViewModel: DeviceIconViewModel,
        modifier: Modifier = Modifier,
    ) {
        val transition = updateTransition(deviceIconViewModel, label = "MediaOutputIconTransition")
        val isTransitionIdle by
            remember(transition) {
                derivedStateOf {
                    transition.currentState == transition.targetState && !transition.isRunning
                }
            }
        Box(
            modifier =
                modifier.size(56.dp).motionTestValues {
                    isTransitionIdle exportAs
                        MediaOutputComponentMotionTestKeys.isIconTransitionIdle
                },
            contentAlignment = Alignment.Center,
        ) {
            transition.AnimatedContent(
                contentKey = { it.backgroundColor },
                transitionSpec = {
                    if (targetState is DeviceIconViewModel.IsPlaying) {
                        scaleIn(
                            initialScale = 0.9f,
                            animationSpec = isPlayingInIconBackgroundSpec(),
                        ) + fadeIn(animationSpec = isPlayingInIconBackgroundSpec()) togetherWith
                            fadeOut(animationSpec = snap())
                    } else {
                        fadeIn(animationSpec = snap(delayMillis = 900)) togetherWith
                            scaleOut(targetScale = 0.9f, animationSpec = isPlayingOutSpec()) +
                                fadeOut(animationSpec = isPlayingOutSpec())
                    }
                },
            ) { targetViewModel ->
                Spacer(
                    modifier =
                        Modifier.fillMaxSize()
                            .background(
                                color = targetViewModel.backgroundColor.toColor(),
                                shape = RoundedCornerShape(16.dp),
                            )
                            .sysuiResTag(
                                if (targetViewModel is DeviceIconViewModel.IsPlaying) {
                                    MediaOutputComponentMotionTestKeys.PLAYING_ICON_BACKGROUND_TAG
                                } else {
                                    MediaOutputComponentMotionTestKeys.IDLE_ICON_BACKGROUND_TAG
                                }
                            )
                )
            }
            transition.AnimatedContent(
                contentKey = { Objects.hash(it.icon, it.iconColor) },
                transitionSpec = {
                    if (targetState is DeviceIconViewModel.IsPlaying) {
                        fadeIn(animationSpec = snap(delayMillis = 700)) togetherWith
                            slideOutVertically(
                                targetOffsetY = { it },
                                animationSpec = isPlayingInIconSpec(),
                            ) + fadeOut(animationSpec = isNotPlayingOutIconSpec())
                    } else {
                        slideInVertically(
                            initialOffsetY = { it },
                            animationSpec = isNotPlayingInIconSpec(),
                        ) + fadeIn(animationSpec = isNotPlayingInIconSpec()) togetherWith
                            fadeOut(animationSpec = isPlayingOutSpec())
                    }
                },
            ) { targetViewModel ->
                Icon(
                    icon = targetViewModel.icon,
                    tint = targetViewModel.iconColor.toColor(),
                    modifier =
                        Modifier.size(24.dp)
                            .sysuiResTag(
                                if (targetViewModel is DeviceIconViewModel.IsPlaying) {
                                    MediaOutputComponentMotionTestKeys.PLAYING_ICON_TAG
                                } else {
                                    MediaOutputComponentMotionTestKeys.IDLE_ICON_TAG
                                }
                            ),
                )
            }
        }
    }
}

private fun <T> isPlayingOutSpec() = tween<T>(durationMillis = 400, delayMillis = 500)

private fun <T> isPlayingInIconSpec() = tween<T>(durationMillis = 400, delayMillis = 300)

private fun <T> isPlayingInIconBackgroundSpec() = tween<T>(durationMillis = 400, delayMillis = 700)

private fun <T> isNotPlayingOutIconSpec() = tween<T>(durationMillis = 400, delayMillis = 300)

private fun <T> isNotPlayingInIconSpec() = tween<T>(durationMillis = 400, delayMillis = 900)

@VisibleForTesting
object MediaOutputComponentMotionTestKeys {

    const val PLAYING_ICON_TAG = "PlayingIcon"
    const val PLAYING_ICON_BACKGROUND_TAG = "PlayingIconBackground"
    const val IDLE_ICON_TAG = "IdleIcon"
    const val IDLE_ICON_BACKGROUND_TAG = "IdleIconBackground"

    val isIconTransitionIdle: MotionTestValueKey<Boolean> =
        MotionTestValueKey("is_icon_transition_idle")
}

private const val A11Y_INITIAL_STATE_MUTE_DURATION_MS = 300L


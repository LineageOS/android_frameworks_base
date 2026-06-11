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

package com.android.systemui.screencapture.sharescreen.largescreen.ui.compose

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ui.compose.LoadingIcon
import com.android.systemui.screencapture.common.ui.compose.loadIcon
import com.android.systemui.screencapture.common.ui.viewmodel.AppContentsViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.DisplaysViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.RecentTasksViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.TargetsViewModel
import com.android.systemui.screencapture.sharescreen.ui.viewmodel.ScreenCaptureShareScreenViewModel

// UI container for the preview. Matches LargeScreenCaptureShareScreenContent.kt fetch resolution.
private val PREVIEW_WIDTH = 230.dp
private val PREVIEW_MIN_HEIGHT = 140.dp
private val PREVIEW_MAX_HEIGHT = 224.dp
// The list width is 214dp base. It expands to 280dp when icons are present.
private val BASE_LIST_WIDTH = 214.dp
// 36dp accounts for the 24dp icon + 12dp gap.
private val ICON_COLUMN_WIDTH = 36.dp
// Add 30dp of extra horizontal room for the text when in App/AppContent mode.
private val EXTRA_TEXT_SPACE = 30.dp
// ICON_RESERVED_SPACE = 66dp (36 + 30)
private val ICON_RESERVED_SPACE = ICON_COLUMN_WIDTH + EXTRA_TEXT_SPACE

@Composable
fun ShareContentSelector(shareScreenViewModel: ScreenCaptureShareScreenViewModel) {
    val targetsViewModel = shareScreenViewModel.currentTargetsModel
    val hasIcons = targetsViewModel !is DisplaysViewModel

    val listWidth = if (hasIcons) BASE_LIST_WIDTH + ICON_RESERVED_SPACE else BASE_LIST_WIDTH
    // Total = (Padding 14 * 2) + List + Gap 16 + Preview
    val dialogWidth = 28.dp + listWidth + 16.dp + PREVIEW_WIDTH

    Surface(color = MaterialTheme.colorScheme.surfaceBright, shape = RoundedCornerShape(20.dp)) {
        Column(
            modifier =
                Modifier.width(dialogWidth).padding(14.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val selectedItem by targetsViewModel.selectedTarget
            val requesterHint = shareScreenViewModel.requesterHint
            Text(
                text =
                    when (targetsViewModel) {
                        is AppContentsViewModel ->
                            requesterHint?.let {
                                stringResource(
                                    R.string.screen_share_tab_sharing_title_with_hint,
                                    it,
                                )
                            } ?: stringResource(R.string.screen_share_tab_sharing_title)
                        is RecentTasksViewModel ->
                            requesterHint?.let {
                                stringResource(
                                    R.string.screen_share_app_window_sharing_title_with_hint,
                                    it,
                                )
                            } ?: stringResource(R.string.screen_share_app_window_sharing_title)
                        is DisplaysViewModel ->
                            requesterHint?.let {
                                stringResource(
                                    R.string.screen_share_entire_screen_sharing_title_with_hint,
                                    it,
                                )
                            } ?: stringResource(R.string.screen_share_entire_screen_sharing_title)
                        else -> throw IllegalArgumentException("Unknown TargetsViewModel type")
                    },
                modifier =
                    Modifier.padding(horizontal = 4.dp).fillMaxWidth().semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                // The sharing content item list.
                ShareContentList(viewModel = targetsViewModel, modifier = Modifier.width(listWidth))
                val preview = selectedItem?.thumbnail?.getOrNull()?.asImageBitmap()
                val heightModifier =
                    if (preview != null) {
                        val ratio = preview.width.toFloat() / preview.height.toFloat()
                        val targetHeight = PREVIEW_WIDTH / ratio
                        Modifier.height(
                            targetHeight.coerceIn(PREVIEW_MIN_HEIGHT, PREVIEW_MAX_HEIGHT)
                        )
                    } else {
                        Modifier.heightIn(min = PREVIEW_MIN_HEIGHT, max = PREVIEW_MAX_HEIGHT)
                    }
                ItemPreview(
                    preview = preview,
                    modifier = heightModifier.width(PREVIEW_WIDTH),
                    itemSelected = selectedItem != null,
                    text =
                        stringResource(
                            when (targetsViewModel) {
                                is AppContentsViewModel ->
                                    R.string.screen_share_no_select_tab_thumbnail
                                is RecentTasksViewModel ->
                                    R.string.screen_share_no_select_app_thumbnail
                                is DisplaysViewModel ->
                                    R.string.screen_share_no_select_display_thumbnail
                                else ->
                                    throw IllegalArgumentException("Unknown TargetsViewModel type")
                            }
                        ),
                )
            }
            DisclaimerText(targetsViewModel, shareScreenViewModel.requestingAppName)
            if (targetsViewModel is AppContentsViewModel && shareScreenViewModel.isAudioRequested) {
                AudioSwitch(targetsViewModel)
            }
        }
    }
}

@Composable
private fun ItemPreview(
    preview: ImageBitmap?,
    modifier: Modifier = Modifier,
    itemSelected: Boolean,
    text: String,
) {
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (itemSelected) {
            if (preview != null) {
                Image(
                    bitmap = preview,
                    contentDescription = null,
                    modifier = Modifier.width(PREVIEW_WIDTH),
                    contentScale = ContentScale.Fit,
                )
            }
        } else {
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                style = MaterialTheme.typography.labelMedium.copy(textAlign = TextAlign.Center),
                modifier = Modifier.padding(horizontal = 52.dp),
            )
        }
    }
}

@Composable
private fun DisclaimerText(targetsViewModel: TargetsViewModel, requestingAppName: String) {
    Text(
        text =
            stringResource(
                when (targetsViewModel) {
                    is AppContentsViewModel -> R.string.screen_share_disclaimer_tab_sharing
                    is RecentTasksViewModel -> R.string.screen_share_disclaimer_app_sharing
                    is DisplaysViewModel -> R.string.screen_share_disclaimer_full_screen_sharing
                    else -> throw IllegalArgumentException("Unknown TargetsViewModel type")
                },
                requestingAppName,
            ),
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(horizontal = 4.dp).fillMaxWidth(),
    )
}

@Composable
private fun AudioSwitch(targetsViewModel: TargetsViewModel) {
    val checked by targetsViewModel.captureAudio

    val stateDescriptionText =
        stringResource(if (checked) R.string.switch_bar_on else R.string.switch_bar_off)

    val interactionSource = remember { MutableInteractionSource() }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier =
            Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .indication(
                    interactionSource = interactionSource,
                    indication =
                        ripple(
                            focusRingShape = RoundedCornerShape(8.dp),
                            enableFocusIndication = true,
                        ),
                )
                .clickable(interactionSource = interactionSource, indication = null) {
                    targetsViewModel.setCaptureAudio(!checked)
                }
                .padding(horizontal = 8.dp)
                .semantics(mergeDescendants = true) {
                    role = Role.Switch
                    toggleableState = ToggleableState(checked)
                    stateDescription = stateDescriptionText
                },
    ) {
        LoadingIcon(
            icon =
                loadIcon(
                        viewModel = targetsViewModel,
                        resId = R.drawable.ic_speaker_on,
                        contentDescription = null,
                    )
                    .value,
            modifier = Modifier.size(24.dp).padding(2.dp),
        )
        Text(
            text = stringResource(R.string.screen_share_audio_sharing_text),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.height(20.dp).width(52.dp).clearAndSetSemantics {},
            thumbContent =
                if (checked) {
                    {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                } else {
                    null
                },
        )
    }
}

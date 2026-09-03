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

package com.android.systemui.agenticon.ui.composable

import android.graphics.Rect
import android.text.TextUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toAndroidRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.compose.modifiers.fadedEndEdge
import com.android.compose.modifiers.thenIf
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.WhisperDismissReason
import com.android.systemui.agenticon.ui.R
import com.android.systemui.agenticon.ui.model.TestTags.ShortWhisperContent
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModel
import com.android.systemui.common.ui.compose.gestures.detectLongPressGesture

/**
 * Renders the agent's short whisper UI on the start-side of the status bar. Contains text and/or
 * icons, and optional background.
 */
@Composable
fun ContentScope.ShortWhisperScene(
    agentIconViewModel: AgentIconViewModel,
    modifier: Modifier = Modifier,
) {
    val viewModel = agentIconViewModel.shortWhisperSceneViewModel

    val defaultContentDescription = stringResource(R.string.whisper_default_content_description)
    val text = viewModel.mainContent?.text
    val isEmptyText = TextUtils.isEmpty(text)

    var modifiableBounds by remember { mutableStateOf<Rect?>(null) }
    val bounds by rememberUpdatedState(modifiableBounds)

    val shape = MaterialTheme.shapes.extraLarge
    val (backgroundPainter, textColor, backgroundProtectionColor, border) =
        rememberWhisperBackground(viewModel = viewModel)

    Box(
        modifier =
            modifier
                .element(AgentIconStl.Elements.ShortWhisper)
                .onLayoutRectChanged { modifiableBounds = it.boundsInScreen.toAndroidRect() }
                .limitWidthToContainer(agentIconViewModel.startSideContainerBounds)
                // TODO: b/514310130: Use `alignWithCutout` modifier so the whisper is
                // center-aligned with the cutout.
                .fillMaxHeight()
    ) {
        Box(
            modifier =
                Modifier.height(AgentIconDimensions.WhisperHeight)
                    .align(Alignment.Center)
                    .clip(shape = shape)
                    .thenIf(border != null) { Modifier.border(border!!, shape = shape) }
                    .testTag(ShortWhisperContent)
                    .semantics {
                        if (!TextUtils.isEmpty(viewModel.contentDescription)) {
                            contentDescription = viewModel.contentDescription?.toString() ?: ""
                        } else if (isEmptyText) {
                            contentDescription = defaultContentDescription
                        }
                        this[SemanticsActions.Dismiss] =
                            AccessibilityAction(label = null) {
                                viewModel.dismiss(reason = WhisperDismissReason.ACCESSIBILITY)
                                true
                            }
                    }
                    .thenIf(viewModel.hasClickAction) {
                        Modifier.combinedClickable(
                            role = Role.Button,
                            onClick = { viewModel.launchAgentClickAction(bounds) },
                            onLongClick =
                                if (viewModel.hasAttributionCallback) {
                                    { viewModel.invokeAttributionCallback() }
                                } else null,
                        )
                    }
                    .thenIf(!viewModel.hasClickAction && viewModel.hasAttributionCallback) {
                        Modifier.pointerInput(Unit) {
                                detectLongPressGesture { viewModel.invokeAttributionCallback() }
                            }
                            .semantics {
                                onLongClick {
                                    viewModel.invokeAttributionCallback()
                                    true
                                }
                            }
                    }
        ) {
            Image(
                painter = backgroundPainter,
                contentDescription = null,
                modifier = Modifier.matchParentSize().background(backgroundProtectionColor),
                contentScale = ContentScale.Crop,
                alignment = Alignment.CenterStart,
            )

            // TODO(b/514310130): Don't transition to scene when whisper doesn't have content
            if (viewModel.mainContent?.hasData() == true) {
                BoxWithConstraints(
                    modifier = Modifier.padding(horizontal = 12.dp).align(Alignment.Center)
                ) {
                    val leadingIcons = viewModel.mainContent?.leadingIcons.orEmpty()
                    val trailingIcons = viewModel.mainContent?.trailingIcons.orEmpty()
                    val hasText = text != null && !isEmptyText

                    val maxTrailingIcons =
                        calculateMaxTrailingIcons(
                            availableWidth = maxWidth,
                            leadingIconCount = leadingIcons.size,
                            hasText = hasText,
                        )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement =
                            Arrangement.spacedBy(AgentIconDimensions.WhisperSectionSpacing),
                    ) {
                        WhisperIcons(leadingIcons, viewModel, monochromeIconColor = textColor)

                        if (hasText) {
                            val config = LocalConfiguration.current
                            val isBoldTextEnabled by
                                remember(config) {
                                    derivedStateOf { config.fontWeightAdjustment > 0 }
                                }
                            val textStyle =
                                MaterialTheme.typography.labelMedium.let {
                                    if (isBoldTextEnabled)
                                        it.copy(fontWeight = FontWeight.ExtraBold)
                                    else it
                                }
                            var isTextOverflowing by remember { mutableStateOf(false) }
                            Text(
                                text = text,
                                color = textColor,
                                style = textStyle,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                                onTextLayout = { isTextOverflowing = it.hasVisualOverflow },
                                modifier =
                                    Modifier.weight(1f, fill = false)
                                        .fadedEndEdge(showFade = { isTextOverflowing }),
                            )
                        }

                        WhisperIcons(
                            trailingIcons.take(maxTrailingIcons),
                            viewModel,
                            monochromeIconColor = textColor,
                        )
                    }
                }
            }
        }
    }
}

internal val IconTotalWidth =
    AgentIconDimensions.IconInWhisperSize + AgentIconDimensions.IconSpacing

/**
 * Calculates the maximum number of trailing icons that can fit within [availableWidth] without
 * causing the whisper to exceed its bounds.
 *
 * Accounts for the space occupied by icons and the space between them, section spacing gaps between
 * the leading icons, text, and trailing icons, and the fixed icon dimensions
 * ([AgentIconDimensions.IconInWhisperSize] + [AgentIconDimensions.IconSpacing]).
 */
fun calculateMaxTrailingIcons(availableWidth: Dp, leadingIconCount: Int, hasText: Boolean): Int {
    val leadingIconSectionWidth =
        if (leadingIconCount > 0) {
            // there is always one fewer icon spaces than icons, so we must subtract one spacing
            (IconTotalWidth * leadingIconCount) - AgentIconDimensions.IconSpacing +
                AgentIconDimensions.WhisperSectionSpacing
        } else {
            0.dp
        }
    val spaceBeforeTrailing =
        leadingIconSectionWidth + (if (hasText) AgentIconDimensions.WhisperSectionSpacing else 0.dp)
    // there is always one fewer icon spaces than icons, so we must add one spacing before dividing
    return ((availableWidth - spaceBeforeTrailing + AgentIconDimensions.IconSpacing) /
            IconTotalWidth)
        .toInt()
        .coerceAtLeast(0)
}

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

package com.android.systemui.statusbar.quickactions.ui.compose

import android.graphics.Rect
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.ui.compose.load
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.shade.ui.composable.ChipHighlightModel
import com.android.systemui.shade.ui.composable.ShadeHighlightChip
import com.android.systemui.statusbar.chips.ui.viewmodel.rememberChronometerState
import com.android.systemui.statusbar.pipeline.shared.ui.composable.DesktopStatusBar
import com.android.systemui.statusbar.pipeline.shared.ui.composable.WithAdaptiveTint
import com.android.systemui.statusbar.quickactions.shared.model.ChipContent
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.shared.ui.compose.StatusBarIcon

/** A clickable chip that can launch some action. */
@Composable
fun QuickActionLaunchChip(
    isSelected: Boolean,
    chipContent: ChipContent,
    chipId: QuickActionChipId,
    contentDescription: ContentDescription?,
    onClick: () -> Unit,
    isDarkProvider: (Rect) -> Boolean,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val chipHighlightModel =
        if (isSelected) {
            ChipHighlightModel.Strong
        } else {
            ChipHighlightModel.Transparent
        }

    WithAdaptiveTint(highlightModel = chipHighlightModel, isDarkProvider = isDarkProvider) { tint ->
        val (hoverColor, rippleColor) =
            when (chipHighlightModel) {
                is ChipHighlightModel.Transparent -> {
                    tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_HOVER) to
                        tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_RIPPLE)
                }
                else -> {
                    chipHighlightModel.hoverBackgroundColor to chipHighlightModel.rippleColor
                }
            }

        val chipHeight = DesktopStatusBar.Dimensions.chipHeight()
        ShadeHighlightChip(
            modifier = modifier.height(chipHeight).widthIn(min = chipHeight),
            enableFocusIndication = true,
            interactionSource = interactionSource,
            onClick = onClick,
            clickTargetModifier =
                Modifier.fillMaxHeight()
                    .contentDescription(contentDescription, mergeDescendants = true)
                    .sysuiResTag(chipId.value)
                    .focusable(interactionSource = interactionSource),
            backgroundColor = chipHighlightModel.backgroundColor,
            hoverBackgroundColor = hoverColor,
            rippleColor = rippleColor,
            horizontalArrangement =
                Arrangement.spacedBy(
                    DesktopStatusBar.Dimensions.ChipInternalSpacing,
                    Alignment.CenterHorizontally,
                ),
            contentPadding = PaddingValues(0.dp),
        ) {
            when (chipContent) {
                is ChipContent.IconOnly ->
                    StatusBarIcon(
                        icon = chipContent.icon,
                        tint = tint,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                is ChipContent.Text ->
                    Text(text = chipContent.text, color = tint, style = chipTextStyle)
                is ChipContent.Timer -> {
                    val timerState =
                        rememberChronometerState(
                            chronometer = chipContent.chronometer,
                            timeSource = chipContent.timeSource,
                        )
                    timerState.currentTimeText?.let {
                        Text(text = it, color = tint, style = chipTextStyle)
                    }
                }
            }
        }
    }
}

private val chipTextStyle
    @Composable
    get() =
        LocalTextStyle.current.copy(
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle =
                LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both,
                ),
        )

@Composable
private fun Modifier.contentDescription(
    description: ContentDescription?,
    mergeDescendants: Boolean = false,
): Modifier {
    val resolvedDescription = description?.load() ?: return this
    return this.semantics(mergeDescendants = mergeDescendants) {
        contentDescription = resolvedDescription
    }
}

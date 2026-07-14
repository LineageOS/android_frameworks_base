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

package com.android.systemui.statusbar.quickactions.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalRippleThemeConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleDefaults.InsetFocusRingRippleThemeConfiguration
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.thenIf
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.common.ui.compose.load
import com.android.systemui.res.R
import com.android.systemui.statusbar.chips.ui.viewmodel.rememberChronometerState
import com.android.systemui.statusbar.quickactions.shared.model.ChipIcon
import com.android.systemui.statusbar.quickactions.shared.model.PopupChipContent
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipStyle

/**
 * A clickable chip that can show an anchored popup containing relevant system controls. The chip
 * can show an icon that can have its own separate action distinct from its parent chip. Moreover,
 * the chip can show text containing contextual information.
 */
@Composable
fun QuickActionPopupChip(
    isSelected: Boolean,
    chipContent: PopupChipContent?,
    icons: List<ChipIcon>,
    colors: ChipColors,
    contentDescription: ContentDescription?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hoverIcons: List<ChipIcon>? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    cornerRadius: Dp = dimensionResource(id = R.dimen.ongoing_activity_chip_corner_radius),
    horizontalPadding: PaddingValues? = null,
    style: QuickActionChipStyle = QuickActionChipStyle.Default,
) {
    val resolvedHorizontalPadding =
        horizontalPadding
            ?: PaddingValues(
                start = 4.dp,
                end =
                    if (
                        (chipContent is PopupChipContent.Text ||
                            chipContent is PopupChipContent.Timer) && icons.isNotEmpty()
                    )
                        8.dp
                    else 4.dp,
            )
    val hoveredState by interactionSource.collectIsHoveredAsState()
    val useUpdatedMediaChip = style == QuickActionChipStyle.DynamicHover
    val displayIcons = if (hoveredState && hoverIcons != null) hoverIcons else icons

    val chipIcons: List<ChipIcon>
    val resolvedIconSize: Dp
    val textStyle: TextStyle
    val textIsHovered: Boolean
    val widthModifier: Modifier

    if (useUpdatedMediaChip) {
        chipIcons = displayIcons
        resolvedIconSize = dimensionResource(id = R.dimen.media_chip_icon_size)
        textStyle = MaterialTheme.typography.titleSmallEmphasized
        textIsHovered = hoveredState
        widthModifier =
            Modifier.widthIn(
                min = dimensionResource(id = R.dimen.media_chip_min_width),
                max = dimensionResource(id = R.dimen.media_chip_max_width),
            )
    } else {
        chipIcons = icons
        resolvedIconSize = dimensionResource(id = R.dimen.ongoing_activity_chip_icon_size_compose)
        textStyle = MaterialTheme.typography.labelLarge
        textIsHovered = false
        widthModifier = Modifier
    }
    val chipShape = RoundedCornerShape(cornerRadius)
    val indication =
        if (hoveredState) {
            null
        } else {
            ripple(focusRingShape = chipShape)
        }
    val chipBackgroundColor =
        colors.chipBackground(isSelected = isSelected, colorScheme = MaterialTheme.colorScheme)

    // TODO(b/507561771): The M3 focus ring config will be removed after the flag is
    // enabled
    CompositionLocalProvider(
        LocalRippleThemeConfiguration provides InsetFocusRingRippleThemeConfiguration
    ) {
        // Use a Box with `fillMaxHeight` to create a larger click surface for the chip. The visible
        // height of the chip is determined by the height of the background of the Row below. The
        // `indication` for Clicks is applied in the Row below as well.
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                modifier
                    .minimumInteractiveComponentSize()
                    .contentDescription(contentDescription)
                    .clickable(
                        onClick = onClick,
                        indication = null,
                        interactionSource = interactionSource,
                    )
                    .semantics { isTraversalGroup = true },
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.height(dimensionResource(R.dimen.ongoing_appops_chip_height))
                        .then(widthModifier)
                        .clip(chipShape)
                        .background(chipBackgroundColor)
                        .border(
                            width =
                                dimensionResource(id = R.dimen.ongoing_activity_chip_outline_width),
                            color =
                                colors.chipOutline(
                                    isSelected = isSelected,
                                    colorScheme = MaterialTheme.colorScheme,
                                ),
                            shape = chipShape,
                        )
                        .indication(interactionSource, indication)
                        .padding(resolvedHorizontalPadding),
            ) {
                ChipIcons(
                    chipIcons = chipIcons,
                    colors = colors,
                    isSelected = isSelected,
                    iconSize = resolvedIconSize,
                )

                when (chipContent) {
                    is PopupChipContent.Text -> {
                        ChipText(
                            text = chipContent.text,
                            colors = colors,
                            isSelected = isSelected,
                            modifier =
                                if (useUpdatedMediaChip) Modifier.weight(1f, fill = false)
                                else Modifier,
                            textStyle =
                                if (chipContent.useTabularDigits) {
                                    textStyle.copy(fontFeatureSettings = "tnum")
                                } else {
                                    textStyle
                                },
                            isHovered = textIsHovered,
                            useUpdatedMediaChip = useUpdatedMediaChip,
                        )
                    }
                    is PopupChipContent.Timer -> {
                        val timerState =
                            rememberChronometerState(
                                chronometer = chipContent.chronometer,
                                timeSource = chipContent.timeSource,
                            )
                        timerState.currentTimeText?.let {
                            ChipText(
                                text = it,
                                colors = colors,
                                isSelected = isSelected,
                                textStyle =
                                    MaterialTheme.typography.labelLarge.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                            )
                        }
                    }
                    is PopupChipContent.IconOnly -> {
                        Icon(
                            icon = chipContent.icon,
                            modifier =
                                Modifier.size(13.3.dp).clip(CircleShape).clickable { onClick() },
                            tint =
                                colors.chipContent(
                                    isSelected = isSelected,
                                    colorScheme = MaterialTheme.colorScheme,
                                ),
                        )
                    }
                    null -> {}
                }
            }
        }
    }
}

@Composable
private fun ChipText(
    text: String,
    colors: ChipColors,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.labelLarge,
    isHovered: Boolean = false,
    useUpdatedMediaChip: Boolean = false,
) {
    val textMeasurer = rememberTextMeasurer()
    var textOverflow by remember { mutableStateOf(false) }
    val maxTextWidth = dimensionResource(id = R.dimen.ongoing_activity_chip_max_text_width)
    val fadeStart = useUpdatedMediaChip && isHovered && textOverflow
    val fadeType = if (fadeStart) FadeType.StartEnd else FadeType.End

    Text(
        text = text,
        style = textStyle,
        softWrap = false,
        textAlign = if (useUpdatedMediaChip && !textOverflow) TextAlign.Center else null,
        color =
            colors.chipContent(isSelected = isSelected, colorScheme = MaterialTheme.colorScheme),
        modifier =
            modifier
                .thenIf(!useUpdatedMediaChip) { Modifier.widthIn(max = maxTextWidth) }
                .layout { measurables, constraints ->
                    val placeable = measurables.measure(constraints)
                    val intrinsicWidth =
                        textMeasurer.measure(text, textStyle, softWrap = false).size.width
                    textOverflow = intrinsicWidth > constraints.maxWidth
                    val layoutWidth = placeable.width.coerceAtMost(constraints.maxWidth)

                    layout(layoutWidth, placeable.height) {
                        if (textOverflow) {
                            placeable.placeWithLayer(0, 0) {
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                        } else {
                            placeable.place(0, 0)
                        }
                    }
                }
                .overflowFade(
                    hasOverflow = { textOverflow },
                    fadeLength =
                        if (useUpdatedMediaChip) {
                            dimensionResource(id = R.dimen.media_chip_text_fading_edge_length)
                        } else {
                            dimensionResource(
                                id = R.dimen.ongoing_activity_chip_text_fading_edge_length
                            )
                        },
                    fadeType = fadeType,
                )
                .thenIf(useUpdatedMediaChip && isHovered) {
                    Modifier.basicMarquee(
                        iterations = Int.MAX_VALUE,
                        initialDelayMillis = 0,
                        repeatDelayMillis = 0,
                    )
                }
                .thenIf(useUpdatedMediaChip && !isHovered) {
                    Modifier.wrapContentWidth(align = Alignment.Start, unbounded = true)
                },
    )
}

@Composable
private fun ChipIcons(
    chipIcons: List<ChipIcon>,
    colors: ChipColors,
    isSelected: Boolean,
    iconSize: Dp = dimensionResource(id = R.dimen.ongoing_activity_chip_icon_size_compose),
) {
    val iconBackgroundColor =
        colors.iconBackground(isSelected = isSelected, colorScheme = MaterialTheme.colorScheme)
    for (chipIcon in chipIcons) {
        val iconInteractionSource = remember(chipIcon) { MutableInteractionSource() }
        Icon(
            icon = chipIcon.icon,
            modifier =
                Modifier.size(iconSize)
                    .thenIf(chipIcon.onClick != null) {
                        Modifier.clip(CircleShape)
                            .clickable(
                                onClick = chipIcon.onClick!!,
                                role = Role.Button,
                                interactionSource = iconInteractionSource,
                                indication = ripple(focusRingShape = CircleShape),
                            )
                    }
                    .thenIf(chipIcon.isHighlighted && iconBackgroundColor != Color.Unspecified) {
                        Modifier.background(color = iconBackgroundColor, shape = CircleShape)
                            .padding(2.dp)
                    },
            tint =
                if (chipIcon.icon is IconModel.Loaded && chipIcon.onClick == null) {
                    Color.Unspecified
                } else {
                    colors.icon(
                        isSelected = isSelected,
                        isHighlighted = chipIcon.isHighlighted,
                        colorScheme = MaterialTheme.colorScheme,
                    )
                },
        )
    }
}

private enum class FadeType {
    Start,
    End,
    StartEnd,
}

private fun Modifier.overflowFade(
    hasOverflow: () -> Boolean,
    fadeLength: Dp,
    fadeType: FadeType = FadeType.End,
): Modifier {
    return drawWithCache {
        val width = size.width
        val fadeLengthPx = fadeLength.toPx()

        val isRtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl

        val leftFade =
            Brush.horizontalGradient(
                colors = listOf(Color.Transparent, Color.Black),
                startX = 0f,
                endX = fadeLengthPx,
            )

        val rightFade =
            Brush.horizontalGradient(
                colors = listOf(Color.Black, Color.Transparent),
                startX = (width - fadeLengthPx).coerceAtLeast(0f),
                endX = width,
            )

        val startGradient = if (isRtl) rightFade else leftFade
        val endGradient = if (isRtl) leftFade else rightFade

        onDrawWithContent {
            drawContent()
            if (hasOverflow()) {
                if (fadeType == FadeType.Start || fadeType == FadeType.StartEnd) {
                    drawRect(brush = startGradient, blendMode = BlendMode.DstIn)
                }
                if (fadeType == FadeType.End || fadeType == FadeType.StartEnd) {
                    drawRect(brush = endGradient, blendMode = BlendMode.DstIn)
                }
            }
        }
    }
}

@Composable
private fun Modifier.contentDescription(description: ContentDescription?): Modifier {
    val resolvedDescription = description?.load() ?: return this
    return this.semantics { contentDescription = resolvedDescription }
}

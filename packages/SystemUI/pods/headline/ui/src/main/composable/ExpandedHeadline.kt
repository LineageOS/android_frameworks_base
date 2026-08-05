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

package com.android.systemui.headline.ui.composable

import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.android.systemui.compose.modifiers.sysUiResTagContainer
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.headline.ui.composable.HeadlineDefaults.DotIndicatorSize
import com.android.systemui.headline.ui.composable.HeadlineDefaults.Grey30
import com.android.systemui.headline.ui.composable.HeadlineDefaults.MaxHeadlineCompactChipWidth
import com.android.systemui.headline.ui.composable.HeadlineDefaults.OutlineWidth
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel

@Composable
fun ExpandedHeadline(viewModel: HeadlineViewModel, modifier: Modifier = Modifier) {
    val animatedState = rememberExpandedHeadlineState(viewModel)
    ExpandedHeadline(viewModel, animatedState, modifier)
}

@Composable
fun ExpandedHeadline(
    viewModel: HeadlineViewModel,
    state: ExpandedHeadlineState,
    modifier: Modifier = Modifier,
) {
    ContentColorProvider {
        CompositionLocalProvider(
            LocalTextStyle provides MaterialTheme.typography.titleSmallEmphasized
        ) {
            Row(
                modifier =
                    modifier.sysUiResTagContainer().headlineHeight().onPlaced {
                        viewModel.uiBounds = Rect(it.positionInRoot(), it.size.toSize())
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val limit = state.items.size.coerceAtMost(4)
                for (index in 0 until limit) {
                    val chip = state.items[index]

                    key(chip.item.key) {
                        val transition =
                            rememberTransition(
                                chip.transitionState,
                                label = "transition-${chip.item.key}",
                            )
                        val contentAlpha by transition.animateContentAlpha()
                        val maxWidth by transition.animateMaxWidth()
                        val padding by transition.animatePadding()
                        val clickLabel =
                            chip.item.clickBehavior.customOnClickLabel?.let { stringResource(it) }

                        Box(
                            modifier =
                                Modifier.sysuiResTag(chip.item.key.key.toString())
                                    .layout { measurable, constraints ->
                                        val maxWidthPx = maxWidth.roundToPx()
                                        val paddingPx = padding.roundToPx()

                                        // Restrict constraints based on animated maxWidth
                                        val resolvedMaxWidthPx =
                                            maxWidthPx.coerceIn(0, constraints.maxWidth)
                                        val resolvedMinWidthPx =
                                            constraints.minWidth.coerceIn(0, resolvedMaxWidthPx)

                                        // Calculate animated height based on the width for both
                                        // dimensions to grow at the same rate
                                        val headlineHeightPx = constraints.maxHeight
                                        val currentHeightPx =
                                            resolvedMaxWidthPx.coerceIn(0, headlineHeightPx)

                                        val childConstraints =
                                            constraints.copy(
                                                minWidth = resolvedMinWidthPx,
                                                maxWidth = resolvedMaxWidthPx,
                                                minHeight = currentHeightPx,
                                                maxHeight = currentHeightPx,
                                            )

                                        val placeable = measurable.measure(childConstraints)

                                        // Layout with animated padding included in width
                                        val totalWidth = placeable.width + (paddingPx * 2)
                                        layout(totalWidth, currentHeightPx) {
                                            placeable.placeRelative(
                                                paddingPx,
                                                (currentHeightPx - placeable.height) / 2,
                                            )
                                        }
                                    }
                                    .clip(CircleShape)
                                    .background(Color.Black)
                                    .border(OutlineWidth, Grey30, CircleShape)
                                    .combinedClickable(
                                        enabled =
                                            transition.currentState !=
                                                HeadlineCompactChipState.Gone,
                                        onClickLabel = clickLabel,
                                        onClick = {
                                            if (
                                                transition.currentState ==
                                                    HeadlineCompactChipState.Visible
                                            ) {
                                                viewModel.onItemClicked(
                                                    chip.item,
                                                    expandable = null,
                                                )
                                            } else if (
                                                transition.currentState ==
                                                    HeadlineCompactChipState.Dot
                                            ) {
                                                viewModel.onOverflowDotClicked()
                                            }
                                        },
                                        onLongClick = {
                                            if (
                                                transition.currentState ==
                                                    HeadlineCompactChipState.Visible
                                            ) {
                                                viewModel.onItemLongClicked(chip.item)
                                            } else if (
                                                transition.currentState ==
                                                    HeadlineCompactChipState.Dot
                                            ) {
                                                viewModel.onOverflowDotClicked()
                                            }
                                        },
                                    ),
                            contentAlignment = Alignment.Center,
                        ) {
                            // Use IntrinsicSize.Max to force the content to take its full natural
                            // width and avoid resizing during the transition when the outer
                            // container shrinks
                            Box(modifier = Modifier.width(IntrinsicSize.Max).alpha(contentAlpha)) {
                                HeadlineItemContents(
                                    contents =
                                        chip.item.startContents +
                                            listOf(HeadlineItemContent.Spacer) +
                                            chip.item.endContents,
                                    iconViewStore = viewModel::iconView,
                                    modifier =
                                        Modifier.align(Alignment.Center).padding(horizontal = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Transition<HeadlineCompactChipState>.animateContentAlpha(): State<Float> {
    return animateFloat(
        label = "alpha",
        transitionSpec = { MaterialTheme.motionScheme.defaultEffectsSpec() },
    ) { state ->
        if (state == HeadlineCompactChipState.Visible) 1f else 0f
    }
}

@Composable
private fun Transition<HeadlineCompactChipState>.animateMaxWidth(): State<Dp> {
    // Returns the max width the chip can use. Visible chips wrap the content and can use a smaller
    // width.
    return animateDp(
        label = "maxWidth",
        transitionSpec = { MaterialTheme.motionScheme.defaultSpatialSpec() },
    ) { state ->
        when (state) {
            HeadlineCompactChipState.Visible -> MaxHeadlineCompactChipWidth
            HeadlineCompactChipState.Dot -> DotIndicatorSize
            HeadlineCompactChipState.Gone -> 0.dp
        }
    }
}

@Composable
private fun Transition<HeadlineCompactChipState>.animatePadding(): State<Dp> {
    return animateDp(label = "padding", transitionSpec = { tween() }) { state ->
        when (state) {
            HeadlineCompactChipState.Visible -> 4.dp
            HeadlineCompactChipState.Dot -> 2.dp
            HeadlineCompactChipState.Gone -> 0.dp
        }
    }
}

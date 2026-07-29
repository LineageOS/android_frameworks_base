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

package com.android.systemui.communal.ui.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.thenIf
import com.android.systemui.res.R

internal object CommunalFloatingMenuDimens {
    val Height = 64.dp
    val CornerRadius = 360.dp
    val HorizontalPadding = 12.dp
    val VerticalPadding = 8.dp
    val Spacing = 12.dp

    val ButtonSpacing = ButtonDefaults.IconSpacing
    val ButtonSize = 40.dp

    val DirectionalButtonSpacing = 4.dp
    val DirectionalButtonCornerOutside = 24.dp
    val DirectionalButtonCornerInside = 8.dp

    val ActionButtonCornerRadius = 100.dp
    val ActionButtonHorizontalPadding = 12.dp
    val ActionButtonVerticalPadding = 0.dp
}

/** Floating menu for communal hub in edit mode. */
@Composable
fun CommunalFloatingMenu(
    modifier: Modifier = Modifier,
    onPrevClick: () -> Unit,
    onNextClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onRemoveClick: () -> Unit,
    showPrev: Boolean,
    showNext: Boolean,
    showSettings: Boolean,
    widgetName: String? = null,
) {
    // color values
    val colors = MaterialTheme.colorScheme
    val menuBackgroundColor = colors.primaryContainer
    val buttonBackgroundColor = colors.primary
    val iconAndTextColor = colors.onPrimary

    // direction values
    val layoutDirection = LocalLayoutDirection.current
    val animationTowardsEndOfMenuMultiplier = if (layoutDirection == LayoutDirection.Ltr) 1 else -1
    val animationTowardsStartOfMenuMultiplier =
        if (layoutDirection == LayoutDirection.Ltr) -1 else 1

    // corner animations
    val cornerAnimationDurationMillis = 300
    val prevButtonEndCorner by
        animateDpAsState(
            targetValue =
                if (showNext) CommunalFloatingMenuDimens.DirectionalButtonCornerInside
                else CommunalFloatingMenuDimens.DirectionalButtonCornerOutside,
            animationSpec = tween(durationMillis = cornerAnimationDurationMillis),
            label = "prevButtonEndCorner",
        )
    val nextButtonStartCorner by
        animateDpAsState(
            targetValue =
                if (showPrev) CommunalFloatingMenuDimens.DirectionalButtonCornerInside
                else CommunalFloatingMenuDimens.DirectionalButtonCornerOutside,
            animationSpec = tween(durationMillis = cornerAnimationDurationMillis),
            label = "nextButtonStartCorner",
        )

    Row(
        modifier =
            modifier
                .wrapContentWidth()
                .heightIn(min = CommunalFloatingMenuDimens.Height)
                .background(
                    color = menuBackgroundColor,
                    shape = RoundedCornerShape(CommunalFloatingMenuDimens.CornerRadius),
                )
                .pointerInput(Unit) { detectTapGestures() }
                .padding(
                    horizontal = CommunalFloatingMenuDimens.HorizontalPadding,
                    vertical = CommunalFloatingMenuDimens.VerticalPadding,
                ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Directional Buttons (Left/Right)
        AnimatedVisibility(
            visible = showPrev,
            enter =
                fadeIn() +
                    expandHorizontally() +
                    slideInHorizontally(
                        initialOffsetX = { it * animationTowardsEndOfMenuMultiplier }
                    ),
            exit =
                fadeOut() +
                    shrinkHorizontally() +
                    slideOutHorizontally(
                        targetOffsetX = { it * animationTowardsEndOfMenuMultiplier }
                    ),
        ) {
            val prevButtonShape =
                RoundedCornerShape(
                    topStart = CommunalFloatingMenuDimens.DirectionalButtonCornerOutside,
                    topEnd = prevButtonEndCorner,
                    bottomStart = CommunalFloatingMenuDimens.DirectionalButtonCornerOutside,
                    bottomEnd = prevButtonEndCorner,
                )
            FilledIconButton(
                onClick = onPrevClick,
                modifier =
                    Modifier.size(CommunalFloatingMenuDimens.ButtonSize).thenIf(
                        !widgetName.isNullOrEmpty()
                    ) {
                        Modifier.semantics { contentDescription = widgetName!! }
                    },
                shape = prevButtonShape,
                colors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = buttonBackgroundColor,
                        contentColor = iconAndTextColor,
                    ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription =
                        stringResource(R.string.communal_floating_edit_menu_move_previous),
                    tint = iconAndTextColor,
                )
            }
        }

        AnimatedVisibility(
            visible = showPrev && showNext,
            enter = expandHorizontally(),
            exit = shrinkHorizontally(),
        ) {
            Spacer(modifier = Modifier.width(CommunalFloatingMenuDimens.DirectionalButtonSpacing))
        }

        AnimatedVisibility(
            visible = showNext,
            enter =
                fadeIn() +
                    expandHorizontally() +
                    slideInHorizontally(
                        initialOffsetX = { it * animationTowardsStartOfMenuMultiplier }
                    ),
            exit =
                fadeOut() +
                    shrinkHorizontally() +
                    slideOutHorizontally(
                        targetOffsetX = { it * animationTowardsStartOfMenuMultiplier }
                    ),
        ) {
            val nextButtonShape =
                RoundedCornerShape(
                    topStart = nextButtonStartCorner,
                    topEnd = CommunalFloatingMenuDimens.DirectionalButtonCornerOutside,
                    bottomStart = nextButtonStartCorner,
                    bottomEnd = CommunalFloatingMenuDimens.DirectionalButtonCornerOutside,
                )
            FilledIconButton(
                onClick = onNextClick,
                modifier =
                    Modifier.size(CommunalFloatingMenuDimens.ButtonSize).thenIf(
                        !widgetName.isNullOrEmpty()
                    ) {
                        Modifier.semantics { contentDescription = widgetName!! }
                    },
                shape = nextButtonShape,
                colors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = buttonBackgroundColor,
                        contentColor = iconAndTextColor,
                    ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription =
                        stringResource(R.string.communal_floating_edit_menu_move_next),
                    tint = iconAndTextColor,
                )
            }
        }

        AnimatedVisibility(
            visible = showPrev || showNext,
            enter = expandHorizontally(),
            exit = shrinkHorizontally(),
        ) {
            Spacer(modifier = Modifier.width(CommunalFloatingMenuDimens.Spacing))
        }

        // Settings Button with Text
        AnimatedVisibility(
            visible = showSettings,
            enter =
                fadeIn() +
                    expandHorizontally() +
                    slideInHorizontally(
                        initialOffsetX = { it * animationTowardsEndOfMenuMultiplier }
                    ),
            exit =
                fadeOut() +
                    shrinkHorizontally() +
                    slideOutHorizontally(
                        targetOffsetX = { it * animationTowardsEndOfMenuMultiplier }
                    ),
        ) {
            Button(
                onClick = onSettingsClick,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = buttonBackgroundColor,
                        contentColor = iconAndTextColor,
                    ),
                shape = RoundedCornerShape(CommunalFloatingMenuDimens.ActionButtonCornerRadius),
                contentPadding =
                    PaddingValues(
                        horizontal = CommunalFloatingMenuDimens.ActionButtonHorizontalPadding,
                        vertical = CommunalFloatingMenuDimens.ActionButtonVerticalPadding,
                    ),
                modifier =
                    Modifier.heightIn(min = CommunalFloatingMenuDimens.ButtonSize).thenIf(
                        !widgetName.isNullOrEmpty()
                    ) {
                        Modifier.semantics { contentDescription = widgetName!! }
                    },
            ) {
                Row(
                    horizontalArrangement =
                        Arrangement.spacedBy(CommunalFloatingMenuDimens.ButtonSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(imageVector = Icons.Default.Settings, contentDescription = null)
                    Text(
                        text = stringResource(R.string.input_method_switcher_settings_button),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showSettings,
            enter = expandHorizontally(),
            exit = shrinkHorizontally(),
        ) {
            Spacer(modifier = Modifier.width(CommunalFloatingMenuDimens.Spacing))
        }

        // Remove Button with Text
        Button(
            onClick = onRemoveClick,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = buttonBackgroundColor,
                    contentColor = iconAndTextColor,
                ),
            shape = RoundedCornerShape(CommunalFloatingMenuDimens.ActionButtonCornerRadius),
            contentPadding =
                PaddingValues(
                    horizontal = CommunalFloatingMenuDimens.ActionButtonHorizontalPadding,
                    vertical = CommunalFloatingMenuDimens.ActionButtonVerticalPadding,
                ),
            modifier =
                Modifier.heightIn(min = CommunalFloatingMenuDimens.ButtonSize).thenIf(
                    !widgetName.isNullOrEmpty()
                ) {
                    Modifier.semantics { contentDescription = widgetName!! }
                },
        ) {
            Row(
                horizontalArrangement =
                    Arrangement.spacedBy(CommunalFloatingMenuDimens.ButtonSpacing),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(imageVector = Icons.Default.Close, contentDescription = null)
                Text(
                    text = stringResource(R.string.button_to_remove_widget),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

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

package com.android.systemui.qs.panels.ui.compose.toolbar

import android.view.WindowManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.android.compose.theme.PlatformTheme
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.compose.modifiers.sysUiResTagContainer
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.globalactions.ui.viewmodel.GlobalActionUiState
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.PowerMenuViewModel

/**
 * A composable that displays the inline Power Menu.
 *
 * This menu replaces the global actions dialog on supported large screen devices, providing quick
 * access to power management options directly from the Quick Settings toolbar. It appears as a
 * popup anchored to the bottom end of its parent.
 */
@Composable
fun PowerMenu(
    viewModelFactory: PowerMenuViewModel.Factory,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = rememberViewModel("PowerMenu") { viewModelFactory.create() }
    val focusRequester = remember { FocusRequester() }
    Popup(
        popupPositionProvider = AnchorBottomEndProvider,
        properties =
            PopupProperties(
                flags = WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                dismissOnClickOutside = true,
                dismissOnBackPress = true,
            ),
        onDismissRequest = onDismiss,
    ) {
        PlatformTheme {
            val menuShape =
                RoundedCornerShape(
                    topStart = PowerMenuConstants.CornerRadiusLarge,
                    topEnd = PowerMenuConstants.CornerRadiusSmall,
                    bottomStart = PowerMenuConstants.CornerRadiusLarge,
                    bottomEnd = PowerMenuConstants.CornerRadiusLarge,
                )
            Card(
                modifier =
                    modifier
                        .padding(top = PowerMenuConstants.MenuTopPadding)
                        .width(PowerMenuConstants.MenuWidth)
                        .sysUiResTagContainer()
                        .sysuiResTag("large_screen_power_menu")
                        .shadow(
                            elevation = PowerMenuConstants.ShadowElevation,
                            spotColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.35f),
                            ambientColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.35f),
                            shape = menuShape,
                        ),
                shape = menuShape,
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceBright
                    ),
            ) {
                Column {
                    viewModel.visibleActions.forEachIndexed { index, action ->
                        key(action.key) {
                            val rowShape =
                                when {
                                    viewModel.visibleActions.size == 1 -> menuShape
                                    index == 0 ->
                                        RoundedCornerShape(
                                            topStart = PowerMenuConstants.CornerRadiusLarge,
                                            topEnd = PowerMenuConstants.CornerRadiusSmall,
                                        )
                                    index == viewModel.visibleActions.size - 1 ->
                                        RoundedCornerShape(
                                            bottomStart = PowerMenuConstants.CornerRadiusLarge,
                                            bottomEnd = PowerMenuConstants.CornerRadiusLarge,
                                        )
                                    else -> RectangleShape
                                }
                            ActionRow(
                                viewModel = action,
                                shape = rowShape,
                                modifier =
                                    if (index == 0) {
                                        Modifier.focusRequester(focusRequester)
                                    } else {
                                        Modifier
                                    },
                            )
                        }
                    }
                }
            }
        }

        // Automatically focus to the first item.
        val view = LocalView.current
        LaunchedEffect(focusRequester) { view.post { focusRequester.requestFocus() } }
    }
}

@Composable
private fun ActionRow(
    viewModel: GlobalActionUiState.Visible,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    var isMultiLine by remember { mutableStateOf(false) }
    val fontScale = LocalDensity.current.fontScale
    val baseRowHeight =
        (PowerMenuConstants.ActionRowHeight.value * fontScale)
            .coerceIn(
                PowerMenuConstants.ActionRowHeight.value,
                PowerMenuConstants.ActionRowHeightMax.value,
            )
            .dp
    val rowHeight = if (isMultiLine) PowerMenuConstants.ActionRowHeightExtraTall else baseRowHeight
    Row(
        horizontalArrangement = Arrangement.spacedBy(PowerMenuConstants.ActionIconTextSpacing),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .height(rowHeight)
                .clickable(
                    role = Role.Button,
                    onClick = viewModel.onClick,
                    indication =
                        ripple(bounded = true, radius = Dp.Unspecified, focusRingShape = shape),
                    interactionSource = remember { MutableInteractionSource() },
                )
                .padding(horizontal = PowerMenuConstants.ActionHorizontalPadding),
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Icon(
                icon = viewModel.icon,
                modifier =
                    Modifier.size(PowerMenuConstants.ActionIconContainerSize)
                        .wrapContentSize(Alignment.Center)
                        .size(PowerMenuConstants.ActionIconSize),
            )
            Text(
                text = stringResource(viewModel.textResId),
                style = MaterialTheme.typography.labelMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                onTextLayout = { textLayoutResult ->
                    if (textLayoutResult.lineCount > 1) {
                        isMultiLine = true
                    }
                },
            )
        }
    }
}

private object AnchorBottomEndProvider : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = anchorBounds.right - popupContentSize.width
        val y = anchorBounds.bottom
        return IntOffset(x, y)
    }
}

private object PowerMenuConstants {
    val MenuWidth = 172.dp
    val MenuTopPadding = 4.dp
    val ActionRowHeight = 44.dp
    val ActionRowHeightMax = 56.dp
    val ActionRowHeightExtraTall = 92.dp
    val ActionHorizontalPadding = 14.dp
    val ActionIconTextSpacing = 12.dp
    val ActionIconContainerSize = 24.dp
    val ActionIconSize = 18.dp
    val ShadowElevation = 50.dp
    val CornerRadiusLarge = 20.dp
    val CornerRadiusSmall = 4.dp
}

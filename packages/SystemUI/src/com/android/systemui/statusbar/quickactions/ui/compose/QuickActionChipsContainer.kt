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

import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.statusbar.pipeline.shared.ui.composable.DesktopStatusBar
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel

/** Container view that holds all right hand side chips in the status bar. */
@Composable
fun QuickActionChipsContainer(
    chips: List<QuickActionChipModel>,
    isDarkProvider: (Rect) -> Boolean,
    modifier: Modifier = Modifier,
) {
    //    TODO(b/385353140): Add padding and spacing for this container according to UX specs.
    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesktopStatusBar.Dimensions.ElementSpacing),
        ) {
            chips.forEach { chip ->
                when (chip) {
                    is QuickActionChipModel.LaunchChip -> {
                        Launch(chip = chip, isDarkProvider = isDarkProvider)
                    }
                    is QuickActionChipModel.PopupChip -> {
                        Popup(chip = chip)
                    }
                    is QuickActionChipModel.Hidden -> {}
                }
            }
        }
    }
}

@Composable
private fun Launch(
    chip: QuickActionChipModel.LaunchChip,
    isDarkProvider: (Rect) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    QuickActionLaunchChip(
        isSelected = chip.isSelected,
        chipContent = chip.chipContent,
        chipId = chip.chipId,
        contentDescription = chip.contentDescription,
        onClick = { chip.onClick(context) },
        isDarkProvider = isDarkProvider,
        modifier = modifier,
    )
}

@Composable
private fun Popup(chip: QuickActionChipModel.PopupChip, modifier: Modifier = Modifier) {
    val context = LocalContext.current

    val boundsCache = remember { RectF() }

    val positionedModifier =
        modifier.sysuiResTag(chip.chipResId).onGloballyPositioned { coordinates ->
            val boundsInWindow = coordinates.boundsInWindow()
            boundsCache.set(
                boundsInWindow.left,
                boundsInWindow.top,
                boundsInWindow.right,
                boundsInWindow.bottom,
            )
        }

    if (chip.chipId == QuickActionChipId.ShareScreenPrivacyIndicator) {
        QuickActionPopupChip(
            modifier = positionedModifier,
            isSelected = chip.isPopupShown,
            chipContent = chip.chipContent,
            icons = chip.icons,
            colors = chip.colors,
            contentDescription = chip.contentDescription,
            onClick = { chip.togglePopup(RectF(boundsCache)) },
            cornerRadius = 16.dp,
            horizontalPadding = PaddingValues(horizontal = 8.dp),
        )
    } else {
        val horizontalPadding =
            if (chip.startPadding != null || chip.endPadding != null) {
                PaddingValues(start = chip.startPadding ?: 4.dp, end = chip.endPadding ?: 4.dp)
            } else null
        QuickActionPopupChip(
            modifier = positionedModifier,
            isSelected = chip.isPopupShown,
            chipContent = chip.chipContent,
            icons = chip.icons,
            colors = chip.colors,
            contentDescription = chip.contentDescription,
            onClick = { chip.togglePopup(RectF(boundsCache)) },
            hoverIcons = chip.hoverIcons,
            style = chip.style,
            horizontalPadding = horizontalPadding,
        )
    }
}

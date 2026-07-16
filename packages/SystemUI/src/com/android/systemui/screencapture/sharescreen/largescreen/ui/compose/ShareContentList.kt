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
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ui.viewmodel.CaptureCategoryViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.CaptureItemViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.CaptureItemViewModel.CaptureIcon
import kotlin.math.sqrt

// Max height is set to ~4.6 items (48dp each) to cut off the last item and signal scrollability.
// Matches PREVIEW_MAX_HEIGHT in ShareContentSelector.kt
private val LIST_MAX_HEIGHT = 224.dp
// Matches ICON_CONTAINER_SIZE in LargeScreenCaptureShareScreenContent.kt
private val ICON_CONTAINER_SIZE = 24.dp
/**
 * The size of a pictogram icon (e.g. favicon) centered within the circular mask. Calculated as
 * container size / sqrt(2) to ensure square icons fit without clipping corners.
 */
private val PICTOGRAM_ICON_SIZE = (ICON_CONTAINER_SIZE.value / sqrt(2f)).dp

/**
 * A composable that displays a scrollable list of shareable content (e.g., recent apps).
 *
 * @param modifier The modifier to be applied to the composable.
 * @param viewModel The ViewModel that provides the list of tasks and manages selection state.
 */
@Composable
fun ShareContentList(
    modifier: Modifier = Modifier,
    viewModel: CaptureCategoryViewModel,
    showLabels: Boolean = true,
) {
    val categoryItems by viewModel.items
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
        modifier = modifier.heightIn(min = 48.dp, max = LIST_MAX_HEIGHT),
    ) {
        LazyColumn(
            modifier = Modifier.testTag("ShareContentList").selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(if (showLabels) 4.dp else 0.dp),
        ) {
            categoryItems?.let { itemList ->
                items(items = itemList, key = { it.traceTag }) { captureItem ->
                    val itemViewModel =
                        rememberViewModel(
                            traceName = "ShareContentListItemViewModel#${captureItem.traceTag}",
                            key = captureItem.traceTag,
                        ) {
                            viewModel.createViewModelFor(captureItem)
                        }
                    itemViewModel.updateCaptureItem(captureItem)

                    val selectedViewModel by viewModel.selectedItemViewModel
                    SelectorItem(
                        itemViewModel = itemViewModel,
                        isSelected = itemViewModel == selectedViewModel,
                        onItemSelected = { viewModel.setSelectedItemViewModel(itemViewModel) },
                        showLabels = showLabels,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

/**
 * A composable that displays a single item in the share content list.
 *
 * @param itemViewModel The view model for this item.
 * @param isSelected Whether this item is selected.
 * @param onItemSelected The callback to be invoked when this item is clicked.
 * @param showLabels Whether to show the text label for this item.
 * @param modifier The modifier to be applied to the composable.
 */
@Composable
private fun SelectorItem(
    itemViewModel: CaptureItemViewModel,
    isSelected: Boolean,
    onItemSelected: () -> Unit,
    showLabels: Boolean,
    modifier: Modifier = Modifier,
) {
    // Get the icon and label from the item's ViewModel.
    val iconState = itemViewModel.icon
    val label = itemViewModel.label?.getOrNull()?.toString() ?: "item"

    val actionLabel = stringResource(R.string.screen_capture_a11y_toolbar_radio_button_action)
    val interactionSource = remember { MutableInteractionSource() }
    val itemShape =
        if (showLabels) (if (isSelected) RoundedCornerShape(20.dp) else RoundedCornerShape(4.dp))
        else CircleShape

    val surfaceModifier =
        if (showLabels) {
            modifier.heightIn(min = 48.dp)
        } else {
            modifier.size(48.dp)
        }

    Surface(
        shape = itemShape,
        color =
            if (isSelected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.surfaceContainer,
        modifier =
            surfaceModifier
                .indication(
                    interactionSource = interactionSource,
                    indication = ripple(focusRingShape = itemShape, enableFocusIndication = true),
                )
                .selectable(
                    selected = isSelected,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onItemSelected,
                    role = Role.RadioButton,
                )
                .semantics(mergeDescendants = true) { onClick(label = actionLabel, action = null) },
    ) {
        val rowModifier = if (showLabels) Modifier.padding(12.dp) else Modifier
        val horizontalArrangement =
            if (showLabels) Arrangement.spacedBy(12.dp, Alignment.Start) else Arrangement.Center

        Row(
            modifier = rowModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = horizontalArrangement,
        ) {
            val style =
                when (iconState) {
                    is CaptureIcon.ImageVectorIcon -> iconState.style
                    is CaptureIcon.BitmapIcon -> iconState.style
                    else -> CaptureIcon.IconStyle.Avatar
                }
            val iconSize =
                if (style == CaptureIcon.IconStyle.Pictogram) PICTOGRAM_ICON_SIZE
                else ICON_CONTAINER_SIZE

            Box(
                modifier =
                    Modifier.size(ICON_CONTAINER_SIZE)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                when (iconState) {
                    is CaptureIcon.ImageVectorIcon -> {
                        Icon(
                            imageVector = iconState.imageVector,
                            contentDescription = null,
                            modifier = Modifier.size(iconSize),
                            tint =
                                if (isSelected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    is CaptureIcon.BitmapIcon -> {
                        Image(
                            bitmap = iconState.bitmap.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.size(iconSize),
                        )
                    }
                    is CaptureIcon.Loading -> {
                        // Empty background circle while loading
                    }
                }
            }
            if (showLabels && label.isNotEmpty()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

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

package com.android.systemui.inputmethod.ui.composable

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.theme.AndroidColorScheme
import com.android.systemui.common.ui.compose.Icon as SysuiIconComposable
import com.android.systemui.inputmethod.ui.viewmodel.ImeSwitcherMenuViewModel
import com.android.systemui.res.R

/**
 * The UI for the list of IMEs and IME subtypes.
 *
 * @param items the UI items for IMEs and IME subtypes.
 * @param viewModel the view model to get the data from.
 * @param dismissAction the action to invoke when the UI should be dismissed.
 * @param useLargeScreenLayout whether the UI should use the large screen layout.
 */
@Composable
fun ImeSwitcherMenuList(
    items: List<ImeSwitcherMenuViewModel.MenuItem>,
    viewModel: ImeSwitcherMenuViewModel,
    dismissAction: () -> Unit,
    useLargeScreenLayout: Boolean,
) {
    val listState = rememberLazyListState()
    // Start the UI scrolled to the selected item, and react to changes in the selected item,
    // scrolling to the new position.
    LaunchedEffect(viewModel.selectedIndex.intValue, items.size) {
        val index = viewModel.selectedIndex.intValue
        if (index != -1 && index < items.size) {
            listState.scrollToItem(index)
        }
    }

    // TODO(b/308488505): Add scroll indicators to the LazyColumn once implemented.
    if (useLargeScreenLayout) {
        val specs: LayoutSpecs = LayoutSpecsDefaults.largeScreen()
        LazyColumn(
            state = listState,
            modifier = Modifier.heightIn(max = 373.dp),
            verticalArrangement = Arrangement.spacedBy(specs.betweenItemSpacerSize),
        ) {
            itemsIndexed(items, key = { _, item -> "${item.imeId}:${item.subtypeIndex}" }) {
                index,
                item ->
                ImeSwitcherMenuListItemNew(item, index, items, viewModel, dismissAction, specs)
            }
        }
    } else {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = 8.dp),
            modifier = Modifier.heightIn(max = 373.dp),
        ) {
            itemsIndexed(items, key = { _, item -> "${item.imeId}:${item.subtypeIndex}" }) {
                index,
                item ->
                ImeSwitcherMenuListItem(
                    item,
                    index == viewModel.selectedIndex.intValue,
                    viewModel,
                    dismissAction,
                )
            }
        }
    }
}

/**
 * The UI for a single IME or IME subtype list item.
 *
 * @param item the IME or IME subtype to display.
 * @param isSelected whether this is the currently selected item in the list.
 * @param viewModel the view model to get the data from.
 * @param dismissAction the action to invoke when the UI should be dismissed.
 */
@Composable
private fun ImeSwitcherMenuListItem(
    item: ImeSwitcherMenuViewModel.MenuItem,
    isSelected: Boolean,
    viewModel: ImeSwitcherMenuViewModel,
    dismissAction: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (item.hasDivider) {
            HorizontalDivider(
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(start = 20.dp, top = 8.dp, end = 24.dp, bottom = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }

        if (item.hasHeader) {
            Text(
                text = item.imeName.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .padding(top = 4.dp, bottom = 16.dp),
            )
        }

        val backgroundColor =
            if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
        val selectedColor =
            if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
            else MaterialTheme.colorScheme.onSurface
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .heightIn(min = 72.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(backgroundColor)
                    .semantics { this.selected = isSelected }
                    .clickable(
                        onClickLabel =
                            if (isSelected) {
                                stringResource(R.string.input_method_switcher_dismiss)
                            } else {
                                stringResource(R.string.input_method_switcher_select_item)
                            },
                        onClick = {
                            if (!isSelected) {
                                viewModel.onImeAndSubtypeSelected(item.imeId, item.subtypeIndex)
                            }
                            dismissAction.invoke()
                        },
                        indication = ripple(focusRingShape = RoundedCornerShape(28.dp)),
                        interactionSource = remember { MutableInteractionSource() },
                    )
                    .padding(start = 20.dp, end = 24.dp)
                    .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                val text = if (item.subtypeName.isNullOrEmpty()) item.imeName else item.subtypeName
                Text(
                    text = text.toString(),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = selectedColor,
                    maxLines = 1,
                    modifier = if (isSelected) Modifier.basicMarquee(iterations = 1) else Modifier,
                )
                if (!item.layoutName.isNullOrEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = item.layoutName.toString().uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier =
                            if (isSelected) Modifier.basicMarquee(iterations = 1) else Modifier,
                    )
                }
            }

            if (isSelected) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null, // decorative
                    tint = selectedColor,
                    modifier = Modifier.padding(start = 12.dp).size(24.dp),
                )
            }
        }
    }
}

/**
 * The UI which shows the subtype icon if available, otherwise the subtype short label. If neither
 * is available, shows an empty spacer.
 *
 * @param item the IME or IME subtype to display.
 * @param color the color of the icon or short label.
 * @param specs the layout specs to use.
 */
@Composable
private fun SubtypeIconOrShortLabel(
    item: ImeSwitcherMenuViewModel.MenuItem,
    color: Color,
    specs: LayoutSpecs,
) {
    Box(
        modifier = Modifier.padding(specs.iconOrShortLabelPadding),
        contentAlignment = Alignment.CenterStart,
    ) {
        val modifier = Modifier.size(specs.iconOrShortLabelSize)
        if (item.subtypeIcon != null) {
            SysuiIconComposable(
                icon = item.subtypeIcon,
                modifier = modifier.testTag("SubtypeIcon"),
                tint = color,
            )
        } else {
            item.subtypeShortLabel?.let { text ->
                Text(
                    text = text.toString(),
                    modifier =
                        modifier.wrapContentHeight(Alignment.CenterVertically).semantics {
                            hideFromAccessibility()
                        },
                    style =
                        MaterialTheme.typography.labelSmallEmphasized.copy(
                            fontSize =
                                with(LocalDensity.current) {
                                    when (text.length) {
                                        1 -> 11.dp.toSp()
                                        2 -> 11.dp.toSp()
                                        3 -> 9.dp.toSp()
                                        else -> 8.dp.toSp()
                                    }
                                }
                        ),
                    color = color,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * The UI for a single IME or IME subtype list item. This method provides an updated UI style
 * compared to {@link ImeSwitcherMenuListItem}.
 *
 * @param item the IME or IME subtype to display.
 * @param index the index of the item in the list.
 * @param items the list of all items.
 * @param viewModel the view model to get the data from.
 * @param dismissAction the action to invoke when the UI should be dismissed.
 * @param specs the layout specs to use.
 */
@Composable
private fun ImeSwitcherMenuListItemNew(
    item: ImeSwitcherMenuViewModel.MenuItem,
    index: Int,
    items: List<ImeSwitcherMenuViewModel.MenuItem>,
    viewModel: ImeSwitcherMenuViewModel,
    dismissAction: () -> Unit,
    specs: LayoutSpecs,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (item.hasHeader) {
            Text(
                modifier =
                    Modifier.fillMaxWidth()
                        .heightIn(min = specs.titleRowHeight)
                        .padding(specs.titleRowPadding)
                        .wrapContentHeight(Alignment.CenterVertically),
                text = item.imeName.toString(),
                color = specs.titleColor,
                style = MaterialTheme.typography.titleSmallEmphasized,
            )
        } else if (item.hasDivider) {
            Spacer(modifier = Modifier.size(specs.itemDividerSize))
        } else if (index == 0) {
            // When the first selectable item does not provide header or divider flags, a fallback
            // spacer is added. Otherwise, the element would appear too close to the title of the
            // dialog.
            Spacer(modifier = Modifier.size(specs.firstItemFallbackDividerSize))
        }

        val isSelected = index == viewModel.selectedIndex.intValue
        val shape =
            specs.computeShape(
                isFirst = index == 0 || items[index].hasDivider,
                isLast = index == items.lastIndex || items[index + 1].hasDivider,
                isSelected,
            )
        val height = specs.itemRowHeight(isSelected)
        val backgroundColor = specs.itemBackgroundColor(isSelected)
        val iconAndTextColor = specs.itemTitleColor(isSelected)
        val subtitleColor = specs.itemSubtitleColor(isSelected)

        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .heightIn(min = height)
                    .padding(specs.itemRowPadding)
                    .clip(shape)
                    .background(backgroundColor)
                    .semantics { this.selected = isSelected }
                    .clickable(
                        onClickLabel =
                            if (isSelected) {
                                stringResource(R.string.input_method_switcher_dismiss)
                            } else {
                                stringResource(R.string.input_method_switcher_select_item)
                            },
                        onClick = {
                            if (!isSelected) {
                                viewModel.onImeAndSubtypeSelected(item.imeId, item.subtypeIndex)
                            }
                            dismissAction.invoke()
                        },
                        indication = ripple(focusRingShape = shape),
                        interactionSource = remember { MutableInteractionSource() },
                    )
                    .padding(specs.itemPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (specs.showSubtypeIconOrShortLabel) {
                if (item.subtypeIcon != null || !item.subtypeShortLabel.isNullOrEmpty()) {
                    SubtypeIconOrShortLabel(item, iconAndTextColor, specs)
                } else {
                    Spacer(modifier = Modifier.width(4.dp))
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                val text = if (item.subtypeName.isNullOrEmpty()) item.imeName else item.subtypeName
                val modifier = if (isSelected) Modifier.basicMarquee(iterations = 1) else Modifier
                Text(
                    text = text.toString(),
                    style = specs.itemTitleStyle,
                    maxLines = 1,
                    fontWeight = FontWeight.W600,
                    color = iconAndTextColor,
                    modifier = modifier,
                )
                if (!item.layoutName.isNullOrEmpty()) {
                    Text(
                        text = item.layoutName.toString().uppercase(),
                        style = specs.itemSubtitleStyle,
                        maxLines = 1,
                        color = subtitleColor,
                        modifier = modifier,
                    )
                }
            }

            if (isSelected && specs.showSelectedIcon) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null, // decorative
                    tint = iconAndTextColor,
                    modifier =
                        Modifier.padding(specs.iconOrShortLabelPadding)
                            .size(specs.iconOrShortLabelSize),
                )
            }
        }
    }
}

private data class LayoutSpecs(
    val titleColor: Color,
    val titleRowHeight: Dp,
    val titleRowPadding: PaddingValues,
    val itemRowHeight: Dp,
    val itemRowSelectedHeight: Dp,
    val itemRowPadding: PaddingValues,
    val itemPadding: PaddingValues,
    val itemTitleStyle: TextStyle,
    val itemSubtitleStyle: TextStyle,
    val betweenItemSpacerSize: Dp,
    val itemBorderRadiusLarge: Dp,
    val itemBorderRadiusSmall: Dp,
    val showSubtypeIconOrShortLabel: Boolean,
    val iconOrShortLabelSize: Dp,
    val iconOrShortLabelPadding: PaddingValues,
    val itemDividerSize: Dp,
    val firstItemFallbackDividerSize: Dp,
    val showSelectedIcon: Boolean,
    val itemBackgroundColor: Color,
    val itemSelectedBackgroundColor: Color,
    val itemTitleColor: Color,
    val itemSelectedTitleColor: Color,
    val itemSubtitleColor: Color,
    val itemSelectedSubtitleColor: Color,
    val hasConnectedButtonsStyle: Boolean,
) {

    fun itemRowHeight(isSelected: Boolean): Dp =
        if (isSelected) itemRowSelectedHeight else itemRowHeight

    fun itemBackgroundColor(isSelected: Boolean): Color =
        if (isSelected) itemSelectedBackgroundColor else itemBackgroundColor

    fun itemTitleColor(isSelected: Boolean): Color =
        if (isSelected) itemSelectedTitleColor else itemTitleColor

    fun itemSubtitleColor(isSelected: Boolean): Color =
        if (isSelected) itemSelectedSubtitleColor else itemSubtitleColor

    /**
     * Computes the background shape for the item, following the button group styling.
     *
     * @param isFirst whether this is the first item in the group.
     * @param isLast whether this is the last item in the group.
     * @param isSelected whether this is the currently selected item in the list.
     */
    fun computeShape(isFirst: Boolean, isLast: Boolean, isSelected: Boolean): RoundedCornerShape {
        if (!hasConnectedButtonsStyle) {
            return RoundedCornerShape(itemBorderRadiusLarge)
        }
        val topRadius = if (isFirst || isSelected) itemBorderRadiusLarge else itemBorderRadiusSmall
        val bottomRadius =
            if (isLast || isSelected) itemBorderRadiusLarge else itemBorderRadiusSmall
        return RoundedCornerShape(
            topStart = topRadius,
            topEnd = topRadius,
            bottomStart = bottomRadius,
            bottomEnd = bottomRadius,
        )
    }
}

private object LayoutSpecsDefaults {
    // Defaults for restyled IME list section in the IME Switcher Menu
    @Composable
    fun base() =
        LayoutSpecs(
            titleColor = MaterialTheme.colorScheme.secondary,
            titleRowHeight = 48.dp,
            titleRowPadding = PaddingValues(start = 24.dp, top = 20.dp, end = 24.dp, bottom = 8.dp),
            itemRowHeight = 56.dp,
            itemRowSelectedHeight = 64.dp,
            itemRowPadding = PaddingValues(horizontal = 16.dp),
            itemPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            itemTitleStyle = MaterialTheme.typography.titleMedium,
            itemSubtitleStyle = MaterialTheme.typography.titleSmall,
            betweenItemSpacerSize = 2.dp,
            itemBorderRadiusLarge = 20.dp,
            itemBorderRadiusSmall = 4.dp,
            showSubtypeIconOrShortLabel = false,
            iconOrShortLabelSize = 24.dp,
            iconOrShortLabelPadding =
                PaddingValues(start = 8.dp, top = 8.dp, end = 16.dp, bottom = 8.dp),
            itemDividerSize = 16.dp,
            firstItemFallbackDividerSize = 8.dp,
            showSelectedIcon = true,
            itemBackgroundColor = MaterialTheme.colorScheme.surface,
            itemSelectedBackgroundColor = MaterialTheme.colorScheme.secondaryContainer,
            itemTitleColor = MaterialTheme.colorScheme.onSurface,
            itemSelectedTitleColor = MaterialTheme.colorScheme.onSecondaryContainer,
            itemSubtitleColor = MaterialTheme.colorScheme.onSurfaceVariant,
            itemSelectedSubtitleColor = MaterialTheme.colorScheme.onSecondaryContainer,
            hasConnectedButtonsStyle = true,
        )

    @Composable
    fun largeScreen() =
        base()
            .copy(
                titleColor = MaterialTheme.colorScheme.onSurface,
                titleRowHeight = 50.dp,
                titleRowPadding =
                    PaddingValues(start = 30.dp, top = 0.dp, end = 30.dp, bottom = 2.dp),
                itemRowHeight = 52.dp,
                itemRowSelectedHeight = 52.dp,
                itemRowPadding = PaddingValues(horizontal = 14.dp),
                itemPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                itemTitleStyle = MaterialTheme.typography.titleSmallEmphasized,
                itemSubtitleStyle = MaterialTheme.typography.labelMedium,
                showSubtypeIconOrShortLabel = true,
                showSelectedIcon = false,
                itemBackgroundColor = AndroidColorScheme(LocalContext.current).surfaceEffect1,
                itemSelectedBackgroundColor = MaterialTheme.colorScheme.primary,
                itemSelectedTitleColor = MaterialTheme.colorScheme.onPrimary,
                itemSelectedSubtitleColor = MaterialTheme.colorScheme.onPrimary,
                hasConnectedButtonsStyle = false,
            )
}

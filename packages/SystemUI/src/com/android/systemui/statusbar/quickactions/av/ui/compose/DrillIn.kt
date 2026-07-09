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

package com.android.systemui.statusbar.quickactions.av.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.ButtonViewModel
import kotlinx.coroutines.launch

/** A generic scaffolding composable for drill-in pages, providing a title and a back button. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DrillIn(
    drillInTitle: String,
    returnToMainPage: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    Column(modifier = modifier) {
        Box(modifier = Modifier.fillMaxWidth().testTag("drill_in_header_box")) {
            IconButton(
                onClick = { returnToMainPage() },
                modifier = Modifier.align(Alignment.CenterStart),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription =
                        stringResource(
                            com.android.systemui.res.R.string.av_drill_in_return_to_main
                        ),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Column(
                modifier =
                    Modifier.fillMaxWidth().padding(horizontal = 56.dp).align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = drillInTitle,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Visible,
                    modifier = Modifier.testTag("drill_in_title"),
                )
                subtitle?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = Int.MAX_VALUE,
                        overflow = TextOverflow.Visible,
                        modifier = Modifier.testTag("drill_in_subtitle"),
                    )
                }
            }
        }
        val verticalOffset = if (subtitle != null) 16.dp else 11.dp
        Spacer(modifier = Modifier.height(verticalOffset))
        content()
    }
}

@Composable
fun DrillInButtonColumn(
    buttonViewModels: List<ButtonViewModel>,
    buttonFactory: @Composable (Shape, ButtonViewModel) -> Unit,
    // Whether to split the buttons into sections based on active buttons.
    splitSections: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.Top),
        horizontalAlignment = Alignment.Start,
        modifier = modifier,
    ) {
        buttonViewModels.forEachIndexed { index, buttonViewModel ->
            val bigRadius = 20.dp
            val smallRadius = 2.dp

            val previousViewModel = buttonViewModels.getOrNull(index - 1)
            val subsequentViewModel = buttonViewModels.getOrNull(index + 1)

            val isActive = buttonViewModel.state.isEnabled
            val previousIsActive = previousViewModel?.state?.isEnabled ?: false
            val subsequentIsActive = subsequentViewModel?.state?.isEnabled ?: false

            val isFirst = (index == 0)
            val isLast = (index == buttonViewModels.size - 1)

            val isFirstInBlock = isFirst || (splitSections && (isActive || previousIsActive))
            val isLastInBlock = isLast || (splitSections && (isActive || subsequentIsActive))

            val topCornerRadius = if (isFirstInBlock) bigRadius else smallRadius
            val bottomCornerRadius = if (isLastInBlock) bigRadius else smallRadius

            val shape: Shape =
                RoundedCornerShape(
                    topStart = topCornerRadius,
                    topEnd = topCornerRadius,
                    bottomStart = bottomCornerRadius,
                    bottomEnd = bottomCornerRadius,
                )

            buttonFactory(shape, buttonViewModel)
        }
    }
}

/** A toggle switch with an icon and label, used for enabling/disabling a drill-in feature. */
@Composable
fun DrillInSwitch(shape: Shape, viewModel: ButtonViewModel, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = shape,
        color = colorScheme.surfaceContainer,
        onClick = { scope.launch { viewModel.onClick() } },
        modifier = modifier,
    ) {
        ListItem(
            leadingContent = {
                viewModel.state.image?.let {
                    Icon(
                        painter = painterResource(id = it),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            headlineContent = {
                viewModel.state.mainTitle?.let {
                    Text(
                        text = stringResource(it),
                        style = MaterialTheme.typography.titleSmallEmphasized,
                    )
                }
            },
            trailingContent = {
                Switch(
                    checked = viewModel.state.isEnabled,
                    onCheckedChange = { scope.launch { viewModel.onClick() } },
                    modifier = Modifier.scale(0.8f),
                    thumbContent = {
                        if (viewModel.state.isEnabled) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        }
                    },
                )
            },
            // Color of the item itself is never 'enabled', just the switch.
            colors = itemColors(false).copy(containerColor = Color.Transparent),
        )
    }
}

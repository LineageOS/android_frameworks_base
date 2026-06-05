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

package com.android.systemui.screencapture.record.smallscreen.ui.compose

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEachIndexed
import com.android.compose.modifiers.size
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.PickerOptionViewModel
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.PickerViewModel

@Composable
fun <MODEL_TYPE : Any> HorizontalPicker(
    viewModel: PickerViewModel<MODEL_TYPE>,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(28.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier =
                Modifier.horizontalScroll(rememberScrollState())
                    .height(56.dp)
                    .padding(horizontal = 8.dp),
        ) {
            viewModel.options.fastForEachIndexed { index, option ->
                val selected = index == viewModel.selectedIndex
                when (option) {
                    is PickerOptionViewModel.Color<MODEL_TYPE> -> {
                        CircularSelectableButton(
                            selected = selected,
                            onSelected = { viewModel.onOptionSelected(option) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Spacer(modifier = Modifier.fillMaxSize().background(option.color))
                        }
                    }

                    is PickerOptionViewModel.Icon<MODEL_TYPE> -> {
                        CircularSelectableButton(
                            selected = selected,
                            onSelected = { viewModel.onOptionSelected(option) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(icon = option.icon, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CircularSelectableButton(
    selected: Boolean,
    onSelected: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val rimColor = MaterialTheme.colorScheme.onSurface
    val selectedOutlineStrokeWidth = 2.dp
    val deselectedOutlineStrokeWidth = 0.5.dp
    val selectedState = remember { MutableTransitionState(false) }
    selectedState.targetState = selected
    val selectedTransition = rememberTransition(selectedState)
    val strokeWidth: Dp by
        selectedTransition.animateDp { selected ->
            if (selected) {
                selectedOutlineStrokeWidth
            } else {
                deselectedOutlineStrokeWidth
            }
        }
    val contentSize: Dp by
        selectedTransition.animateDp { selected ->
            if (selected) {
                26.dp
            } else {
                20.dp
            }
        }
    val backgroundCircleRadius: Dp by
        selectedTransition.animateDp { selected ->
            if (selected) {
                16.dp - selectedOutlineStrokeWidth / 2
            } else {
                10.dp
            }
        }

    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .clip(CircleShape)
                .drawWithContent {
                    drawContent()
                    drawCircle(
                        color = rimColor,
                        radius = backgroundCircleRadius.toPx(),
                        style = Stroke(width = strokeWidth.toPx()),
                    )
                }
                .clickable(
                    onClick = {
                        if (!selected) {
                            onSelected()
                        }
                    }
                ),
    ) {
        Box(
            modifier =
                Modifier.clip(CircleShape)
                    .size(width = { contentSize.roundToPx() }, height = { contentSize.roundToPx() })
        ) {
            content()
        }
    }
}

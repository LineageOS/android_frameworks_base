/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.development.ui.compose

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalRippleThemeConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleDefaults.InsetFocusRingRippleThemeConfiguration
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.systemui.common.ui.compose.gestures.detectLongPressGesture
import com.android.systemui.development.ui.viewmodel.BuildNumberViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R

@Composable
fun ContentScope.BuildNumber(
    viewModelFactory: BuildNumberViewModel.Factory,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val viewModel = rememberViewModel(traceName = "BuildNumber") { viewModelFactory.create() }

    BuildNumber(viewModel, modifier, textColor)
}

@Composable
fun ContentScope.BuildNumber(
    viewModel: BuildNumberViewModel,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val buildNumber = viewModel.buildNumber

    // Changing the iterations allows us to reset the marquee whenever the shade is fully expanded,
    // which is needed when the shade is always-composed.
    val marqueeIterations by remember {
        derivedStateOf {
            if (isAlwaysComposedContentVisible() && layoutState.isIdle(contentKey)) 1 else 0
        }
    }

    if (buildNumber != null) {
        val haptics = LocalHapticFeedback.current
        val copyToClipboardActionLabel = stringResource(id = R.string.copy_to_clipboard_a11y_action)
        val interactionSource = remember { MutableInteractionSource() }

        // TODO(b/507561771): The M3 focus ring config will be removed after the flag is
        // enabled
        CompositionLocalProvider(
            LocalRippleThemeConfiguration provides InsetFocusRingRippleThemeConfiguration
        ) {
            Text(
                text = buildNumber.value,
                style = MaterialTheme.typography.bodySmall,
                modifier =
                    modifier
                        .focusable(interactionSource = interactionSource)
                        .indication(
                            interactionSource,
                            ripple(focusRingShape = RoundedCornerShape(1.dp)),
                        )
                        .wrapContentWidth()
                        // Using this instead of combinedClickable because this node should not
                        // support single click
                        .pointerInput(Unit) {
                            detectLongPressGesture {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.onBuildNumberLongPress()
                            }
                        }
                        .semantics {
                            onLongClick(copyToClipboardActionLabel) {
                                viewModel.onBuildNumberLongPress()
                                true
                            }
                        }
                        .basicMarquee(iterations = marqueeIterations, initialDelayMillis = 2000)
                        .minimumInteractiveComponentSize(),
                color = textColor,
                maxLines = 1,
            )
        }
    } else {
        Spacer(modifier)
    }
}

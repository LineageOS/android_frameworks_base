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

import android.graphics.Region
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.android.compose.modifiers.animatedBackground
import com.android.compose.modifiers.thenIf
import com.android.systemui.screencapture.ui.viewmodel.ScreenCaptureUiDialogVisibilityState
import kotlin.math.roundToInt

@Composable
fun Modifier.dim(
    visibilityTransition: Transition<ScreenCaptureUiDialogVisibilityState>,
    isVisible: (ScreenCaptureUiDialogVisibilityState) -> Boolean,
    onClick: () -> Unit,
    region: Region,
): Modifier {
    val animationSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val backgroundScrim = MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)
    val backgroundOpacity by
        visibilityTransition.animateFloat(transitionSpec = { animationSpec }) {
            if (isVisible(it)) 1f else 0f
        }
    val isVisibleNow = isVisible(visibilityTransition.targetState)
    SideEffect(isVisible, region) { if (!isVisibleNow) region.setEmpty() }
    return animatedBackground(color = { backgroundScrim }, alpha = { backgroundOpacity })
        .clickable(
            enabled = isVisibleNow,
            interactionSource = null,
            indication = null,
            onClick = onClick,
        )
        .fillBoundsInWindowIf(region = region, condition = isVisibleNow)
}

@Composable
fun Modifier.dim(isVisible: Boolean, onClick: () -> Unit, region: Region): Modifier {
    val animationSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val backgroundScrim = MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)
    val backgroundOpacity by
        animateFloatAsState(targetValue = if (isVisible) 1f else 0f, animationSpec = animationSpec)
    SideEffect(isVisible, region) { if (!isVisible) region.setEmpty() }
    return animatedBackground(color = { backgroundScrim }, alpha = { backgroundOpacity })
        .clickable(
            enabled = isVisible,
            interactionSource = null,
            indication = null,
            onClick = onClick,
        )
        .fillBoundsInWindowIf(region = region, condition = isVisible)
}

fun Modifier.fillBoundsInWindowIf(region: Region, condition: Boolean): Modifier =
    thenIf(condition) {
        Modifier.onGloballyPositioned { layoutCoordinates ->
            with(layoutCoordinates.boundsInWindow()) {
                region.set(
                    left.roundToInt(),
                    top.roundToInt(),
                    right.roundToInt(),
                    bottom.roundToInt(),
                )
            }
        }
    }

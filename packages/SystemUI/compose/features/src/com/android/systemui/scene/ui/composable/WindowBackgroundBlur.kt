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

package com.android.systemui.scene.ui.composable

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.android.compose.animation.scene.SceneTransitionLayoutState
import com.android.compose.snapshot.ObserveReads
import com.android.systemui.Flags.lockscreenBlurThrottling
import com.android.systemui.scene.ui.viewmodel.SceneTransitionBlurViewModel
import com.android.systemui.shared.system.BlurUtils.isLockscreenBlurEnabled
import com.android.systemui.shared.system.BlurUtils.isLockscreenBlurForNotificationsEnabled
import com.android.systemui.window.shared.model.BlurEffect

/** Controls the background blur effect for the shade/lockscreen window */
@Composable
fun WindowBackgroundBlur(
    viewModel: SceneTransitionBlurViewModel,
    layoutState: SceneTransitionLayoutState,
) {
    val brightnessMirrorBlurProgress by
        animateFloatAsState(
            targetValue = if (viewModel.isBrightnessMirrorShowing) 0f else 1f,
            animationSpec =
                spring(stiffness = Spring.StiffnessLow, dampingRatio = Spring.DampingRatioNoBouncy),
        )

    ObserveReads {
        val transitionState = layoutState.transitionState

        val rawBlurEffect =
            viewModel.calculateBackgroundBlur(
                transitionState = transitionState,
                aodBlurRadius = viewModel.aodBlurRadius,
            ) ?: BlurEffect(0f, 1f)

        // animate blur radius from max -> 0 and scale from zoomed out for shade expansion -> 1
        // when brightness mirror is showing.
        val finalBlurRadius = rawBlurEffect.radius * brightnessMirrorBlurProgress
        val finalScale = 1f + (rawBlurEffect.scale - 1f) * brightnessMirrorBlurProgress

        viewModel.requestWindowBackgroundBlur(
            transitionState = transitionState,
            blurEffect = BlurEffect(finalBlurRadius, finalScale),
        )
    }

    if (
        (isLockscreenBlurEnabled() || isLockscreenBlurForNotificationsEnabled()) &&
            lockscreenBlurThrottling()
    ) {
        val shouldThrottleBlur by remember {
            derivedStateOf { viewModel.shouldThrottleBlur(layoutState.transitionState) }
        }
        ObserveReads { viewModel.requestBlurThrottling(shouldThrottleBlur) }
    }
}

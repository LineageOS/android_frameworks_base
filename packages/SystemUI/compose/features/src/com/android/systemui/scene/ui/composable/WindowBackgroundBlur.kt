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

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.android.compose.animation.scene.SceneTransitionLayoutState
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.snapshot.ObserveReads
import com.android.systemui.scene.ui.viewmodel.SceneTransitionBlurViewModel
import com.android.systemui.window.shared.model.BlurEffect

/** Controls the background blur effect for the shade/lockscreen window */
@Composable
fun WindowBackgroundBlur(
    viewModel: SceneTransitionBlurViewModel,
    layoutState: SceneTransitionLayoutState,
) {
    val targetBlurEffect by
        remember(viewModel, layoutState) {
            derivedStateOf {
                val transitionState = layoutState.transitionState
                viewModel.calculateBackgroundBlur(
                    transitionState = transitionState,
                    transitionProgress =
                        (transitionState as? TransitionState.Transition)?.progress ?: 1f,
                    isBrightnessMirrorShowing = viewModel.isBrightnessMirrorShowing,
                    aodBlurRadius = viewModel.aodBlurRadius,
                )
            }
        }

    val isTransition =
        remember(layoutState) {
            derivedStateOf { layoutState.transitionState is TransitionState.Transition }
        }
    val animationSpec: AnimationSpec<Float> =
        if (isTransition.value) {
            // rely on the STL transition spec for the current transition to animate the blur.
            snap()
        } else {
            // use spring animation for non-transition changes like brightness mirror, aod blur
            spring(stiffness = Spring.StiffnessLow, dampingRatio = Spring.DampingRatioNoBouncy)
        }

    val animatedBlurRadius by
        animateFloatAsState(
            targetValue = targetBlurEffect?.radius ?: 0f,
            animationSpec = animationSpec,
        )

    val animatedScale by
        animateFloatAsState(
            targetValue = targetBlurEffect?.scale ?: 1f,
            animationSpec = animationSpec,
        )

    ObserveReads {
        viewModel.requestWindowBackgroundBlur(
            transitionState = layoutState.transitionState,
            blurEffect = BlurEffect(animatedBlurRadius, animatedScale),
        )
    }
}

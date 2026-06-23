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

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import android.view.View
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.android.compose.modifiers.thenIf
import com.android.compose.ui.graphics.doNotPlace
import com.android.systemui.statusbar.pipeline.shared.ui.model.VisibilityModel

/**
 * Controls the visibility of its [content] based on the provided [visibilityModel].
 *
 * This wrapper respects [VisibilityModel.shouldAnimateChange] by applying a fade in or fade out
 * animation if true, and no animation if false when transitioning to/from [VisibilityState.GONE].
 */
@Composable
fun ModelDrivenVisibility(
    visibilityModel: VisibilityModel,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val transition = updateTransition(visibilityModel)
    val alpha =
        transition.animateFloat({ if (targetState.shouldAnimateChange) tween() else snap() }) {
            if (it.visibility == View.VISIBLE) 1f else 0f
        }

    val isTransitionComplete = transition.currentState == transition.targetState
    val shouldDoNotPlace = isTransitionComplete && transition.targetState.visibility != View.VISIBLE
    Box(
        modifier =
            modifier
                .graphicsLayer { this.alpha = alpha.value }
                .thenIf(shouldDoNotPlace) { Modifier.doNotPlace() }
    ) {
        content()
    }
}

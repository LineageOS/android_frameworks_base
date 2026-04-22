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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.android.compose.ui.graphics.doNotPlace
import com.android.systemui.statusbar.pipeline.shared.ui.model.VisibilityModel

/**
 * Controls the visibility of its [content] based on the provided [visibilityModel].
 *
 * This wrapper respects [VisibilityModel.shouldAnimateChange] by applying a [fadeIn] or [fadeOut]
 * animation if true, and no animation ([EnterTransition.None] / [ExitTransition.None]) if false
 * when transitioning to/from [VisibilityState.GONE].
 */
@Composable
fun ModelDrivenVisibility(
    visibilityModel: VisibilityModel,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val enter =
        if (visibilityModel.shouldAnimateChange) {
            fadeIn()
        } else {
            EnterTransition.None
        }

    val exit =
        if (visibilityModel.shouldAnimateChange) {
            fadeOut()
        } else {
            ExitTransition.None
        }

    AnimatedVisibility(
        visible = visibilityModel.visibility != View.GONE,
        modifier =
            if (visibilityModel.visibility == View.VISIBLE) Modifier else modifier.doNotPlace(),
        enter = enter,
        exit = exit,
    ) {
        content()
    }
}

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

package com.android.systemui.keyguard.ui.composable

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.colorResource
import com.android.systemui.keyguard.ui.viewmodel.LockscreenBehindScrimViewModel
import com.android.systemui.res.R

/** A full-screen scrim that is used to dim the keyguard wallpaper. */
@Composable
fun LockscreenBehindScrim(
    viewModel: LockscreenBehindScrimViewModel,
    modifier: Modifier = Modifier,
) {
    if (!viewModel.isVisible) {
        return
    }

    val animatedAlpha: Float by animateFloatAsState(viewModel.alpha)
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer { alpha = animatedAlpha }
            .background(colorResource(R.color.lockscreen_behind_scrim_color))
    )
}

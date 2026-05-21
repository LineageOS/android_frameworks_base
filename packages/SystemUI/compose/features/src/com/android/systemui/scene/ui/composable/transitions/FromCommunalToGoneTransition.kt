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

package com.android.systemui.scene.ui.composable.transitions

import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.dp
import com.android.compose.animation.Easings
import com.android.compose.animation.scene.TransitionBuilder
import com.android.systemui.communal.ui.compose.Communal

fun TransitionBuilder.communalToGoneTransition(durationMillis: Int = 1000) {
    spec = tween(durationMillis = durationMillis)

    fractionRange(end = 1.0f, easing = Easings.PredictiveBack) {
        fade(Communal.Elements.Grid)
        fade(Communal.Elements.Scrim)
        translate(Communal.Elements.Grid, y = (-48).dp)
    }
}

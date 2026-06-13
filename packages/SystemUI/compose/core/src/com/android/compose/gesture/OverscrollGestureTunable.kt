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

package com.android.compose.gesture

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.android.compose.gesture.effect.OverscrollDistanceConverter
import com.android.compose.gesture.effect.TanhOverscrollDistanceConverter
import com.android.tunable.rememberSpatialSpringSpec

/** Remembers the default spring for offset overscroll animations. */
@Composable
internal fun rememberTunableOffsetOverscrollSpring(): FiniteAnimationSpec<Float> {
    val overscrollGestureTunable by overscrollGestureTunableAsState()
    return overscrollGestureTunable.overscrollSpring.rememberSpatialSpringSpec()
}

/** Creates a [OverscrollDistanceConverter] from this [OverscrollGestureTunable] configuration. */
internal fun OverscrollGestureTunable.createOverscrollDistanceConverter(
    density: Density
): OverscrollDistanceConverter =
    with(density) {
        return when (overscrollStrategyCase) {
            OverscrollGestureTunable.OverscrollStrategyCase.TANH ->
                createTanhDistanceConverter(tanh)

            OverscrollGestureTunable.OverscrollStrategyCase.OVERSCROLLSTRATEGY_NOT_SET ->
                TanhOverscrollDistanceConverter()
        }
    }

/** Creates an [DynamicFlingSpringSpec] from this [OverscrollGestureTunable] configuration. */
fun OverscrollGestureTunable.createDynamicFlingSpringSpec(): DynamicFlingSpringSpec {
    val stiffness = dynamicFlingSpring.stiffness.coerceIn(1f, 5000f)
    val sensitivity = dynamicFlingSpring.sensitivity.coerceIn(0.05f, 1f)
    val minDamping = dynamicFlingSpring.minDamping.coerceIn(0f, 1f)
    val maxDamping = dynamicFlingSpring.maxDamping.coerceIn(minDamping, 1f)

    return DynamicFlingSpringSpec(stiffness, sensitivity, minDamping..maxDamping)
}

private fun Density.createTanhDistanceConverter(
    tanhStrategy: TanhOverscrollStrategy
): TanhOverscrollDistanceConverter {
    return TanhOverscrollDistanceConverter(
        maxVisualDistancePx = tanhStrategy.distanceDp.dp.toPx(),
        tilt = tanhStrategy.tilt,
    )
}

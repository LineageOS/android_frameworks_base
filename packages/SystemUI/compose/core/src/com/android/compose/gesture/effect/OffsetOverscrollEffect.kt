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

package com.android.compose.gesture.effect

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.gesture.DynamicFlingSpringFlag
import com.android.compose.gesture.createOverscrollDistanceConverter
import com.android.compose.gesture.effect.ProgressConverter.Companion.linear
import com.android.compose.gesture.overscrollGestureTunableAsState
import com.android.compose.gesture.rememberTunableOffsetOverscrollSpring
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope

/** Returns a [remember]ed [OffsetOverscrollEffect]. */
@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun rememberOffsetOverscrollEffect(
    animationSpec: AnimationSpec<Float> = rememberTunableOffsetOverscrollSpring(),
    options: ContentOverscrollEffectOptions = ContentOverscrollEffectOptions.Defaults,
): OffsetOverscrollEffect {
    val overscrollDistanceConverter = rememberOverscrollDistanceConverter()

    val animationScope = rememberCoroutineScope()
    return remember(animationScope, animationSpec, overscrollDistanceConverter, options) {
        OffsetOverscrollEffect(animationScope, animationSpec, options, overscrollDistanceConverter)
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun rememberOffsetOverscrollEffectFactory(
    animationSpec: AnimationSpec<Float> = rememberTunableOffsetOverscrollSpring()
): ContentOverscrollFactory {
    val overscrollDistanceConverter = rememberOverscrollDistanceConverter()
    val animationScope = rememberCoroutineScope()
    return remember(animationScope, animationSpec, overscrollDistanceConverter) {
        OffsetOverscrollEffectFactory(animationScope, animationSpec, overscrollDistanceConverter)
    }
}

@Composable
private fun rememberOverscrollDistanceConverter(): OverscrollDistanceConverter? {
    if (!DynamicFlingSpringFlag.isEnabled) return null

    val overscrollGestureTunable by overscrollGestureTunableAsState()
    val density = LocalDensity.current

    return remember(overscrollGestureTunable, density) {
        overscrollGestureTunable.createOverscrollDistanceConverter(density)
    }
}

data class OffsetOverscrollEffectFactory(
    private val animationScope: CoroutineScope,
    private val animationSpec: AnimationSpec<Float>,
    private val distanceConverter: OverscrollDistanceConverter?,
) : ContentOverscrollFactory {
    override fun createContentOverscrollEffect(
        options: ContentOverscrollEffectOptions
    ): ContentOverscrollEffect {
        return OffsetOverscrollEffect(
            animationScope = animationScope,
            animationSpec = animationSpec,
            distanceConverter = distanceConverter,
            options = options,
        )
    }
}

/** An [OverscrollEffect] that offsets the content by the overscroll value. */
class OffsetOverscrollEffect(
    animationScope: CoroutineScope,
    animationSpec: AnimationSpec<Float>,
    options: ContentOverscrollEffectOptions = ContentOverscrollEffectOptions.Defaults,
    distanceConverter: OverscrollDistanceConverter? = null,
) : BaseContentOverscrollEffect(animationScope, animationSpec, options, distanceConverter) {
    private val useVisualDistance = distanceConverter != null

    init {
        if (useVisualDistance) {
            DynamicFlingSpringFlag.assertInNewMode()
        }
    }

    override val node: DelegatableNode =
        object : Modifier.Node(), LayoutModifierNode {
            override fun MeasureScope.measure(
                measurable: Measurable,
                constraints: Constraints,
            ): MeasureResult {
                val placeable = measurable.measure(constraints)
                return layout(placeable.width, placeable.height) {
                    val offsetPx =
                        if (useVisualDistance) {
                            visualDistance.value.toInt()
                        } else {
                            computeOffset(
                                density = this@measure,
                                rawDistance.value,
                                DefaultMaxDistance,
                            )
                        }

                    if (offsetPx != 0) {
                        placeable.placeWithLayer(
                            with(requireConverter()) { offsetPx.toIntOffset() }
                        )
                    } else {
                        placeable.place(0, 0)
                    }
                }
            }
        }

    companion object {
        val DefaultMaxDistance = 400.dp
        val ShortMaxDistance = 50.dp

        fun computeOffset(
            density: Density,
            overscrollDistance: Float,
            maxDistance: Dp = DefaultMaxDistance,
        ): Int {
            val maxDistancePx = with(density) { maxDistance.toPx() }
            val progress = ProgressConverter.Default.convert(overscrollDistance / maxDistancePx)
            return (progress * maxDistancePx).roundToInt()
        }
    }
}

/** This converter lets you change a linear progress into a function of your choice. */
fun interface ProgressConverter {
    fun convert(progress: Float): Float

    companion object {
        /** Starts linearly with some resistance and slowly approaches to 0.2f */
        val Default = tanh(maxProgress = 0.2f, tilt = 3f)

        /**
         * The scroll stays linear, with [factor] you can control how much resistance there is.
         *
         * @param factor If you choose a value between 0f and 1f, the progress will grow more
         *   slowly, like there's resistance. A value of 1f means there's no resistance.
         */
        fun linear(factor: Float = 1f) = ProgressConverter { it * factor }

        /**
         * This function starts linear and slowly approaches [maxProgress].
         *
         * See a [visual representation](https://www.desmos.com/calculator/usgvvf0z1u) of this
         * function.
         *
         * @param maxProgress is the maximum progress value.
         * @param tilt behaves similarly to the factor in the [linear] function, and allows you to
         *   control how quickly you get to the [maxProgress].
         */
        fun tanh(maxProgress: Float, tilt: Float = 1f) = ProgressConverter {
            maxProgress * kotlin.math.tanh(x = it / (maxProgress * tilt))
        }
    }
}

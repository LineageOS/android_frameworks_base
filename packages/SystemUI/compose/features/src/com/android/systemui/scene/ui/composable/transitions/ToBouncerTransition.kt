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

package com.android.systemui.scene.ui.composable.transitions

import android.os.Build
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.ElementMatcher
import com.android.compose.animation.scene.TransitionBuilder
import com.android.compose.animation.scene.UserActionDistance
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.transformation.CustomPropertyTransformation
import com.android.compose.animation.scene.transformation.PropertyTransformation
import com.android.compose.animation.scene.transformation.PropertyTransformationScope
import com.android.compose.animation.scene.transformation.Transformation
import com.android.systemui.bouncer.ui.composable.Bouncer
import com.android.systemui.scene.ui.viewmodel.ToBouncerTransitionViewModel
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

fun TransitionBuilder.toBouncerTransition(viewModel: ToBouncerTransitionViewModel) {
    spec = tween(durationMillis = BOUNCER_CONTENTS_ALPHA_IN_ANIMATION_DURATION)

    distance = UserActionDistance { fromContent, _, _ ->
        val fromContentSize = checkNotNull(fromContent.targetSize())
        fromContentSize.height * TO_BOUNCER_SWIPE_DISTANCE_FRACTION
    }

    fade(Bouncer.Elements.FaceAuthRetryButton)
    fade(Bouncer.Elements.Background)
    fade(Bouncer.Elements.FullscreenScrim)

    if (viewModel.shouldDelayBouncerContent()) {
        val awaitDelay = viewModel::awaitShowBouncerContents
        val delayFractionOfTransition =
            viewModel.delayForPassiveAuth.inWholeMilliseconds.toFloat() /
                (BOUNCER_CONTENTS_ALPHA_IN_ANIMATION_DURATION +
                    viewModel.delayForPassiveAuth.inWholeMilliseconds)

        if (viewModel.shouldDelayBouncerContainerWithContent()) {
            fadeInDelayed(
                Bouncer.Elements.ContainerBackground,
                awaitDelay,
                delayFractionOfTransition,
            )
        } else {
            fade(Bouncer.Elements.ContainerBackground)
        }
        translateUpDelayed(Bouncer.Elements.Content, awaitDelay, delayFractionOfTransition)
        fadeInDelayed(Bouncer.Elements.Content, awaitDelay, delayFractionOfTransition)
        fadeInDelayed(Bouncer.Elements.BottomButtons, awaitDelay, delayFractionOfTransition)
    } else {
        fade(Bouncer.Elements.ContainerBackground)
        translate(Bouncer.Elements.Content, y = BOUNCER_INITIAL_TRANSLATION)
        fade(Bouncer.Elements.Content)
        fade(Bouncer.Elements.BottomButtons)
    }
}

private fun TransitionBuilder.translateUpDelayed(
    matcher: ElementMatcher,
    awaitDelay: suspend () -> Unit,
    delayFractionOfTransition: Float,
) {
    transformation(
        matcher,
        DelayedPropertyTransformationFactory(
            awaitDelay,
            PropertyTransformation.Property.Offset,
            initialValue = { element, content ->
                val targetOffset = element.targetOffset(content) ?: Offset.Zero
                Offset(targetOffset.x, y = targetOffset.y + BOUNCER_INITIAL_TRANSLATION.toPx())
            },
            targetValue = { element, content -> element.targetOffset(content) ?: Offset.Zero },
            converter = Offset.VectorConverter,
            transitionProgressToValue = { targetValue, progress ->
                Offset(
                    x = targetValue.x,
                    y =
                        targetValue.y +
                            (1 -
                                FastOutSlowInEasing.transform(
                                    progress.normalize(delayFractionOfTransition, 1f)
                                )) * BOUNCER_INITIAL_TRANSLATION.toPx(),
                )
            },
            selectLessProgressed = { u, v -> if (u.y > v.y) u else v },
        ),
    )
}

private fun TransitionBuilder.fadeInDelayed(
    matcher: ElementMatcher,
    awaitDelay: suspend () -> Unit,
    delayFractionOfTransition: Float,
) {
    transformation(
        matcher,
        DelayedPropertyTransformationFactory(
            awaitDelay,
            PropertyTransformation.Property.Alpha,
            initialValue = { _, _ -> 0f },
            targetValue = { _, _ -> 1f },
            converter = Float.VectorConverter,
            transitionProgressToValue = { _, progress ->
                progress.normalize(delayFractionOfTransition, 1f)
            },
            selectLessProgressed = ::minOf,
        ),
    )
}

const val TO_BOUNCER_FADE_FRACTION = 0.5f
const val TO_BOUNCER_SWIPE_DISTANCE_FRACTION = 0.5f
private const val BOUNCER_CONTENTS_ALPHA_IN_ANIMATION_DURATION = 250
private const val TAG = "ToBouncerTransition"

/**
 * Creates a [CustomPropertyTransformation] that animates [transformedProperty] from [initialValue]
 * to [targetValue] after the [awaitDelay] suspend fun finishes.
 *
 * When the transition is initiated by a swipe, the swipe could still be ongoing when the signal
 * emits, in that case the property transformation will rely on the
 * [TransitionState.Transition.progress] with [transitionProgressToValue] and use
 * [selectLessProgressed] to pick either the animated value or the value based on the transition
 * progress.
 */
private class DelayedPropertyTransformationFactory<T, V : AnimationVector>(
    private val awaitDelay: suspend () -> Unit,
    private val transformedProperty: PropertyTransformation.Property<T>,
    private val initialValue: PropertyTransformationScope.(ElementKey, ContentKey) -> T,
    private val targetValue: PropertyTransformationScope.(ElementKey, ContentKey) -> T,
    private val converter: TwoWayConverter<T, V>,
    private val transitionProgressToValue:
        PropertyTransformationScope.(targetValue: T, progress: Float) -> T,
    private val selectLessProgressed: (T, T) -> T,
) : Transformation.Factory {
    override fun create(): Transformation {
        return object : CustomPropertyTransformation<T> {
            var propertyAnimatable: Animatable<T, V>? = null
            var propertyTargetValue: T? = null

            override fun PropertyTransformationScope.transform(
                content: ContentKey,
                element: ElementKey,
                transition: TransitionState.Transition,
                transitionScope: CoroutineScope,
            ): T {
                val targetValue =
                    propertyTargetValue
                        ?: targetValue(element, content).also { propertyTargetValue = it }
                var animatable = propertyAnimatable
                if (animatable == null) {
                    animatable = Animatable(initialValue(element, content), converter)
                    propertyAnimatable = animatable
                    transitionScope.launch {
                        d { "waiting for delay for $property" }
                        awaitDelay()
                        d { "delay ended, animating in $property bouncer contents" }
                        animatable.animateTo(
                            targetValue,
                            tween(durationMillis = BOUNCER_CONTENTS_ALPHA_IN_ANIMATION_DURATION),
                        )
                    }
                }
                val basedOnTransitionProgress =
                    transitionProgressToValue(targetValue, transition.progress)
                val animatedValue = animatable.value
                val outputValue =
                    if (transition.isInitiatedByUserInput) {
                        selectLessProgressed(basedOnTransitionProgress, animatedValue)
                    } else {
                        animatedValue
                    }
                d { "computedValue for $property = $outputValue" }
                return outputValue
            }

            override val property: PropertyTransformation.Property<T>
                get() = transformedProperty
        }
    }
}

private inline fun d(crossinline log: () -> String) {
    if (canLog) {
        Log.d(TAG, log())
    }
}

private val canLog
    get() = Log.isLoggable(TAG, Log.DEBUG) || Build.IS_ENG

private fun Float.normalize(min: Float, max: Float): Float {
    return if (max == min) {
        0f
    } else {
        ((this - min) / (max - min)).coerceIn(0f, 1f)
    }
}

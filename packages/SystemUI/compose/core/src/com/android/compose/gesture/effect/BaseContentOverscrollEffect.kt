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

package com.android.compose.gesture.effect

import androidx.annotation.VisibleForTesting
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationConstants
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.copy
import androidx.compose.animation.core.spring
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import com.android.compose.gesture.DynamicFlingSpringFlag
import com.android.compose.gesture.DynamicFlingSpringFlag.FLAG_NAMES
import com.android.compose.ui.util.HorizontalSpaceVectorConverter
import com.android.compose.ui.util.SpaceVectorConverter
import com.android.compose.ui.util.VerticalSpaceVectorConverter
import com.android.systemui.Flags.stlFlingAnimationConsumeOvershoot
import com.android.systemui.Flags.stlFlingDelegateUseTargetContent
import kotlin.math.absoluteValue
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

open class BaseContentOverscrollEffect(
    animationScope: CoroutineScope,
    private val animationSpec: AnimationSpec<Float>,
    private val options: ContentOverscrollEffectOptions,
    distanceConverter: OverscrollDistanceConverter? = null,
) : ContentOverscrollEffect {

    override val debugLabel
        get() = options.debugLabel

    private val overscrollAnimation =
        when {
            distanceConverter != null && DynamicFlingSpringFlag.isEnabled ->
                TransformingOverscrollAnimation(distanceConverter)
            stlFlingAnimationConsumeOvershoot() -> InstantResumableAnimation()
            else -> LegacyOverscrollAnimation(animationScope)
        }
    private var lastConverter: SpaceVectorConverter? = null

    override val rawDistance: RawDistance
        get() = overscrollAnimation.rawDistance

    override val visualDistance: VisualDistance
        get() = overscrollAnimation.visualDistance

    override val isInProgress: Boolean by derivedStateOf {
        // We need both checks, because [overscrollDistance] can be
        // - zero while it is already being animated, if the animation starts from 0
        // - greater than zero without an animation, if the content is still being dragged
        rawDistance.isNonZero || overscrollAnimation.isRunning
    }

    /**
     * The users intended directional sign of the overscroll.
     *
     * Starting with DynamicFlingSpringFlag, this is not simply the sign of the rawDistance, but
     * captures the direction in which the overscroll was initiated. Thus, a tiny overshoot of the
     * spring animation does not affect the initial intended direction.
     */
    @VisibleForTesting
    internal val overscrollDirection
        get() = overscrollAnimation.overscrollDirection

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset,
    ): Offset {
        val converter = converterOrNull(delta.x, delta.y) ?: return performScroll(delta)
        return converter.applyToScroll(delta, source, performScroll)
    }

    private fun SpaceVectorConverter.applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset,
    ): Offset {
        val deltaForAxis = delta.toFloat()
        val lastRawDistance = rawDistance

        // Pre-Scroll: If we're currently overscrolled, and the user scrolls in the opposite
        // direction, we need to "relax" the overscroll by consuming some of the scroll delta to
        // bring it back towards zero.
        val scrollingInOppositeDirection =
            deltaForAxis.isNonZero &&
                lastRawDistance.isNonZero &&
                deltaForAxis.sign != lastRawDistance.sign

        // NOTE: The deltaForAxis.isNonZero is essential, as Compose does send an initial event with
        // a delta of zero when interrupting an already ongoing overscroll animation. Since
        // `snapToRawDistance` will stop an ongoing animation, it is imperative to skip setting the
        // new overscroll distance.

        val consumedByPreScroll =
            if (scrollingInOppositeDirection) {
                val newRawDistance = lastRawDistance + deltaForAxis
                if (lastRawDistance.sign != newRawDistance.sign) {
                        // Enough to completely cancel the overscroll. We snap the overscroll value
                        // back to zero and consume the corresponding amount of the scroll delta.
                        overscrollAnimation.snapToRawDistance(RawDistance(0f))
                        -lastRawDistance.value
                    } else {
                        // Not enough to cancel the overscroll. We update the overscroll value
                        // accordingly and consume the entire scroll delta.
                        overscrollAnimation.snapToRawDistance(newRawDistance)
                        deltaForAxis
                    }
                    .toOffset()
            } else {
                Offset.Zero
            }

        // Scroll: After handling any overscroll relaxation, we pass the remaining scroll delta to
        // the standard scrolling logic.
        val leftForScroll = delta - consumedByPreScroll
        val consumedByScroll = performScroll(leftForScroll)
        val overscrollDelta = leftForScroll - consumedByScroll

        // Post-Scroll: if the user is dragging (and this applyToScroll is not a
        // `NestedScrollSource.SideEffect` of flinging), any remaining scroll delta after the
        // standard scrolling logic has to be added to the overscroll.
        val overscroll = overscrollDelta.toFloat()

        // Do allow for tiny overscroll values (float rounding errors, see tolerance aware
        // [isNonZero]), otherwise these accumulate and can either erroneously stop a still
        // running animation, or be considered user-driven overscroll in the [applyToFling].
        val consumedByPostScroll =
            if (overscroll.isNonZero && source == NestedScrollSource.UserInput) {
                overscrollAnimation.snapToRawDistance(overscrollAnimation.rawDistance + overscroll)
                overscroll.toOffset()
            } else {
                Offset.Zero
            }

        return consumedByPreScroll + consumedByScroll + consumedByPostScroll
    }

    override suspend fun applyToFling(
        velocity: Velocity,
        performFling: suspend (Velocity) -> Velocity,
    ) {

        if (stlFlingDelegateUseTargetContent()) {
            val converter = converterOrNull(velocity.x, velocity.y)
            if (converter != null) {
                converter.applyToFling(velocity, performFling)
            } else {
                // Make sure to call performFling even if no orientation was detected.
                performFling(velocity)
            }
        } else {
            val converter = converterOrNull(velocity.x, velocity.y) ?: return
            converter.applyToFling(velocity, performFling)
        }
    }

    private suspend fun SpaceVectorConverter.applyToFling(
        velocity: Velocity,
        performFling: suspend (Velocity) -> Velocity,
    ) {
        if (stlFlingAnimationConsumeOvershoot()) {
            coroutineScope {
                // To seamlessly continue the animation after `performFling()`, capture the current
                // frame's time, to launch the animation below with `sequentialAnimation = true`
                // Since animation frames are produces anyways within this coroutine scope, either
                // by `performFling` or the `animateTo`, requesting the frames will not have a
                // negative effect on battery.
                var lastFrameTime = AnimationConstants.UnspecifiedTime
                val frameTimeJob = launch { while (true) withFrameNanos { lastFrameTime = it } }

                // If there is a non-zero overscrollDistance at gesture end, that are not caused by
                // a running animation, the user was overdragging. That overdrag needs to be handled
                // before calling [performFling].
                val animateOverscrollDistanceToZero =
                    stlFlingDelegateUseTargetContent() &&
                        with(overscrollAnimation) { !isRunning && rawDistance.isNonZero }

                val performFlingVelocity =
                    if (animateOverscrollDistanceToZero) {
                        if (options.alwaysConsumeFullFling) {
                            // this option is used together with STL: STL expects to be called from
                            // inside [performFling], as soon as the gesture ends. To not change the
                            // behavior at the time of this bugfix, this logic animates the
                            // overscroll distance concurrently to invoking [performFling]...
                            launch {
                                overscrollAnimation.animateDistanceToZero(
                                    animationSpec.withVisibilityThreshold(1f),
                                    rawVelocity = velocity.toFloat(),
                                )
                            }
                            // ... but always consumes all the velocity. That allows STL to make the
                            // target content decision immediately, and it's already known that
                            // there won't be velocity left.
                            // The hidden assumption here is that a fling from within the
                            // overscroll, no matter how fast, can influence the targetContent
                            // decision.
                            Velocity.Zero
                        } else {
                            // The regular usecase is to animate to zero with a hard stop at 0, then
                            // pass the remaining velocity to performFling...
                            val rawVelocity = velocity.toFloat()
                            // ... but only if the users gesture is towards zero; whenever the fling
                            // is further into the overscroll, make sure to end at 0. The rationale
                            // for this is that a tiny overshoot must not animate the scrollable
                            // away from the end state. This must be compared to the
                            // [overscrollDirection], otherwise the bounciness of the spring
                            // animation can cause the animation to stop.
                            val stopAtZero = rawVelocity.sign != overscrollDirection

                            overscrollAnimation
                                .animateDistanceToZero(
                                    animationSpec.withVisibilityThreshold(1f),
                                    rawVelocity = rawVelocity,
                                    stopAtZero = stopAtZero,
                                )
                                .toVelocity()
                        }
                    } else {
                        // In all other cases, pass the fling velocity on as usual.
                        velocity
                    }

                val consumed =
                    try {
                        performFling(performFlingVelocity)
                    } finally {
                        frameTimeJob.cancel()
                    }

                val remaining = performFlingVelocity - consumed

                overscrollAnimation.animateDistanceToZero(
                    animationSpec.withVisibilityThreshold(1f),
                    // pass the remaining velocity from performFling, *plus* any leftover velocity
                    // from an already running animation (for example the spawned animation above)
                    rawVelocity = remaining.toFloat(),
                    lastFrameTimeNanos = lastFrameTime,
                )
            }
        } else {
            // We launch a coroutine to ensure the fling animation starts after any pending [snapTo]
            // animations have finished.
            // This guarantees a smooth, sequential execution of animations on the overscroll value.
            coroutineScope {
                launch {
                    val consumed = performFling(velocity)
                    val remaining = velocity - consumed
                    overscrollAnimation.animateDistanceToZero(
                        animationSpec.withVisibilityThreshold(1f),
                        remaining.toFloat(),
                    )
                }
            }
        }
    }

    private fun <T> AnimationSpec<T>.withVisibilityThreshold(
        visibilityThreshold: T
    ): AnimationSpec<T> {
        return when (this) {
            is SpringSpec ->
                spring(
                    stiffness = stiffness,
                    dampingRatio = dampingRatio,
                    visibilityThreshold = visibilityThreshold,
                )

            else -> this
        }
    }

    protected fun requireConverter(): SpaceVectorConverter {
        return checkNotNull(lastConverter) {
            "lastConverter is null, make sure to call requireConverter() only when " +
                "overscrollDistance != 0f"
        }
    }

    private fun converterOrNull(x: Float, y: Float): SpaceVectorConverter? {
        val converter: SpaceVectorConverter =
            when {
                x != 0f && y != 0f ->
                    error(
                        "BaseContentOverscrollEffect only supports single orientation scrolls " +
                            "and velocities"
                    )

                x == 0f && y == 0f -> lastConverter ?: return null
                x != 0f -> HorizontalSpaceVectorConverter
                else -> VerticalSpaceVectorConverter
            }

        if (lastConverter != null) {
            check(lastConverter == converter) {
                "BaseContentOverscrollEffect should always be used in the same orientation"
            }
        } else {
            lastConverter = converter
        }

        return converter
    }

    companion object {
        private val Float.isNonZero
            get() = absoluteValue > Epsilon

        private const val Epsilon = 0.0001f
    }
}

/** This should be removed by the time DynamicFlingSpringFlag is cleaned up. */
private sealed interface OverscrollAnimation {
    val rawDistance: RawDistance
    val visualDistance: VisualDistance
    val isRunning: Boolean

    /** The sign of the actual overscroll */
    val overscrollDirection: Float

    fun snapToRawDistance(distance: RawDistance)

    /**
     * Animates the distance to zero, with an additional [rawVelocity].
     *
     * When [stopAtZero] is true, will animate until it reaches 0, then returns the *remaining*
     * velocity
     *
     * @return the remaining velocity
     */
    suspend fun animateDistanceToZero(
        animationSpec: AnimationSpec<Float>,
        rawVelocity: Float,
        stopAtZero: Boolean = false,
        lastFrameTimeNanos: Long = AnimationConstants.UnspecifiedTime,
    ): Float
}

/** Legacy implementation before stlFlingAnimationConsumeOvershoot */
private class LegacyOverscrollAnimation(private val animationScope: CoroutineScope) :
    OverscrollAnimation {
    /** The [Animatable] that holds the current overscroll value. */
    private val animatable = Animatable(initialValue = 0f)
    override val rawDistance: RawDistance
        get() = RawDistance(animatable.value)

    override val visualDistance: VisualDistance
        get() {
            error("visualDistance must not be called while any of $FLAG_NAMES are disabled.")
        }

    override val isRunning: Boolean
        get() = animatable.isRunning

    override val overscrollDirection: Float
        get() = animatable.value.sign

    override fun snapToRawDistance(distance: RawDistance) {
        animationScope.launch { animatable.snapTo(distance.value) }
    }

    override suspend fun animateDistanceToZero(
        animationSpec: AnimationSpec<Float>,
        rawVelocity: Float,
        stopAtZero: Boolean,
        lastFrameTimeNanos: Long,
    ): Float {
        // NOTE: this implements the legacy behavior where the `rawVelocity` parameter is used as
        // the initialVelocity, not an additional velocity.

        // This intentionally ignores stopAtZero - this codepath is not used when stopAtZero is
        // true.
        animatable.animateTo(0f, animationSpec, initialVelocity = rawVelocity)
        return 0f
    }
}

/**
 * Thin wrapper around the mutable [animationState] to support `sequentialAnimation` when continuing
 * the animation after performFling.
 *
 * Wrapping in a private class for better readability, but this should not be reused outside the
 * OverscrollEffect.
 *
 * Unlike the [Animatable], [AnimationState] does not ensure mutual exclusiveness on its animations.
 * Hence [AnimationState] has no `snapTo`, which is worked around by keeping the animationState in a
 * MutableState, and can thus be copied on each new animation start.
 */
private class InstantResumableAnimation : OverscrollAnimation {

    private var animationState by mutableStateOf(AnimationState(initialValue = 0f))

    override val rawDistance
        get() = RawDistance(animationState.value)

    override val visualDistance: VisualDistance
        get() {
            error("visualDistance must not be called while any of $FLAG_NAMES are disabled.")
        }

    override val isRunning
        get() = animationState.isRunning

    override val overscrollDirection: Float
        get() = animationState.value.sign

    override fun snapToRawDistance(distance: RawDistance) {
        animationState = AnimationState(distance.value)
    }

    override suspend fun animateDistanceToZero(
        animationSpec: AnimationSpec<Float>,
        rawVelocity: Float,
        stopAtZero: Boolean,
        lastFrameTimeNanos: Long,
    ): Float {
        animationState =
            animationState.copy(
                lastFrameTimeNanos = lastFrameTimeNanos,
                velocity = animationState.velocity + rawVelocity,
            )

        val initialSign = animationState.value.sign
        val thisState = animationState
        var endVelocity = 0f
        thisState.animateTo(0f, animationSpec, sequentialAnimation = true) {
            if (stlFlingDelegateUseTargetContent()) {
                if (stopAtZero && initialSign != value.sign) {
                    // Capture and zero-out the end velocity; It's being returned from this
                    // function, but it must not remain in this state, as it's manually carried
                    // forward when needed.

                    endVelocity = animationState.velocity
                    animationState = animationState.copy(value = 0f, velocity = 0f)
                }
                if (animationState != thisState) {
                    // when the `animationState` changed underneath, a subsequent
                    // [snapToRawDistance] or
                    // [animateVisualDistanceToZero] was called.

                    // In this case, abort the animation (no-one is reading the value anymore)
                    cancelAnimation()
                }
            }
        }
        return endVelocity
    }
}

private class TransformingOverscrollAnimation(converter: OverscrollDistanceConverter) :
    OverscrollAnimation, OverscrollDistanceConverter by converter {
    init {
        DynamicFlingSpringFlag.assertInNewMode()
    }

    // the [animationState] tracks the *visual* distance.
    private var animationState by mutableStateOf(AnimationState(initialValue = 0f))
    override var overscrollDirection by mutableFloatStateOf(0f)
        private set

    override val rawDistance
        get() = visualDistance.toRaw

    override val visualDistance: VisualDistance
        get() = VisualDistance(animationState.value)

    override val isRunning
        get() = animationState.isRunning

    override fun snapToRawDistance(distance: RawDistance) {
        animationState = AnimationState(distance.toVisual.value)
        // snapToRawDistance is called by applyToScroll, hence the overscroll direction is
        overscrollDirection = distance.sign
    }

    override suspend fun animateDistanceToZero(
        animationSpec: AnimationSpec<Float>,
        rawVelocity: Float,
        stopAtZero: Boolean,
        lastFrameTimeNanos: Long,
    ): Float {
        val visualVelocity = rawDistance.toVisualVelocity(rawVelocity)

        animationState =
            animationState.copy(
                lastFrameTimeNanos = lastFrameTimeNanos,
                velocity = animationState.velocity + visualVelocity,
            )

        if (animationState.value == 0f) {
            // the overscroll is at rest, and the overscroll is started with the fling's remaining
            // velocity; capture that direction as the overscroll direction.
            overscrollDirection = rawVelocity.sign
        }

        val initialSign = animationState.value.sign
        val thisState = animationState
        var endVelocity = 0f
        thisState.animateTo(0f, animationSpec, sequentialAnimation = true) {
            if (stlFlingDelegateUseTargetContent()) {
                if (stopAtZero && initialSign != value.sign) {
                    // Capture and zero-out the end velocity; It's being returned from this
                    // function, but it must not remain in this state, as it's manually carried
                    // forward when needed.
                    endVelocity = animationState.velocity
                    overscrollDirection = 0f
                    animationState = animationState.copy(value = 0f, velocity = 0f)
                }
                if (animationState != thisState) {
                    // when the `animationState` changed underneath, a subsequent
                    // [snapToRawDistance] or [animateVisualDistanceToZero] was called.

                    // In this case, abort the animation (no-one is reading the value anymore)
                    cancelAnimation()
                }
            }
        }
        if (animationState === thisState) {
            // the animation finished regularly, the overscrollDirection can be reset.
            overscrollDirection = 0f
        }
        return endVelocity
    }
}

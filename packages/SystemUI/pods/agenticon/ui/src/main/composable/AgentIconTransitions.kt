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

package com.android.systemui.agenticon.ui.composable

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.MotionScheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.ElementMatcher
import com.android.compose.animation.scene.FixedDistance
import com.android.compose.animation.scene.Scale
import com.android.compose.animation.scene.SceneTransitions
import com.android.compose.animation.scene.TransitionBuilder
import com.android.compose.animation.scene.TransitionKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.transformation.CustomPropertyTransformation
import com.android.compose.animation.scene.transformation.CustomSharedPropertyTransformation
import com.android.compose.animation.scene.transformation.PropertyTransformation
import com.android.compose.animation.scene.transformation.PropertyTransformationScope
import com.android.compose.animation.scene.transitions
import com.android.internal.jank.Cuj
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.ui.composable.AgentIconDimensions.WhisperInitialSize
import kotlin.time.DurationUnit
import kotlin.time.toDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val SwipeStartDismissKey = TransitionKey("SwipeLeftDismiss")
internal val SwipeEndDismissKey = TransitionKey("SwipeRightDismiss")

/**
 * Defines [SceneTransitions] for the Agent Icon state transitions ([AgentIconStl.Scenes]).
 *
 * ### Animations Overview
 * - **Icon -> ShortWhisper**: The Agent Icon scales down and fades out into its center
 *   (`agentIconOff`). Simultaneously, the ShortWhisper pill expands outward from that exact center
 *   position (`shortWhisperOn`), expanding its background pill first before fading in text content
 *   with a staggered delay.
 * - **ShortWhisper -> Icon**: The ShortWhisper pill shrinks back down into a 20dp circle centered
 *   at the Agent Icon's position (`shortWhisperOff`), after which the Agent Icon scales up from
 *   zero and fades in (`agentIconOn`).
 * - **ShortWhisper -> Gone / ShortWhisper -> Icon (Dismiss Whisper)**: The ShortWhisper pill
 *   translates horizontally and fades out (`dismissWhisper`).
 *
 * @param isRtl Whether the current layout direction is Right-to-Left.
 * @param fallbackIconCenterX Fallback center X position of the icon if STL target bounds are not
 *   yet calculated.
 */
internal fun agentIconTransitions(isRtl: Boolean, fallbackIconCenterX: Dp): SceneTransitions {
    val translateX = 150.dp
    val pivotX = if (isRtl) 1f else 0f
    val swipeStartTranslateX = if (isRtl) translateX else -translateX
    val swipeEndTranslateX = if (isRtl) -translateX else translateX

    return transitions {
        from(
            AgentIconStl.Scenes.Icon,
            to = AgentIconStl.Scenes.ShortWhisper,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_ENTER,
            cujTag = AgentIconStl.CujTags.FROM_ICON,
        ) {
            agentIconOff(fallbackIconCenterX, isRtl)
            shortWhisperOn(fallbackIconCenterX, isRtl)
        }

        from(
            AgentIconStl.Scenes.ShortWhisper,
            to = AgentIconStl.Scenes.Icon,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_EXIT,
            cujTag = AgentIconStl.CujTags.TO_ICON,
        ) {
            shortWhisperOff(fallbackIconCenterX, isRtl)
            agentIconOn(fallbackIconCenterX, isRtl)
        }

        from(
            AgentIconStl.Scenes.ShortWhisper,
            to = AgentIconStl.Scenes.Icon,
            key = SwipeStartDismissKey,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_EXIT,
            cujTag = AgentIconStl.CujTags.TO_ICON,
        ) {
            dismissWhisper(swipeStartTranslateX)
        }

        // TODO: b/539987198 - Improve UX of Whisper-to-Icon Transition.
        from(
            AgentIconStl.Scenes.ShortWhisper,
            to = AgentIconStl.Scenes.Icon,
            key = SwipeEndDismissKey,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_EXIT,
            cujTag = AgentIconStl.CujTags.TO_ICON,
        ) {
            dismissWhisper(swipeEndTranslateX)
        }

        from(
            AgentIconStl.Scenes.ShortWhisper,
            to = AgentIconStl.Scenes.Gone,
            key = SwipeStartDismissKey,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_EXIT,
            cujTag = AgentIconStl.CujTags.TO_GONE,
        ) {
            dismissWhisper(swipeStartTranslateX)
        }

        from(
            AgentIconStl.Scenes.ShortWhisper,
            to = AgentIconStl.Scenes.Gone,
            key = SwipeEndDismissKey,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_EXIT,
            cujTag = AgentIconStl.CujTags.TO_GONE,
        ) {
            dismissWhisper(swipeEndTranslateX)
        }

        from(
            AgentIconStl.Scenes.Gone,
            to = AgentIconStl.Scenes.ShortWhisper,
            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_ENTER,
            cujTag = AgentIconStl.CujTags.FROM_GONE,
        ) {
            spec = tween(durationMillis = 500)

            scaleDraw(
                matcher = AgentIconStl.Elements.ShortWhisper,
                scaleX = 0f,
                scaleY = 0f,
                pivot = Offset(pivotX, 0.5f),
            )
            fade(AgentIconStl.Elements.ShortWhisper)
        }

        from(AgentIconStl.Scenes.Gone, to = AgentIconStl.Scenes.Icon) {
            spec = tween(durationMillis = 500)

            fade(AgentIconStl.Elements.Icon)
        }
    }
}

fun TransitionBuilder.dismissWhisper(swipeTranslateX: Dp) {
    val dismissDistance = 150.dp
    distance = FixedDistance(dismissDistance)
    spec = tween(durationMillis = 300)

    translate(AgentIconStl.Elements.ShortWhisper, x = swipeTranslateX)
    timestampRange(startMillis = 30, endMillis = 150) { fade(AgentIconStl.Elements.ShortWhisper) }
}

private fun TransitionBuilder.agentIconOff(
    fallbackIconCenterX: Dp = Dp.Unspecified,
    isRtl: Boolean = false,
) {
    animateElementProperty(
        matcher = AgentIconStl.Elements.Icon,
        property = PropertyTransformation.Property.Scale,
        typeConverter = Scale.VectorConverter,
        delayMillis = 0,
        spec = { slowSpatialSpec() },
        from = { element, _ ->
            val pivot = resolveIconPivot(element, fallbackIconCenterX, isRtl)
            Scale(scaleX = 1f, scaleY = 1f, pivot = pivot)
        },
        to = { element, _ ->
            val pivot = resolveIconPivot(element, fallbackIconCenterX, isRtl)
            Scale(scaleX = 0f, scaleY = 0f, pivot = pivot)
        },
    )

    animateElementProperty(
        matcher = AgentIconStl.Elements.Icon,
        property = PropertyTransformation.Property.Alpha,
        typeConverter = Float.VectorConverter,
        delayMillis = 50L,
        spec = { defaultEffectsSpec() },
        initialValue = 1.0f,
        targetValue = 0.0f,
    )
}

private fun TransitionBuilder.agentIconOn(
    fallbackIconCenterX: Dp = Dp.Unspecified,
    isRtl: Boolean = false,
) {
    animateElementProperty(
        matcher = AgentIconStl.Elements.Icon,
        property = PropertyTransformation.Property.Scale,
        typeConverter = Scale.VectorConverter,
        delayMillis = 100L,
        spec = { slowSpatialSpec() },
        from = { element, _ ->
            val pivot = resolveIconPivot(element, fallbackIconCenterX, isRtl)
            Scale(scaleX = 0f, scaleY = 0f, pivot = pivot)
        },
        to = { element, _ ->
            val pivot = resolveIconPivot(element, fallbackIconCenterX, isRtl)
            Scale(scaleX = 1f, scaleY = 1f, pivot = pivot)
        },
    )
    animateElementProperty(
        matcher = AgentIconStl.Elements.Icon,
        property = PropertyTransformation.Property.Alpha,
        typeConverter = Float.VectorConverter,
        delayMillis = 200L,
        spec = { defaultEffectsSpec<Float>().applyAlphaVisibilityThreshold() },
        initialValue = 0.0f,
        targetValue = 1.0f,
    )
}

private fun TransitionBuilder.shortWhisperOn(fallbackIconCenterX: Dp, isRtl: Boolean) {
    whisperSizeTransformation(
        matcher = AgentIconStl.Elements.ShortWhisper,
        delayMillis = 150,
        spec = { defaultSpatialSpec() },
    )

    whisperOffsetTransformation(
        matcher = AgentIconStl.Elements.ShortWhisper,
        delayMillis = 150,
        fallbackIconCenterX = fallbackIconCenterX,
        isRtl = isRtl,
        spec = { defaultSpatialSpec() },
    )

    animateElementProperty(
        matcher = AgentIconStl.Elements.ShortWhisper,
        property = PropertyTransformation.Property.Alpha,
        typeConverter = Float.VectorConverter,
        delayMillis = 150L,
        spec = { fastEffectsSpec<Float>().applyAlphaVisibilityThreshold() },
        initialValue = 0.0f,
        targetValue = 1.0f,
    )

    // Whisper UI Content
    animateElementProperty(
        matcher = AgentIconStl.Elements.ShortWhisperContent,
        property = PropertyTransformation.Property.Alpha,
        typeConverter = Float.VectorConverter,
        delayMillis = 250L,
        spec = { defaultEffectsSpec<Float>().applyAlphaVisibilityThreshold() },
        initialValue = 0.0f,
        targetValue = 1.0f,
    )
}

private fun TransitionBuilder.shortWhisperOff(fallbackIconCenterX: Dp, isRtl: Boolean) {
    whisperSizeTransformation(
        matcher = AgentIconStl.Elements.ShortWhisper,
        spec = { defaultSpatialSpec() },
    )

    whisperOffsetTransformation(
        matcher = AgentIconStl.Elements.ShortWhisper,
        fallbackIconCenterX = fallbackIconCenterX,
        isRtl = isRtl,
        spec = { defaultSpatialSpec() },
    )

    animateElementProperty(
        matcher = AgentIconStl.Elements.ShortWhisper,
        property = PropertyTransformation.Property.Alpha,
        typeConverter = Float.VectorConverter,
        delayMillis = 100L,
        spec = { fastEffectsSpec<Float>().applyAlphaVisibilityThreshold() },
        initialValue = 1.0f,
        targetValue = 0.0f,
    )

    // Whisper UI Content
    animateElementProperty(
        matcher = AgentIconStl.Elements.ShortWhisperContent,
        property = PropertyTransformation.Property.Alpha,
        typeConverter = Float.VectorConverter,
        delayMillis = 0L,
        spec = { fastEffectsSpec<Float>().applyAlphaVisibilityThreshold() },
        initialValue = 1.0f,
        targetValue = 0.0f,
    )
}

/**
 * Creates a custom property transformation that animates an element property (such as Scale, Alpha,
 * Size, or Offset) using an [Animatable] with a custom start delay ([delayMillis]) and motion spec.
 *
 * This allows staggering animations across elements during scene transitions (for example, fading
 * text content after the container pill expands).
 *
 * @param matcher The element matcher identifying which layout element to transform.
 * @param property The property being animated (e.g. Scale, Alpha, Size, Offset).
 * @param typeConverter Converter for mapping property values to animation vectors.
 * @param delayMillis Milliseconds to delay the start of the property animation.
 * @param spec Motion scheme spec defining spring or tween timing.
 * @param from Lambda calculating the starting property value for the transition.
 * @param to Lambda calculating the ending property value for the transition.
 */
private fun <T, V : AnimationVector> TransitionBuilder.animateElementProperty(
    matcher: ElementMatcher,
    property: PropertyTransformation.Property<T>,
    typeConverter: TwoWayConverter<T, V>,
    delayMillis: Long = 0,
    spec: MotionScheme.() -> AnimationSpec<T>,
    from:
        PropertyTransformationScope.(
            element: ElementKey, transition: TransitionState.Transition,
        ) -> T,
    to:
        PropertyTransformationScope.(
            element: ElementKey, transition: TransitionState.Transition,
        ) -> T,
) {
    transformation(matcher) {
        object : CustomPropertyTransformation<T>, CustomSharedPropertyTransformation<T> {
            override val property = property

            private var animatable: Animatable<T, V>? = null

            private fun PropertyTransformationScope.getOrStartAnimatable(
                element: ElementKey,
                transition: TransitionState.Transition,
                transitionScope: CoroutineScope,
            ): Animatable<T, V> {
                check(!transition.isInitiatedByUserInput) {
                    "CustomPropertyTransformation does not support user input driven transitions"
                }
                return animatable
                    ?: run {
                        val initialValue = from(element, transition)
                        val targetValue = to(element, transition)
                        val anim = Animatable(initialValue, typeConverter)
                        animatable = anim
                        transitionScope.launch {
                            if (delayMillis > 0) {
                                delay(delayMillis.toDuration(DurationUnit.MILLISECONDS))
                            }
                            anim.animateTo(targetValue, spec(motionScheme))
                        }
                        anim
                    }
            }

            override fun PropertyTransformationScope.transform(
                element: ElementKey,
                transition: TransitionState.Transition,
                transitionScope: CoroutineScope,
                fromValue: T,
                toValue: T,
            ): T = getOrStartAnimatable(element, transition, transitionScope).value

            override fun PropertyTransformationScope.transform(
                content: ContentKey,
                element: ElementKey,
                transition: TransitionState.Transition,
                transitionScope: CoroutineScope,
            ): T = getOrStartAnimatable(element, transition, transitionScope).value
        }
    }
}

/** Helper overload of [animateElementProperty] for fixed initial and target values. */
private fun <T, V : AnimationVector> TransitionBuilder.animateElementProperty(
    matcher: ElementMatcher,
    property: PropertyTransformation.Property<T>,
    typeConverter: TwoWayConverter<T, V>,
    initialValue: T,
    targetValue: T,
    delayMillis: Long = 0,
    spec: MotionScheme.() -> AnimationSpec<T>,
) =
    animateElementProperty(
        matcher = matcher,
        property = property,
        typeConverter = typeConverter,
        delayMillis = delayMillis,
        spec = spec,
        from = { _, _ -> initialValue },
        to = { _, _ -> targetValue },
    )

/**
 * Animates the [ShortWhisper] pill size ([IntSize]) between a initial 20dp circle (matching the
 * Agent Icon dimensions) and its full laid-out pill size.
 *
 * During enter transitions, the ShortWhisper expands from the 20dp circle to its full size. During
 * exit transitions, it shrinks from its full size down to the 20dp circle.
 */
private fun TransitionBuilder.whisperSizeTransformation(
    matcher: ElementMatcher = AgentIconStl.Elements.ShortWhisper,
    delayMillis: Long = 0,
    spec: MotionScheme.() -> AnimationSpec<IntSize> = { defaultSpatialSpec() },
) =
    animateElementProperty(
        matcher = matcher,
        property = PropertyTransformation.Property.Size,
        typeConverter = IntSize.VectorConverter,
        delayMillis = delayMillis,
        spec = spec,
        from = { element, transition -> resolveWhisperSize(element, transition, isTarget = false) },
        to = { element, transition -> resolveWhisperSize(element, transition, isTarget = true) },
    )

/**
 * Animates the [ShortWhisper] layout offset ([Offset]) so that its initial 20dp circle is centered
 * at the Agent Icon's center position ([resolveIconCenter]), smoothly transitioning to the final
 * laid-out offset of the ShortWhisper pill.
 *
 * This ensures the ShortWhisper appears to grow outward from the dead center of the Agent Icon.
 */
private fun TransitionBuilder.whisperOffsetTransformation(
    matcher: ElementMatcher = AgentIconStl.Elements.ShortWhisper,
    delayMillis: Long = 0,
    fallbackIconCenterX: Dp = Dp.Unspecified,
    isRtl: Boolean = false,
    spec: MotionScheme.() -> AnimationSpec<Offset> = { defaultSpatialSpec() },
) =
    animateElementProperty(
        matcher = matcher,
        property = PropertyTransformation.Property.Offset,
        typeConverter = Offset.VectorConverter,
        delayMillis = delayMillis,
        spec = spec,
        from = { element, transition ->
            resolveWhisperOffset(element, transition, fallbackIconCenterX, isRtl, isTarget = false)
        },
        to = { element, transition ->
            resolveWhisperOffset(element, transition, fallbackIconCenterX, isRtl, isTarget = true)
        },
    )

/**
 * Resolves the start or target [IntSize] for the ShortWhisper element.
 *
 * @param isTarget If true, returns the end size of the transition; if false, returns the start
 *   size.
 */
private fun PropertyTransformationScope.resolveWhisperSize(
    element: ElementKey,
    transition: TransitionState.Transition,
    isTarget: Boolean,
): IntSize {
    val circlePx = WhisperInitialSize.roundToPx()
    val circleSize = IntSize(circlePx, circlePx)
    val idleSize = element.targetSize(AgentIconStl.Scenes.ShortWhisper) ?: circleSize
    val isEntering = transition.toContent == AgentIconStl.Scenes.ShortWhisper
    return if (isEntering == isTarget) idleSize else circleSize
}

/**
 * Resolves the start or target layout [Offset] for the ShortWhisper element.
 *
 * Computes the offset necessary to align the 20dp initial circle with the center of the Agent Icon.
 *
 * @param isTarget If true, returns the end offset of the transition; if false, returns the start
 *   offset.
 */
private fun PropertyTransformationScope.resolveWhisperOffset(
    element: ElementKey,
    transition: TransitionState.Transition,
    fallbackIconCenterX: Dp,
    isRtl: Boolean,
    isTarget: Boolean,
): Offset {
    val circlePx = WhisperInitialSize.roundToPx()
    val idleSize =
        element.targetSize(AgentIconStl.Scenes.ShortWhisper) ?: IntSize(circlePx, circlePx)
    val idleOffset = element.targetOffset(AgentIconStl.Scenes.ShortWhisper) ?: Offset.Zero
    val iconCenter = resolveIconCenter(idleOffset, idleSize, fallbackIconCenterX, isRtl)
    val circleOffset = Offset(x = iconCenter.x - circlePx / 2f, y = iconCenter.y - circlePx / 2f)
    val isEntering = transition.toContent == AgentIconStl.Scenes.ShortWhisper
    return if (isEntering == isTarget) idleOffset else circleOffset
}

/**
 * Computes the pixel center ([Offset]) of the Agent Icon image within the layout.
 *
 * Uses `AgentIconStl.Elements.Icon` target bounds if available, falling back to layout calculations
 * or [fallbackIconCenterX].
 */
private fun PropertyTransformationScope.resolveIconCenter(
    idleOffset: Offset,
    idleSize: IntSize,
    fallbackIconCenterX: Dp,
    isRtl: Boolean,
): Offset {
    val iconOffset = AgentIconStl.Elements.Icon.targetOffset(AgentIconStl.Scenes.Icon)
    val iconSize = AgentIconStl.Elements.Icon.targetSize(AgentIconStl.Scenes.Icon)
    val x =
        if (!isRtl && fallbackIconCenterX != Dp.Unspecified) {
            fallbackIconCenterX.toPx()
        } else if (isRtl && fallbackIconCenterX != Dp.Unspecified) {
            val rootWidth =
                AgentIconStl.Scenes.Icon.targetSize()?.width
                    ?: AgentIconStl.Scenes.ShortWhisper.targetSize()?.width
                    ?: idleSize.width
            rootWidth - fallbackIconCenterX.toPx()
        } else if (iconOffset != null && iconSize != null) {
            iconOffset.x + iconSize.width / 2f
        } else {
            idleOffset.x + AgentIconDimensions.WhisperStartOffset.toPx() + 10.dp.toPx()
        }
    val y =
        if (iconOffset != null && iconSize != null) {
            iconOffset.y + iconSize.height / 2f
        } else {
            idleOffset.y + idleSize.height / 2f
        }
    return Offset(x, y)
}

/**
 * Resolves the layout pivot ([Offset]) for scaling the Agent Icon element so that scaling is
 * centered on the icon image.
 */
private fun PropertyTransformationScope.resolveIconPivot(
    element: ElementKey,
    fallbackIconCenterX: Dp,
    isRtl: Boolean,
): Offset {
    val iconOffset = element.targetOffset(AgentIconStl.Scenes.Icon) ?: Offset.Zero
    val iconSize = element.targetSize(AgentIconStl.Scenes.Icon)
    if (iconSize == null || iconSize.width == 0) return Offset(0.5f, 0.5f)

    val center =
        resolveIconCenter(
            idleOffset = iconOffset,
            idleSize = iconSize,
            fallbackIconCenterX = fallbackIconCenterX,
            isRtl = isRtl,
        )
    val pivotX = (center.x - iconOffset.x) / iconSize.width.toFloat()
    return Offset(pivotX.coerceIn(0f, 1f), 0.5f)
}

private fun FiniteAnimationSpec<Float>.applyAlphaVisibilityThreshold(): FiniteAnimationSpec<Float> {
    check(this is SpringSpec<Float>) {
        "AnimationSpec should be SpringSpec to apply alpha visibility threshold"
    }

    return spring(
        dampingRatio = dampingRatio,
        stiffness = stiffness,
        visibilityThreshold = ALPHA_VISIBILITY_THRESHOLD,
    )
}

private val ScaleCenterDefault = Scale(scaleX = 1f, scaleY = 1f, pivot = Offset(0.5f, 0.5f))
private val ScaleCenterZero = Scale(scaleX = 0f, scaleY = 0f, pivot = Offset(0.5f, 0.5f))
private const val ALPHA_VISIBILITY_THRESHOLD = .2f

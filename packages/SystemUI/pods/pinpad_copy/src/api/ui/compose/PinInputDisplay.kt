/*
 * Copyright (C) 2023 The Android Open Source Project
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

@file:OptIn(ExperimentalAnimationGraphicsApi::class)

package com.android.systemui.pinpad.ui.compose

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.animation.Easings
import com.android.systemui.Flags.lazyLoadPinShapeAnimations
import com.android.systemui.pinpad.ui.viewmodel.EntryToken.Digit
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

class PinInputRow(val shapeAnimations: ShapeAnimations) {
    private val entries = mutableStateListOf<PinInputEntry>()

    @Composable
    fun Content(modifier: Modifier) {

        // Wrap PIN entry in a Box so it is visible to accessibility (even if empty).
        Box(
            modifier = modifier.fillMaxWidth().heightIn(min = shapeAnimations.shapeSize),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.height(shapeAnimations.shapeSize)
                        // Pins overflowing horizontally should still be shown as scrolling.
                        .wrapContentSize(unbounded = true),
            ) {
                entries.forEach { entry -> key(entry.digit) { entry.Content() } }
            }
        }
    }

    /**
     * Replaces all current [PinInputEntry] composables with new instances for each digit.
     *
     * Does not play the entry expansion animation.
     */
    fun setDigits(digits: List<Digit>) {
        entries.clear()
        entries.addAll(digits.map { PinInputEntry(it, shapeAnimations) })
    }

    /**
     * Adds [PinInputEntry] composables for new digits and plays an entry animation, and starts the
     * exit animation for digits not in [updated] anymore.
     *
     * The function return immediately, playing the animations in the background.
     *
     * Removed entries have to be [prune]d once the exit animation completes, [hasUnusedEntries] can
     * be used in a [snapshotFlow] to discover when it's time to do so.
     */
    fun updateDigits(updated: List<Digit>, scope: CoroutineScope) {
        val incoming = updated.minus(entries.map { it.digit }.toSet()).toList()
        val outgoing = entries.filterNot { entry -> updated.any { entry.digit == it } }.toList()

        entries.addAll(
            incoming.map {
                PinInputEntry(it, shapeAnimations).apply { scope.launch { animateAppearance() } }
            }
        )

        outgoing.forEach { entry -> scope.launch { entry.animateRemoval() } }

        entries.sortWith(compareBy { it.digit })
    }

    /**
     * Plays a staggered remove animation, and upon completion removes the [PinInputEntry]
     * composables.
     *
     * This function returns once the animation finished playing and the entries are removed.
     */
    suspend fun playClearAllAnimation() = coroutineScope {
        val entriesToRemove = entries.toList()
        entriesToRemove
            .mapIndexed { index, entry ->
                launch {
                    delay(shapeAnimations.dismissStaggerDelay * index)
                    entry.animateClearAllCollapse()
                }
            }
            .joinAll()

        // Remove all [PinInputEntry] composables for which the staggered remove animation was
        // played. Note that up to now, each PinInputEntry still occupied the full width.
        entries.removeAll(entriesToRemove)
    }

    /**
     * Whether there are [PinInputEntry] that can be removed from the composition since they were
     * fully animated out.
     */
    fun hasUnusedEntries(): Boolean {
        return entries.any { it.isUnused }
    }

    /** Remove all no longer visible [PinInputEntry]s from the composition. */
    fun prune() {
        entries.removeAll { it.isUnused }
    }
}

class PinInputEntry(val digit: Digit, val shapeAnimations: ShapeAnimations) {
    // horizontal space occupied, used to shift contents as individual digits are animated in/out
    private val entryWidth =
        Animatable(shapeAnimations.shapeSize, Dp.VectorConverter, label = "Width of pin ($digit)")
    // intrinsic width and height of the shape, used to collapse the shape during exit animations.
    private val shapeSize =
        Animatable(shapeAnimations.shapeSize, Dp.VectorConverter, label = "Size of pin ($digit)")

    /**
     * Whether the is fully animated out. When `true`, removing this from the composable won't have
     * visual effects.
     */
    val isUnused: Boolean
        get() {
            return entryWidth.targetValue == 0.dp && !entryWidth.isRunning
        }

    /** Animate the shape appearance by growing the entry width from 0.dp to the intrinsic width. */
    suspend fun animateAppearance() = coroutineScope {
        entryWidth.snapTo(0.dp)
        entryWidth.animateTo(shapeAnimations.shapeSize, shapeAnimations.inputShiftAnimationSpec)
    }

    /**
     * Animates shape disappearance by collapsing the shape and occupied horizontal space.
     *
     * Once complete, [isUnused] will return `true`.
     */
    suspend fun animateRemoval() = coroutineScope {
        awaitAll(
            async { entryWidth.animateTo(0.dp, shapeAnimations.inputShiftAnimationSpec) },
            async { shapeSize.animateTo(0.dp, shapeAnimations.deleteShapeSizeAnimationSpec) },
        )
    }

    /** Collapses the shape in place, while still holding on to the horizontal space. */
    suspend fun animateClearAllCollapse() = coroutineScope {
        shapeSize.animateTo(0.dp, shapeAnimations.clearAllShapeSizeAnimationSpec)
    }

    @Composable
    fun Content() {
        val animatedShapeSize by shapeSize.asState()
        val animatedEntryWidth by entryWidth.asState()
        val shape =
            if (lazyLoadPinShapeAnimations()) {
                rememberShapeAnimation(shapeAnimations.getShapeResId(digit.sequenceNumber))
            } else {
                shapeAnimations.getShapeToDot(digit.sequenceNumber)
            }

        val dotColor = MaterialTheme.colorScheme.onSurface
        val shapeHeight = shapeAnimations.shapeSize
        var atEnd by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { atEnd = true }
        if (shape is LoadableAnimation.Loaded) {
            Image(
                painter = rememberAnimatedVectorPainter(shape.animation, atEnd),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = ColorFilter.tint(dotColor),
                modifier =
                    Modifier.layout { measurable, _ ->
                        val shapeSizePx = animatedShapeSize.roundToPx()
                        val placeable =
                            measurable.measure(Constraints.fixed(shapeSizePx, shapeSizePx))

                        layout(animatedEntryWidth.roundToPx(), shapeHeight.roundToPx()) {
                            placeable.place(
                                ((animatedEntryWidth - animatedShapeSize) / 2f).roundToPx(),
                                ((shapeHeight - animatedShapeSize) / 2f).roundToPx(),
                            )
                        }
                    },
            )
        } else {
            Box(Modifier.size(shapeAnimations.shapeSize))
        }
    }
}

sealed interface LoadableAnimation {
    data object NotLoaded : LoadableAnimation

    data class Loaded(val animation: AnimatedImageVector) : LoadableAnimation
}

/** Animated Vector Drawables used to render the pin input. */
class ShapeAnimations(
    /** Width and height for all the animation images listed here. */
    val shapeSize: Dp,
    /** Transitions from the dot (●) to the circle (◦). Used for the hinting pin input only. */
    val dotToCircle: LoadableAnimation,
    /** Resource IDs for animations transitioning from nothing via a shape to the dot (●). */
    val shapes: List<Int>,
    /** Each of the animations transition from nothing via a shape to the dot (●). */
    private val shapesToDot: List<LoadableAnimation>? = null,
) {
    /**
     * Returns a transition from nothing via shape to the dot (●)., specific to the input position.
     */
    @Deprecated("Use getShapeResId when lazyLoadPinShapeAnimations is enabled")
    fun getShapeToDot(position: Int): LoadableAnimation {
        val list = shapesToDot ?: error("shapesToDot not initialized")
        return list[position.mod(list.size)]
    }

    /** Returns the animation resource ID specific to the input [position]. */
    fun getShapeResId(position: Int): Int {
        return shapes[position.mod(shapes.size)]
    }

    // spec: http://shortn/_DEhE3Xl2bi
    val dismissStaggerDelay = 33.milliseconds
    val inputShiftAnimationSpec = tween<Dp>(durationMillis = 250, easing = Easings.Standard)
    val deleteShapeSizeAnimationSpec =
        tween<Dp>(durationMillis = 200, easing = Easings.StandardDecelerate)
    val clearAllShapeSizeAnimationSpec = tween<Dp>(durationMillis = 450, easing = Easings.Legacy)
}

@Composable
private fun rememberShapeAnimation(@DrawableRes resourceId: Int): LoadableAnimation {
    val animation = AnimatedImageVector.animatedVectorResource(resourceId)
    return remember(animation) { LoadableAnimation.Loaded(animation) }
}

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

package com.android.systemui.notifications.ui.composable

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.launch

/**
 * Enables horizontal swipe-to-dismiss gestures on the media HUN.
 *
 * This modifier detects horizontal drags, translates the layout position horizontally, and snaps
 * the card back or animates it off-screen on touch release. It intercepts events during the
 * [PointerEventPass.Main] phase to allow child controls (like the music progress bar) to consume
 * touch events first.
 */
fun Modifier.mediaHunSwipeToDismiss(
    onDismissed: () -> Unit,
): Modifier = this then MediaHunSwipeToDismissElement(onDismissed)

private data class MediaHunSwipeToDismissElement(
    val onDismissed: () -> Unit
) : ModifierNodeElement<MediaHunSwipeToDismissNode>() {
    override fun create(): MediaHunSwipeToDismissNode {
        return MediaHunSwipeToDismissNode(onDismissed)
    }

    override fun update(node: MediaHunSwipeToDismissNode) {
        node.update(onDismissed)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "mediaHunSwipeToDismiss"
    }
}

private class MediaHunSwipeToDismissNode(
    var onDismissed: () -> Unit
) : DelegatingNode(), LayoutModifierNode {

    private var horizontalOffset by mutableFloatStateOf(0f)
    private var isDragging = false
    private var isAnimating = false

    init {
        delegate(SuspendingPointerInputModifierNode { mediaHunSwipeToDismissPointerInput() })
    }

    fun update(onDismissed: () -> Unit) {
        this.onDismissed = onDismissed
    }

    override fun onDetach() {
        super.onDetach()
        horizontalOffset = 0f
        isDragging = false
        isAnimating = false
    }

    /**
     * Translates the layout position of the media HUN horizontally based on drag gesture offset.
     */
    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.measuredWidth, placeable.measuredHeight) {
            placeable.place(horizontalOffset.roundToInt(), 0)
        }
    }

    /**
     * Snap back to center after cancelled  dismiss attempt.
     */
    private fun snapBackToCenter() {
        isAnimating = true
        coroutineScope.launch {
            try {
                val currentOffset = horizontalOffset
                if (currentOffset != 0f) {
                    Animatable(currentOffset).animateTo(
                        targetValue = 0f,
                        animationSpec = spring(),
                    ) {
                        horizontalOffset = value
                    }
                }
            } finally {
                isAnimating = false
            }
        }
    }

    /**
     * Animates HUN off-screen on swipe release.
     *
     * If the release velocity or position delta exceeds the dismissal thresholds, it animates the
     * card completely off-screen and invokes [onDismissed]. Otherwise, it springs it back to
     * center.
     */
    private fun animateRelease(
        velocityX: Float,
        currentOffset: Float,
        width: Float,
    ) {
        isAnimating = true
        coroutineScope.launch {
            try {
                val dismissThreshold = width * DISMISS_THRESHOLD_FRACTION
                val shouldDismiss =
                    abs(currentOffset) > dismissThreshold ||
                        (abs(velocityX) > VELOCITY_DISMISS_THRESHOLD &&
                            velocityX.sign == currentOffset.sign)

                if (shouldDismiss) {
                    val targetDest = if (currentOffset > 0) width else -width
                    Animatable(currentOffset).animateTo(
                        targetValue = targetDest,
                        initialVelocity = velocityX,
                        animationSpec = tween(durationMillis = 200)
                    ) {
                        horizontalOffset = value
                    }
                    onDismissed()
                } else {
                    Animatable(currentOffset).animateTo(
                        targetValue = 0f,
                        initialVelocity = velocityX,
                        animationSpec = spring()
                    ) {
                        horizontalOffset = value
                    }
                }
            } finally {
                isAnimating = false
            }
        }
    }

    /**
     * Monitors input pointer events during a gesture to determine axis lock (either horizontal
     * drag or vertical snooze).
     *
     * Tracks drag distances until a coordinate slop threshold is crossed. If a horizontal drag
     * locks first, it consumes drag changes and invokes [onDrag]. If a vertical gesture locks
     * first, or if a child component consumes the event, it aborts tracking.
     *
     * @return true if the gesture locked onto a horizontal dismiss swipe, false otherwise.
     */
    private suspend fun AwaitPointerEventScope.detectSwipeLock(
        downPointerId: PointerId,
        touchSlop: Float,
        velocityTracker: VelocityTracker,
        onDrag: (Offset) -> Unit,
    ): Boolean {
        var totalDragX = 0f
        var totalDragY = 0f
        var isVerticalGesture = false

        while (true) {
            val event = awaitPointerEvent(pass = PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == downPointerId } ?: break
            if (!change.pressed) break
            if (change.isConsumed) {
                break
            }

            velocityTracker.addPointerInputChange(change)
            val dragAmount = change.positionChange()
            totalDragX += dragAmount.x
            totalDragY += dragAmount.y

            if (!isDragging && !isVerticalGesture) {
                val absX = abs(totalDragX)
                val absY = abs(totalDragY)
                if (absX > touchSlop && absX > absY) {
                    isDragging = true
                } else if (absY > touchSlop && absY > absX) {
                    isVerticalGesture = true
                }
            }

            if (isDragging) {
                change.consume()
                onDrag(dragAmount)
            }

            if (isVerticalGesture) {
                return false
            }
        }
        return isDragging
    }

    /**
     * Intercepts horizontal swipes on default [PointerEventPass.Main] phase
     */
    private suspend fun PointerInputScope.mediaHunSwipeToDismissPointerInput() {
        val velocityTracker = VelocityTracker()
        val touchSlop = viewConfiguration.touchSlop

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (isAnimating) {
                return@awaitEachGesture
            }

            velocityTracker.resetTracking()
            velocityTracker.addPointerInputChange(down)
            isDragging = false

            var gestureCompleted = false
            try {
                detectSwipeLock(down.id, touchSlop, velocityTracker) { dragAmount ->
                    horizontalOffset += dragAmount.x
                }
                gestureCompleted = true
            } finally {
                if (!gestureCompleted && isDragging) {
                    isDragging = false
                    snapBackToCenter()
                }
            }

            if (isDragging) {
                animateRelease(
                    velocityX = velocityTracker.calculateVelocity().x,
                    currentOffset = horizontalOffset,
                    width = size.width.toFloat(),
                )
            }
        }
    }
}

// Matches values for notifications in [SwipeHelper.java]
private const val DISMISS_THRESHOLD_FRACTION = 0.6f
private const val VELOCITY_DISMISS_THRESHOLD = 1000f

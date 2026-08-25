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

package com.android.compose.gesture

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.overscroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScrollModifierNode
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.VelocityTracker1D
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.util.fastAll
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastForEach
import com.android.compose.modifiers.thenIf
import com.android.systemui.Flags
import kotlin.math.sign
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * A draggable that plays nicely with the nested scroll mechanism.
 *
 * This can be used whenever you need a draggable inside a scrollable or a draggable that contains a
 * scrollable.
 */
interface NestedDraggable {
    /**
     * Return whether we should start a drag given the pointer [change].
     *
     * This is called when the touch slop is reached. If this returns `true`, then the [change] will
     * be consumed and [onDragStarted] will be called. If this returns `false`, then the current
     * touch slop detection will be reset and restarted at the current
     * [change position][PointerInputChange.position].
     */
    fun shouldStartDrag(change: PointerInputChange): Boolean = true

    /**
     * Called when a drag is started in the given [position] (*before* dragging the touch slop) and
     * in the direction given by [sign], with the given number of [pointersDown] when the touch slop
     * was detected.
     */
    fun onDragStarted(
        position: Offset,
        sign: Float,
        pointersDown: Int,
        // TODO(b/382665591): Make this non-nullable.
        pointerType: PointerType?,
    ): Controller

    /**
     * Whether this draggable should consume any scroll amount with the given [sign] coming from a
     * nested scrollable.
     *
     * This is called whenever a nested scrollable does not consume some scroll amount. If this
     * returns `true`, then [onDragStarted] will be called, this draggable will have priority and
     * consume all future events during preScroll until the nested scroll is finished.
     */
    fun shouldConsumeNestedPostScroll(sign: Float): Boolean = true

    /**
     * Whether this draggable should consume any scroll amount with the given [sign] *before* it can
     * be consumed by a nested scrollable.
     *
     * This is called before a nested scrollable is able to consume that scroll amount. If this
     * returns `true`, then [onDragStarted] will be called, this draggable will have priority and
     * consume all future scroll events during preScroll until the nested scroll is finished.
     */
    fun shouldConsumeNestedPreScroll(sign: Float): Boolean = false

    interface Controller {
        /**
         * Whether this controller is ready to drag. [onDrag] will be called only if this returns
         * `true`, and any drag event will be ignored until then.
         *
         * This can for instance be used to wait for the content we are dragging to to be composed
         * before actually dragging, reducing perceivable jank at the beginning of a drag.
         */
        val isReadyToDrag: Boolean
            get() = true

        /**
         * Whether drags that were started from nested scrolls should be automatically
         * [stopped][onDragStopped] as soon as they don't consume the entire `delta` passed to
         * [onDrag].
         */
        val autoStopNestedDrags: Boolean
            get() = false

        /**
         * Drag by [delta] pixels.
         *
         * @return the consumed [delta]. Any non-consumed delta will be dispatched to the next
         *   nested scroll connection to be consumed by any composable above in the hierarchy. If
         *   the drag was performed on this draggable directly (instead of on a nested scrollable),
         *   any remaining delta will be used to overscroll this draggable.
         */
        fun onDrag(delta: Float): Float

        /**
         * Stop the current drag with the given [velocity].
         *
         * @param velocity the velocity of the drag when it stopped.
         * @param awaitFling a lambda that can be used to wait for the end of the full fling, i.e.
         *   wait for the end of the nested scroll fling or overscroll fling performed with the
         *   unconsumed velocity *after* this call to [onDragStopped] returned.
         * @return the consumed [velocity]. Any non-consumed velocity will be dispatched to the next
         *   nested scroll connection to be consumed by any composable above in the hierarchy. If
         *   the drag was performed on this draggable directly (instead of on a nested scrollable),
         *   any remaining velocity will be used to animate the overscroll of this draggable.
         */
        suspend fun onDragStopped(velocity: Float, awaitFling: suspend () -> Unit): Float
    }
}

/**
 * A draggable that supports nested scrolling and overscroll effects.
 *
 * @see NestedDraggable
 */
fun Modifier.nestedDraggable(
    draggable: NestedDraggable,
    orientation: Orientation,
    overscrollEffect: OverscrollEffect? = null,
    enabled: Boolean = true,
    nestedDragsEnabled: Boolean = true,
): Modifier {
    return this.thenIf(overscrollEffect != null) { Modifier.overscroll(overscrollEffect) }
        .then(
            NestedDraggableElement(
                draggable,
                orientation,
                overscrollEffect,
                enabled,
                nestedDragsEnabled,
            )
        )
}

private data class NestedDraggableElement(
    private val draggable: NestedDraggable,
    private val orientation: Orientation,
    private val overscrollEffect: OverscrollEffect?,
    private val enabled: Boolean,
    private val nestedDragsEnabled: Boolean,
) : ModifierNodeElement<NestedDraggableRootNode>() {
    override fun create(): NestedDraggableRootNode {
        return NestedDraggableRootNode(
            draggable,
            orientation,
            overscrollEffect,
            enabled,
            nestedDragsEnabled,
        )
    }

    override fun update(node: NestedDraggableRootNode) {
        node.update(draggable, orientation, overscrollEffect, enabled, nestedDragsEnabled)
    }
}

/**
 * A root node on top of [NestedDraggableNode] so that no [PointerInputModifierNode] is installed
 * when this draggable is disabled.
 */
internal class NestedDraggableRootNode(
    draggable: NestedDraggable,
    orientation: Orientation,
    overscrollEffect: OverscrollEffect?,
    enabled: Boolean,
    nestedDragsEnabled: Boolean,
) : DelegatingNode() {
    private var delegateNode =
        if (enabled) create(draggable, orientation, overscrollEffect, nestedDragsEnabled) else null

    fun update(
        draggable: NestedDraggable,
        orientation: Orientation,
        overscrollEffect: OverscrollEffect?,
        enabled: Boolean,
        nestedDragsEnabled: Boolean,
    ) {
        // Disabled.
        if (!enabled) {
            delegateNode?.let { undelegate(it) }
            delegateNode = null
            return
        }

        // Disabled => Enabled.
        val nullableDelegate = delegateNode
        if (nullableDelegate == null) {
            delegateNode = create(draggable, orientation, overscrollEffect, nestedDragsEnabled)
            return
        }

        // Enabled => Enabled (update).
        nullableDelegate.update(draggable, orientation, overscrollEffect, nestedDragsEnabled)
    }

    private fun create(
        draggable: NestedDraggable,
        orientation: Orientation,
        overscrollEffect: OverscrollEffect?,
        nestedDragsEnabled: Boolean,
    ): NestedDraggableNode {
        return delegate(
            NestedDraggableNode(draggable, orientation, overscrollEffect, nestedDragsEnabled)
        )
    }
}

private class NestedDraggableNode(
    private var draggable: NestedDraggable,
    override var orientation: Orientation,
    private var overscrollEffect: OverscrollEffect?,
    private var nestedDragsEnabled: Boolean,
) :
    DelegatingNode(),
    PointerInputModifierNode,
    NestedScrollConnection,
    CompositionLocalConsumerModifierNode,
    OrientationAware {
    private val nestedScrollDispatcher = NestedScrollDispatcher()
    private val trackNonDragScroll =
        delegate(SuspendingPointerInputModifierNode { trackNonDragScroll() })
    private val trackDownPositionDelegate =
        delegate(SuspendingPointerInputModifierNode { trackDownPosition() })
    private val detectDragsDelegate = delegate(SuspendingPointerInputModifierNode { detectDrags() })
    private val detectPansDelegate =
        if (Flags.nesteddraggableTouchpadPanDrags()) {
            delegate(SuspendingPointerInputModifierNode { detectPans() })
        } else {
            null
        }

    /** The controller created by the nested scroll logic (and *not* the drag logic). */
    private var nestedScrollController: NestedScrollController? = null

    /**
     * The last pointer which was the first down since the last time all pointers were up.
     *
     * This is use to track the started position of a drag started on a nested scrollable.
     */
    private var lastFirstDown: Offset? = null

    /**
     * The last pointer position where a touchpad pan was started.
     *
     * This is intentionally not reset to null when a pan gesture ends, so if a nested scroll event
     * arrives *after* PanEnd (similar to b/382665591 for touch drags), the position of the previous
     * pan start is still known.
     */
    private var lastPanStartPosition: Offset? = null

    private var lastEventWasScrollWheel: Boolean = false
    private var lastEventWasTouchpadPan: Boolean = false

    /** The pointers currently down, in order of which they were done and mapping to their type. */
    private val pointersDown = linkedMapOf<PointerId, PointerType>()

    /** Whether the next drag event should be ignored. */
    private var ignoreNextDrag = false

    init {
        delegate(nestedScrollModifierNode(this, nestedScrollDispatcher))
    }

    override fun onDetach() {
        nestedScrollController?.ensureOnDragStoppedIsCalled()
        nestedScrollController = null
    }

    fun update(
        draggable: NestedDraggable,
        orientation: Orientation,
        overscrollEffect: OverscrollEffect?,
        nestedDragsEnabled: Boolean,
    ) {
        this.draggable = draggable
        this.orientation = orientation
        this.overscrollEffect = overscrollEffect
        this.nestedDragsEnabled = nestedDragsEnabled

        trackNonDragScroll.resetPointerInputHandler()
        trackDownPositionDelegate.resetPointerInputHandler()
        detectDragsDelegate.resetPointerInputHandler()
        detectPansDelegate?.resetPointerInputHandler()

        nestedScrollController?.ensureOnDragStoppedIsCalled()
        nestedScrollController = null
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        trackNonDragScroll.onPointerEvent(pointerEvent, pass, bounds)
        trackDownPositionDelegate.onPointerEvent(pointerEvent, pass, bounds)
        detectDragsDelegate.onPointerEvent(pointerEvent, pass, bounds)
        detectPansDelegate?.onPointerEvent(pointerEvent, pass, bounds)
    }

    override fun onCancelPointerInput() {
        trackNonDragScroll.onCancelPointerInput()
        trackDownPositionDelegate.onCancelPointerInput()
        detectDragsDelegate.onCancelPointerInput()
        detectPansDelegate?.onCancelPointerInput()
    }

    /*
     * ======================================
     * ===== Pointer input (drag) logic =====
     * ======================================
     */

    private suspend fun PointerInputScope.detectDrags() {
        // Lazily create the velocity tracker when the pointer input restarts.
        val velocityTracker = VelocityTracker()

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var overSlop = 0f
            val onTouchSlopReached = { change: PointerInputChange, over: Float ->
                if (draggable.shouldStartDrag(change)) {
                    change.consume()
                    overSlop = over
                }

                // If shouldStartDrag() returned false, then we didn't consume the event and
                // awaitTouchSlopOrCancellation() will reset the touch slop detector so that the
                // user has to drag by at least the touch slop again.
            }

            suspend fun AwaitPointerEventScope.awaitTouchSlopOrCancellation(
                pointerId: PointerId
            ): PointerInputChange? {
                return when (orientation) {
                    Orientation.Horizontal ->
                        awaitHorizontalTouchSlopOrCancellation(pointerId, onTouchSlopReached)
                    Orientation.Vertical ->
                        awaitVerticalTouchSlopOrCancellation(pointerId, onTouchSlopReached)
                }
            }

            var drag = awaitTouchSlopOrCancellation(down.id)
            var isGesturePickupEvent = false

            if (Flags.nesteddraggableGesturePickup()) {
                // If the pointer is still down, keep reading events in case we need to pick up the
                // gesture.
                while (drag == null && currentEvent.changes.fastAny { it.pressed }) {
                    var event: PointerEvent
                    do {
                        // Use final pass so we only pick up a gesture if it was really ignored by
                        // everyone else.
                        event = awaitPointerEvent(pass = PointerEventPass.Final)
                    } while (
                        event.changes.fastAny { it.pressed } &&
                            (event.changes.fastAny { it.isConsumed } ||
                                // TODO(b/524162966): Remove once b/524163413 is fixed.
                                // Compose now propagates 0-delta events (e.g. to improve velocity
                                // tracking). These events must be ignored (staying in the loop) to
                                // prevent exiting the loop prematurely when no movement occurred.
                                // See aosp/4050614 (internal: ag/40191407) for details.
                                event.changes.fastAll { it.positionChange().toFloat() == 0f })
                    )

                    // An event was not consumed and there's still a pointer in the screen.
                    if (event.changes.fastAny { it.pressed }) {
                        isGesturePickupEvent = true
                        // Await touch slop again, using the initial down as starting point.
                        // For most cases this should return immediately since we probably moved
                        // far enough from the initial down event.
                        val initialPositionChange =
                            (event.changes.firstOrNull()?.position ?: Offset.Zero) - down.position
                        drag =
                            awaitPointerSlopOrCancellation(
                                pointerId = down.id,
                                pointerType = down.type,
                                orientation = orientation,
                                initialPositionChange = initialPositionChange,
                            ) { change: PointerInputChange, over: Offset ->
                                onTouchSlopReached(change, over.toFloat())
                            }

                        // If the gesture pickup failed (e.g., the pointer was lifted or another
                        // gesture consumed the event), ensure any pending nested scroll state is
                        // cleanly terminated to prevent stuck transitions.
                        if (drag == null) {
                            nestedScrollController?.ensureOnDragStoppedIsCalled()
                            nestedScrollController = null
                        }
                    }
                }
            }

            if (drag != null) {
                velocityTracker.resetTracking()
                val sign =
                    if (Flags.nesteddraggableGesturePickup()) {
                        // Check the direction of the latest movement.
                        val latestMovementSign = drag.positionChangeIgnoreConsumed().toFloat().sign

                        // During a gesture pickup, the latest event might not have moved in the
                        // current orientation. If so, fallback to the total distance from the
                        // initial position.
                        if (latestMovementSign == 0f && isGesturePickupEvent) {
                            (drag.position.toFloat() - down.position.toFloat()).sign
                        } else {
                            latestMovementSign
                        }
                    } else {
                        drag.positionChangeIgnoreConsumed().toFloat().sign
                    }
                check(sign != 0f) {
                    buildString {
                        append("sign is equal to 0 ")
                        append("touchSlop ${currentValueOf(LocalViewConfiguration).touchSlop} ")
                        append("down.position ${down.position} ")
                        append("drag.position ${drag.position} ")
                        append("drag.previousPosition ${drag.previousPosition}")
                        if (Flags.nesteddraggableGesturePickup()) {
                            append("isGesturePickupEvent $isGesturePickupEvent")
                        }
                    }
                }

                check(pointersDown.size > 0) { "pointersDown is empty" }
                val controller =
                    draggable.onDragStarted(
                        down.position,
                        sign,
                        pointersDown.size.coerceAtLeast(1),
                        drag.type,
                    )
                if (overSlop != 0f) {
                    onTouchDrag(controller, drag, overSlop, velocityTracker)
                }

                // If a drag was started, we cancel any other drag started by a nested scrollable.
                //
                // Note: we cancel the nested drag here *after* starting the new drag so that in the
                // STL case, the cancelled drag will not change the current scene of the STL.
                nestedScrollController?.ensureOnDragStoppedIsCalled()
                nestedScrollController = null

                val isSuccessful =
                    try {
                        val onDrag = { change: PointerInputChange ->
                            onTouchDrag(
                                controller,
                                change,
                                change.positionChange().toFloat(),
                                velocityTracker,
                            )
                            change.consume()
                        }

                        if (Flags.nesteddraggableGesturePickup()) {
                            drag(drag.id, onDrag)
                        } else {
                            when (orientation) {
                                Orientation.Horizontal -> horizontalDrag(drag.id, onDrag)
                                Orientation.Vertical -> verticalDrag(drag.id, onDrag)
                            }
                        }
                    } catch (t: Throwable) {
                        onDragStopped(controller, Velocity.Zero)
                        throw t
                    }

                if (isSuccessful) {
                    val maxVelocity = currentValueOf(LocalViewConfiguration).maximumFlingVelocity
                    val velocity =
                        velocityTracker.calculateVelocity(Velocity(maxVelocity, maxVelocity))
                    onDragStopped(controller, velocity)
                } else {
                    onDragStopped(controller, Velocity.Zero)
                }
            }
        }
    }

    private fun onTouchDrag(
        controller: NestedDraggable.Controller,
        change: PointerInputChange,
        delta: Float,
        velocityTracker: VelocityTracker,
    ) {
        velocityTracker.addPointerInputChange(change)
        onDrag(controller, delta)
    }

    private fun onDrag(controller: NestedDraggable.Controller, delta: Float) {
        if (shouldIgnoreDrag(controller)) return

        scrollWithOverscroll(delta.toOffset()) { deltaFromOverscroll ->
            scrollWithNestedScroll(deltaFromOverscroll) { deltaFromNestedScroll ->
                controller.onDrag(deltaFromNestedScroll.toFloat()).toOffset()
            }
        }
    }

    private fun shouldIgnoreDrag(controller: NestedDraggable.Controller): Boolean {
        return when {
            !controller.isReadyToDrag -> {
                // The controller is not ready yet, so we are waiting for an expensive frame to be
                // composed. We should ignore this drag and the next one, given that the first delta
                // after an expensive frame will be large.
                ignoreNextDrag = true
                true
            }
            ignoreNextDrag -> {
                ignoreNextDrag = false
                true
            }
            else -> false
        }
    }

    private fun onDragStopped(controller: NestedDraggable.Controller, velocity: Velocity) {
        // We launch in the scope of the dispatcher if possible so that the fling is not cancelled
        // if this node is removed right after onDragStopped() is called.
        val activeScope =
            if (nestedScrollDispatcher.coroutineScope.isActive) {
                nestedScrollDispatcher.coroutineScope
            } else {
                coroutineScope
            }

        activeScope.launch {
            val flingCompletable = CompletableDeferred<Unit>()
            try {
                flingWithOverscroll(velocity) { velocityFromOverscroll ->
                    flingWithNestedScroll(velocityFromOverscroll) { velocityFromNestedScroll ->
                        controller
                            .onDragStopped(
                                velocityFromNestedScroll.toFloat(),
                                awaitFling = { flingCompletable.await() },
                            )
                            .toVelocity()
                    }
                }
            } finally {
                flingCompletable.complete(Unit)
            }
        }
    }

    private fun scrollWithOverscroll(delta: Offset, performScroll: (Offset) -> Offset): Offset {
        val effect = overscrollEffect
        return if (effect != null) {
            effect.applyToScroll(delta, source = NestedScrollSource.UserInput) { performScroll(it) }
        } else {
            performScroll(delta)
        }
    }

    private fun scrollWithNestedScroll(delta: Offset, performScroll: (Offset) -> Offset): Offset {
        val preConsumed =
            nestedScrollDispatcher.dispatchPreScroll(
                available = delta,
                source = NestedScrollSource.UserInput,
            )
        val available = delta - preConsumed
        val consumed = performScroll(available)
        val left = available - consumed
        val postConsumed =
            nestedScrollDispatcher.dispatchPostScroll(
                consumed = consumed,
                available = left,
                source = NestedScrollSource.UserInput,
            )
        return consumed + preConsumed + postConsumed
    }

    private suspend fun flingWithOverscroll(
        velocity: Velocity,
        performFling: suspend (Velocity) -> Velocity,
    ): Velocity {
        val effect = overscrollEffect
        return flingWithOverscroll(effect, velocity, performFling)
    }

    private suspend fun flingWithOverscroll(
        overscrollEffect: OverscrollEffect?,
        velocity: Velocity,
        performFling: suspend (Velocity) -> Velocity,
    ): Velocity {
        // Make sure we only use the velocity in this draggable orientation.
        val orientationVelocity = velocity.toFloat().toVelocity()
        return if (overscrollEffect != null) {
            overscrollEffect.applyToFling(orientationVelocity) { performFling(it) }

            // Effects always consume the whole velocity.
            velocity
        } else {
            performFling(orientationVelocity)
        }
    }

    private suspend fun flingWithNestedScroll(
        velocity: Velocity,
        performFling: suspend (Velocity) -> Velocity,
    ): Velocity {
        val preConsumed = nestedScrollDispatcher.dispatchPreFling(available = velocity)
        val available = velocity - preConsumed
        val consumed = performFling(available)
        val left = available - consumed
        val postConsumed =
            nestedScrollDispatcher.dispatchPostFling(consumed = consumed, available = left)
        return preConsumed + consumed + postConsumed
    }

    private suspend fun PointerInputScope.detectPans() {
        val velocityTracker = DifferentialVelocityTracker()

        val currentContext = currentCoroutineContext()
        awaitPointerEventScope {
            while (currentContext.isActive) {
                val panStart = awaitPanStart()
                lastPanStartPosition = panStart.position

                val onPanDragDetected = { change: PointerInputChange ->
                    if (draggable.shouldStartDrag(change)) {
                        change.consume()
                    }

                    // If shouldStartDrag() returned false, then we didn't consume the event and
                    // awaitPanStarted will continue detection.
                }

                var panEnded = false
                var drag =
                    awaitPanDragOrCancellation(
                        orientation,
                        onPanDragDetected,
                        onPanEnd = { panEnded = true },
                    )

                velocityTracker.resetTracking()
                var isGesturePickupEvent = false
                var deltaSumSincePanStart = Offset.Zero

                while (drag == null && !panEnded) {
                    // This NestedDraggable is watching pointer events to wait if it should pick up
                    // a gesture that a child stops handling (e.g. when leaves the composition).
                    // Note that this NestedDraggable could already be receiving scroll deltas
                    // from that child through NestedScrollConnection.
                    var event: PointerEvent
                    do {
                        // Use final pass so we only pick up a gesture if it was really ignored by
                        // everyone else.
                        event = awaitPointerEvent(pass = PointerEventPass.Final)

                        if (event.type == PointerEventType.PanMove) {
                            val change = event.changes.firstOrNull() ?: continue
                            deltaSumSincePanStart += totalPanDragDelta(change, velocityTracker)
                        }
                    } while (
                        event.type != PointerEventType.PanEnd &&
                            (event.changes.fastAny { it.isConsumed } ||
                                event.changes.fastAll { it.panOffset.toFloat() == 0f })
                    )

                    if (event.type == PointerEventType.PanEnd) {
                        break
                    }

                    // The pan gesture is still in progress and an event has been encountered
                    // which was not consumed
                    isGesturePickupEvent = true
                    drag =
                        awaitPanDragOrCancellation(
                            orientation,
                            onPanDragDetected,
                            onPanEnd = { panEnded = true },
                        )
                    if (drag == null) {
                        // If the gesture pickup failed, ensure any pending nested scroll state
                        // is cleanly terminated to prevent stuck transitions.
                        nestedScrollController?.ensureOnDragStoppedIsCalled()
                        nestedScrollController = null
                    }
                }

                if (drag == null) {
                    continue
                }

                val curDelta = totalPanDragDelta(drag, velocityTracker)
                val latestMovementSign = curDelta.toFloat().sign
                val sign =
                    if (isGesturePickupEvent) {
                        // During a gesture pickup, the latest event might not have moved in the
                        // current orientation. If so, fallback to the total pan delta from pan
                        // gesture start.
                        if (latestMovementSign != 0f) {
                            latestMovementSign
                        } else {
                            deltaSumSincePanStart.toFloat().sign
                        }
                    } else {
                        latestMovementSign
                    }

                check(sign != 0f) { "pan initial delta sign is equal to 0" }

                val controller =
                    draggable.onDragStarted(
                        panStart.position,
                        sign,
                        pointersDown = 1,
                        PointerType.Mouse,
                    )
                val initialDeltaToReport =
                    if (isGesturePickupEvent) deltaSumSincePanStart + curDelta else curDelta
                onDrag(controller, initialDeltaToReport.toFloat())

                // If a drag was started, we cancel any other drag started by a nested scrollable.
                //
                // Note: we cancel the nested drag here *after* starting the new drag so that in
                // the STL case, the cancelled drag will not change the current scene of the STL.
                nestedScrollController?.ensureOnDragStoppedIsCalled()
                nestedScrollController = null

                val isSuccessful =
                    try {
                        panDrag { change: PointerInputChange ->
                            val delta = totalPanDragDelta(change, velocityTracker)
                            onDrag(controller, delta.toFloat())
                            change.consume()
                        }
                    } catch (t: Throwable) {
                        onDragStopped(controller, Velocity.Zero)
                        throw t
                    }

                if (isSuccessful) {
                    val maxVelocity = currentValueOf(LocalViewConfiguration).maximumFlingVelocity
                    val velocity =
                        velocityTracker.calculateVelocity(Velocity(maxVelocity, maxVelocity))
                    onDragStopped(controller, velocity)
                } else {
                    onDragStopped(controller, Velocity.Zero)
                }
            }
        }
    }

    // Compose fills the `panOffset` with `(MotionEvent.AXIS_GESTURE_SCROLL_X_DISTANCE,
    // MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE)`. NestedDraggable reports "dragDelta" as if a
    // finger was moved on the touchscreen. For vertical orientation (chosen as an example), moving
    // a finger *up* means scrolling *down*, so `panOffset`'s y component will be negative.
    // However, `dragDelta` should be positive (as the corresponding touchscreen finger movement
    // would be up).
    //
    // Note that the system respects the setting `Settings.System#TOUCHPAD_NATURAL_SCROLLING`
    // - `Settings.System#TOUCHPAD_NATURAL_SCROLLING` enabled (default):
    //    Panning two fingers up means:
    //    - scroll down, i.e. panOffset.y < 0
    //    - resulting vertical dragDelta > 0
    // - `Settings.System#TOUCHPAD_NATURAL_SCROLLING` disabled:
    //    Panning two fingers up means:
    //    - scroll up, i.e. panOffset.y > 0
    //    - resulting vertical dragDelta < 0
    private fun panOffsetToDragDelta(panOffset: Offset): Offset = -panOffset

    private fun totalPanDragDelta(
        change: PointerInputChange,
        velocityTracker: DifferentialVelocityTracker? = null,
    ): Offset {
        var deltaSum: Offset = Offset.Zero

        change.historical.fastForEach { historicalChange ->
            val delta = panOffsetToDragDelta(historicalChange.panOffset)
            deltaSum += delta
            velocityTracker?.addDelta(historicalChange.uptimeMillis, delta)
        }

        val delta = panOffsetToDragDelta(change.panOffset)
        deltaSum += delta
        velocityTracker?.addDelta(change.uptimeMillis, delta)
        return deltaSum
    }

    /*
     * ===============================
     * ===== Nested scroll logic =====
     * ===============================
     */

    private suspend fun PointerInputScope.trackNonDragScroll() {
        awaitEachGesture {
            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
            lastEventWasScrollWheel = event.type == PointerEventType.Scroll
            if (Flags.nesteddraggableTouchpadPanDrags()) {
                lastEventWasTouchpadPan =
                    event.type == PointerEventType.PanStart ||
                        event.type == PointerEventType.PanMove
            }
        }
    }

    private suspend fun PointerInputScope.trackDownPosition() {
        awaitEachGesture {
            try {
                val down = awaitFirstDown(requireUnconsumed = false)
                lastFirstDown = down.position
                pointersDown[down.id] = down.type

                do {
                    awaitPointerEvent().changes.forEach { change ->
                        when {
                            change.changedToDownIgnoreConsumed() -> {
                                pointersDown[change.id] = change.type
                            }
                            change.changedToUpIgnoreConsumed() -> pointersDown.remove(change.id)
                        }
                    }
                } while (pointersDown.size > 0)
            } finally {
                pointersDown.clear()
            }
        }
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val sign = available.toFloat().sign
        maybeCreateNewController(
            sign = sign,
            condition = {
                source == NestedScrollSource.UserInput &&
                    draggable.shouldConsumeNestedPreScroll(sign)
            },
        )
        val controller = nestedScrollController ?: return Offset.Zero
        return scrollWithOverscroll(controller, available)
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source == NestedScrollSource.SideEffect) {
            return Offset.Zero
        }

        val offset = available.toFloat()
        if (offset == 0f) {
            return Offset.Zero
        }

        val sign = offset.sign
        maybeCreateNewController(
            sign,
            condition = { draggable.shouldConsumeNestedPostScroll(sign) },
        )
        val controller = nestedScrollController ?: return Offset.Zero
        return scrollWithOverscroll(controller, available)
    }

    private fun maybeCreateNewController(sign: Float, condition: () -> Boolean) {
        if (
            !nestedDragsEnabled ||
                nestedScrollController != null ||
                lastEventWasScrollWheel ||
                (lastFirstDown == null && !lastEventWasTouchpadPan) ||
                (Flags.nesteddraggableTouchpadPanDrags() &&
                    lastPanStartPosition == null &&
                    lastEventWasTouchpadPan) ||
                !condition()
        ) {
            return
        }

        val pointersDownCount: Int
        val pointerType: PointerType?
        val startedPosition: Offset
        if (Flags.nesteddraggableTouchpadPanDrags() && lastEventWasTouchpadPan) {
            pointersDownCount = 1
            pointerType = PointerType.Mouse
            startedPosition = checkNotNull(lastPanStartPosition)
        } else {
            // TODO(b/382665591): Ensure that there is at least one pointer down.
            pointersDownCount = pointersDown.size.coerceAtLeast(1)
            pointerType = pointersDown.entries.firstOrNull()?.value
            startedPosition = checkNotNull(lastFirstDown)
        }

        nestedScrollController =
            NestedScrollController(
                overscrollEffect,
                draggable.onDragStarted(startedPosition, sign, pointersDownCount, pointerType),
            )
    }

    private fun scrollWithOverscroll(controller: NestedScrollController, offset: Offset): Offset {
        if (shouldIgnoreDrag(controller.controller)) return offset

        return scrollWithOverscroll(offset) { delta ->
            val available = delta.toFloat()
            val consumed = controller.controller.onDrag(available)
            if (controller.controller.autoStopNestedDrags && consumed != available) {
                // with autoStopNestedDrags ensure that onDragStopped is called immediately:
                // In case where the onDrag does not consume the full available delta, since its
                // hitting the end, but a new overdrag drag is started with the remainder, this
                // ensures the controller sees the stop before the new start.
                controller.ensureOnDragStoppedIsCalled(start = CoroutineStart.UNDISPATCHED)
                this.nestedScrollController = null
            }

            consumed.toOffset()
        }
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val controller = nestedScrollController ?: return Velocity.Zero
        nestedScrollController = null

        return nestedScrollDispatcher.coroutineScope
            .async { controller.flingWithOverscroll(available) }
            .await()
    }

    private inner class NestedScrollController(
        private val overscrollEffect: OverscrollEffect?,
        val controller: NestedDraggable.Controller,
    ) {
        fun ensureOnDragStoppedIsCalled(start: CoroutineStart = CoroutineStart.DEFAULT) {
            nestedScrollDispatcher.coroutineScope.launch(start = start) {
                flingWithOverscroll(Velocity.Zero)
            }
        }

        suspend fun flingWithOverscroll(velocity: Velocity): Velocity {
            val flingCompletable = CompletableDeferred<Unit>()
            return try {
                flingWithOverscroll(overscrollEffect, velocity) {
                    controller
                        .onDragStopped(it.toFloat(), awaitFling = { flingCompletable.await() })
                        .toVelocity()
                }
            } finally {
                flingCompletable.complete(Unit)
            }
        }
    }
}

/** A 2D VelocityTracker which assumes differential input. */
private class DifferentialVelocityTracker {
    private val xVelocityTracker = VelocityTracker1D(isDataDifferential = true)
    private val yVelocityTracker = VelocityTracker1D(isDataDifferential = true)

    fun addDelta(timeMillis: Long, delta: Offset) {
        xVelocityTracker.addDataPoint(timeMillis, delta.x)
        yVelocityTracker.addDataPoint(timeMillis, delta.y)
    }

    fun calculateVelocity(maximumVelocity: Velocity): Velocity {
        val velocityX = xVelocityTracker.calculateVelocity(maximumVelocity.x)
        val velocityY = yVelocityTracker.calculateVelocity(maximumVelocity.y)
        return Velocity(velocityX, velocityY)
    }

    fun resetTracking() {
        xVelocityTracker.resetTracking()
        yVelocityTracker.resetTracking()
    }
}

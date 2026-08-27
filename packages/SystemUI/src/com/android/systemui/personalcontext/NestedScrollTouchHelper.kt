/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.personalcontext

import android.service.personalcontext.embedded.InsightSurfaceClientInfo
import android.util.Log
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.View.SCROLL_AXIS_HORIZONTAL
import android.view.View.SCROLL_AXIS_NONE
import android.view.View.SCROLL_AXIS_VERTICAL
import android.view.ViewConfiguration
import android.view.ViewGroup
import kotlin.math.abs

/**
 * Helper class that contains logic for sending nested scrolling events to the visualizer client.
 *
 * Users of this class should delegate [dispatchTouchEvent] to this class.
 *
 * @param hostView The container view hosting the content.
 * @param clientInfo Information about the visualizer client.
 * @param canHostScrollHorizontally Callback returning true if [hostView] can scroll horizontally in
 *   the given direction (negative to scroll left, positive to scroll right), following the contract
 *   of [View.canScrollHorizontally].
 */
class NestedScrollTouchHelper(
    private val hostView: ViewGroup,
    private var clientInfo: InsightSurfaceClientInfo,
    private val canHostScrollHorizontally: (direction: Int) -> Boolean,
) {
    private val viewConfig = ViewConfiguration.get(hostView.context)
    private val touchSlop = viewConfig.scaledTouchSlop
    private val minFlingVelocity = viewConfig.scaledMinimumFlingVelocity
    private val maxFlingVelocity = viewConfig.scaledMaximumFlingVelocity

    private val shouldHorizontalNestedScroll: Boolean
        get() = (clientInfo.nestedScrollAxes and SCROLL_AXIS_HORIZONTAL) != 0

    private val shouldVerticalNestedScroll: Boolean
        get() = (clientInfo.nestedScrollAxes and SCROLL_AXIS_VERTICAL) != 0

    private var lockedAxis = SCROLL_AXIS_NONE
    private var isNestedScrollingToClient = false
    private var touchedScrollableChild: View? = null
    private var velocityTracker: VelocityTracker? = null
    private var activePointerId = MotionEvent.INVALID_POINTER_ID

    private var downTouchX = 0f
    private var downTouchY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    /** Updates the active client info to reflect dynamic property changes (e.g. scroll axes). */
    fun onClientInfoUpdated(newClientInfo: InsightSurfaceClientInfo) {
        this.clientInfo = newClientInfo
    }

    /**
     * Intercepts touch event dispatching to manage single-axis nested scroll gestures.
     *
     * @param ev The motion event being dispatched.
     * @param superDispatch The fallback dispatch action (e.g. `super.dispatchTouchEvent(ev)`).
     */
    fun dispatchTouchEvent(
        ev: MotionEvent,
        superDispatch: (MotionEvent) -> Boolean = { true },
    ): Boolean {
        if (velocityTracker == null) {
            velocityTracker = VelocityTracker.obtain()
        }

        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            velocityTracker?.clear()
            activePointerId = ev.getPointerId(0)
        }

        recordMovement(ev)

        val wasNestedScrolling = isNestedScrollingToClient

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val rawX = ev.getRawX(0)
                val rawY = ev.getRawY(0)
                downTouchX = rawX
                downTouchY = rawY
                lastTouchX = rawX
                lastTouchY = rawY
                lockedAxis = SCROLL_AXIS_NONE
                isNestedScrollingToClient = false
                val point = floatArrayOf(ev.x, ev.y)
                touchedScrollableChild = findScrollableChildAt(hostView, point)

                superDispatch(ev)
                // Always return true on ACTION_DOWN so hostView receives subsequent ACTION_MOVE
                // and ACTION_UP events to perform nested scroll gesture arbitration.
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // Dispatch to super first so the host ViewGroup maintains pointer bookkeeping, but
                // still return true if the gesture is currently nested scrolling.
                return superDispatch(ev) || isNestedScrollingToClient
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val upIndex = ev.actionIndex
                if (ev.getPointerId(upIndex) == activePointerId) {
                    // Active pointer was lifted. Pick another pointer and re-seed last coordinates
                    // without emitting a scroll delta so the scroll continues smoothly.
                    val newIndex = if (upIndex == 0) 1 else 0
                    activePointerId = ev.getPointerId(newIndex)
                    lastTouchX = ev.getRawX(newIndex)
                    lastTouchY = ev.getRawY(newIndex)
                }

                // Dispatch to super first so the host ViewGroup maintains pointer bookkeeping, but
                // still return true if the gesture is currently nested scrolling.
                return superDispatch(ev) || isNestedScrollingToClient
            }

            MotionEvent.ACTION_MOVE -> {
                val pointerIndex = ev.findPointerIndex(activePointerId)
                if (pointerIndex == -1) {
                    // Dispatch to super first so the host ViewGroup maintains pointer bookkeeping,
                    // but still return true if the gesture is currently nested scrolling.
                    return superDispatch(ev) || isNestedScrollingToClient
                }

                val rawX = ev.getRawX(pointerIndex)
                val rawY = ev.getRawY(pointerIndex)

                val dx = rawX - lastTouchX
                val dy = rawY - lastTouchY
                val totalDx = rawX - downTouchX
                val totalDy = rawY - downTouchY
                lastTouchX = rawX
                lastTouchY = rawY

                // Determine and lock the gesture axis once touch slop is crossed
                if (lockedAxis == SCROLL_AXIS_NONE) {
                    if (abs(totalDx) > touchSlop && abs(totalDx) >= abs(totalDy)) {
                        lockedAxis = SCROLL_AXIS_HORIZONTAL
                    } else if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx)) {
                        lockedAxis = SCROLL_AXIS_VERTICAL
                    }
                }

                if (lockedAxis == SCROLL_AXIS_HORIZONTAL && shouldHorizontalNestedScroll) {
                    handleNestedScroll(dx, canHostScrollHorizontally)
                } else if (lockedAxis == SCROLL_AXIS_VERTICAL && shouldVerticalNestedScroll) {
                    handleNestedScroll(dy) { direction ->
                        touchedScrollableChild?.canScrollVertically(direction) == true
                    }
                }

                if (!wasNestedScrolling && isNestedScrollingToClient) {
                    // Gesture just transitioned to nested scrolling: send ACTION_CANCEL to child
                    // views so they reset pressed/highlight states and don't receive further moves.
                    val cancelEvent =
                        MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                    superDispatch(cancelEvent)
                    cancelEvent.recycle()
                    return true
                }

                // Short-circuit when nested scrolling is active: children have already been sent
                // ACTION_CANCEL. Avoid dispatching to super to prevent unwanted fallback to the
                // host View's onTouchEvent.
                return isNestedScrollingToClient || superDispatch(ev)
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                val velocity =
                    if (ev.actionMasked == MotionEvent.ACTION_UP && wasNestedScrolling) {
                        computeFlingVelocity()
                    } else {
                        0f
                    }

                stopNestedScroll(velocity)
                resetTouchState()

                // Short-circuit when gesture was nested scrolling: children were already sent
                // ACTION_CANCEL during MOVE, so avoid dispatching ACTION_UP to super to prevent
                // triggering clicks or host View touch handling.
                return wasNestedScrolling || superDispatch(ev)
            }
        }

        return superDispatch(ev)
    }

    /**
     * Records the [MotionEvent] in physical screen coordinates (rawX, rawY) into [velocityTracker]
     * so velocity calculation remains invariant to surface displacement.
     */
    private fun recordMovement(ev: MotionEvent) {
        val tracker = velocityTracker ?: return
        // Use screen coordinates as the deltas in the MotionEvent may not be accurate since the
        // view containing the visualization has to manually scroll itself in response to the scroll
        // events we send over binder, causing a delay.
        val rawEvent =
            MotionEvent.obtain(ev).apply { offsetLocation(ev.rawX - ev.x, ev.rawY - ev.y) }
        tracker.addMovement(rawEvent)
        rawEvent.recycle()
    }

    /** Returns the fling velocity along the [lockedAxis]. */
    private fun computeFlingVelocity(): Float {
        val tracker = velocityTracker ?: return 0f
        tracker.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
        val rawVelocity =
            if (lockedAxis == SCROLL_AXIS_HORIZONTAL) {
                tracker.getXVelocity(activePointerId)
            } else {
                tracker.getYVelocity(activePointerId)
            }
        return if (abs(rawVelocity) >= minFlingVelocity) rawVelocity else 0f
    }

    /** Whether the active gesture is locked to vertical scrolling. */
    fun isLockedToVertical(): Boolean = lockedAxis == SCROLL_AXIS_VERTICAL

    private fun handleNestedScroll(delta: Float, canContentScroll: (direction: Int) -> Boolean) {
        if ((delta > 0f && canContentScroll(-1)) || (delta < 0f && canContentScroll(1))) {
            // If the touch can scroll content inside the embed, then we should not nested scroll
            // and the content should scroll instead.
            stopNestedScroll()
        } else {
            // No scrolling content found, pass scroll deltas to client for nested scrolling.
            dispatchNestedScrollDelta(delta)
        }
    }

    private fun dispatchNestedScrollDelta(delta: Float) {
        if (!isNestedScrollingToClient) {
            isNestedScrollingToClient = true
            Log.d(TAG, "dispatching onScrollStart(axis=$lockedAxis)")
            try {
                clientInfo.onScrollStart(lockedAxis)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send onScrollStart event to client, id=${clientInfo.id}", e)
            }
        }

        val dx = if (lockedAxis == SCROLL_AXIS_HORIZONTAL) delta else 0f
        val dy = if (lockedAxis == SCROLL_AXIS_VERTICAL) delta else 0f
        try {
            clientInfo.onScrollDelta(dx, dy)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send onScrollDelta event to client, id=${clientInfo.id}", e)
        }
    }

    private fun stopNestedScroll(velocity: Float = 0f) {
        if (!isNestedScrollingToClient) {
            return
        }
        isNestedScrollingToClient = false
        val vx = if (lockedAxis == SCROLL_AXIS_HORIZONTAL) velocity else 0f
        val vy = if (lockedAxis == SCROLL_AXIS_VERTICAL) velocity else 0f
        Log.d(TAG, "Touch ended: dispatching onScrollStop(vx=$vx, vy=$vy) [axis=$lockedAxis]")
        try {
            clientInfo.onScrollStop(lockedAxis, vx, vy)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send onScrollStop event to client, id=${clientInfo.id}", e)
        }
    }

    private fun resetTouchState() {
        velocityTracker?.recycle()
        velocityTracker = null
        lockedAxis = SCROLL_AXIS_NONE
        touchedScrollableChild = null
        activePointerId = MotionEvent.INVALID_POINTER_ID
    }

    /** Recursively searches for a scrollable child view at the given coordinates. */
    private fun findScrollableChildAt(view: View, point: FloatArray): View? {
        if (view.visibility != View.VISIBLE) return null
        if (view is ViewGroup) {
            val parentX = point[0]
            val parentY = point[1]
            for (i in view.childCount - 1 downTo 0) {
                val child = view.getChildAt(i)
                point[0] = parentX
                point[1] = parentY
                view.transformPointToViewLocal(point, child)
                if (child.pointInView(point[0], point[1], 0f)) {
                    val target = findScrollableChildAt(child, point)
                    if (target != null) return target
                }
            }
        }
        if (view !== hostView && (view.canScrollVertically(1) || view.canScrollVertically(-1))) {
            return view
        }
        return null
    }

    companion object {
        private const val TAG = "NestedScrollTouchHelper"
    }
}

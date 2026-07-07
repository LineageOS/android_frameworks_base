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

package com.android.wm.shell.bubbles.bar

import android.annotation.SuppressLint
import android.content.Context
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.annotation.VisibleForTesting
import com.android.wm.shell.Flags
import com.android.wm.shell.R
import com.android.wm.shell.bubbles.BubblePositioner
import com.android.wm.shell.shared.bubbles.BubbleBarLocation
import com.android.wm.shell.shared.bubbles.DismissView
import com.android.wm.shell.shared.bubbles.DragZone
import com.android.wm.shell.shared.bubbles.DragZoneFactory
import com.android.wm.shell.shared.bubbles.DraggedObject
import com.android.wm.shell.shared.bubbles.DropTargetManager
import com.android.wm.shell.shared.bubbles.RelativeTouchListener
import com.android.wm.shell.shared.magnetictarget.MagnetizedObject
import kotlin.math.abs
import kotlin.math.min

/** Controller for handling drag interactions with [BubbleBarExpandedView] */
@SuppressLint("ClickableViewAccessibility")
class BubbleBarExpandedViewDragController(
    val context: Context,
    private val expandedView: BubbleBarExpandedView,
    private val dismissView: DismissView,
    private val animationHelper: BubbleBarAnimationHelper,
    private val bubblePositioner: BubblePositioner,
    private val dropTargetManager: DropTargetManager,
    var dragZoneFactory: DragZoneFactory,
    @get:VisibleForTesting val dragListener: DragListener,
) {

    var isStuckToDismiss: Boolean = false
        private set

    /**
     * When [Flags.enableBubbleSwipeDownToCollapse] is enabled, the view is only considered dragged
     * after sufficient X-axis movement; otherwise, it is treated as a swipe-down gesture to
     * collapse the view.
     */
    var isDragged: Boolean = false
        private set

    private var expandedViewInitialTranslationX = 0f
    private var expandedViewInitialTranslationY = 0f
    private val magnetizedExpandedView: MagnetizedObject<BubbleBarExpandedView> =
        MagnetizedObject.magnetizeView(expandedView)
    private val magnetizedDismissTarget: MagnetizedObject.MagneticTarget

    private val draggedBubbleElevation: Float
    private val dragHorizontalThresholdPx =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            DRAG_HORIZONTAL_THRESHOLD_DP,
            context.resources.displayMetrics,
        )
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity

    init {
        magnetizedExpandedView.magnetListener = MagnetListener()
        magnetizedExpandedView.animateStuckToTarget =
            {
                target: MagnetizedObject.MagneticTarget,
                _: Float,
                _: Float,
                _: Boolean,
                after: (() -> Unit)? ->
                animationHelper.animateIntoTarget(target, after)
            }

        magnetizedDismissTarget =
            MagnetizedObject.MagneticTarget(dismissView.circle, dismissView.circle.width)
        magnetizedExpandedView.addTarget(magnetizedDismissTarget)

        draggedBubbleElevation = context.resources.getDimension(R.dimen.dragged_bubble_elevation)
        val dragMotionEventHandler = HandleDragListener()

        expandedView.handleView.setOnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                expandedViewInitialTranslationX = expandedView.translationX
                expandedViewInitialTranslationY = expandedView.translationY
            }
            dragMotionEventHandler.onTouch(view, event)
        }
    }

    /** Listener to get notified about drag events */
    interface DragListener {
        /**
         * Bubble bar was released
         *
         * @param inDismiss `true` if view was release in dismiss target
         */
        fun onReleased(inDismiss: Boolean)

        /** Bubble bar expanded view handle was swiped down */
        fun onSwipeDown()
    }

    private inner class HandleDragListener : RelativeTouchListener() {

        private var isMoving = false

        override fun onDown(v: View, ev: MotionEvent): Boolean {
            // While animating, don't allow new touch events
            if (expandedView.isAnimating) return false
            expandedView.z = draggedBubbleElevation
            if (!Flags.enableBubbleSwipeDownToCollapse()) {
                val draggedObject =
                    DraggedObject.ExpandedView(
                        if (bubblePositioner.isBubbleBarOnLeft) {
                            BubbleBarLocation.LEFT
                        } else {
                            BubbleBarLocation.RIGHT
                        }
                    )
                dropTargetManager.onDragStarted(
                    draggedObject,
                    dragZoneFactory.createSortedDragZones(draggedObject),
                )
                isDragged = true
            }
            // pass the down event to the magnetized object to make sure that positions on the
            // screen are updated in case they changed, e.g. after rotation
            magnetizedExpandedView.maybeConsumeMotionEvent(ev)
            return true
        }

        override fun onMove(
            v: View,
            ev: MotionEvent,
            viewInitialX: Float,
            viewInitialY: Float,
            dx: Float,
            dy: Float,
        ) {
            // TODO(b/371210640) add visual feedback for the swipe down gesture
            if (
                Flags.enableBubbleSwipeDownToCollapse() &&
                    !isDragged &&
                    abs(dx) > dragHorizontalThresholdPx
            ) {
                val draggedObject =
                    DraggedObject.ExpandedView(
                        if (bubblePositioner.isBubbleBarOnLeft) {
                            BubbleBarLocation.LEFT
                        } else {
                            BubbleBarLocation.RIGHT
                        }
                    )
                dropTargetManager.onDragStarted(
                    draggedObject,
                    dragZoneFactory.createSortedDragZones(draggedObject),
                )
                isDragged = true
            }
            if (!Flags.enableBubbleSwipeDownToCollapse() || isDragged) {
                val viewTranslationX = expandedViewInitialTranslationX + dx
                val viewTranslationY = expandedViewInitialTranslationY + dy
                if (!isMoving) {
                    isMoving = true
                    if (Flags.enableBubbleSwipeDownToCollapse()) {
                        animationHelper.animateStartDrag(viewTranslationX, viewTranslationY)
                    } else {
                        animationHelper.animateStartDrag(0f, 0f)
                    }
                }
                dropTargetManager.onDragUpdated(ev.rawX.toInt(), ev.rawY.toInt())

                // If we're dragging within the dismiss target, return immediately; the dragged
                // object is manipulated by the dismiss target
                if (magnetizedExpandedView.maybeConsumeMotionEvent(ev)) {
                    return
                }

                if (Flags.enableBubbleSwipeDownToCollapse()) {
                    animationHelper.updateDragEndPosition(viewTranslationX, viewTranslationY)
                } else {
                    expandedView.translationX = viewTranslationX
                    expandedView.translationY = viewTranslationY
                }
                dismissView.show()
            } else if (Flags.enableBubbleSwipeDownToCollapse() && !isDragged) {
                if (dy > 0) {
                    val collapseDistanceThreshold =
                        expandedView.contentHeight * COLLAPSE_THRESHOLD_FRACTION
                    val totalTranslation: Float
                    if (dy <= collapseDistanceThreshold) {
                        // Handle regular swipe
                        totalTranslation = dy
                    } else {
                        // After swipe limit is reached, the view will resist the gesture, moving
                        // slower in response to the swipe mimicking rubber band behavior
                        val overSwipeAmount = dy - collapseDistanceThreshold
                        val overSwipeGestureTracking =
                            expandedView.contentHeight * OVER_SWIPE_GESTURE_TRACKING_LIMIT_FRACTION
                        val overSwipeLimit = expandedView.contentHeight * OVER_SWIPE_LIMIT_FRACTION
                        val interpolatedOverSwipe =
                            getInterpolatedValue(
                                overSwipeAmount,
                                overSwipeGestureTracking,
                                overSwipeLimit,
                            )
                        totalTranslation = collapseDistanceThreshold + interpolatedOverSwipe
                    }
                    expandedView.translationY = expandedViewInitialTranslationY + totalTranslation
                    expandedView.setSwipeDownClip(totalTranslation.toInt())
                } else {
                    expandedView.translationY = expandedViewInitialTranslationY
                    expandedView.setSwipeDownClip(0)
                }
            }
        }

        fun getInterpolatedValue(
            overSwipeAmount: Float,
            overSwipeGestureTracking: Float,
            overSwipeLimit: Float,
        ): Float {
            val cappedOverswipe = min(overSwipeAmount, overSwipeGestureTracking)
            // Rubber band formula: y = (c * x) / (c + x)
            // c is chosen such that f(overswipeGestureTracking) = overSwipeLimit
            val c =
                (overSwipeLimit * overSwipeGestureTracking) /
                    (overSwipeGestureTracking - overSwipeLimit)
            return (c * cappedOverswipe) / (c + cappedOverswipe)
        }

        override fun onUp(
            v: View,
            ev: MotionEvent,
            viewInitialX: Float,
            viewInitialY: Float,
            dx: Float,
            dy: Float,
            velX: Float,
            velY: Float,
        ) {
            if (!Flags.enableBubbleSwipeDownToCollapse() || isDragged) {
                // if we're releasing in the dismiss target, return early since we'll handle this in
                // the magnet listener
                if (magnetizedExpandedView.maybeConsumeMotionEvent(ev)) return
                expandedView.z = 0f
                finishDrag()
            } else {
                expandedView.z = 0f
                val isSwipeDownDistance =
                    dy > expandedView.contentHeight * COLLAPSE_THRESHOLD_FRACTION
                val isSwipeDownVelocity = velY > minFlingVelocity
                if (dy > 0 && (isSwipeDownDistance || isSwipeDownVelocity)) {
                    dragListener.onSwipeDown()
                } else if (dy > 0) {
                    animationHelper.animateSwipeDownRestoration(
                        expandedView,
                        expandedViewInitialTranslationY,
                    )
                }
                isMoving = false
                isDragged = false
            }
        }

        override fun onCancel(v: View, ev: MotionEvent, viewInitialX: Float, viewInitialY: Float) {
            expandedView.z = 0f
            if (!Flags.enableBubbleSwipeDownToCollapse() || isDragged) {
                isStuckToDismiss = false
                finishDrag()
            } else {
                animationHelper.animateSwipeDownRestoration(
                    expandedView,
                    expandedViewInitialTranslationY,
                )
                isMoving = false
                isDragged = false
            }
        }

        private fun finishDrag() {
            if (!isStuckToDismiss) {
                val isDraggedToFullscreen = dropTargetManager.currentDragZone is DragZone.FullScreen
                dropTargetManager.onDragEnded()
                dragListener.onReleased(inDismiss = false)
                if (!isDraggedToFullscreen) {
                    animationHelper.animateToRestPosition()
                }
                dismissView.hide()
            }
            isMoving = false
            isDragged = false
        }
    }

    private inner class MagnetListener : MagnetizedObject.MagnetListener {
        override fun onStuckToTarget(
            target: MagnetizedObject.MagneticTarget,
            draggedObject: MagnetizedObject<*>,
        ) {
            isStuckToDismiss = true
        }

        override fun onUnstuckFromTarget(
            target: MagnetizedObject.MagneticTarget,
            draggedObject: MagnetizedObject<*>,
            velX: Float,
            velY: Float,
            wasFlungOut: Boolean,
        ) {
            isStuckToDismiss = false
            animationHelper.animateUnstuckFromDismissView(target)
        }

        override fun onReleasedInTarget(
            target: MagnetizedObject.MagneticTarget,
            draggedObject: MagnetizedObject<*>,
        ) {
            dropTargetManager.onDragEnded()
            dragListener.onReleased(inDismiss = true)
            dismissView.hide()
        }
    }

    companion object {
        /**
         * The fraction of the expanded view's height that the user must swipe down before the
         * collapse gesture is recognised.
         */
        private const val COLLAPSE_THRESHOLD_FRACTION = 0.15f

        /**
         * The maximum fraction of the expanded view's height that the view can be shrunk beyond the
         * collapse threshold.
         */
        private const val OVER_SWIPE_LIMIT_FRACTION = 0.15f

        /**
         * The limit of the over-swipe gesture being tracked after swipe down gesture passed the
         * [COLLAPSE_THRESHOLD_FRACTION].
         */
        private const val OVER_SWIPE_GESTURE_TRACKING_LIMIT_FRACTION = 0.25f

        /** The vertical distance a user must drag to initiate the drag and drop. */
        private const val DRAG_HORIZONTAL_THRESHOLD_DP = 40f
    }
}

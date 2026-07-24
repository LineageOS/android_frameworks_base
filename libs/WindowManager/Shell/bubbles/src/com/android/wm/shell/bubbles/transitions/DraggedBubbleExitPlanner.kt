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

package com.android.wm.shell.bubbles.transitions

import android.graphics.Point
import android.graphics.PointF
import android.graphics.RectF
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.SurfaceControl
import android.view.View
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.WindowAnimationState
import com.android.wm.shell.Flags
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.util.BubbleUtils.getExitBubbleTransaction
import com.android.wm.shell.shared.bubbles.logging.BubbleLog
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.DetachResult
import com.android.wm.shell.transition.ITransitionPlanner

/** Sets start animation properties for a bubble converting to a fullscreen app. */
class DraggedBubbleExitPlanner
@JvmOverloads
constructor(
    private val bubbleTransitions: BubbleTransitions,
    private val bubble: Bubble,
    @WindowManager.TransitionType private val transitionType: Int,
    private val bubbleIconDropLocation: Point? = null,
) : BubbleTransitions.BubbleTransition, ITransitionPlanner {

    var transition: IBinder? = null

    init {
        BubbleLog.d(
            "DraggedBubbleExitPlanner.init: bubble=%s, transitionType=%d",
            bubble.key,
            transitionType,
        )
        bubble.setCurrentTransition(this)
        val tv = bubble.taskView ?: throw IllegalArgumentException("Bubble must have a TaskView")
        val taskInfo =
            tv.taskInfo ?: throw IllegalArgumentException("TaskView must have a RunningTaskInfo")
        val wct =
            getExitBubbleTransaction(
                bubbleTransitions.mBubbleHelper,
                taskInfo.token,
                tv.captionInsetsOwner,
            )
        wct.reorder(taskInfo.token, true)

        bubbleTransitions.mTaskViewTransitions.enqueueExternal(tv.controller) {
            this.transition =
                bubbleTransitions.mTransitions.startMixpatcherTransition(
                    transitionType,
                    wct,
                    listOf(this),
                )
            return@enqueueExternal this.transition
        }
    }

    override fun skip() {
        cleanup()
    }

    override fun plan(
        plan: AnimationPlan,
        fullInfo: TransitionInfo,
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
    ) {
        if (!Flags.enableBubbleTransitionPlanner()) {
            throw IllegalStateException(
                "ITransitionPlanner.plan() should not be called if guarding flag is enabled"
            )
        }
        BubbleLog.d(
            "DraggedBubbleExitPlanner.plan: bubble=%s, transition=%s, dropLocation=%s",
            bubble.key,
            transition,
            bubbleIconDropLocation,
        )
        if (this.transition != transition) {
            logReasonAndCleanup("Received unexpected transition")
            return
        }
        val tvc =
            bubble.taskView?.controller
                ?: run {
                    logReasonAndCleanup("No task controller")
                    return
                }
        val change =
            findBubbleExitChange(info)
                ?: run {
                    tvc.setTaskNotFound()
                    logReasonAndCleanup(
                        "Expected a TaskView transition to front but didn't find one"
                    )
                    return
                }
        val container =
            change.container
                ?: run {
                    logReasonAndCleanup("change does not have container")
                    return
                }
        bubbleTransitions.mRepository.remove(tvc)

        val taskLeash = change.leash
        val width = change.endAbsBounds.width().toFloat()
        val height = change.endAbsBounds.height().toFloat()

        if (bubbleIconDropLocation != null) {
            BubbleLog.d(
                "DraggedBubbleExitPlanner.plan: collapsed path, dropLocation=%s",
                bubbleIconDropLocation,
            )
            // Collapsed drag path
            // Set the initial position of the task with 0 scale in startTransaction
            startTransaction.setPosition(
                taskLeash,
                bubbleIconDropLocation.x.toFloat(),
                bubbleIconDropLocation.y.toFloat(),
            )
            startTransaction.setScale(taskLeash, 0f, 0f)

            // Detach the container with the bubble's starting animation state
            val startState =
                WindowAnimationState().apply {
                    bounds =
                        RectF(
                            bubbleIconDropLocation.x.toFloat(),
                            bubbleIconDropLocation.y.toFloat(),
                            bubbleIconDropLocation.x + width,
                            bubbleIconDropLocation.y + height,
                        )
                    scale = 0f
                    alpha = 1f
                    velocityPxPerMs = PointF(0f, 0f)
                }
            BubbleLog.d(
                "DraggedBubbleExitPlanner.plan: detaching container=%s, startState=%s",
                container,
                startState,
            )
            plan.detach(container, startState)
            cleanup()
        } else {
            BubbleLog.d("DraggedBubbleExitPlanner.plan: expanded path")
            // Expanded exit path (menu click or expanded drag)
            val expandedView = getExpandedView(bubble)
            if (expandedView == null) {
                logReasonAndCleanup("No expanded view for exit")
                return
            }
            val loc = IntArray(2)
            expandedView.getLocationOnScreen(loc)
            val scaleX = expandedView.scaleX
            val scaleY = expandedView.scaleY
            BubbleLog.d(
                "DraggedBubbleExitPlanner.plan: expanded view loc=[%d, %d], scaleX=%f, scaleY=%f",
                loc[0],
                loc[1],
                scaleX,
                scaleY,
            )

            val state =
                WindowAnimationState().apply {
                    bounds =
                        RectF(
                            loc[0].toFloat(),
                            loc[1].toFloat(),
                            loc[0] + expandedView.width * scaleX,
                            loc[1] + expandedView.height * scaleY,
                        )
                    scale = scaleX
                    alpha = 1f
                    velocityPxPerMs = PointF(0f, 0f)
                }

            val dest = expandedView.viewRootImpl?.surfaceControl
            if (dest != null) {
                val rootOffset =
                    if (fullInfo.rootCount > 0) fullInfo.getRoot(0).offset else Point(0, 0)
                val destX = loc[0] - rootOffset.x
                val destY = loc[1] - rootOffset.y
                val cornerRadius = getCornerRadius(bubble)

                // Set scale in startTransaction. pluck() doesn't touch scale, so it will be
                // preserved.
                startTransaction.setScale(taskLeash, scaleX, scaleY)

                val handler = Handler(Looper.myLooper() ?: Looper.getMainLooper())
                val detachResult = DetachResult.promise(handler)

                val onPlucked = Runnable {
                    tvc.taskInfo?.let { tvc.notifyTaskRemovalStarted(it) }
                    bubbleTransitions.mBubbleData.setExpanded(false)
                    detachResult.complete(listOf(state))
                    cleanup()
                }

                bubbleTransitions.pluck(
                    taskLeash,
                    expandedView,
                    dest,
                    destX.toFloat(),
                    destY.toFloat(),
                    cornerRadius,
                    startTransaction,
                    onPlucked,
                )

                plan.detachAsync(container, detachResult)
            } else {
                BubbleLog.d("DraggedBubbleExitPlanner.plan: expanded path, no destination")
                tvc.taskInfo?.let { tvc.notifyTaskRemovalStarted(it) }
                bubbleTransitions.mBubbleData.setExpanded(false)
                startTransaction.setPosition(taskLeash, loc[0].toFloat(), loc[1].toFloat())
                startTransaction.setScale(taskLeash, scaleX, scaleY)
                plan.detach(container, state)
                cleanup()
            }
        }
    }

    private fun findBubbleExitChange(info: TransitionInfo): TransitionInfo.Change? {
        val token = bubble.taskView?.taskInfo?.token ?: return null
        return info.changes.find { change ->
            (change.mode == WindowManager.TRANSIT_TO_FRONT ||
                change.mode == WindowManager.TRANSIT_CHANGE) && change.taskInfo?.token == token
        }
    }

    private fun getExpandedView(bubble: Bubble): View? {
        return bubble.bubbleBarExpandedView ?: bubble.expandedView
    }

    private fun getCornerRadius(bubble: Bubble): Float {
        return bubble.bubbleBarExpandedView?.cornerRadius ?: bubble.expandedView?.cornerRadius ?: 0f
    }

    override fun getDebugName(): String = "DraggedBubbleExitPlanner"

    private fun cleanup() {
        BubbleLog.d("DraggedBubbleExitPlanner.cleanup()")
        bubble.setCurrentTransition(null)
        transition?.let {
            bubbleTransitions.mTaskViewTransitions.onExternalDone(it)
            bubbleTransitions.mEnterTransitions.remove(it)
            transition = null
        }
    }

    private fun logReasonAndCleanup(message: String) {
        BubbleLog.e("DraggedBubbleExitPlanner.plan() %s", message)
        cleanup()
    }
}

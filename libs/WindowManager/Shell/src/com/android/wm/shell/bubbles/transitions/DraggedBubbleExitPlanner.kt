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
import android.os.IBinder
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.WindowAnimationState
import com.android.wm.shell.Flags
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.util.BubbleUtils.getExitBubbleTransaction
import com.android.wm.shell.shared.bubbles.logging.BubbleLog
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.ITransitionPlanner

/**
 * Sets start animation properties when a bubble icon is dragged from the bubble bar to the
 * fullscreen drop zone, converting the not expanded bubble into a fullscreen application.
 */
class DraggedBubbleExitPlanner(
    private val bubbleTransitions: BubbleTransitions,
    private val bubble: Bubble,
    private val dropLocation: Point,
) : BubbleTransitions.BubbleTransition, ITransitionPlanner {

    var transition: IBinder? = null

    init {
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
                    WindowManager.TRANSIT_TO_FRONT,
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
            "DraggedBubbleExitPlanner.plan() bubble=%s, dropLocation=%s",
            bubble.key,
            dropLocation,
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

        // Set the initial position of the task with 0 scale in startTransaction
        startTransaction.setPosition(taskLeash, dropLocation.x.toFloat(), dropLocation.y.toFloat())
        startTransaction.setScale(taskLeash, 0f, 0f)

        // Detach the container with the bubble's starting animation state
        val startState =
            WindowAnimationState().apply {
                bounds =
                    RectF(
                        dropLocation.x.toFloat(),
                        dropLocation.y.toFloat(),
                        dropLocation.x + width,
                        dropLocation.y + height,
                    )
                scale = 0f
                alpha = 1f
                velocityPxPerMs = PointF(0f, 0f)
            }
        plan.detach(container, startState)
        cleanup()
    }

    private fun findBubbleExitChange(info: TransitionInfo): TransitionInfo.Change? {
        val token = bubble.taskView?.taskInfo?.token ?: return null
        return info.changes.find { change ->
            change.mode == WindowManager.TRANSIT_TO_FRONT && change.taskInfo?.token == token
        }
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

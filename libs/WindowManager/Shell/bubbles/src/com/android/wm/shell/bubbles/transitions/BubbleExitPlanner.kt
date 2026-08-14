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
import android.window.WindowContainerToken
import com.android.wm.shell.Flags
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleData
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.bubbles.util.BubbleUtils.getExitBubbleTransaction
import com.android.wm.shell.shared.bubbles.logging.BubbleLog
import com.android.wm.shell.taskview.TaskViewRepository
import com.android.wm.shell.taskview.TaskViewTaskController
import com.android.wm.shell.taskview.TaskViewTransitions
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.DetachResult
import com.android.wm.shell.transition.ITransitionPlanner
import com.android.wm.shell.transition.Transitions

/** Sets start animation properties for a bubble converting to a fullscreen app. */
class BubbleExitPlanner
@JvmOverloads
constructor(
    private val transitions: Transitions,
    private val repository: TaskViewRepository,
    private val bubbleData: BubbleData,
    private val taskViewTransitions: TaskViewTransitions,
    bubbleHelper: BubbleHelper,
    private val bubbleTransitions: BubbleTransitions,
    private val bubble: Bubble,
    @WindowManager.TransitionType private val transitionType: Int,
    private val bubbleIconDropLocation: Point? = null,
) : BubbleTransitions.BubbleTransition, ITransitionPlanner {

    var transition: IBinder? = null

    init {
        BubbleLog.d(
            "BubbleExitPlanner.init: bubble=%s, transitionType=%d",
            bubble.key,
            transitionType,
        )
        bubble.setCurrentTransition(this)
        val tv = requireNotNull(bubble.taskView) { "Bubble must have a TaskView" }
        val taskInfo = requireNotNull(tv.taskInfo) { "TaskView must have a RunningTaskInfo" }
        val wct = getExitBubbleTransaction(bubbleHelper, taskInfo.token, tv.captionInsetsOwner)
        wct.reorder(taskInfo.token, true)

        taskViewTransitions.enqueueExternal(tv.controller) {
            transitions.startMixpatcherTransition(transitionType, wct, listOf(this)).also {
                transition = it
            }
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
        check(Flags.enableBubbleTransitionPlanner()) {
            "ITransitionPlanner.plan() should not be called if guarding flag is disabled"
        }
        BubbleLog.d(
            "BubbleExitPlanner.plan: bubble=%s, transition=%s, dropLocation=%s",
            bubble.key,
            transition,
            bubbleIconDropLocation,
        )
        if (this.transition != transition) {
            logReasonAndCleanup("Received unexpected transition")
            return
        }
        val tvc = bubble.taskView?.controller
        if (tvc == null) {
            logReasonAndCleanup("No task controller")
            return
        }
        val change = findBubbleExitChange(info)
        if (change == null) {
            tvc.setTaskNotFound()
            logReasonAndCleanup("Expected a TaskView transition to front but didn't find one")
            return
        }
        val container = change.container
        if (container == null) {
            logReasonAndCleanup("change does not have container")
            return
        }
        repository.remove(tvc)

        if (bubbleIconDropLocation != null) {
            exitFromBubbleIcon(startTransaction, change, bubbleIconDropLocation, plan, container)
        } else {
            val rootOffset = if (fullInfo.rootCount > 0) fullInfo.getRoot(0).offset else Point(0, 0)
            exitFromExpandedBubble(startTransaction, change, rootOffset, tvc, plan, container)
        }
    }

    private fun exitFromBubbleIcon(
        startTransaction: SurfaceControl.Transaction,
        change: TransitionInfo.Change,
        bubbleIconDropLocation: Point,
        plan: AnimationPlan,
        containerToken: WindowContainerToken,
    ) {
        BubbleLog.d(
            "DraggedBubbleExitPlanner.plan: collapsed path, dropLocation=%s",
            bubbleIconDropLocation,
        )
        // Collapsed drag path
        // Set the initial position of the task with 0 scale in startTransaction
        val taskLeash = change.leash
        startTransaction.setPosition(
            taskLeash,
            bubbleIconDropLocation.x.toFloat(),
            bubbleIconDropLocation.y.toFloat(),
        )
        startTransaction.setScale(taskLeash, 0f, 0f)

        // Detach the container with the bubble's starting animation state
        val width = change.endAbsBounds.width().toFloat()
        val height = change.endAbsBounds.height().toFloat()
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
        val container = change.container
        BubbleLog.d(
            "BubbleExitPlanner.plan: detaching container=%s, startState=%s",
            container,
            startState,
        )
        plan.detach(containerToken, startState)
        cleanup()
    }

    private fun exitFromExpandedBubble(
        startTransaction: SurfaceControl.Transaction,
        change: TransitionInfo.Change,
        rootOffset: Point,
        tvc: TaskViewTaskController,
        plan: AnimationPlan,
        containerToken: WindowContainerToken,
    ) {
        BubbleLog.d("BubbleExitPlanner.plan: expanded path")
        // Expanded exit path (menu click or expanded drag)
        val expandedView = getExpandedView()
        if (expandedView == null) {
            logReasonAndCleanup("No expanded view for exit")
            return
        }
        val loc = IntArray(2)
        expandedView.getLocationOnScreen(loc)
        val scaleX = expandedView.scaleX
        val scaleY = expandedView.scaleY
        BubbleLog.d(
            "BubbleExitPlanner.plan: expanded view loc=[%d, %d], scaleX=%f, scaleY=%f",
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
        val taskLeash = change.leash
        if (dest != null) {
            val destX = loc[0] - rootOffset.x
            val destY = loc[1] - rootOffset.y
            val cornerRadius = getCornerRadius()

            // Set scale in startTransaction. pluck() doesn't touch scale, so it will be
            // preserved.
            startTransaction.setScale(taskLeash, scaleX, scaleY)

            val handler = Handler(Looper.myLooper() ?: Looper.getMainLooper())
            val detachResult = DetachResult.promise(handler)

            bubbleTransitions.pluck(
                taskLeash,
                expandedView,
                dest,
                destX.toFloat(),
                destY.toFloat(),
                cornerRadius,
                startTransaction,
            ) {
                notifyExit(tvc)
                detachResult.complete(listOf(state))
                cleanup()
            }

            plan.detachAsync(containerToken, detachResult)
        } else {
            BubbleLog.d("DraggedBubbleExitPlanner.plan: expanded path, no destination")
            notifyExit(tvc)
            startTransaction.setPosition(taskLeash, loc[0].toFloat(), loc[1].toFloat())
            startTransaction.setScale(taskLeash, scaleX, scaleY)
            plan.detach(containerToken, state)
            cleanup()
        }
    }

    private fun findBubbleExitChange(info: TransitionInfo): TransitionInfo.Change? {
        val token = bubble.taskView?.taskInfo?.token ?: return null
        return info.changes.find { change ->
            (change.mode == WindowManager.TRANSIT_TO_FRONT ||
                change.mode == WindowManager.TRANSIT_CHANGE) && change.taskInfo?.token == token
        }
    }

    private fun getExpandedView(): View? = bubble.bubbleBarExpandedView ?: bubble.expandedView

    private fun getCornerRadius(): Float =
        bubble.bubbleBarExpandedView?.cornerRadius ?: bubble.expandedView?.cornerRadius ?: 0f

    private fun notifyExit(tvc: TaskViewTaskController) {
        tvc.taskInfo?.let { tvc.notifyTaskRemovalStarted(it) }
        bubbleData.setExpanded(false)
    }

    override fun getDebugName(): String = "BubbleExitPlanner"

    private fun cleanup() {
        BubbleLog.d("BubbleExitPlanner.cleanup()")
        bubble.setCurrentTransition(null)
        transition?.let {
            taskViewTransitions.onExternalDone(it)
            bubbleTransitions.removeEnterTransition(it)
            transition = null
        }
    }

    private fun logReasonAndCleanup(message: String) {
        BubbleLog.e("BubbleExitPlanner.plan() %s", message)
        cleanup()
    }
}

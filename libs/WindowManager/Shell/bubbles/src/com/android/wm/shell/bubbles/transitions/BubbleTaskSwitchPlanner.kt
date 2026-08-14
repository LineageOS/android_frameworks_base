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

import android.app.ActivityManager
import android.app.Notification
import android.content.Context
import android.os.IBinder
import android.view.SurfaceControl
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowAnimationState
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.android.launcher3.icons.BubbleIconFactory
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.bubbles.BubbleData
import com.android.wm.shell.bubbles.BubbleExpandedViewManager
import com.android.wm.shell.bubbles.BubbleExpandedViewTransitionAnimator
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.bubbles.BubbleStackView
import com.android.wm.shell.bubbles.BubbleTaskViewFactory
import com.android.wm.shell.bubbles.BubbleViewInfoTask
import com.android.wm.shell.bubbles.bar.BubbleBarLayerView
import com.android.wm.shell.shared.bubbles.logging.BubbleLog
import com.android.wm.shell.taskview.TaskViewRepository
import com.android.wm.shell.taskview.TaskViewTransitions
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.DetachResult
import com.android.wm.shell.transition.ITransitionAnimation
import com.android.wm.shell.transition.ITransitionPlanner
import java.util.concurrent.Executor
import kotlin.jvm.JvmOverloads

class BubbleTaskSwitchPlanner
@JvmOverloads
constructor(
    private val context: Context,
    bubbleController: BubbleController,
    private val bubbleData: BubbleData,
    private val bubbleHelper: BubbleHelper,
    private val bubbleViewInfoTaskFactory: BubbleViewInfoTask.Factory,
    private val taskOrganizer: ShellTaskOrganizer,
    private val repository: TaskViewRepository,
    private val taskViewTransitions: TaskViewTransitions,
    private val mainExecutor: Executor,
    request: TransitionRequestInfo,
    private val transition: IBinder,
    private val transactionProvider: () -> SurfaceControl.Transaction = {
        SurfaceControl.Transaction()
    },
) : ITransitionPlanner, BubbleTransitions.BubbleTransition {

    private val expandedViewManager: BubbleExpandedViewManager =
        bubbleController.expandedViewManager
    private val factory: BubbleTaskViewFactory = bubbleController.bubbleTaskViewFactory
    private val stackView: BubbleStackView? = bubbleController.stackView
    private val layerView: BubbleBarLayerView? = bubbleController.layerView
    private val iconFactory: BubbleIconFactory = bubbleController.bubbleIconFactory
    private val inflateSync: Boolean = bubbleController.isInflateSynchronously
    private val openingTaskInfo: ActivityManager.RunningTaskInfo =
        requireNotNull(request.triggerTask) { "openingTaskInfo must not be null" }

    private val openingBubble: Bubble =
        bubbleData.getOrCreateBubble(openingTaskInfo).apply {
            enable(Notification.BubbleMetadata.FLAG_AUTO_EXPAND_BUBBLE)
        }

    private val closingBubble: Bubble? =
        (bubbleData.selectedBubble as? Bubble)?.takeIf { bubbleData.isExpanded }

    private val closingTaskInfo: ActivityManager.RunningTaskInfo? =
        closingBubble?.taskView?.taskInfo

    private var taskSwitchAnimation: BubbleTaskSwitchAnimation? = null
    private var surfaceCreated: Boolean = false

    override fun plan(
        plan: AnimationPlan,
        fullInfo: TransitionInfo,
        transition: IBinder,
        plannableInfo: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
    ) {
        val closingTaskInfo = closingTaskInfo ?: return
        val exitingBubble = requireNotNull(closingBubble)

        if (bubbleData.selectedBubble != exitingBubble || !bubbleData.isExpanded) {
            BubbleLog.w("BubbleTaskSwitchPlanner.plan() The existing Bubble was not expanded")
            return
        }

        val enterBubbleTask = bubbleHelper.getEnterBubbleTask(plannableInfo) ?: return
        val closingBubbleTask = bubbleHelper.getClosingBubbleTask(plannableInfo)

        val isJumpcut =
            closingBubbleTask != null &&
                closingBubbleTask.mode == WindowManager.TRANSIT_CLOSE &&
                enterBubbleTask.mode == WindowManager.TRANSIT_OPEN

        BubbleLog.d("BubbleTaskSwitchPlanner.plan() isJumpcut=%b", isJumpcut)
        val frontChange =
            plannableInfo.changes.find {
                it.taskInfo?.taskId == openingTaskInfo.taskId && it.mode in TRANSIT_OPEN_MODES
            }
        val backChange =
            plannableInfo.changes.find {
                it.taskInfo?.taskId == closingTaskInfo.taskId && it.mode in TRANSIT_CLOSE_MODES
            }

        val anim = BubbleTaskSwitchAnimation(frontChange, exitingBubble)
        taskSwitchAnimation = anim
        anim.surfaceCreated = surfaceCreated
        frontChange?.let { plan.setAnimation(it.container!!, anim) }
        backChange?.let { plan.setAnimation(it.container!!, anim) }

        if (isJumpcut) {
            bubbleData.jumpcutBubbleSwitch(openingBubble, exitingBubble)
        } else {
            bubbleData.notificationEntryUpdated(openingBubble, true, false)
        }

        openingBubble.currentTransition = this
        exitingBubble.currentTransition = this

        frontChange
            ?.takeIf { !isJumpcut }
            ?.let { change ->
                val rootOffset = fullInfo.getRoot(0).offset
                val left = change.startAbsBounds.left - rootOffset.x
                val top = change.startAbsBounds.top - rootOffset.y
                startTransaction.setPosition(change.leash, left.toFloat(), top.toFloat())
                BubbleLog.d(
                    "BubbleTaskSwitchPlanner.plan() new task setPosition to (%d, %d)",
                    left,
                    top,
                )
            }

        openingBubble.setInflateSynchronously(inflateSync)
        openingBubble.inflate(
            ::onInflated,
            context,
            expandedViewManager,
            factory,
            stackView,
            layerView,
            iconFactory,
            false,
            bubbleViewInfoTaskFactory,
        )

        // Keep closing bubble visible in startTransaction
        closingBubbleTask?.let { task ->
            exitingBubble.taskView?.surfaceControl?.let { surface ->
                startTransaction
                    .setAlpha(task.leash, 1f)
                    .setPosition(task.leash, 0f, 0f)
                    .reparent(task.leash, surface)
                    .show(task.leash)
            }
        }

        frontChange?.let { startTransaction.setAlpha(it.leash, 0f) }
    }

    override fun getDebugName() = "BubbleTaskSwitchPlanner"

    override fun surfaceCreated() {
        mainExecutor.execute {
            BubbleLog.d("BubbleTaskSwitchPlanner.surfaceCreated()")
            surfaceCreated = true
            taskSwitchAnimation?.surfaceCreated = surfaceCreated
            val tvc = openingBubble.taskView?.controller ?: return@execute
            repository.byTaskView(tvc)?.let { state -> state.mVisible = true }
        }
    }

    override fun continueExpand() {}

    override fun skip() {
        BubbleLog.d("BubbleTaskSwitchPlanner.skip()")
        cleanup()
    }

    override fun onTaskViewBoundsChanged(bubble: Bubble) {
        if (taskSwitchAnimation?.hasPlayed == false && openingBubble == bubble) {
            taskSwitchAnimation?.onOpeningBubbleBoundsChanged()
        }
    }

    private fun cleanup() {
        openingBubble.apply {
            currentTransition = null
            taskSwitchAnimation?.let { taskView?.removeOnLayoutChangeListener(it) }
        }
        closingBubble?.currentTransition = null
        taskSwitchAnimation?.finishAnimation()
        taskViewTransitions.onExternalDone(transition)
    }

    private fun onInflated(b: Bubble) {
        require(b == openingBubble) { "inflate callback doesn't match bubble" }
        val tv = b.taskView ?: return
        tv.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
        repository.byTaskView(tv.controller)?.mVisible = true
        taskViewTransitions.apply {
            removePendingTransitions(tv.controller)
            enqueueExternal(tv.controller) { transition }
        }
        taskSwitchAnimation?.let {
            it.onOpeningBubbleInflated()
            tv.addOnLayoutChangeListener(it)
        }
    }

    private inner class BubbleTaskSwitchAnimation(
        private val enterBubbleTask: TransitionInfo.Change?,
        private val animClosingBubble: Bubble,
    ) : ITransitionAnimation, View.OnLayoutChangeListener {

        var hasPlayed = false
            private set

        private var finishCb: ITransitionAnimation.IFinishedCallback? = null
        private val finishWct = WindowContainerTransaction()
        private val finishT = SurfaceControl.Transaction()
        private var openingTaskInfo: ActivityManager.RunningTaskInfo? = null
        private var taskLeash: SurfaceControl? = null
        private val expandedViewAnimator =
            (layerView ?: stackView) as BubbleExpandedViewTransitionAnimator
        private var isInflated = false
        private var isAnimationStartRequested = false

        var shouldWaitForRelayout = false
            set(value) {
                field = value
                if (!value) {
                    playIfReady()
                }
            }

        var surfaceCreated: Boolean = false
            set(value) {
                field = value
                if (value) {
                    playIfReady()
                }
            }

        fun playIfReady() {
            if (
                isAnimationStartRequested && isInflated && surfaceCreated && !shouldWaitForRelayout
            ) {
                playAnimation()
            }
        }

        override fun start(
            info: TransitionInfo,
            from: List<WindowAnimationState>,
            onFinished: ITransitionAnimation.IFinishedCallback,
        ) {
            BubbleLog.d("BubbleTaskSwitchAnimation.start()")
            finishCb = onFinished
            enterBubbleTask?.let {
                openingTaskInfo = it.taskInfo
                taskLeash = it.leash
            }
            isAnimationStartRequested = true
            prepareViewIfReady()
        }

        override fun detach(
            containers: List<WindowContainerToken>,
            startTransaction: SurfaceControl.Transaction,
        ): DetachResult {
            BubbleLog.d("BubbleTaskSwitchAnimation.detach()")
            return DetachResult(
                containers.map { token ->
                    if (enterBubbleTask?.container == token) {
                        hasPlayed = false
                        this@BubbleTaskSwitchPlanner.cleanup()
                        expandedViewAnimator.cancelAnimation() ?: WindowAnimationState()
                    } else {
                        WindowAnimationState()
                    }
                }
            )
        }

        override fun end() {
            BubbleLog.d("BubbleTaskSwitchAnimation.end()")
            expandedViewAnimator.cancelAnimation()
            this@BubbleTaskSwitchPlanner.cleanup()
        }

        fun onOpeningBubbleInflated() {
            isInflated = true
            prepareViewIfReady()
        }

        fun onOpeningBubbleBoundsChanged() {
            shouldWaitForRelayout = true
        }

        override fun onLayoutChange(
            v: View?,
            left: Int,
            top: Int,
            right: Int,
            bottom: Int,
            oldLeft: Int,
            oldTop: Int,
            oldRight: Int,
            oldBottom: Int,
        ) {
            shouldWaitForRelayout = false
            v?.removeOnLayoutChangeListener(this)
        }

        private fun prepareViewIfReady() {
            if (isAnimationStartRequested && isInflated) {
                BubbleLog.d("BubbleTaskSwitchAnimation.prepareViewIfReady() view ready")
                if (expandedViewAnimator.canExpandView(openingBubble)) {
                    val priorBubble = expandedViewAnimator.prepareConvertedView(openingBubble)
                    if (priorBubble != null && priorBubble != closingBubble) {
                        error(
                            "Previous Bubble taskId=${priorBubble.taskId} does not match expected " +
                                "taskId=${closingBubble?.taskId}"
                        )
                    }
                }
                playIfReady()
            }
        }

        private fun playAnimation() {
            if (hasPlayed) return
            hasPlayed = true
            BubbleLog.d("BubbleTaskSwitchAnimation.playAnimation()")

            val tv = openingBubble.taskView?.controller
            val leash = taskLeash
            val taskInfo = openingTaskInfo
            val openingTaskViewLeash = openingBubble.taskView?.surfaceControl

            if (leash != null && openingTaskViewLeash != null && tv != null && taskInfo != null) {
                transactionProvider().apply {
                    setAlpha(leash, 1f)
                    setPosition(leash, 0f, 0f)
                    reparent(leash, openingTaskViewLeash)
                    show(leash)
                    taskViewTransitions.prepareOpenAnimation(
                        tv,
                        true,
                        this,
                        finishT,
                        taskInfo,
                        leash,
                        finishWct,
                        true,
                    )
                    apply()
                }
                taskOrganizer.addListenerForTaskId(tv, taskInfo.taskId)
            } else {
                BubbleLog.w(
                    "BubbleTaskSwitchAnimation.playAnimation: missing context: " +
                        "leash=%s, tvLeash=%s, tv=%s, info=%s",
                    leash,
                    openingTaskViewLeash,
                    tv,
                    taskInfo,
                )
            }
            doExpandAnimation()
        }

        private fun doExpandAnimation() {
            expandedViewAnimator.animateExpand(animClosingBubble) {
                finishAnimation()
                this@BubbleTaskSwitchPlanner.cleanup()
            }
        }

        fun finishAnimation() {
            finishCb?.let { callback ->
                BubbleLog.d("BubbleTaskSwitchAnimation.finishAnimation()")
                if (!finishWct.isEmpty) {
                    taskOrganizer.applyTransaction(finishWct)
                }
                callback.onFinished(finishT)
                finishCb = null
            }
        }

        override fun getDebugName() = "BubbleTaskSwitchAnimation"
    }

    companion object {
        private val TRANSIT_OPEN_MODES =
            setOf(
                WindowManager.TRANSIT_OPEN,
                WindowManager.TRANSIT_TO_FRONT,
                WindowManager.TRANSIT_CHANGE,
            )
        private val TRANSIT_CLOSE_MODES =
            setOf(WindowManager.TRANSIT_CLOSE, WindowManager.TRANSIT_TO_BACK)
    }
}

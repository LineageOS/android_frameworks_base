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
import android.app.ActivityTaskManager
import android.app.WindowConfiguration
import android.graphics.Rect
import android.os.IBinder
import android.view.SurfaceControl
import android.view.SurfaceView
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.WindowAnimationState
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleData
import com.android.wm.shell.bubbles.BubbleExpandedViewTransitionAnimator
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.bubbles.BubblePositioner
import com.android.wm.shell.bubbles.BubbleStackView
import com.android.wm.shell.bubbles.bar.BubbleBarLayerView
import com.android.wm.shell.bubbles.util.BubbleUtils.getEnterBubbleTransaction
import com.android.wm.shell.common.HomeIntentProvider
import com.android.wm.shell.shared.bubbles.logging.BubbleLog
import com.android.wm.shell.taskview.TaskViewRepository
import com.android.wm.shell.taskview.TaskViewTransitions
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.DetachResult
import com.android.wm.shell.transition.ITransitionAnimation
import com.android.wm.shell.transition.ITransitionPlanner
import com.android.wm.shell.transition.Transitions
import java.util.Collections
import java.util.concurrent.Executor

/** Planner for converting a regular task to a bubble. */
class ConvertToBubblePlanner(
    private val bubble: Bubble,
    private var taskInfo: ActivityManager.RunningTaskInfo,
    private val positioner: BubblePositioner,
    stackView: BubbleStackView?,
    layerView: BubbleBarLayerView?,
    private val homeIntentProvider: HomeIntentProvider,
    private val dragData: BubbleTransitions.DragData?,
    private val transitions: Transitions,
    private val taskOrganizer: ShellTaskOrganizer,
    private val repository: TaskViewRepository,
    private val bubbleData: BubbleData,
    private val taskViewTransitions: TaskViewTransitions,
    private val bubbleHelper: BubbleHelper,
    private val mainExecutor: Executor,
) : BubbleTransitions.BubbleTransition, ITransitionPlanner {

    private val expandedViewAnimator: BubbleExpandedViewTransitionAnimator =
        layerView ?: stackView!!
    private val transitionProgress = BubbleTransitions.TransitionProgress()
    private val startBounds = Rect()

    private var transition: IBinder? = null
    private var snapshot: SurfaceControl? = null
    private var taskLeash: SurfaceControl? = null
    private var priorBubble: com.android.wm.shell.bubbles.BubbleViewProvider? = null

    private var finishT: SurfaceControl.Transaction? = null
    private var finishWct: WindowContainerTransaction? = null
    private var animationFinishCb: Runnable? = null
    private var convertAnimation: ConvertToBubbleAnimation? = null

    init {
        BubbleLog.d("%s.init() key=%s", debugName, bubble.key)
    }

    fun startTransition(b: Bubble) {
        BubbleLog.d("%s.startTransition() key=%s", debugName, b.key)
        if (b !== bubble) {
            throw IllegalArgumentException("inflate callback doesn't match bubble")
        }
        val launchBounds = Rect()
        positioner.getTaskViewRestBounds(launchBounds)
        val reparentToTda =
            (taskInfo.windowingMode == WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW &&
                taskInfo.parentTaskId != ActivityTaskManager.INVALID_TASK_ID)
        val wct =
            getEnterBubbleTransaction(
                bubbleHelper,
                taskInfo.token,
                launchBounds,
                true /* isAppBubble */,
                reparentToTda,
            )
        homeIntentProvider.addLaunchHomePendingIntent(wct, taskInfo.displayId, taskInfo.userId)

        val rootToken = bubbleHelper.getAppBubbleRootTaskToken()
        wct.setBounds(rootToken ?: taskInfo.token, launchBounds)

        val tv =
            b.taskView
                ?: return logAndCleanup {
                    w("%s.startTransition() No task view for inflated bubble", debugName)
                }
        tv.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
        val state = repository.byTaskView(tv.controller)
        if (state != null) {
            state.mVisible = true
        }
        transitionProgress.setInflated()
        taskViewTransitions.enqueueExternal(tv.controller) {
            BubbleLog.d("%s.startTransitionInternal() Starting mixpatcher transition", debugName)
            transition =
                transitions.startMixpatcherTransition(
                    Transitions.TRANSIT_CONVERT_TO_BUBBLE,
                    wct,
                    listOf(this),
                )
            transition
        }
    }

    override fun skip() {
        BubbleLog.d("%s.skip()", debugName)
        cleanup()
    }

    override fun continueConvert() {}

    override fun plan(
        plan: AnimationPlan,
        fullInfo: TransitionInfo,
        transition: IBinder,
        plannableInfo: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
    ) {
        BubbleLog.d("%s.plan() transition=%s", debugName, transition)

        if (this.transition !== transition) {
            return logAndCleanup { e("%s.plan() transition does not match expected", debugName) }
        }

        val change =
            plannableInfo.changes.firstOrNull { chg ->
                val chgTaskInfo = chg.taskInfo
                chgTaskInfo != null &&
                    (chg.mode == WindowManager.TRANSIT_CHANGE ||
                        chg.mode == WindowManager.TRANSIT_TO_FRONT) &&
                    taskInfo.token == chgTaskInfo.token
            }
                ?: run {
                    BubbleLog.w(
                        "%s.plan() Expected a TaskView conversion in this transition but didn't get one",
                        debugName,
                    )
                    bubble.taskView?.controller?.setTaskNotFound()
                    cleanup()
                    return
                }

        val token =
            change.container ?: return logAndCleanup { w("%s.plan() No container", debugName) }
        val changeTaskInfo =
            change.taskInfo ?: return logAndCleanup { w("%s.plan() No taskInfo", debugName) }
        val leash = change.leash
        val snap = change.snapshot ?: return logAndCleanup { w("%s.plan() No snapshot", debugName) }

        startBounds.set(change.startAbsBounds)
        taskInfo = changeTaskInfo
        taskLeash = leash
        snapshot = snap

        dragData?.let { drag ->
            startBounds.offsetTo(drag.dragPosition.x.toInt(), drag.dragPosition.y.toInt())
            startTransaction.setScale(snap, drag.taskScale, drag.taskScale)
            startTransaction.setCornerRadius(snap, drag.cornerRadius)
        }

        // Now update state (and talk to launcher) in parallel with snapshot stuff
        bubbleData.notificationEntryUpdated(
            bubble,
            true /* suppressFlyout */,
            false, /* showInShade */
        )

        val root = plannableInfo.getRoot(0)
        val left = startBounds.left - root.offset.x
        val top = startBounds.top - root.offset.y
        BubbleLog.d(
            "%s.plan() startBounds=%s, rootOffset=%s, left=%d, top=%d",
            debugName,
            startBounds,
            root.offset,
            left,
            top,
        )
        startTransaction.setPosition(leash, left.toFloat(), top.toFloat())
        startTransaction.show(snap)
        // Move snapshot to root so that it remains visible while task is moved to taskview
        startTransaction.reparent(snap, root.leash)
        startTransaction.setPosition(snap, left.toFloat(), top.toFloat())
        startTransaction.setLayer(snap, Int.MAX_VALUE)

        taskViewTransitions.onExternalDone(this.transition)
        this.transition = null
        transitionProgress.setTransitionReady()

        val finishTransaction = SurfaceControl.Transaction()
        finishT = finishTransaction
        finishWct = WindowContainerTransaction()

        val anim = ConvertToBubbleAnimation(finishTransaction)
        convertAnimation = anim
        plan.setAnimation(token, anim)
    }

    override fun surfaceCreated() {
        transitionProgress.setSurfaceReady()
        mainExecutor.execute {
            BubbleLog.d(
                "%s.surfaceCreated() taskLeash=%s, ready=%b",
                debugName,
                taskLeash,
                transitionProgress.isReadyToAnimate,
            )
            val tvc = bubble.taskView?.controller ?: return@execute
            val state = repository.byTaskView(tvc) ?: return@execute
            state.mVisible = true
            if (transitionProgress.isReadyToAnimate) {
                convertAnimation?.playAnimation(true)
            }
        }
    }

    private fun cleanup() {
        BubbleLog.d("%s.cleanup()", debugName)
        bubble.currentTransition = null
        animationFinishCb?.run()
        animationFinishCb = null
        transition?.let {
            taskViewTransitions.onExternalDone(it)
            transition = null
        }
        convertAnimation = null
        finishT = null
        finishWct = null
    }

    private inline fun logAndCleanup(logging: BubbleLog.() -> Unit) {
        BubbleLog.logging()
        cleanup()
    }

    override fun getDebugName(): String = "ConvertToBubblePlanner"

    private inner class ConvertToBubbleAnimation(
        private val finishTransaction: SurfaceControl.Transaction
    ) : ITransitionAnimation {

        override fun detach(
            containers: List<WindowContainerToken>,
            startTransaction: SurfaceControl.Transaction,
        ): DetachResult {
            BubbleLog.d("%s.detach()", debugName)
            cleanup()
            return DetachResult(Collections.nCopies(containers.size, null))
        }

        override fun start(
            info: TransitionInfo,
            from: List<WindowAnimationState>,
            onFinished: ITransitionAnimation.IFinishedCallback,
        ) {
            BubbleLog.d("%s.start()", debugName)
            animationFinishCb = Runnable {
                BubbleLog.d("%s.finishedCallback() ", debugName)
                finishWct?.let { wct ->
                    if (!wct.isEmpty) {
                        taskOrganizer.applyTransaction(wct)
                    }
                } ?: run { BubbleLog.e("%s.finishedCallback() finishWct is null", debugName) }
                onFinished.onFinished(finishTransaction)
            }
            val animate = expandedViewAnimator.canExpandView(bubble)
            if (animate) {
                priorBubble = expandedViewAnimator.prepareConvertedView(bubble)
            }
            BubbleLog.d(
                "ConvertToBubble.startExpandAnim(): readyToAnimate=%b",
                transitionProgress.isReadyToAnimate,
            )
            priorBubble?.let {
                val priorView = it.bubbleBarExpandedView
                expandedViewAnimator.removeViewFromTransition(priorView)
                priorBubble = null
            }
            if (transitionProgress.isReadyToAnimate) {
                playAnimation(animate)
            }
        }

        override fun end() {
            // TODO(b/483107404) implement proper jumping to the end position
            BubbleLog.d("%s.end()", debugName)
            cleanup()
        }

        override fun getDebugName(): String = "ConvertToBubbleAnimation"

        fun playAnimation(animate: Boolean) {
            BubbleLog.d("%s.playAnimation() animate=%b", debugName, animate)
            val tv =
                bubble.taskView?.controller
                    ?: return logAndCleanup { w("%s.playAnimation() No task view", debugName) }
            val startT = SurfaceControl.Transaction()
            val leash =
                taskLeash
                    ?: return logAndCleanup { w("%s.playAnimation() No taskLeash", debugName) }
            startT.setPosition(leash, 0f, 0f)

            val fT =
                finishT ?: return logAndCleanup { w("%s.playAnimation() No finishT", debugName) }

            taskViewTransitions.prepareOpenAnimation(
                tv,
                true /* new */,
                startT,
                fT,
                taskInfo,
                leash,
                finishWct,
                true, /* showBackgroundForTopTransparentActivity */
            )
            // Add the task view task listener manually since we aren't going through
            // TaskViewTransitions (which normally sets up the listener via a pending launch cookie)
            taskOrganizer.addListenerForTaskId(tv, taskInfo.taskId)

            if (finishWct?.isEmpty == true) {
                finishWct = null
            }

            if (animate) {
                val startScale = dragData?.taskScale ?: 1f
                val snap =
                    snapshot
                        ?: return logAndCleanup { w("%s.playAnimation() No snapshot", debugName) }
                expandedViewAnimator.animateConvert(startT, startBounds, startScale, snap, leash) {
                    cleanup()
                }
            } else {
                startT.apply()
                cleanup()
            }
        }
    }
}

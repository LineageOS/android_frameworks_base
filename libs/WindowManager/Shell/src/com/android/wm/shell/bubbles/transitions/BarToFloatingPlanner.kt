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

import android.app.WindowConfiguration
import android.graphics.Rect
import android.os.Binder
import android.os.IBinder
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.WindowAnimationState
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.android.wm.shell.Flags
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubblePositioner
import com.android.wm.shell.bubbles.transitions.BubbleTransitions.TransactionProvider
import com.android.wm.shell.shared.bubbles.logging.BubbleLog
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.DetachResult
import com.android.wm.shell.transition.ITransitionAnimation
import com.android.wm.shell.transition.ITransitionPlanner
import kotlin.collections.ArrayList

/**
 * Handles bubble mode conversion from Bubble Bar to Floating specifically adapted for the
 * Mixpatcher (ITransitionPlanner) architecture.
 */
class BarToFloatingPlanner
@JvmOverloads
constructor(
    private val bubbleTransitions: BubbleTransitions,
    private val bubble: Bubble,
    private val positioner: BubblePositioner,
    private val transactionProvider: TransactionProvider = TransactionProvider {
        SurfaceControl.Transaction()
    },
) : BubbleTransitions.BubbleTransition, ITransitionPlanner {

    private val bounds = Rect()
    private val taskLeash: SurfaceControl
    private var transition: IBinder? = null
    private var dummyTransition: IBinder? = null
    private var isStarted = false
    private var canExpand = false
    private var surfaceCreated = false

    init {
        BubbleLog.d("BarToFloatingPlanner() key=%s", bubble.key)
        bubble.setCurrentTransition(this)
        taskLeash = bubble.taskView!!.controller.taskLeash
        dummyTransition = Binder()
        // enqueue a dummy transition to ignore task view bounds changes until the new views are
        // inflated and the task view is ready to be positioned.
        bubble.taskView?.controller?.let { controller ->
            bubbleTransitions.mTaskViewTransitions.enqueueExternal(controller) { dummyTransition }
        }
    }

    override fun surfaceCreated() {
        surfaceCreated = true
        if (canStart()) {
            startTransition()
        }
    }

    override fun continueExpand() {
        canExpand = true
        if (canStart()) {
            startTransition()
        }
    }

    private fun canStart(): Boolean {
        return canExpand && surfaceCreated && !isStarted && hasTaskInfo()
    }

    private fun hasTaskInfo(): Boolean {
        return bubble.taskView?.taskInfo != null
    }

    private fun startTransition() {
        BubbleLog.d("BarToFloatingPlanner.startTransition()")
        isStarted = true
        val tv = bubble.taskView
        if (tv == null) {
            BubbleLog.e("BarToFloatingPlanner.startTransition() bubble has no taskView!")
            cleanup()
            return
        }
        val taskInfo = tv.taskInfo
        if (taskInfo == null) {
            BubbleLog.e("BarToFloatingPlanner.startTransition() bubble taskView has no taskInfo!")
            cleanup()
            return
        }
        positioner.getTaskViewRestBounds(bounds)
        val wct = WindowContainerTransaction()
        bubbleTransitions.mTaskViewTransitions.updateTaskViewTaskBounds(wct, taskInfo, bounds)

        transition =
            bubbleTransitions.mTransitions.startMixpatcherTransition(
                WindowManager.TRANSIT_CHANGE,
                wct,
                listOf(this),
            )
    }

    override fun plan(
        plan: AnimationPlan,
        fullInfo: TransitionInfo,
        transition: IBinder,
        plannableInfo: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
    ) {
        if (!Flags.enableBubbleTransitionPlanner()) {
            throw IllegalStateException(
                "ITransitionPlanner.plan() should not be called if guarding flag is enabled"
            )
        }
        BubbleLog.d("BarToFloatingPlanner.plan() bubble=%s", bubble.key)

        if (transition != this.transition) {
            BubbleLog.e("BarToFloatingPlanner.plan transition does not match current transition!")
            cleanup()
            return
        }
        val token = findBubbleConversionChangeWCT(plannableInfo)
        if (token == null) {
            BubbleLog.e("BarToFloatingPlanner.plan: No plannable change found!")
            cleanup()
            return
        }

        val finishTransaction = SurfaceControl.Transaction()
        updateBubbleTask(startTransaction, finishTransaction)
        plan.setAnimation(token, BarToFloatingAnimation(this, finishTransaction))
    }

    override fun mergeWithUnfold(taskLeash: SurfaceControl?, finishT: SurfaceControl.Transaction) {
        updateBubbleTask(transactionProvider.get(), finishT)
        cleanup()
    }

    private fun updateBubbleTask(
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
    ) {
        val tv = bubble.taskView ?: return
        val expandedView = bubble.expandedView
        if (expandedView == null) {
            BubbleLog.e("BarToFloatingPlanner.updateBubbleTask %s expandedView is null", bubble.key)
            cleanup()
            return
        }

        val tvc = tv.controller
        val taskViewSurface = tv.surfaceControl
        val state = bubbleTransitions.mRepository.byTaskView(tvc) ?: return

        state.mVisible = true
        state.mBounds.set(bounds)

        startT.show(taskLeash)

        startT.reparent(taskLeash, taskViewSurface)
        startT.setPosition(taskLeash, 0f, 0f)
        startT.setCornerRadius(taskLeash, expandedView.cornerRadius)
        startT.setWindowCrop(taskLeash, bounds.width(), bounds.height())
        startT.setAlpha(taskLeash, 1f)

        finishT.reparent(taskLeash, taskViewSurface)
        finishT.setPosition(taskLeash, 0f, 0f)
        finishT.setWindowCrop(taskLeash, bounds.width(), bounds.height())

        bubble.expandedView?.setContentVisibility(true)
        bubbleTransitions.mTaskViewTransitions.removePendingTransitions(tv.controller)
        dummyTransition?.let {
            bubbleTransitions.mTaskViewTransitions.onExternalDone(it)
            dummyTransition = null
        }
    }

    private fun cleanup() {
        BubbleLog.d("BarToFloatingPlanner.cleanup()")
        bubble.setCurrentTransition(null)
        transition?.let {
            bubbleTransitions.mTaskViewTransitions.onExternalDone(it)
            transition = null
        }
        dummyTransition?.let {
            bubbleTransitions.mTaskViewTransitions.onExternalDone(it)
            dummyTransition = null
        }
        bubbleTransitions.mEnterTransitions.remove(transition)
    }

    override fun getDebugName(): String = "BarToFloatingPlanner"

    /**
     * Finds the window container token for a bubble conversion change.
     *
     * @return the [WindowContainerToken] for the bubble conversion change, or `null` if not found.
     */
    private fun findBubbleConversionChangeWCT(
        plannableInfo: TransitionInfo
    ): WindowContainerToken? {
        for (i in 0 until plannableInfo.changes.size) {
            val chg = plannableInfo.changes[i]
            val winMode = chg.taskInfo?.configuration?.windowConfiguration?.windowingMode
            BubbleLog.d("  chg %d: mode=%d winMode=%d", i, chg.mode, winMode)
            if (
                chg.mode == WindowManager.TRANSIT_CHANGE &&
                    winMode == WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW
            ) {
                return chg.container
            }
        }
        return null
    }

    private class BarToFloatingAnimation(
        private val planner: BarToFloatingPlanner,
        private val finishTransaction: SurfaceControl.Transaction,
    ) : ITransitionAnimation {

        override fun detach(
            containers: List<WindowContainerToken>,
            startTransaction: SurfaceControl.Transaction,
        ): DetachResult {
            planner.cleanup()
            val states = ArrayList<WindowAnimationState?>(containers.size)
            // Populate states with null since transition has no animation.
            repeat(containers.indices.count()) { states.add(null) }
            return DetachResult(states)
        }

        override fun end() {
            planner.cleanup()
        }

        override fun start(
            info: TransitionInfo,
            from: List<WindowAnimationState>,
            onFinished: ITransitionAnimation.IFinishedCallback,
        ) {
            BubbleLog.d("BarToFloating.BarToFloatingAnimation.start()")
            planner.cleanup()
            onFinished.onFinished(finishTransaction)
        }

        override fun getDebugName(): String {
            return "BarToFloatingAnimation"
        }
    }
}

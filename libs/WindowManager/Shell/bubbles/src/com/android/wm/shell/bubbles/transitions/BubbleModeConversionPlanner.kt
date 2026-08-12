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
import com.android.wm.shell.taskview.TaskView
import com.android.wm.shell.taskview.TaskViewRepository
import com.android.wm.shell.taskview.TaskViewTransitions
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.DetachResult
import com.android.wm.shell.transition.ITransitionAnimation
import com.android.wm.shell.transition.ITransitionPlanner
import com.android.wm.shell.transition.Transitions

/** Base planner for FloatingToBarPlanner and BarToFloatingPlanner encapsulating common logic. */
abstract class BubbleModeConversionPlanner
@JvmOverloads
constructor(
    protected val transitions: Transitions,
    protected val repository: TaskViewRepository,
    protected val taskViewTransitions: TaskViewTransitions,
    protected val bubbleTransitions: BubbleTransitions,
    protected val bubble: Bubble,
    protected val positioner: BubblePositioner,
    protected val transactionProvider: TransactionProvider = TransactionProvider {
        SurfaceControl.Transaction()
    },
) : BubbleTransitions.BubbleTransition, ITransitionPlanner {

    protected val bounds = Rect()
    protected val taskLeash: SurfaceControl
    protected var transition: IBinder? = null
    protected var isStarted = false
    protected var canExpand = false

    protected abstract val isReadyForTransition: Boolean

    abstract override fun getDebugName(): String

    protected abstract val transitionType: Int

    init {
        BubbleLog.d("%s() key=%s", debugName, bubble.key)
        bubble.setCurrentTransition(this)
        taskLeash = bubble.taskView!!.controller.taskLeash
    }

    override fun continueExpand() {
        canExpand = true
        if (canStart()) {
            startTransition()
        }
    }

    protected fun canStart(): Boolean {
        return isReadyForTransition && canExpand && !isStarted && hasTaskInfo()
    }

    protected fun hasTaskInfo(): Boolean {
        return bubble.taskView?.taskInfo != null
    }

    fun startTransition() {
        BubbleLog.d("%s.startTransition()", debugName)
        isStarted = true
        val tv = bubble.taskView
        if (tv == null) {
            BubbleLog.e("%s.startTransition() bubble has no taskView!", debugName)
            cleanup()
            return
        }
        val taskInfo = tv.taskInfo
        if (taskInfo == null) {
            BubbleLog.e("%s.startTransition() bubble taskView has no taskInfo!", debugName)
            cleanup()
            return
        }
        positioner.getTaskViewRestBounds(bounds)
        val wct = WindowContainerTransaction()
        taskViewTransitions.updateTaskViewTaskBounds(wct, taskInfo, bounds)

        transition = transitions.startMixpatcherTransition(transitionType, wct, listOf(this))

        postStartTransition(tv)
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
                "ITransitionPlanner.plan() should only be called when guarding flag is enabled"
            )
        }
        BubbleLog.d("%s.plan() bubble=%s", debugName, bubble.key)

        if (transition != this.transition) {
            BubbleLog.e("%s.plan transition does not match current transition!", debugName)
            cleanup()
            return
        }
        val token = findBubbleConversionChangeWCT(plannableInfo)
        if (token == null) {
            BubbleLog.e("%s.plan: No plannable change found!", debugName)
            cleanup()
            return
        }

        val finishTransaction = SurfaceControl.Transaction()
        updateBubbleTask(startTransaction, finishTransaction)
        plan.setAnimation(token, BubbleModeConversionAnimation(this, finishTransaction))
    }

    override fun mergeWithUnfold(taskLeash: SurfaceControl?, finishT: SurfaceControl.Transaction) {
        updateBubbleTask(transactionProvider.get(), finishT)
        cleanup()
    }

    fun updateBubbleTask(startT: SurfaceControl.Transaction, finishT: SurfaceControl.Transaction) {
        val tv = bubble.taskView ?: return
        val tvc = tv.controller
        val taskViewSurface = tv.surfaceControl
        val state = repository.byTaskView(tvc) ?: return
        val cornerRadiusProvider = getCornerRadiusProvider()
        if (cornerRadiusProvider == null) {
            cleanup()
            return
        }

        preUpdateBubbleTask(startT, taskViewSurface)

        state.mVisible = true
        state.mBounds.set(bounds)

        startT.show(taskLeash)
        startT.reparent(taskLeash, taskViewSurface)
        startT.setPosition(taskLeash, 0f, 0f)
        startT.setCornerRadius(taskLeash, cornerRadiusProvider.invoke())
        startT.setWindowCrop(taskLeash, bounds.width(), bounds.height())
        startT.setAlpha(taskLeash, 1f)

        finishT.reparent(taskLeash, taskViewSurface)
        finishT.setPosition(taskLeash, 0f, 0f)
        finishT.setWindowCrop(taskLeash, bounds.width(), bounds.height())

        postUpdateBubbleTask(tv)
    }

    /**
     * Gets the corner radius provider to apply to the task view during the transition.
     *
     * @return the corner radius provider, or `null` if the expanded view is not available, which
     *   typically indicates an unexpected state.
     */
    protected abstract fun getCornerRadiusProvider(): (() -> Float)?

    /**
     * Optional hook called before updating the bubble task.
     *
     * @param startT the start transaction for the transition.
     * @param taskViewSurface the surface control of the task view.
     */
    protected open fun preUpdateBubbleTask(
        startT: SurfaceControl.Transaction,
        taskViewSurface: SurfaceControl,
    ) {}

    /**
     * Optional hook called after the bubble task has been updated.
     *
     * @param tv the task view associated with the bubble.
     */
    protected open fun postUpdateBubbleTask(tv: TaskView) {}

    /**
     * Optional hook called after the transition has been started.
     *
     * @param tv the task view associated with the bubble.
     */
    protected open fun postStartTransition(tv: TaskView) {}

    protected open fun cleanup() {
        BubbleLog.d("%s.cleanup()", debugName)
        bubble.setCurrentTransition(null)
        transition?.let {
            bubbleTransitions.removeEnterTransition(it)
            taskViewTransitions.onExternalDone(it)
            transition = null
        }
    }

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
            BubbleLog.d(
                "%s.findBubbleConversionChangeWCT()  chg %d: mode=%d winMode=%d",
                debugName,
                i,
                chg.mode,
                winMode,
            )
            if (
                chg.mode == WindowManager.TRANSIT_CHANGE &&
                    winMode == WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW
            ) {
                return chg.container
            }
        }
        return null
    }

    private class BubbleModeConversionAnimation(
        private val planner: BubbleModeConversionPlanner,
        private val finishTransaction: SurfaceControl.Transaction,
    ) : ITransitionAnimation {

        override fun detach(
            containers: List<WindowContainerToken>,
            startTransaction: SurfaceControl.Transaction,
        ): DetachResult {
            planner.cleanup()
            return DetachResult(List(containers.size) { null })
        }

        override fun end() {
            planner.cleanup()
        }

        override fun start(
            info: TransitionInfo,
            from: List<WindowAnimationState>,
            onFinished: ITransitionAnimation.IFinishedCallback,
        ) {
            BubbleLog.d("%s.BubbleModeConversionAnimation.start()", planner.debugName)
            planner.cleanup()
            onFinished.onFinished(finishTransaction)
        }

        override fun getDebugName(): String {
            return "BubbleModeConversionAnimation"
        }
    }
}

/**
 * Handles bubble mode conversion from Floating to Bubble Bar specifically adapted for the
 * Mixpatcher (ITransitionPlanner) architecture.
 */
class FloatingToBarPlanner
@JvmOverloads
constructor(
    transitions: Transitions,
    repository: TaskViewRepository,
    taskViewTransitions: TaskViewTransitions,
    bubbleTransitions: BubbleTransitions,
    bubble: Bubble,
    positioner: BubblePositioner,
    transactionProvider: TransactionProvider = TransactionProvider { SurfaceControl.Transaction() },
) :
    BubbleModeConversionPlanner(
        transitions,
        repository,
        taskViewTransitions,
        bubbleTransitions,
        bubble,
        positioner,
        transactionProvider,
    ) {

    private var hasBounds = false

    override val isReadyForTransition: Boolean
        get() = hasBounds

    override fun getDebugName(): String = "FloatingToBarPlanner"

    override val transitionType: Int
        get() = Transitions.TRANSIT_BUBBLE_CONVERT_FLOATING_TO_BAR

    override fun continueConvert() {
        hasBounds = true
        if (canStart()) {
            startTransition()
        }
    }

    override fun postStartTransition(tv: TaskView) {
        taskViewTransitions.removePendingTransitions(tv.controller)
        taskViewTransitions.enqueueRunningExternal(tv.controller, transition)
    }

    override fun getCornerRadiusProvider(): (() -> Float)? {
        val bubbleBarExpandedView = bubble.bubbleBarExpandedView
        return if (bubbleBarExpandedView == null) {
            BubbleLog.e(
                "FloatingToBarPlanner.updateBubbleTask %s bubbleBarExpandedView is null",
                bubble.key,
            )
            null
        } else {
            { bubbleBarExpandedView.restingCornerRadius }
        }
    }

    override fun preUpdateBubbleTask(
        startT: SurfaceControl.Transaction,
        taskViewSurface: SurfaceControl,
    ) {
        val bubbleBarExpandedView = bubble.bubbleBarExpandedView ?: return
        startT.reparent(
            taskViewSurface,
            bubbleBarExpandedView.viewRootImpl.updateAndGetBoundsLayer(startT),
        )
    }

    override fun postUpdateBubbleTask(tv: TaskView) {
        transition?.let {
            taskViewTransitions.onExternalDone(it)
            transition = null
        }
    }
}

/**
 * Handles bubble mode conversion from Bubble Bar to Floating specifically adapted for the
 * Mixpatcher (ITransitionPlanner) architecture.
 */
class BarToFloatingPlanner
@JvmOverloads
constructor(
    transitions: Transitions,
    repository: TaskViewRepository,
    taskViewTransitions: TaskViewTransitions,
    bubbleTransitions: BubbleTransitions,
    bubble: Bubble,
    positioner: BubblePositioner,
    transactionProvider: TransactionProvider = TransactionProvider { SurfaceControl.Transaction() },
) :
    BubbleModeConversionPlanner(
        transitions,
        repository,
        taskViewTransitions,
        bubbleTransitions,
        bubble,
        positioner,
        transactionProvider,
    ) {

    private var dummyTransition: IBinder? = Binder()
    private var surfaceCreated = false

    override val isReadyForTransition: Boolean
        get() = surfaceCreated

    override fun getDebugName(): String = "BarToFloatingPlanner"

    override val transitionType: Int
        get() = WindowManager.TRANSIT_CHANGE

    init {
        // enqueue a dummy transition to ignore task view bounds changes until the new views are
        // inflated and the task view is ready to be positioned.
        bubble.taskView?.controller?.let { controller ->
            taskViewTransitions.enqueueExternal(controller) { dummyTransition }
        }
    }

    override fun surfaceCreated() {
        surfaceCreated = true
        if (canStart()) {
            startTransition()
        }
    }

    override fun getCornerRadiusProvider(): (() -> Float)? {
        val expandedView = bubble.expandedView
        return if (expandedView == null) {
            BubbleLog.e("BarToFloatingPlanner.updateBubbleTask %s expandedView is null", bubble.key)
            null
        } else {
            { expandedView.cornerRadius }
        }
    }

    override fun postUpdateBubbleTask(tv: TaskView) {
        bubble.expandedView?.setContentVisibility(true)
        taskViewTransitions.removePendingTransitions(tv.controller)
        dummyTransition?.let {
            taskViewTransitions.onExternalDone(it)
            dummyTransition = null
        }
    }

    override fun cleanup() {
        super.cleanup()
        dummyTransition?.let {
            taskViewTransitions.onExternalDone(it)
            dummyTransition = null
        }
    }
}

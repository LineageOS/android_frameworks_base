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
import android.app.ActivityOptions
import android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
import android.app.PendingIntent
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.os.Binder
import android.os.IBinder
import android.view.SurfaceControl
import android.view.SurfaceView
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowAnimationState
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.android.launcher3.icons.BubbleIconFactory
import com.android.wm.shell.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleData
import com.android.wm.shell.bubbles.BubbleExpandedViewManager
import com.android.wm.shell.bubbles.BubbleExpandedViewTransitionAnimator
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.bubbles.BubblePositioner
import com.android.wm.shell.bubbles.BubbleStackView
import com.android.wm.shell.bubbles.BubbleTaskViewFactory
import com.android.wm.shell.bubbles.BubbleViewInfoTask
import com.android.wm.shell.bubbles.Bubbles
import com.android.wm.shell.bubbles.bar.BubbleBarLayerView
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.bubbles.BubbleBarLocation
import com.android.wm.shell.shared.bubbles.logging.BubbleLog
import com.android.wm.shell.taskview.TaskViewRepository
import com.android.wm.shell.taskview.TaskViewTransitions
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.DetachResult
import com.android.wm.shell.transition.ITransitionAnimation
import com.android.wm.shell.transition.ITransitionPlanner
import com.android.wm.shell.transition.Transitions
import java.util.concurrent.Executor

/**
 * Planner for launching a new task or converting an existing task into a bubble.
 *
 * Note: This class implements [Transitions.TransitionHandler] ONLY to override [handleRequestOnly]
 * in order to register itself as a planner for the transition. All other
 * [Transitions.TransitionHandler] methods should never be called under the mixpatcher architecture
 * and will throw [UnsupportedOperationException].
 */
class CreateBubblePlanner(
    private val bubble: Bubble,
    private val context: Context,
    expandedViewManager: BubbleExpandedViewManager,
    factory: BubbleTaskViewFactory,
    private val positioner: BubblePositioner,
    stackView: BubbleStackView?,
    layerView: BubbleBarLayerView?,
    iconFactory: BubbleIconFactory,
    inflateSync: Boolean,
    private val bubbleBarLocation: BubbleBarLocation?,
    private val bubbleTransitions: BubbleTransitions,
    private val taskViewTransitions: TaskViewTransitions,
    private val bubbleHelper: BubbleHelper,
    private val taskOrganizer: ShellTaskOrganizer,
    private val taskViewRepository: TaskViewRepository,
    private val bubbleData: BubbleData,
    private val mainExecutor: Executor,
    bubbleViewInfoTaskFactory: BubbleViewInfoTask.Factory,
) : BubbleTransitions.BubbleTransition, ITransitionPlanner, Transitions.TransitionHandler {

    private val expandedViewAnimator: BubbleExpandedViewTransitionAnimator =
        layerView ?: requireNotNull(stackView) { "Either layerView or stackView must be provided" }
    private val transitionProgress = BubbleTransitions.TransitionProgress()
    private var launchCookie: ActivityOptions.LaunchCookie? = null
    private var hasPlayed = false
    private var transition: IBinder? = null
    private var animationFinishCb: Runnable? = null
    private var animation: CreateBubblePlannerAnimation? = null

    init {
        BubbleLog.d(
            "%s() key=%s expanded=%b",
            debugName,
            bubble.key,
            expandedViewAnimator.isExpanded,
        )
        bubble.setInflateSynchronously(inflateSync)
        bubble.currentTransition = this
        bubble.inflate(
            ::onInflated,
            context,
            expandedViewManager,
            factory,
            stackView,
            layerView,
            iconFactory,
            false /* skipInflation */,
            bubbleViewInfoTaskFactory,
        )
    }

    override fun getDebugName(): String = "CreateBubblePlanner"

    private fun onInflated(b: Bubble) {
        BubbleLog.d("%s.onInflated()", debugName)
        require(b === bubble) { "inflate callback doesn't match bubble" }
        val launchBounds = Rect()
        positioner.getTaskViewRestBounds(launchBounds)

        val tv = b.taskView
        if (tv == null) {
            logAndCleanup { w("%s.onInflated() No task view for inflated bubble", debugName) }
            return
        }
        tv.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
        taskViewRepository.byTaskView(tv.controller)?.mVisible = true
        transitionProgress.setInflated()
        taskViewTransitions.enqueueExternal(tv.controller) {
            val cookie = ActivityOptions.LaunchCookie().also { launchCookie = it }
            val cookieBinder = cookie.binder
            bubbleTransitions.storePendingEnterTransition(cookieBinder, this)
            BubbleLog.d(
                "%s.onInflated() starting activity with pending cookie=%s",
                debugName,
                cookieBinder,
            )
            val opts =
                ActivityOptions.makeBasic().apply {
                    this.launchCookie = cookie
                    reparentLeafTaskToTda = true
                    bubbleHelper.getAppBubbleRootTaskToken()?.let { setLaunchRootTask(it) }
                    this.launchBounds = launchBounds
                }
            startBubbleActivity(opts)

            taskOrganizer.setPendingLaunchCookieListener(cookieBinder, tv.controller)

            BubbleLog.d("%s.onInflated() starting activity", debugName)

            // We use a stub transition here since we don't know what is incoming, but it
            // won't actually match any transition when queried in TaskViewTransitions,
            // which is Ok since we don't want TaskViewTransitions to handle this anyways.
            // However, we do need to use it whenever calling onExternalDone() instead of
            // the incoming transition.
            transition = Binder()
            transition
        }
    }

    private fun startBubbleActivity(opts: ActivityOptions) {
        if (bubble.isShortcut) {
            val shortcutInfo = bubble.shortcutInfo
            val launcherApps = context.getSystemService(LauncherApps::class.java)
            if (launcherApps != null && shortcutInfo != null) {
                launcherApps.startShortcut(shortcutInfo, null /* sourceBounds */, opts.toBundle())
            } else {
                BubbleLog.w(
                    "%s: Failed to launch shortcut - launcherApps or shortcutInfo is null",
                    debugName,
                )
            }
        } else if (bubble.isApp) {
            if (bubble.pendingIntent == null && bubble.intent == null) {
                logAndCleanup { w("%s.startBubbleActivity() No intent", debugName) }
                return
            }
            val sendOpts =
                ActivityOptions.makeBasic().apply {
                    setPendingIntentBackgroundActivityStartMode(
                        MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                    )
                }
            val sendOptsBundle = sendOpts.toBundle()
            val pendingIntent = bubble.pendingIntent
            val intentToLaunch =
                if (pendingIntent != null) {
                    sendOptsBundle.putAll(opts.toBundle())
                    pendingIntent
                } else {
                    val intent = bubble.intent!!
                    opts.setPendingIntentCreatorBackgroundActivityStartMode(
                        MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                    )
                    PendingIntent.getActivityAsUser(
                        context,
                        0,
                        intent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
                        opts.toBundle(),
                        bubble.user,
                    )
                }

            try {
                intentToLaunch.send(sendOptsBundle)
            } catch (e: PendingIntent.CanceledException) {
                BubbleLog.w("%s: Failed to launch app bubble: %s", debugName, e)
            }
        }
    }

    override fun handleRequestOnly(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): Transitions.RequestResult? {
        val bounds = Rect()
        positioner.getTaskViewRestBounds(bounds)
        val bubbleRootTask = bubbleHelper.getAppBubbleRootTaskToken()
        if (bubbleRootTask == null) {
            logAndCleanup { w("%s.handleRequestOnly() No root task token", debugName) }
            return null
        }
        val wct =
            WindowContainerTransaction().apply {
                setBounds(bubbleRootTask, bounds)
                setAlwaysOnTop(bubbleRootTask, true)
            }

        BubbleLog.d("%s.handleRequest(), set root bounds %s", debugName, bounds)
        return Transitions.RequestResult(wct, listOf(this))
    }

    override fun plan(
        plan: AnimationPlan,
        fullInfo: TransitionInfo,
        transition: IBinder,
        plannableInfo: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
    ) {
        check(Flags.enableBubbleTransitionPlanner()) {
            "$debugName.plan() should not be called if guarding flag is disabled"
        }
        BubbleLog.d("%s.plan() bubble=%s", debugName, bubble.key)

        val change = findMatchingChange(plannableInfo, startTransaction)
        val token = change?.container
        val changeTaskInfo = change?.taskInfo
        if (change == null || token == null || changeTaskInfo == null) {
            bubble.taskView?.controller?.setTaskNotFound()
            val reason =
                when {
                    change == null -> "change not found"
                    token == null -> "no container for change"
                    else -> "no task info for change"
                }

            logAndCleanup { e("%s.plan() Didn't get an expected TaskView - %s", debugName, reason) }
            return
        }

        bubbleData.notificationEntryUpdated(
            bubble,
            true /* suppressFlyout */,
            false /* showInShade */,
            bubbleBarLocation,
        )

        val taskLeash = change.leash
        val snapshot = change.snapshot
        val playConvertTaskAnimation =
            !TransitionUtil.isOpeningMode(change.mode) && snapshot != null
        val startBounds = Rect(change.startAbsBounds)

        val root = plannableInfo.getRoot(0)
        val left = startBounds.left - root.offset.x
        val top = startBounds.top - root.offset.y

        if (playConvertTaskAnimation) {
            startTransaction.setCrop(taskLeash, startBounds)
            startTransaction.setPosition(taskLeash, left.toFloat(), top.toFloat())
            startTransaction.show(snapshot)
            // Move snapshot to root so that it remains visible while task is moved to taskview
            startTransaction.reparent(snapshot, root.leash)
            startTransaction.setPosition(snapshot, left.toFloat(), top.toFloat())
            startTransaction.setLayer(snapshot, Int.MAX_VALUE)
        } else {
            startTransaction.setPosition(taskLeash, left.toFloat(), top.toFloat())
        }

        taskViewTransitions.onExternalDone(this.transition)
        this.transition = null
        transitionProgress.setTransitionReady()

        val finishTransaction = SurfaceControl.Transaction()
        val anim =
            CreateBubblePlannerAnimation(
                token = token,
                taskInfo = changeTaskInfo,
                taskLeash = taskLeash,
                snapshot = snapshot,
                startBounds = startBounds,
                playConvertTaskAnimation = playConvertTaskAnimation,
                finishTransaction = finishTransaction,
            )
        animation = anim
        plan.setAnimation(token, anim)
    }

    private fun findMatchingChange(
        plannableInfo: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
    ): TransitionInfo.Change? {
        var matchingChange: TransitionInfo.Change? = null
        for (i in plannableInfo.changes.indices.reversed()) {
            val chg = plannableInfo.changes[i]
            val chgTaskInfo = chg.taskInfo
            val isLaunchedTask =
                chgTaskInfo != null &&
                    (chg.mode == WindowManager.TRANSIT_CHANGE ||
                        TransitionUtil.isOpeningMode(chg.mode)) &&
                    chgTaskInfo.launchCookies.contains(launchCookie?.binder)
            if (isLaunchedTask) {
                if (matchingChange != null) {
                    BubbleLog.w(
                        "%s.plan() " + "prev matching change=%s, new=%s",
                        debugName,
                        matchingChange,
                        chg,
                    )
                }
                matchingChange = chg
                if (chg.mode != WindowManager.TRANSIT_CHANGE) {
                    startTransaction.setAlpha(chg.leash, 0f)
                }
            } else if (
                plannableInfo.type == WindowManager.TRANSIT_OPEN &&
                    TransitionUtil.isOpeningMode(chg.mode)
            ) {
                startTransaction.setAlpha(chg.leash, 1f)
            }
        }
        return matchingChange
    }

    override fun continueExpand() {
        transitionProgress.setReadyToExpand()
    }

    override fun surfaceCreated() {
        transitionProgress.setSurfaceReady()
        mainExecutor.execute {
            BubbleLog.d(
                "%s.surfaceCreated() readyToAnimate=%b",
                debugName,
                transitionProgress.isReadyToAnimate,
            )
            bubble.taskView?.controller?.let { tvc ->
                taskViewRepository.byTaskView(tvc)?.mVisible = true
            }
            if (transitionProgress.isReadyToAnimate) {
                animation?.playAnimation(true /* animate */)
            }
        }
    }

    private fun cleanup() {
        BubbleLog.d("%s.cleanup(): removeCookie=%s", debugName, launchCookie?.binder ?: "null")
        if (!hasPlayed) {
            bubbleData.dismissBubbleAndCollapse(bubble.key, Bubbles.DISMISS_ADDING_CANCELED)
        }
        bubble.currentTransition = null
        animationFinishCb?.run()
        animationFinishCb = null
        transition?.let {
            taskViewTransitions.onExternalDone(it)
            transition = null
        }
        launchCookie?.let { bubbleTransitions.clearPendingEnterTransition(it.binder) }
        animation = null
    }

    private inline fun logAndCleanup(logging: BubbleLog.() -> Unit) {
        BubbleLog.logging()
        cleanup()
    }

    override fun mergeAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        mergeTarget: IBinder,
        finishCallback: Transitions.TransitionFinishCallback,
    ) {
        throw UnsupportedOperationException(
            "mergeAnimation should not be called for planned transitions"
        )
    }

    override fun onTransitionConsumed(
        transition: IBinder,
        aborted: Boolean,
        finishTransaction: SurfaceControl.Transaction?,
    ) {
        throw UnsupportedOperationException(
            "onTransitionConsumed should not be called for planned transitions"
        )
    }

    override fun canAnimateTransition(info: TransitionInfo): Boolean {
        throw UnsupportedOperationException(
            "canAnimateTransition should not be called for planned transitions"
        )
    }

    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ): Boolean {
        throw UnsupportedOperationException(
            "startAnimation should not be called for planned transitions"
        )
    }

    override fun skip() {
        throw UnsupportedOperationException("skip should not be called for planned transitions")
    }

    private inner class CreateBubblePlannerAnimation(
        private val token: WindowContainerToken,
        private val taskInfo: ActivityManager.RunningTaskInfo,
        private val taskLeash: SurfaceControl,
        private val snapshot: SurfaceControl?,
        private val startBounds: Rect,
        private val playConvertTaskAnimation: Boolean,
        private val finishTransaction: SurfaceControl.Transaction,
    ) : ITransitionAnimation {

        private var startScale = 1.0f
        private var finishWct: WindowContainerTransaction? = WindowContainerTransaction()

        override fun detach(
            containers: List<WindowContainerToken>,
            startTransaction: SurfaceControl.Transaction,
        ): DetachResult {
            BubbleLog.w("%s.detach()", debugName)
            val states = containers.map { containerToken ->
                if (containerToken == token) {
                    hasPlayed = false
                    val state = expandedViewAnimator.cancelAnimation()
                    cleanup()
                    state ?: WindowAnimationState()
                } else {
                    WindowAnimationState()
                }
            }
            return DetachResult(states)
        }

        override fun end() {
            // TODO(b/483107404) implement proper jumping to the end position
            expandedViewAnimator.cancelAnimation()
            cleanup()
        }

        override fun start(
            info: TransitionInfo,
            from: List<WindowAnimationState>,
            onFinished: ITransitionAnimation.IFinishedCallback,
        ) {
            BubbleLog.d("%s.start()", debugName)
            if (from.isNotEmpty()) {
                val state = from.first()
                state.bounds?.roundOut(startBounds)
                startScale = state.scale
            }
            animationFinishCb = Runnable {
                finishWct?.takeUnless { it.isEmpty }?.let { taskOrganizer.applyTransaction(it) }
                onFinished.onFinished(finishTransaction)
            }
            startExpandAnim()
        }

        private fun startExpandAnim() {
            val animate = expandedViewAnimator.canExpandView(bubble)
            val priorBubble =
                if (animate) expandedViewAnimator.prepareConvertedView(bubble) else null
            BubbleLog.d(
                "%s.startExpandAnim(): readyToAnimate=%b",
                debugName,
                transitionProgress.isReadyToAnimate,
            )
            priorBubble?.let {
                val priorView = it.bubbleBarExpandedView
                expandedViewAnimator.removeViewFromTransition(priorView)
            }
            if (transitionProgress.isReadyToAnimate) {
                playAnimation(animate)
            }
        }

        override fun getDebugName(): String = "CreateBubblePlannerAnimation"

        fun playAnimation(animate: Boolean) {
            BubbleLog.d("%s.playAnimation(): playConvert=%b", debugName, playConvertTaskAnimation)
            hasPlayed = true
            val tv = bubble.taskView
            if (tv == null) {
                logAndCleanup { w("%s.playAnimation() No task view", debugName) }
                return
            }
            val tvc = tv.controller
            val startT = SurfaceControl.Transaction()
            startT.setPosition(taskLeash, 0f, 0f)
            if (!playConvertTaskAnimation) {
                startT
                    .reparent(taskLeash, tv.surfaceControl)
                    .setAlpha(taskLeash, 1f)
                    .show(taskLeash)
            }
            taskViewTransitions.prepareOpenAnimation(
                tvc,
                true /* new */,
                startT,
                finishTransaction,
                taskInfo,
                taskLeash,
                finishWct,
                true, /* showBackgroundForTopTransparentActivity */
            )

            if (finishWct?.isEmpty == true) {
                finishWct = null
            }

            if (animate) {
                if (playConvertTaskAnimation) {
                    val snap = snapshot
                    if (snap == null) {
                        logAndCleanup { w("%s.playAnimation() No snapshot", debugName) }
                        return
                    }
                    expandedViewAnimator.animateConvert(
                        startT,
                        startBounds,
                        startScale,
                        snap,
                        taskLeash,
                    ) {
                        cleanup()
                    }
                } else {
                    startT.apply()
                    expandedViewAnimator.animateExpand(null) { cleanup() }
                }
            } else {
                startT.apply()
                cleanup()
            }
        }
    }
}

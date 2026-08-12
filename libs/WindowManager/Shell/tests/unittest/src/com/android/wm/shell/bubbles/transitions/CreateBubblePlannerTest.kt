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

import android.app.ActivityManager.RunningTaskInfo
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Rect
import android.graphics.RectF
import android.os.IBinder
import android.os.UserHandle
import android.platform.test.annotations.EnableFlags
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.WindowAnimationState
import androidx.test.filters.SmallTest
import com.android.launcher3.icons.BubbleIconFactory
import com.android.testing.wm.util.MockToken
import com.android.wm.shell.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.bubbles.BubbleData
import com.android.wm.shell.bubbles.BubbleExpandedViewManager
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.bubbles.BubblePositioner
import com.android.wm.shell.bubbles.BubbleStackView
import com.android.wm.shell.bubbles.BubbleTaskView
import com.android.wm.shell.bubbles.BubbleTaskViewFactory
import com.android.wm.shell.bubbles.BubbleViewInfoTask
import com.android.wm.shell.bubbles.bar.BubbleBarLayerView
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.SyncTransactionQueue
import com.android.wm.shell.shared.bubbles.BubbleBarLocation
import com.android.wm.shell.taskview.TaskView
import com.android.wm.shell.taskview.TaskViewRepository
import com.android.wm.shell.taskview.TaskViewTaskController
import com.android.wm.shell.taskview.TaskViewTransitions
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.ITransitionAnimation
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

/**
 * Tests of [CreateBubblePlanner].
 *
 * Build/Install/Run: atest WMShellUnitTests:CreateBubblePlannerTest
 */
@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_BUBBLE_TRANSITION_PLANNER)
class CreateBubblePlannerTest : ShellTestCase() {

    private val transitions = mock<Transitions>()
    private val bubbleData = mock<BubbleData>()
    private val bubble = mock<Bubble>()
    private val taskView = mock<TaskView>()
    private val taskViewTaskController = mock<TaskViewTaskController>()
    private val taskOrganizer = mock<ShellTaskOrganizer>()
    private val bubbleViewInfoTaskFactory = mock<BubbleViewInfoTask.Factory>()
    private val positioner = mock<BubblePositioner>()
    private val stackView = mock<BubbleStackView>()
    private val layerView = mock<BubbleBarLayerView>()
    private val iconFactory = mock<BubbleIconFactory>()
    private val expandedViewManager = mock<BubbleExpandedViewManager>()
    private val shellExecutor = mock<ShellExecutor>()
    private val syncQueue = mock<SyncTransactionQueue>()
    private val bubbleController = mock<BubbleController>()
    private val pendingIntent = mock<PendingIntent>()
    private val rootTaskToken = MockToken().token()
    private val rootTaskBinder = mock<IBinder>()

    private lateinit var repository: TaskViewRepository
    private lateinit var bubbleHelper: BubbleHelper
    private lateinit var taskViewTransitions: TaskViewTransitions
    private lateinit var bubbleTaskViewFactory: BubbleTaskViewFactory
    private lateinit var bubbleTransitions: BubbleTransitions

    private val defaultLaunchBounds = Rect(0, 0, 100, 100)
    private var inflateCallback: BubbleViewInfoTask.Callback? = null

    companion object {
        private const val FULLSCREEN_TASK_WIDTH = 200
        private const val FULLSCREEN_TASK_HEIGHT = 100
    }

    @Before
    fun setUp() {
        shellExecutor.stub {
            on { execute(any()) } doAnswer
                { invocation ->
                    val runnable = invocation.getArgument<Runnable>(0)
                    runnable.run()
                    null
                }
        }
        transitions.stub { on { mainExecutor } doReturn shellExecutor }

        repository = TaskViewRepository()
        bubbleHelper = mock<BubbleHelper>()
        taskViewTransitions =
            TaskViewTransitions(
                transitions,
                repository,
                taskOrganizer,
                Optional.of(bubbleHelper),
                Optional.empty(),
            )

        bubbleTaskViewFactory = BubbleTaskViewFactory {
            val tvController =
                TaskViewTaskController(mContext, taskOrganizer, taskViewTransitions, syncQueue)
            val tv = TaskView(mContext, taskViewTransitions, tvController)
            BubbleTaskView(tv, shellExecutor, bubbleController)
        }

        bubbleTransitions =
            BubbleTransitions(
                mContext,
                transitions,
                taskOrganizer,
                repository,
                bubbleData,
                taskViewTransitions,
                bubbleViewInfoTaskFactory,
                bubbleHelper,
            )

        bubble.stub {
            on {
                inflate(any(), any(), any(), any(), any(), anyOrNull(), any(), any(), any())
            } doAnswer
                { invocation ->
                    inflateCallback = invocation.getArgument(0) as BubbleViewInfoTask.Callback
                    null
                }
            on { taskView } doReturn taskView
        }

        taskView.stub { on { controller } doReturn taskViewTaskController }
        taskViewTaskController.stub { on { taskInfo } doReturn RunningTaskInfo() }
        repository.add(taskViewTaskController)

        positioner.stub {
            on { getTaskViewRestBounds(any()) } doAnswer
                { invocation ->
                    val rect = invocation.getArgument<Rect>(0)
                    rect.set(defaultLaunchBounds)
                    null
                }
        }

        rootTaskToken.stub { on { asBinder() } doReturn rootTaskBinder }
        bubbleHelper.stub { on { getAppBubbleRootTaskToken() } doReturn rootTaskToken }
    }

    private fun createPlanner(): CreateBubblePlanner {
        return CreateBubblePlanner(
            bubble,
            mContext,
            expandedViewManager,
            bubbleTaskViewFactory,
            positioner,
            stackView,
            layerView,
            iconFactory,
            false /* inflateSync */,
            BubbleBarLocation.RIGHT,
            bubbleTransitions,
            taskViewTransitions,
            bubbleHelper,
            taskOrganizer,
            repository,
            bubbleData,
            shellExecutor,
            bubbleViewInfoTaskFactory,
        )
    }

    private fun setupBubble(
        bubble: Bubble,
        taskView: TaskView,
        taskViewTaskController: TaskViewTaskController,
    ): RunningTaskInfo {
        val taskInfo =
            RunningTaskInfo().apply {
                token = MockToken().token()
                configuration.windowConfiguration.activityType =
                    WindowManager.LayoutParams.TYPE_APPLICATION_STARTING
            }
        taskInfo.configuration.windowConfiguration.activityType = 1 // ACTIVITY_TYPE_STANDARD
        taskViewTaskController.stub { on { getTaskInfo() } doReturn taskInfo }
        taskView.stub { on { controller } doReturn taskViewTaskController }
        bubble.stub { on { getTaskView() } doReturn taskView }
        taskView.stub { on { getTaskInfo() } doReturn taskInfo }
        val taskLeash = SurfaceControl.Builder().setName("taskLeash").build()
        taskViewTaskController.stub { on { getTaskLeash() } doReturn taskLeash }
        repository.add(taskViewTaskController)
        return taskInfo
    }

    private fun setupAppBubble(): RunningTaskInfo {
        return setupAppBubble(bubble, taskView, taskViewTaskController)
    }

    private fun setupAppBubble(
        bubble: Bubble,
        taskView: TaskView,
        taskViewTaskController: TaskViewTaskController,
    ): RunningTaskInfo {
        bubble.stub {
            on { isApp } doReturn true
            on { intent } doReturn Intent()
            on { user } doReturn UserHandle(0)
        }
        val taskInfo = setupBubble(bubble, taskView, taskViewTaskController)
        bubbleHelper.stub {
            on { isAppBubbleTask(taskInfo) } doReturn true
            on { getAppBubbleRootTaskToken() } doReturn rootTaskToken
        }
        rootTaskToken.stub { on { asBinder() } doReturn rootTaskBinder }
        return taskInfo
    }

    private fun setupConvertTransition(
        taskInfo: RunningTaskInfo,
        taskLeash: SurfaceControl,
        snapshot: SurfaceControl?,
        launchCookieBinder: IBinder?,
    ): TransitionInfo {
        return setUpTransition(
            taskInfo,
            taskLeash,
            snapshot,
            launchCookieBinder,
            WindowManager.TRANSIT_OPEN,
            WindowManager.TRANSIT_CHANGE,
        )
    }

    private fun setupToFrontTransition(
        taskInfo: RunningTaskInfo,
        taskLeash: SurfaceControl,
        snapshot: SurfaceControl?,
        launchCookieBinder: IBinder?,
    ): TransitionInfo {
        return setUpTransition(
            taskInfo,
            taskLeash,
            snapshot,
            launchCookieBinder,
            WindowManager.TRANSIT_OPEN,
            WindowManager.TRANSIT_TO_FRONT,
        )
    }

    private fun setUpTransition(
        taskInfo: RunningTaskInfo,
        taskLeash: SurfaceControl,
        snapshot: SurfaceControl?,
        launchCookieBinder: IBinder?,
        transitionType: Int,
        transitionMode: Int,
    ): TransitionInfo {
        val info = TransitionInfo(transitionType, 0)
        val chg =
            TransitionInfo.Change(taskInfo.token, taskLeash).apply {
                setTaskInfo(taskInfo)
                mode = transitionMode
                startAbsBounds.set(0, 0, FULLSCREEN_TASK_WIDTH, FULLSCREEN_TASK_HEIGHT)
                if (snapshot != null) {
                    setSnapshot(snapshot, 0f)
                }
            }
        if (launchCookieBinder != null) {
            taskInfo.launchCookies.add(launchCookieBinder)
        }
        info.addChange(chg)
        info.addRoot(TransitionInfo.Root(0, mock<SurfaceControl>(), 0, 0))
        return info
    }

    @Test
    fun testLaunchOrConvert_processChangesFindMatching_mutuallyExclusiveAlpha() {
        val taskInfo = setupAppBubble()
        bubble.stub { on { pendingIntent } doReturn pendingIntent }
        val planner = createPlanner()
        inflateCallback!!.onBubbleViewsReady(bubble)

        val launchCookieBinder = bubbleTransitions.mPendingEnterTransitions.keys.first()
        val taskLeash = SurfaceControl.Builder().setName("taskLeash").build()
        val toFrontTransition =
            setupToFrontTransition(taskInfo, taskLeash, null, launchCookieBinder)

        val transitionToken = mock<IBinder>()
        val startT = mock<SurfaceControl.Transaction>()
        val animationPlan = mock<AnimationPlan>()

        planner.plan(animationPlan, toFrontTransition, transitionToken, toFrontTransition, startT)

        verify(startT).setAlpha(taskLeash, 0f)
        verify(startT, never()).setAlpha(taskLeash, 1f)
    }

    @Test
    fun testPlan_findMatchingChange_setsAlpha1fForNonMatchingOpeningChange() {
        val taskInfo = setupAppBubble()
        bubble.stub { on { pendingIntent } doReturn pendingIntent }
        val planner = createPlanner()
        inflateCallback!!.onBubbleViewsReady(bubble)

        val launchCookieBinder = bubbleTransitions.mPendingEnterTransitions.keys.first()
        val taskLeash = SurfaceControl.Builder().setName("taskLeash").build()
        val toFrontTransition =
            setupToFrontTransition(taskInfo, taskLeash, null, launchCookieBinder)

        val otherTaskInfo = RunningTaskInfo().apply { token = MockToken().token() }
        val otherLeash = SurfaceControl.Builder().setName("otherLeash").build()
        val otherChange =
            TransitionInfo.Change(otherTaskInfo.token, otherLeash).apply {
                setTaskInfo(otherTaskInfo)
                mode = WindowManager.TRANSIT_OPEN
            }
        toFrontTransition.addChange(otherChange)

        val transitionToken = mock<IBinder>()
        val startT = mock<SurfaceControl.Transaction>()
        val animationPlan = mock<AnimationPlan>()

        planner.plan(animationPlan, toFrontTransition, transitionToken, toFrontTransition, startT)

        verify(startT).setAlpha(taskLeash, 0f)
        verify(startT).setAlpha(otherLeash, 1f)
    }

    @Test
    fun testLaunchOrConvert_plan() {
        val taskInfo = setupAppBubble()
        bubble.stub { on { pendingIntent } doReturn pendingIntent }
        val planner = createPlanner()
        inflateCallback!!.onBubbleViewsReady(bubble)

        val launchCookieBinder = bubbleTransitions.mPendingEnterTransitions.keys.first()
        val taskLeash = SurfaceControl.Builder().setName("taskLeash").build()
        val convertTransition =
            setupConvertTransition(taskInfo, taskLeash, null, launchCookieBinder)
        val transitionToken = mock<IBinder>()
        val startT = mock<SurfaceControl.Transaction>()
        val animationPlan = mock<AnimationPlan>()

        planner.plan(animationPlan, convertTransition, transitionToken, convertTransition, startT)

        val animCaptor = argumentCaptor<ITransitionAnimation>()
        verify(animationPlan).setAnimation(eq(taskInfo.token!!), animCaptor.capture())

        verify(startT).setPosition(taskLeash, 0f, 0f)

        verify(bubbleData)
            .notificationEntryUpdated(eq(bubble), eq(true), eq(false), eq(BubbleBarLocation.RIGHT))
    }

    @Test
    fun testPlan_playConvertTaskAnimation_setsStartTransaction() {
        val taskInfo = setupAppBubble()
        bubble.stub { on { pendingIntent } doReturn pendingIntent }
        val planner = createPlanner()
        inflateCallback!!.onBubbleViewsReady(bubble)

        val launchCookieBinder = bubbleTransitions.mPendingEnterTransitions.keys.first()
        val taskLeash = SurfaceControl.Builder().setName("taskLeash").build()
        val snapshot = SurfaceControl.Builder().setName("snapshot").build()
        val convertTransition =
            setupConvertTransition(taskInfo, taskLeash, snapshot, launchCookieBinder)
        val transitionToken = mock<IBinder>()
        val startT = mock<SurfaceControl.Transaction>()
        val animationPlan = mock<AnimationPlan>()

        planner.plan(animationPlan, convertTransition, transitionToken, convertTransition, startT)

        val rootLeash = convertTransition.getRoot(0).leash
        verify(startT).setCrop(taskLeash, Rect(0, 0, FULLSCREEN_TASK_WIDTH, FULLSCREEN_TASK_HEIGHT))
        verify(startT).setPosition(taskLeash, 0f, 0f)
        verify(startT).show(snapshot)
        verify(startT).reparent(snapshot, rootLeash)
        verify(startT).setPosition(snapshot, 0f, 0f)
        verify(startT).setLayer(snapshot, Int.MAX_VALUE)
    }

    @Test
    fun testLaunchOrConvert_plan_animation_whenNotConvert() {
        val taskInfo = setupAppBubble()
        bubble.stub { on { pendingIntent } doReturn pendingIntent }
        val planner = createPlanner()
        inflateCallback!!.onBubbleViewsReady(bubble)

        val launchCookieBinder = bubbleTransitions.mPendingEnterTransitions.keys.first()
        val taskLeash = SurfaceControl.Builder().setName("taskLeash").build()
        val convertTransition =
            setupConvertTransition(taskInfo, taskLeash, null, launchCookieBinder)
        val animationPlan = mock<AnimationPlan>()
        val startT = mock<SurfaceControl.Transaction>()

        planner.plan(animationPlan, convertTransition, mock<IBinder>(), convertTransition, startT)

        val animCaptor = argumentCaptor<ITransitionAnimation>()
        verify(animationPlan).setAnimation(eq(taskInfo.token!!), animCaptor.capture())

        val animation = animCaptor.firstValue
        assertThat(animation).isNotNull()

        val finishCallback = mock<ITransitionAnimation.IFinishedCallback>()
        animation.start(convertTransition, emptyList(), finishCallback)

        verify(layerView).canExpandView(eq(bubble))

        planner.surfaceCreated()
        verify(layerView).animateExpand(anyOrNull(), any())
    }

    @Test
    fun testLaunchOrConvert_plan_usesWindowAnimationState() {
        val taskInfo = setupAppBubble()
        bubble.stub { on { pendingIntent } doReturn pendingIntent }
        val planner = createPlanner()
        inflateCallback!!.onBubbleViewsReady(bubble)

        val launchCookieBinder = bubbleTransitions.mPendingEnterTransitions.keys.first()
        val taskLeash = SurfaceControl.Builder().setName("taskLeash").build()
        val snapshot = SurfaceControl.Builder().setName("snapshot").build()
        val info = setupConvertTransition(taskInfo, taskLeash, snapshot, launchCookieBinder)
        val transitionToken = mock<IBinder>()
        val animationPlan = mock<AnimationPlan>()
        val startT = mock<SurfaceControl.Transaction>()

        planner.plan(animationPlan, info, transitionToken, info, startT)

        val animCaptor = argumentCaptor<ITransitionAnimation>()
        verify(animationPlan).setAnimation(eq(taskInfo.token!!), animCaptor.capture())

        val state =
            WindowAnimationState().apply {
                bounds = RectF(50f, 50f, 250f, 150f)
                scale = 0.8f
            }

        animCaptor.firstValue.start(
            info,
            listOf(state),
            mock<ITransitionAnimation.IFinishedCallback>(),
        )
        planner.surfaceCreated()

        verify(layerView)
            .animateConvert(
                any(),
                eq(Rect(50, 50, 250, 150)),
                eq(0.8f),
                eq(snapshot),
                eq(taskLeash),
                any(),
            )
    }

    @Test
    fun testLaunchOrConvert_detach_defaultState() {
        val taskInfo = setupAppBubble()
        bubble.stub { on { pendingIntent } doReturn pendingIntent }
        val planner = createPlanner()
        inflateCallback!!.onBubbleViewsReady(bubble)

        val launchCookieBinder = bubbleTransitions.mPendingEnterTransitions.keys.first()
        val taskLeash = SurfaceControl.Builder().setName("taskLeash").build()
        val info = setupConvertTransition(taskInfo, taskLeash, null, launchCookieBinder)
        val transitionToken = mock<IBinder>()
        val animationPlan = mock<AnimationPlan>()
        val startT = mock<SurfaceControl.Transaction>()

        planner.plan(animationPlan, info, transitionToken, info, startT)

        val animCaptor = argumentCaptor<ITransitionAnimation>()
        verify(animationPlan).setAnimation(eq(taskInfo.token!!), animCaptor.capture())

        val animation = animCaptor.firstValue
        assertThat(animation).isNotNull()

        animation.start(info, emptyList(), mock<ITransitionAnimation.IFinishedCallback>())
        planner.surfaceCreated()

        layerView.stub { on { cancelAnimation() } doReturn null }

        val result = animation.detach(listOf(taskInfo.token!!), startT)

        verify(layerView).cancelAnimation()

        val defaultState = WindowAnimationState()
        assertThat(result).isNotNull()
        val states = result.get()
        assertThat(states).hasSize(1)
        val resultState = states[0]
        assertThat(resultState.scale).isEqualTo(defaultState.scale)
        assertThat(resultState.bounds).isNull()
        assertThat(resultState.timestamp).isEqualTo(defaultState.timestamp)
    }

    @Test
    fun testLaunchOrConvert_detach_withState() {
        val taskInfo = setupAppBubble()
        bubble.stub { on { pendingIntent } doReturn pendingIntent }
        val planner = createPlanner()
        inflateCallback!!.onBubbleViewsReady(bubble)

        val launchCookieBinder = bubbleTransitions.mPendingEnterTransitions.keys.first()
        val taskLeash = SurfaceControl.Builder().setName("taskLeash").build()
        val info = setupConvertTransition(taskInfo, taskLeash, null, launchCookieBinder)
        val transitionToken = mock<IBinder>()
        val animationPlan = mock<AnimationPlan>()
        val startT = mock<SurfaceControl.Transaction>()

        planner.plan(animationPlan, info, transitionToken, info, startT)

        val animCaptor = argumentCaptor<ITransitionAnimation>()
        verify(animationPlan).setAnimation(eq(taskInfo.token!!), animCaptor.capture())

        val animation = animCaptor.firstValue
        assertThat(animation).isNotNull()

        animation.start(info, emptyList(), mock<ITransitionAnimation.IFinishedCallback>())
        planner.surfaceCreated()

        val state =
            WindowAnimationState().apply {
                bounds = RectF(10f, 20f, 30f, 40f)
                scale = 0.5f
            }
        layerView.stub { on { cancelAnimation() } doReturn state }

        val result = animation.detach(listOf(taskInfo.token!!), startT)

        verify(layerView).cancelAnimation()

        assertThat(result).isNotNull()
        val states = result.get()
        assertThat(states).hasSize(1)
        assertThat(states[0].bounds).isEqualTo(RectF(10f, 20f, 30f, 40f))
        assertThat(states[0].scale).isEqualTo(0.5f)
    }
}

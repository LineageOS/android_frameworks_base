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
import android.app.Notification
import android.content.ComponentName
import android.os.Binder
import android.os.UserHandle
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import com.android.launcher3.icons.BubbleIconFactory
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.bubbles.BubbleData
import com.android.wm.shell.bubbles.BubbleEducationController
import com.android.wm.shell.bubbles.BubbleExpandedViewManager
import com.android.wm.shell.bubbles.BubbleExpandedViewTransitionAnimator
import com.android.wm.shell.bubbles.BubblePositioner
import com.android.wm.shell.bubbles.BubbleStackView
import com.android.wm.shell.bubbles.BubbleTaskView
import com.android.wm.shell.bubbles.BubbleTaskViewFactory
import com.android.wm.shell.bubbles.BubbleViewInfoTask
import com.android.wm.shell.bubbles.FakeBubbleHelper
import com.android.wm.shell.bubbles.appinfo.BubbleAppInfoProvider
import com.android.wm.shell.bubbles.bar.BubbleBarLayerView
import com.android.wm.shell.bubbles.logging.BubbleLogger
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
import org.mockito.Answers
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Tests of {@link BubbleTaskSwitchPlanner}. */
@SmallTest
class BubbleTaskSwitchPlannerTest : ShellTestCase() {

    private val transitions = mock<Transitions>()
    private val mainExecutor = TestShellExecutor().apply { mIsCurrentThread = true }
    private val repository = TaskViewRepository()
    private val bubbleHelper = TestBubbleHelper()
    private val taskOrganizer = mock<ShellTaskOrganizer>()
    private lateinit var taskViewTransitions: TaskViewTransitions
    private lateinit var bubbleData: BubbleData
    private val bubbleViewInfoTaskFactory = mock<BubbleViewInfoTask.Factory>()
    private lateinit var bubbleTransitions: BubbleTransitions

    private val bubbleController = mock<BubbleController>()
    private val expandedViewManager = mock<BubbleExpandedViewManager>()
    private val taskViewFactory = mock<BubbleTaskViewFactory>()
    private val stackView = mock<BubbleStackView>()
    private val layerView = mock<BubbleBarLayerView>()
    private val iconFactory = mock<BubbleIconFactory>()

    private val transitionToken = Binder()
    private val plan = mock<AnimationPlan>()
    private val startT = mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)

    private lateinit var closingBubble: Bubble
    private lateinit var openingBubble: Bubble
    private val closingTaskView = mock<TaskView>()
    private val closingTaskViewController = mock<TaskViewTaskController>()
    private val openingTaskView = mock<TaskView>()
    private val openingTaskViewController = mock<TaskViewTaskController>()

    private val closingTaskId = 101
    private val openingTaskId = 102

    private lateinit var closingTaskInfo: RunningTaskInfo
    private lateinit var openingTaskInfo: RunningTaskInfo
    private lateinit var request: TransitionRequestInfo

    @Before
    fun setUp() {
        transitions.stub { on { mainExecutor } doReturn mainExecutor }
        taskOrganizer.stub { on { executor } doReturn mainExecutor }

        taskViewTransitions =
            spy(
                TaskViewTransitions(
                    transitions,
                    repository,
                    taskOrganizer,
                    Optional.of(bubbleHelper),
                    Optional.empty(),
                )
            )

        val mockInflationTask = mock<BubbleViewInfoTask>()
        bubbleViewInfoTaskFactory.stub {
            on { create(any(), any(), any(), any(), any(), any(), any(), any(), any()) } doReturn
                mockInflationTask
        }

        val positioner = mock<BubblePositioner>().apply { stub { on { maxBubbles } doReturn 5 } }

        val realBubbleData =
            BubbleData(
                mContext,
                mock<BubbleLogger>(),
                positioner,
                mock<BubbleEducationController>(),
                mock<BubbleAppInfoProvider>(),
                mainExecutor,
            )
        bubbleData = spy(realBubbleData)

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

        closingTaskInfo =
            RunningTaskInfo().apply {
                taskId = closingTaskId
                token = mock()
                baseActivity = ComponentName("com.example.closing", "MainActivity")
            }
        openingTaskInfo =
            RunningTaskInfo().apply {
                taskId = openingTaskId
                token = mock()
                baseActivity = ComponentName("com.example.opening", "MainActivity")
            }

        request = TransitionRequestInfo(WindowManager.TRANSIT_OPEN, openingTaskInfo, mock())

        closingBubble = spy(Bubble.createTaskBubble(closingTaskInfo, UserHandle.of(0), null))
        val closingBubbleTaskView =
            mock<BubbleTaskView>().apply { stub { on { taskView } doReturn closingTaskView } }
        closingBubble.getOrCreateBubbleTaskView { closingBubbleTaskView }

        openingBubble = spy(Bubble.createTaskBubble(openingTaskInfo, UserHandle.of(0), null))
        val openingBubbleTaskView =
            mock<BubbleTaskView>().apply { stub { on { taskView } doReturn openingTaskView } }
        openingBubble.getOrCreateBubbleTaskView { openingBubbleTaskView }
        closingTaskView.stub {
            on { taskInfo } doReturn closingTaskInfo
            on { controller } doReturn closingTaskViewController
            on { surfaceControl } doReturn mock()
        }

        bubbleController.stub {
            on { getStackView() } doReturn stackView
            on { getLayerView() } doReturn layerView
            on { getExpandedViewManager() } doReturn expandedViewManager
            on { getBubbleTaskViewFactory() } doReturn taskViewFactory
            on { getBubbleIconFactory() } doReturn iconFactory
            on { isInflateSynchronously() } doReturn false
        }
        bubbleTransitions.setBubbleController(bubbleController)
        doReturn(openingBubble).whenever(bubbleData).getOrCreateBubble(openingTaskInfo)
    }

    @Test
    fun testPlan_successfulJumpcut() {
        // Setup Case 5 (Task Trampoline) info
        val plannableInfo = TransitionInfo(0, 0)
        val closingChange =
            TransitionInfo.Change(closingTaskInfo.token, mock()).apply {
                taskInfo = closingTaskInfo
                mode = WindowManager.TRANSIT_CLOSE
                leash = mock()
            }
        val openingChange =
            TransitionInfo.Change(openingTaskInfo.token, mock()).apply {
                taskInfo = openingTaskInfo
                mode = WindowManager.TRANSIT_OPEN
                leash = mock()
            }
        plannableInfo.addChange(openingChange)
        plannableInfo.addChange(closingChange)

        bubbleHelper.closingBubbleTask = closingChange
        bubbleHelper.enterBubbleTask = openingChange

        bubbleData.notificationEntryUpdated(closingBubble, true, false)
        bubbleData.selectedBubble = closingBubble
        bubbleData.isExpanded = true

        openingBubble.enable(Notification.BubbleMetadata.FLAG_AUTO_EXPAND_BUBBLE)

        assertThat(openingBubble.shouldAutoExpand()).isTrue()
        assertThat(bubbleData.isExpanded).isTrue()
        assertThat(bubbleData.selectedBubble).isEqualTo(closingBubble)
        assertThat(bubbleData.getBubbleInStackWithTaskId(closingTaskId)).isEqualTo(closingBubble)
        assertThat(bubbleData.getBubbleInStackWithTaskId(openingTaskId)).isNull()

        val planner = BubbleTaskSwitchPlanner(bubbleTransitions, request, transitionToken)

        planner.plan(plan, plannableInfo, transitionToken, plannableInfo, startT)

        // Verify animation was set on both changes
        verify(plan).setAnimation(eq(openingChange.container!!), any())
        verify(plan).setAnimation(eq(closingChange.container!!), any())

        // Verify data model switch
        assertThat(bubbleData.selectedBubble).isEqualTo(openingBubble)
        val bubbles = bubbleData.bubbles
        assertThat(bubbles).contains(openingBubble)
        assertThat(openingBubble.taskId).isEqualTo(openingTaskId)
        assertThat(bubbleData.getBubbleInStackWithTaskId(openingTaskId)).isEqualTo(openingBubble)

        // Verify transition registration on bubbles
        verify(openingBubble).setCurrentTransition(planner)
        verify(closingBubble).setCurrentTransition(planner)

        // Verify inflation started
        verify(openingBubble)
            .inflate(
                any(),
                eq(mContext),
                eq(expandedViewManager),
                eq(taskViewFactory),
                eq(stackView),
                eq(layerView),
                eq(iconFactory),
                eq(false),
                eq(bubbleTransitions.mBubbleViewInfoTaskFactory),
            )

        // Verify startTransaction reparents closing leash to closing task view
        verify(startT).reparent(closingChange.leash, closingTaskView.surfaceControl)
        verify(startT).setAlpha(openingChange.leash, 0f)
    }

    @Test
    fun testPlan_fallback_exitingBubbleNotInStack() {
        val plannableInfo = TransitionInfo(0, 0)

        val planner = BubbleTaskSwitchPlanner(bubbleTransitions, request, transitionToken)

        planner.plan(plan, plannableInfo, transitionToken, plannableInfo, startT)

        verify(plan, never()).setAnimation(any(), any())
        assertThat(bubbleData.selectedBubble).isNull()
    }

    @Test
    fun testPlan_fallback_openingBubbleAlreadyInStack() {
        val plannableInfo = TransitionInfo(0, 0)

        bubbleData.notificationEntryUpdated(closingBubble, true, false)
        bubbleData.selectedBubble = closingBubble
        bubbleData.isExpanded = true

        bubbleData.notificationEntryUpdated(openingBubble, true, false)

        val planner = BubbleTaskSwitchPlanner(bubbleTransitions, request, transitionToken)

        planner.plan(plan, plannableInfo, transitionToken, plannableInfo, startT)

        verify(plan, never()).setAnimation(any(), any())
        assertThat(bubbleData.selectedBubble).isEqualTo(closingBubble)
    }

    @Test
    fun testAnimationFlow_successful() {
        val plannableInfo = TransitionInfo(0, 0)
        val closingChange =
            TransitionInfo.Change(closingTaskInfo.token, mock()).apply {
                taskInfo = closingTaskInfo
                mode = WindowManager.TRANSIT_CLOSE
                leash = mock()
            }
        val openingChange =
            TransitionInfo.Change(openingTaskInfo.token, mock()).apply {
                taskInfo = openingTaskInfo
                mode = WindowManager.TRANSIT_OPEN
                leash = mock()
            }
        plannableInfo.addChange(openingChange)
        plannableInfo.addChange(closingChange)

        bubbleHelper.closingBubbleTask = closingChange
        bubbleHelper.enterBubbleTask = openingChange

        bubbleData.notificationEntryUpdated(closingBubble, true, false)
        bubbleData.selectedBubble = closingBubble
        bubbleData.isExpanded = true

        openingBubble.enable(Notification.BubbleMetadata.FLAG_AUTO_EXPAND_BUBBLE)

        val animationStartT = mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
        val planner =
            BubbleTaskSwitchPlanner(
                bubbleTransitions,
                request,
                transitionToken,
                { animationStartT },
            )

        var capturedAnim: ITransitionAnimation? = null
        plan.stub {
            on { setAnimation(eq(openingChange.container!!), any()) } doAnswer
                { invocation ->
                    capturedAnim = invocation.getArgument(1) as ITransitionAnimation
                    null
                }
        }

        planner.plan(plan, plannableInfo, transitionToken, plannableInfo, startT)

        val anim = requireNotNull(capturedAnim) { "Animation was not registered in plan" }

        // Start animation
        val finishCb = mock<ITransitionAnimation.IFinishedCallback>()
        anim.start(plannableInfo, emptyList(), finishCb)

        openingTaskView.stub { on { controller } doReturn openingTaskViewController }
        val openingTaskViewLeash = mock<SurfaceControl>()
        openingTaskView.stub { on { surfaceControl } doReturn openingTaskViewLeash }
        val dummyWct = mock<WindowContainerTransaction>()
        doReturn(true)
            .whenever(taskViewTransitions)
            .prepareOpenAnimation(
                eq(openingTaskViewController),
                any(),
                any(),
                any(),
                eq(openingTaskInfo),
                any(),
                eq(dummyWct),
                any(),
            )

        repository.add(openingTaskViewController)

        layerView.stub { on { canExpandView(openingBubble) } doReturn true }

        // Inflate (Capture and invoke callback)
        val callbackCaptor = argumentCaptor<BubbleViewInfoTask.Callback>()
        verify(openingBubble)
            .inflate(
                callbackCaptor.capture(),
                eq(mContext),
                eq(expandedViewManager),
                eq(taskViewFactory),
                eq(stackView),
                eq(layerView),
                eq(iconFactory),
                eq(false),
                eq(bubbleTransitions.mBubbleViewInfoTaskFactory),
            )
        callbackCaptor.firstValue.onBubbleViewsReady(openingBubble)

        // Verify prepareConvertedView is called early (do not wait for surface to prevent deadlock)
        val expandedViewAnimator = layerView as BubbleExpandedViewTransitionAnimator
        verify(expandedViewAnimator).prepareConvertedView(openingBubble)

        // 2. Surface created
        planner.surfaceCreated()

        // Verify task view transitions setup and reparenting
        verify(taskViewTransitions)
            .prepareOpenAnimation(
                eq(openingTaskViewController),
                eq(true),
                any(),
                any(),
                eq(openingTaskInfo),
                eq(openingChange.leash),
                any(),
                eq(true),
            )
        verify(taskOrganizer).addListenerForTaskId(openingTaskViewController, openingTaskId)

        // Verify animation start transaction
        verify(animationStartT).setAlpha(openingChange.leash, 1f)
        verify(animationStartT).setPosition(openingChange.leash, 0f, 0f)
        verify(animationStartT).reparent(openingChange.leash, openingTaskViewLeash)
        verify(animationStartT).show(openingChange.leash)
    }

    @Test(expected = IllegalArgumentException::class)
    fun testConstructor_throwsOnMissingTriggerTask() {
        val requestWithoutTask = TransitionRequestInfo(WindowManager.TRANSIT_OPEN, null, null)
        BubbleTaskSwitchPlanner(bubbleTransitions, requestWithoutTask, transitionToken)
    }

    @Test
    fun testPlan_returnsEarly_ifClosingTaskInfoIsNull() {
        val plannableInfo = TransitionInfo(0, 0)
        bubbleData.notificationEntryUpdated(closingBubble, true, false)
        bubbleData.selectedBubble = closingBubble
        bubbleData.isExpanded = true
        closingBubble.stub { on { taskView } doReturn null }

        val planner = BubbleTaskSwitchPlanner(bubbleTransitions, request, transitionToken)

        planner.plan(plan, plannableInfo, transitionToken, plannableInfo, startT)

        verify(plan, never()).setAnimation(any(), any())
    }

    @Test
    fun testAnimationFlow_onInflatedBeforeStart() {
        val plannableInfo = TransitionInfo(0, 0)
        val closingChange =
            TransitionInfo.Change(closingTaskInfo.token, mock()).apply {
                taskInfo = closingTaskInfo
                mode = WindowManager.TRANSIT_CLOSE
                leash = mock()
            }
        val openingChange =
            TransitionInfo.Change(openingTaskInfo.token, mock()).apply {
                taskInfo = openingTaskInfo
                mode = WindowManager.TRANSIT_OPEN
                leash = mock()
            }
        plannableInfo.addChange(openingChange)
        plannableInfo.addChange(closingChange)

        bubbleHelper.closingBubbleTask = closingChange
        bubbleHelper.enterBubbleTask = openingChange

        bubbleData.notificationEntryUpdated(closingBubble, true, false)
        bubbleData.selectedBubble = closingBubble
        bubbleData.isExpanded = true

        openingBubble.enable(Notification.BubbleMetadata.FLAG_AUTO_EXPAND_BUBBLE)

        val animationStartT = mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
        val planner =
            BubbleTaskSwitchPlanner(
                bubbleTransitions,
                request,
                transitionToken,
                { animationStartT },
            )

        var capturedAnim: ITransitionAnimation? = null
        plan.stub {
            on { setAnimation(eq(openingChange.container!!), any()) } doAnswer
                { invocation ->
                    capturedAnim = invocation.getArgument(1) as ITransitionAnimation
                    null
                }
        }

        planner.plan(plan, plannableInfo, transitionToken, plannableInfo, startT)

        val anim = requireNotNull(capturedAnim) { "Animation was not registered in plan" }

        openingTaskView.stub { on { controller } doReturn openingTaskViewController }
        val openingTaskViewLeash = mock<SurfaceControl>()
        openingTaskView.stub { on { surfaceControl } doReturn openingTaskViewLeash }
        val dummyWct = mock<WindowContainerTransaction>()
        doReturn(true)
            .whenever(taskViewTransitions)
            .prepareOpenAnimation(
                eq(openingTaskViewController),
                any(),
                any(),
                any(),
                eq(openingTaskInfo),
                any(),
                eq(dummyWct),
                any(),
            )

        repository.add(openingTaskViewController)
        layerView.stub { on { canExpandView(openingBubble) } doReturn true }

        val callbackCaptor = argumentCaptor<BubbleViewInfoTask.Callback>()
        verify(openingBubble)
            .inflate(
                callbackCaptor.capture(),
                eq(mContext),
                eq(expandedViewManager),
                eq(taskViewFactory),
                eq(stackView),
                eq(layerView),
                eq(iconFactory),
                eq(false),
                eq(bubbleTransitions.mBubbleViewInfoTaskFactory),
            )
        callbackCaptor.firstValue.onBubbleViewsReady(openingBubble)

        planner.surfaceCreated()

        val expandedViewAnimator = layerView as BubbleExpandedViewTransitionAnimator
        verify(expandedViewAnimator, never()).prepareConvertedView(any())

        val finishCb = mock<ITransitionAnimation.IFinishedCallback>()
        anim.start(plannableInfo, emptyList(), finishCb)

        verify(expandedViewAnimator).prepareConvertedView(openingBubble)
    }

    @Test
    fun testPlan_successfulLaunchNewTask_setsLeashPosition() {
        val plannableInfo = TransitionInfo(0, 0)
        val openingChange =
            TransitionInfo.Change(openingTaskInfo.token, mock()).apply {
                taskInfo = openingTaskInfo
                mode = WindowManager.TRANSIT_OPEN
                leash = mock()
                setStartAbsBounds(android.graphics.Rect(100, 200, 300, 400))
            }
        plannableInfo.addChange(openingChange)

        bubbleHelper.closingBubbleTask = null
        bubbleHelper.enterBubbleTask = openingChange

        bubbleData.notificationEntryUpdated(closingBubble, true, false)
        bubbleData.selectedBubble = closingBubble
        bubbleData.isExpanded = true

        openingBubble.enable(Notification.BubbleMetadata.FLAG_AUTO_EXPAND_BUBBLE)

        val fullInfo = mock<TransitionInfo>()
        val root = mock<TransitionInfo.Root>()
        fullInfo.stub {
            on { rootCount } doReturn 1
            on { getRoot(0) } doReturn root
        }
        root.stub { on { offset } doReturn android.graphics.Point(10, 20) }

        val planner = BubbleTaskSwitchPlanner(bubbleTransitions, request, transitionToken)

        planner.plan(plan, fullInfo, transitionToken, plannableInfo, startT)

        verify(startT).setPosition(openingChange.leash, 90f, 180f)
    }
}

class TestBubbleHelper : FakeBubbleHelper() {
    var closingBubbleTask: TransitionInfo.Change? = null
    var enterBubbleTask: TransitionInfo.Change? = null

    override fun getClosingBubbleTask(info: TransitionInfo) = closingBubbleTask

    override fun getEnterBubbleTask(info: TransitionInfo) = enterBubbleTask
}

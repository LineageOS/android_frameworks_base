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
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.graphics.Rect
import android.os.IBinder
import android.view.SurfaceControl
import android.view.SurfaceSession
import android.view.SurfaceView
import android.view.WindowManager
import android.window.TransitionInfo
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.ChangeBuilder
import com.android.testing.wm.util.MockToken
import com.android.testing.wm.util.TransitionInfoBuilder
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.bubbles.BubbleData
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.bubbles.BubbleHelperImpl
import com.android.wm.shell.bubbles.BubblePositioner
import com.android.wm.shell.bubbles.BubbleRootTask
import com.android.wm.shell.bubbles.BubbleStackView
import com.android.wm.shell.bubbles.BubbleTaskView
import com.android.wm.shell.bubbles.BubbleTaskViewFactory
import com.android.wm.shell.bubbles.BubbleViewInfoTask
import com.android.wm.shell.common.HomeIntentProvider
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.SyncTransactionQueue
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
 * Tests of {@link ConvertToBubblePlanner}.
 *
 * Build/Install/Run: atest WMShellUnitTests:ConvertToBubblePlannerTest
 */
@SmallTest
class ConvertToBubblePlannerTest : ShellTestCase() {

    private val transitions = mock<Transitions>()
    private val bubbleData = mock<BubbleData>()
    private val plan = mock<AnimationPlan>()
    private var bubble = mock<Bubble>()
    private val taskView = mock<TaskView>()
    private val taskViewTaskController = mock<TaskViewTaskController>()
    private val taskOrganizer = mock<ShellTaskOrganizer>()
    private val bubbleViewInfoTaskFactory = mock<BubbleViewInfoTask.Factory>()
    private val positioner = mock<BubblePositioner>()
    private val stackView = mock<BubbleStackView>()
    private val homeIntentProvider = mock<HomeIntentProvider>()
    private val shellExecutor = mock<ShellExecutor>()

    private val bubbleRootTask = mock<BubbleRootTask>()
    private val syncQueue = mock<SyncTransactionQueue>()
    private val bubbleController = mock<BubbleController>()

    private lateinit var repository: TaskViewRepository
    private lateinit var bubbleHelper: BubbleHelper
    private lateinit var taskViewTransitions: TaskViewTransitions
    private lateinit var bubbleTaskViewFactory: BubbleTaskViewFactory

    private lateinit var bubbleTransitions: BubbleTransitions
    private val startT = mock<SurfaceControl.Transaction>()
    private val taskInfo =
        RunningTaskInfo().apply {
            taskId = 1
            token = MockToken().token()
            configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        }

    private val defaultLaunchBounds = Rect(0, 0, 100, 100)
    private var inflateCallback: BubbleViewInfoTask.Callback? = null

    @Before
    fun setUp() {
        // Stub transitions to return our sync executor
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
        bubbleHelper = BubbleHelperImpl(bubbleRootTask, bubbleData)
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
        taskViewTaskController.stub { on { taskInfo } doReturn taskInfo }
        repository.add(taskViewTaskController)

        // Common stub for positioner
        positioner.stub {
            on { getTaskViewRestBounds(any()) } doAnswer
                { invocation ->
                    val rect = invocation.getArgument<Rect>(0)
                    rect.set(defaultLaunchBounds)
                    null
                }
        }
    }

    private fun createPlanner(
        dragData: BubbleTransitions.DragData? = null
    ): ConvertToBubblePlanner {
        return ConvertToBubblePlanner(
            bubble,
            taskInfo,
            positioner,
            stackView,
            null, // layerView
            homeIntentProvider,
            dragData,
            transitions,
            taskOrganizer,
            repository,
            bubbleData,
            taskViewTransitions,
            bubbleHelper,
            shellExecutor,
        )
    }

    @Test
    fun testStartTransition_success() {
        val planner = createPlanner()

        val appBubbleRootToken = MockToken().token()
        bubbleRootTask.stub { on { windowContainerToken } doReturn appBubbleRootToken }

        val mockTransitionToken = mock<IBinder>()
        transitions.stub {
            on {
                startMixpatcherTransition(eq(Transitions.TRANSIT_CONVERT_TO_BUBBLE), any(), any())
            } doReturn mockTransitionToken
        }

        // Action
        planner.startTransition(bubble)

        // Verify
        verify(positioner).getTaskViewRestBounds(any())
        verify(homeIntentProvider)
            .addLaunchHomePendingIntent(any(), eq(taskInfo.displayId), eq(taskInfo.userId))
        verify(taskView).setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
        val state = repository.byTaskView(taskViewTaskController)
        assertThat(state).isNotNull()
        assertThat(state?.mVisible).isTrue()
    }

    @Test
    fun testStartTransition_nullTaskView_cleansUp() {
        bubble = mock()
        bubble.stub { on { taskView } doReturn null }
        val planner = createPlanner()

        planner.startTransition(bubble)

        verify(bubble).setCurrentTransition(null)
    }

    @Test
    fun testPlan_configuresAnimationAndNotifiesData() {
        // 1. Inflate to set up the transition token
        val planner = createPlanner()
        val mockTransitionToken = mock<IBinder>()
        transitions.stub {
            on { startMixpatcherTransition(any(), any(), any()) } doReturn mockTransitionToken
        }
        planner.startTransition(bubble)

        // 2. Call plan
        val change =
            ChangeBuilder.forTask(taskInfo, WindowManager.TRANSIT_CHANGE)
                .setBounds(Rect(0, 0, 200, 200))
                .setSnapshot(mock(), 0f)
                .build()
        val info = TransitionInfoBuilder(0).addChange(change).build()

        planner.plan(plan, mock(), mockTransitionToken, info, startT)

        // Verify
        verify(bubbleData).notificationEntryUpdated(eq(bubble), eq(true), eq(false))
        assertThat(taskViewTransitions.hasPending()).isFalse()
        verify(plan).setAnimation(eq(taskInfo.token), any())
    }

    @Test
    fun testPlan_unexpectedTransition_cleansUp() {
        val planner = createPlanner()

        val info = TransitionInfo(0, 0)
        planner.plan(plan, info, mock<IBinder>(), info, startT)

        verify(bubble).setCurrentTransition(null)
    }

    @Test
    fun testAnimationFinishCallbackCalled_afterAnimation_standardFlow() {
        val realLeash = SurfaceControl.Builder(SurfaceSession()).setName("TestLeash").build()
        try {
            // 1. Inflate and Plan
            val planner = createPlanner()
            val mockTransitionToken = mock<IBinder>()
            transitions.stub {
                on { startMixpatcherTransition(any(), any(), any()) } doReturn mockTransitionToken
            }
            planner.startTransition(bubble)

            val change = TransitionInfo.Change(taskInfo.token, realLeash)
            change.taskInfo = taskInfo
            change.mode = WindowManager.TRANSIT_CHANGE
            change.startAbsBounds.set(0, 0, 200, 200)
            change.setSnapshot(mock(), 0f)
            val info = TransitionInfoBuilder(0).addChange(change).build()

            val animCaptor = argumentCaptor<ITransitionAnimation>()
            planner.plan(plan, mock(), mockTransitionToken, info, startT)
            verify(plan).setAnimation(eq(taskInfo.token), animCaptor.capture())
            val animation = animCaptor.firstValue

            // Stub stackView to run animFinish immediately when animateConvert is called
            stackView.stub {
                on { canExpandView(any()) } doReturn true
                on { animateConvert(any(), any(), any(), any(), any(), any()) } doAnswer
                    { invocation ->
                        val animFinish = invocation.getArgument<Runnable>(5)
                        animFinish.run()
                        null
                    }
            }

            // 2. Call start() with real callback tracking state
            var finishCallbackCalled = false
            val finishCallback = ITransitionAnimation.IFinishedCallback {
                finishCallbackCalled = true
            }
            animation.start(info, emptyList(), finishCallback)

            // At this point, playAnimation should NOT have been called because surface is not
            // ready.
            verify(stackView, never()).animateConvert(any(), any(), any(), any(), any(), any())

            // 3. Call surfaceCreated()
            planner.surfaceCreated()

            // Verify playAnimation was called (which calls animateConvert)
            verify(stackView).animateConvert(any(), any(), any(), any(), any(), any())

            // Verify onFinished callback passed to start() was invoked
            assertThat(finishCallbackCalled).isTrue()
        } finally {
            realLeash.release()
        }
    }
}

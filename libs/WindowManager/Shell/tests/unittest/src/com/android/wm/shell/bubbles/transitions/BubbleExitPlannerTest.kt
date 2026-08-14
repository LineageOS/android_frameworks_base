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
import android.graphics.Point
import android.graphics.RectF
import android.os.IBinder
import android.platform.test.annotations.EnableFlags
import android.view.SurfaceControl
import android.view.ViewRootImpl
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.WindowAnimationState
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.MockToken
import com.android.wm.shell.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestSyncExecutor
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.bubbles.BubbleData
import com.android.wm.shell.bubbles.BubbleExpandedView
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.bubbles.BubbleHelperImpl
import com.android.wm.shell.bubbles.BubblePositioner
import com.android.wm.shell.bubbles.BubbleRootTask
import com.android.wm.shell.bubbles.BubbleViewInfoTask
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.SyncTransactionQueue
import com.android.wm.shell.taskview.TaskView
import com.android.wm.shell.taskview.TaskViewRepository
import com.android.wm.shell.taskview.TaskViewTaskController
import com.android.wm.shell.taskview.TaskViewTransitions
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.DetachResult
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests of {@link BubbleToFullscreenExitPlanner}.
 *
 * Build/Install/Run: atest WMShellUnitTests:BubbleToFullscreenExitPlannerTest
 */
@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_BUBBLE_TRANSITION_PLANNER)
class BubbleExitPlannerTest : ShellTestCase() {

    private val transitions = mock<Transitions>()
    private val bubbleData = mock<BubbleData>()
    private val plan = mock<AnimationPlan>()
    private val bubble = mock<Bubble>()
    private val taskView = mock<TaskView>()
    private val taskViewTaskController = mock<TaskViewTaskController>()
    private val taskOrganizer = mock<ShellTaskOrganizer>()
    private val bubbleViewInfoTaskFactory = mock<BubbleViewInfoTask.Factory>()
    private lateinit var repository: TaskViewRepository
    private lateinit var bubbleHelper: BubbleHelper
    private lateinit var taskViewTransitions: TaskViewTransitions

    private val bubbleRootTask = mock<BubbleRootTask>()
    private val syncQueue = mock<SyncTransactionQueue>()
    private val bubbleController = mock<BubbleController>()
    private val bubblePositioner = mock<BubblePositioner>()

    private lateinit var bubbleTransitions: BubbleTransitions
    private val startT = mock<SurfaceControl.Transaction>()
    private val dropLocation = Point(100, 200)

    private val taskInfo =
        RunningTaskInfo().apply {
            taskId = 1
            token = MockToken().token()
            configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        }

    @Before
    fun setUp() {
        repository = TaskViewRepository()
        bubbleHelper = spy(BubbleHelperImpl(bubbleRootTask, bubbleData))
        val syncExecutor: ShellExecutor = TestSyncExecutor()

        whenever(transitions.mainExecutor).doReturn(syncExecutor)
        whenever(taskOrganizer.executor).doReturn(syncExecutor)

        val realTaskViewTransitions =
            TaskViewTransitions(
                transitions,
                repository,
                taskOrganizer,
                Optional.of(bubbleHelper),
                /* taskViewRootTask= */ Optional.empty(),
            )
        taskViewTransitions = spy(realTaskViewTransitions)

        val realBubbleTransitions =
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
        bubbleTransitions = spy(realBubbleTransitions)
        bubbleTransitions.setBubbleController(bubbleController)
    }

    private fun createPlanner(
        location: Point? = dropLocation,
        transitionType: Int = WindowManager.TRANSIT_TO_FRONT,
    ): BubbleExitPlanner {
        bubble.stub { on { taskView } doReturn taskView }
        taskView.stub {
            on { controller } doReturn taskViewTaskController
            on { taskInfo } doReturn taskInfo
        }
        taskViewTaskController.stub { on { taskInfo } doReturn taskInfo }
        return BubbleExitPlanner(
            transitions,
            repository,
            bubbleData,
            taskViewTransitions,
            bubbleHelper,
            bubbleTransitions,
            bubble,
            transitionType,
            location,
        )
    }

    @Test
    fun testPlan_unexpectedTransition_aborts() {
        val expectedTransitionToken = mock<IBinder>()
        val planner = createPlanner()
        planner.transition = expectedTransitionToken

        val unexpectedTransitionToken = mock<IBinder>()
        val info = TransitionInfo(0, 0)

        planner.plan(plan, TransitionInfo(0, 0), unexpectedTransitionToken, info, startT)

        // Verify abort: cleanup is called for expectedTransitionToken
        verify(taskViewTransitions).onExternalDone(expectedTransitionToken)
        verify(bubble).setCurrentTransition(null)
    }

    @Test
    fun testPlan_noTaskController_aborts() {
        val expectedTransitionToken = mock<IBinder>()
        val planner = createPlanner()
        planner.transition = expectedTransitionToken

        // Make taskView null before plan
        bubble.stub { on { taskView } doReturn null }

        val info = TransitionInfo(0, 0)
        planner.plan(plan, TransitionInfo(0, 0), expectedTransitionToken, info, startT)

        // Verify abort
        verify(taskViewTransitions).onExternalDone(expectedTransitionToken)
        verify(bubble).setCurrentTransition(null)
    }

    @Test
    fun testPlan_noMatchingChange_aborts() {
        val expectedTransitionToken = mock<IBinder>()
        val planner = createPlanner()
        planner.transition = expectedTransitionToken

        val info = TransitionInfo(0, 0)

        planner.plan(plan, TransitionInfo(0, 0), expectedTransitionToken, info, startT)

        // Verify tvc.setTaskNotFound() and abort
        verify(taskViewTaskController).setTaskNotFound()
        verify(taskViewTransitions).onExternalDone(expectedTransitionToken)
    }

    @Test
    fun testPlan_changeHasNoContainer_aborts() {
        val expectedTransitionToken = mock<IBinder>()
        val planner = createPlanner()
        planner.transition = expectedTransitionToken

        // Create a matching change but with null container
        val change = TransitionInfo.Change(null, mock())
        change.taskInfo = taskInfo
        change.mode = WindowManager.TRANSIT_TO_FRONT

        val info = TransitionInfo(0, 0)
        info.addChange(change)

        planner.plan(plan, TransitionInfo(0, 0), expectedTransitionToken, info, startT)

        // Verify abort
        verify(taskViewTransitions).onExternalDone(expectedTransitionToken)
    }

    @Test
    fun testPlan_successful_detachesTask() {
        val expectedTransitionToken = mock<IBinder>()
        val planner = createPlanner()
        planner.transition = expectedTransitionToken

        // Setup changes
        val taskToken = taskInfo.token
        val taskLeash = mock<SurfaceControl>()
        whenever(taskLeash.isValid).doReturn(true)
        val taskChange = TransitionInfo.Change(taskToken, taskLeash)
        taskChange.taskInfo = taskInfo
        taskChange.mode = WindowManager.TRANSIT_TO_FRONT
        taskChange.endAbsBounds.set(0, 0, 1000, 2000)

        val info = TransitionInfo(0, 0)
        info.addChange(taskChange)

        // Call plan
        planner.plan(plan, info, expectedTransitionToken, info, startT)

        // Verify startTransaction initial values
        verify(startT).setPosition(taskLeash, dropLocation.x.toFloat(), dropLocation.y.toFloat())
        verify(startT).setScale(taskLeash, 0f, 0f)

        // Verify plan.detach was called with correct container and starting state
        val stateCaptor = argumentCaptor<WindowAnimationState>()
        verify(plan).detach(eq(taskToken), stateCaptor.capture())

        val capturedState = stateCaptor.firstValue
        assertThat(capturedState).isNotNull()
        // Bounds should match dropLocation and width/height (100, 200 to 1100, 2200)
        assertThat(capturedState.bounds).isEqualTo(RectF(100f, 200f, 1100f, 2200f))
        assertThat(capturedState.scale).isEqualTo(0f)

        // Verify cleanup IS called immediately at the end of plan()
        verify(taskViewTransitions).onExternalDone(expectedTransitionToken)
        verify(bubble).setCurrentTransition(null)
    }

    @Test
    fun testPlan_expandedPath_successful_pluck() {
        val expectedTransitionToken = mock<IBinder>()
        // Create planner with null dropLocation and TRANSIT_CHANGE
        val planner = createPlanner(location = null, transitionType = WindowManager.TRANSIT_CHANGE)
        planner.transition = expectedTransitionToken

        // Mock expanded view
        val mockExpandedView = mock<BubbleExpandedView>()
        bubble.stub {
            on { bubbleBarExpandedView } doReturn null
            on { expandedView } doReturn mockExpandedView
        }
        mockExpandedView.stub {
            on { scaleX } doReturn 0.8f
            on { scaleY } doReturn 0.8f
            on { width } doReturn 500
            on { height } doReturn 800
        }
        doAnswer { invocation ->
                val loc = invocation.getArgument<IntArray>(0)
                loc[0] = 50
                loc[1] = 100
                null
            }
            .whenever(mockExpandedView)
            .getLocationOnScreen(any())

        // Mock ViewRootImpl and dest SurfaceControl
        val mockViewRootImpl = mock<ViewRootImpl>()
        val destSurface = mock<SurfaceControl>()
        mockExpandedView.stub { on { viewRootImpl } doReturn mockViewRootImpl }
        mockViewRootImpl.stub { on { surfaceControl } doReturn destSurface }

        // Setup changes in transition info
        val taskToken = taskInfo.token
        val taskLeash = mock<SurfaceControl>()
        whenever(taskLeash.isValid).doReturn(true)
        val taskChange = TransitionInfo.Change(taskToken, taskLeash)
        taskChange.taskInfo = taskInfo
        taskChange.mode = WindowManager.TRANSIT_CHANGE
        taskChange.endAbsBounds.set(0, 0, 1000, 2000)
        taskChange.startAbsBounds.set(50, 100, 550, 900)

        val info = TransitionInfo(0, 0)
        info.addChange(taskChange)
        val root = TransitionInfo.Root(0, mock(), 10, 20)
        info.addRoot(root)

        // Stub pluck to call onPlucked immediately
        doAnswer { invocation ->
                val onPlucked = invocation.getArgument<Runnable>(7)
                onPlucked.run()
                null
            }
            .whenever(bubbleTransitions)
            .pluck(any(), any(), any(), any(), any(), any(), any(), any())

        // Call plan
        planner.plan(plan, info, expectedTransitionToken, info, startT)

        // Verify scale was set on startTransaction
        verify(startT).setScale(taskLeash, 0.8f, 0.8f)

        // Verify pluck was called with correct arguments
        verify(bubbleTransitions)
            .pluck(
                eq(taskLeash),
                eq(mockExpandedView),
                eq(destSurface),
                eq(40f),
                eq(80f),
                any(),
                eq(startT),
                any(),
            )

        // Verify plan.detachAsync was called
        val detachResultCaptor = argumentCaptor<DetachResult>()
        verify(plan).detachAsync(eq(taskToken), detachResultCaptor.capture())

        val capturedResult = detachResultCaptor.firstValue
        assertThat(capturedResult).isNotNull()
        assertThat(capturedResult.isDone).isTrue()
        val states = capturedResult.get()
        assertThat(states).hasSize(1)
        val state = states[0]
        assertThat(state.bounds).isEqualTo(RectF(50f, 100f, 450f, 740f))
        assertThat(state.scale).isEqualTo(0.8f)

        // Verify cleanups inside onPlucked
        verify(taskViewTaskController).notifyTaskRemovalStarted(taskInfo)
        verify(bubbleData).setExpanded(false)
        verify(taskViewTransitions).onExternalDone(expectedTransitionToken)
        verify(bubble).setCurrentTransition(null)
    }

    @Test
    fun testPlan_expandedPath_fallback_sync() {
        val expectedTransitionToken = mock<IBinder>()
        val planner = createPlanner(location = null, transitionType = WindowManager.TRANSIT_CHANGE)
        planner.transition = expectedTransitionToken

        val mockExpandedView = mock<BubbleExpandedView>()
        bubble.stub {
            on { bubbleBarExpandedView } doReturn null
            on { expandedView } doReturn mockExpandedView
        }
        mockExpandedView.stub {
            on { scaleX } doReturn 1f
            on { scaleY } doReturn 1f
            on { width } doReturn 500
            on { height } doReturn 800
        }
        doAnswer { invocation ->
                val loc = invocation.getArgument<IntArray>(0)
                loc[0] = 50
                loc[1] = 100
                null
            }
            .whenever(mockExpandedView)
            .getLocationOnScreen(any())

        val mockViewRootImpl = mock<ViewRootImpl>()
        mockExpandedView.stub { on { viewRootImpl } doReturn mockViewRootImpl }
        mockViewRootImpl.stub { on { surfaceControl } doReturn null } // dest is null

        val taskToken = taskInfo.token
        val taskLeash = mock<SurfaceControl>()
        whenever(taskLeash.isValid).doReturn(true)
        val taskChange = TransitionInfo.Change(taskToken, taskLeash)
        taskChange.taskInfo = taskInfo
        taskChange.mode = WindowManager.TRANSIT_CHANGE
        taskChange.endAbsBounds.set(0, 0, 1000, 2000)

        val info = TransitionInfo(0, 0)
        info.addChange(taskChange)

        planner.plan(plan, info, expectedTransitionToken, info, startT)

        // Verify position/scale set on startTransaction immediately
        verify(startT).setPosition(taskLeash, 50f, 100f)
        verify(startT).setScale(taskLeash, 1f, 1f)

        // Verify plan.detach (sync) was called
        val stateCaptor = argumentCaptor<WindowAnimationState>()
        verify(plan).detach(eq(taskToken), stateCaptor.capture())

        val capturedState = stateCaptor.firstValue
        assertThat(capturedState.bounds).isEqualTo(RectF(50f, 100f, 550f, 900f))

        // Verify cleanups called immediately
        verify(taskViewTaskController).notifyTaskRemovalStarted(taskInfo)
        verify(bubbleData).setExpanded(false)
        verify(taskViewTransitions).onExternalDone(expectedTransitionToken)
        verify(bubble).setCurrentTransition(null)
    }
}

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
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.WindowAnimationState
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.MockToken
import com.android.wm.shell.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleData
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.bubbles.BubbleViewInfoTask
import com.android.wm.shell.taskview.TaskView
import com.android.wm.shell.taskview.TaskViewRepository
import com.android.wm.shell.taskview.TaskViewTaskController
import com.android.wm.shell.taskview.TaskViewTransitions
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests of {@link BubbleToFullscreenExitPlanner}.
 *
 * Build/Install/Run: atest WMShellUnitTests:BubbleToFullscreenExitPlannerTest
 */
@SmallTest
class DraggedBubbleExitPlannerTest : ShellTestCase() {

    private val transitions = mock<Transitions>()
    private val bubbleData = mock<BubbleData>()
    private val plan = mock<AnimationPlan>()
    private val bubble = mock<Bubble>()
    private val taskView = mock<TaskView>()
    private val taskViewTaskController = mock<TaskViewTaskController>()
    private val taskOrganizer = mock<ShellTaskOrganizer>()
    private val bubbleViewInfoTaskFactory = mock<BubbleViewInfoTask.Factory>()
    private val repository = mock<TaskViewRepository>()
    private val bubbleHelper = mock<BubbleHelper>()
    private val taskViewTransitions = mock<TaskViewTransitions>()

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

        taskViewTransitions.stub {
            on { enqueueExternal(any(), any()) } doAnswer
                { invocation ->
                    val ext = invocation.getArgument<TaskViewTransitions.ExternalTransition>(1)
                    ext.start()
                    null
                }
        }
    }

    private fun createPlanner(): DraggedBubbleExitPlanner {
        bubble.stub { on { taskView } doReturn taskView }
        taskView.stub {
            on { controller } doReturn taskViewTaskController
            on { taskInfo } doReturn taskInfo
        }
        return DraggedBubbleExitPlanner(bubbleTransitions, bubble, dropLocation)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_TRANSITION_PLANNER)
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
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_TRANSITION_PLANNER)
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
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_TRANSITION_PLANNER)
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
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_TRANSITION_PLANNER)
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
    @EnableFlags(Flags.FLAG_ENABLE_BUBBLE_TRANSITION_PLANNER)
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
}

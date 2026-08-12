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
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.window.TransitionInfo
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.MockToken
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.bubbles.Bubble
import com.android.wm.shell.bubbles.BubbleData
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.bubbles.BubbleHelperImpl
import com.android.wm.shell.bubbles.BubblePositioner
import com.android.wm.shell.bubbles.BubbleRootTask
import com.android.wm.shell.bubbles.BubbleViewInfoTask
import com.android.wm.shell.taskview.TaskView
import com.android.wm.shell.taskview.TaskViewRepository
import com.android.wm.shell.taskview.TaskViewTaskController
import com.android.wm.shell.taskview.TaskViewTransitions
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.Transitions
import java.util.Optional
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

/**
 * Tests of {@link BubbleTransitionsPlanner}.
 *
 * Build/Install/Run: atest
 * WMShellUnitTests:com.android.wm.shell.bubbles.transitions.BubbleTransitionsPlannerTest
 */
@SmallTest
class BubbleTransitionsPlannerTest : ShellTestCase() {

    private val transitions = mock<Transitions>()
    private val bubbleData = mock<BubbleData>()
    private val plan = mock<AnimationPlan>()
    private val bubble = mock<Bubble>()
    private val taskView = mock<TaskView>()
    private val taskViewTaskController = mock<TaskViewTaskController>()
    private val taskOrganizer = mock<ShellTaskOrganizer>()
    private val bubbleRootTask = mock<BubbleRootTask>()
    private val bubbleViewInfoTaskFactory = mock<BubbleViewInfoTask.Factory>()
    private val repository: TaskViewRepository = TaskViewRepository()
    private val bubblePositioner = mock<BubblePositioner>()
    private val bubbleHelper: BubbleHelper =
        spy(BubbleHelperImpl(bubbleRootTask, bubbleData, bubblePositioner))
    private val taskViewTransitions: TaskViewTransitions =
        TaskViewTransitions(
            transitions,
            repository,
            taskOrganizer,
            Optional.of(bubbleHelper),
            Optional.empty(),
        )
    private val bubbleTransitions =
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

    private lateinit var planner: BubbleTransitionsPlanner

    @Before
    fun setUp() {
        planner = BubbleTransitionsPlanner(transitions, bubbleTransitions)
    }

    @Test
    fun testDetachTasksLeavingBubbleMode_toFullscreen() {
        val taskInfo = RunningTaskInfo()
        taskInfo.taskId = 1
        taskInfo.token = MockToken().token()
        taskInfo.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN

        val change = TransitionInfo.Change(taskInfo.token, mock())
        change.setTaskInfo(taskInfo)

        val fullInfo = TransitionInfo(0, 0)
        fullInfo.addChange(change)

        bubbleData.stub { on { getBubbleInStackWithTaskId(taskInfo.taskId) } doReturn bubble }
        bubble.stub { on { taskView } doReturn taskView }
        taskView.stub { on { controller } doReturn taskViewTaskController }

        planner.plan(plan, fullInfo, mock(), TransitionInfo(0, 0), mock())

        verify(taskViewTaskController).notifyTaskRemovalStarted(taskInfo)
    }

    @Test
    fun testDetachTasksLeavingBubbleMode_notLeaving() {
        val taskInfo = RunningTaskInfo()
        taskInfo.taskId = 1
        taskInfo.token = MockToken().token()
        taskInfo.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_UNDEFINED

        val change = TransitionInfo.Change(taskInfo.token, mock())
        change.setTaskInfo(taskInfo)

        val fullInfo = TransitionInfo(0, 0)
        fullInfo.addChange(change)

        bubbleData.stub { on { getBubbleInStackWithTaskId(taskInfo.taskId) } doReturn bubble }

        planner.plan(plan, fullInfo, mock(), TransitionInfo(0, 0), mock())

        verify(taskViewTaskController, never()).notifyTaskRemovalStarted(any())
    }

    @Test
    fun testDetachTasksLeavingBubbleMode_noTaskInfo() {
        val change = TransitionInfo.Change(MockToken().token(), mock())
        // taskInfo is null

        val fullInfo = TransitionInfo(0, 0)
        fullInfo.addChange(change)

        planner.plan(plan, fullInfo, mock(), TransitionInfo(0, 0), mock())

        verify(taskViewTaskController, never()).notifyTaskRemovalStarted(any())
    }
}

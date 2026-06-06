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

package com.android.wm.shell.transition

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.os.Binder
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_OPEN
import android.window.TransitionInfo
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.MockToken
import com.android.window.flags.Flags.FLAG_ENABLE_RECENTS_DURING_BUBBLES_MIXED_TRANSITION
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.activityembedding.ActivityEmbeddingController
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.bubbles.BubbleData
import com.android.wm.shell.bubbles.BubbleHelperImpl
import com.android.wm.shell.bubbles.BubbleRootTask
import com.android.wm.shell.bubbles.transitions.BubbleTransitions
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DisplayDisconnectTransitionHandler
import com.android.wm.shell.desktopmode.NormalAppLayerHandler
import com.android.wm.shell.desktopmode.desktoptaskshandlers.DesktopTasksTransitionHandler
import com.android.wm.shell.keyguard.KeyguardTransitionHandler
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerHandler
import com.android.wm.shell.pip.PipTransitionController
import com.android.wm.shell.pip2.phone.PipScheduler
import com.android.wm.shell.recents.RecentsTransitionHandler
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.splitscreen.StageCoordinator
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.taskview.TaskViewTransitions
import com.android.wm.shell.transition.DefaultMixedHandler.MixedTransition.TYPE_RECENTS_DURING_DESKTOP
import com.android.wm.shell.unfold.UnfoldTransitionHandler
import java.util.Optional
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

/**
 * Tests for [RecentsMixedTransition] Build & Run: atest WMShellUnitTests:RecentsMixedTransitionTest
 */
@SmallTest
class RecentsMixedTransitionTest : ShellTestCase() {

    private val transitions = mock<Transitions>()
    private val splitScreenController =
        mock<SplitScreenController> { on { transitionHandler } doReturn mock<StageCoordinator>() }
    private val pipTransitionController = mock<PipTransitionController>()
    private val recentsTransitionHandler = mock<RecentsTransitionHandler>()
    private val keyguardTransitionHandler = mock<KeyguardTransitionHandler>()
    private val desktopTasksController = mock<DesktopTasksController>()
    private val desktopTasksTransitionHandler = mock<DesktopTasksTransitionHandler>()
    private val unfoldTransitionHandler = mock<UnfoldTransitionHandler>()
    private val activityEmbeddingController = mock<ActivityEmbeddingController>()
    private val displayDisconnectHandler = mock<DisplayDisconnectTransitionHandler>()
    private val bubbleController = mock<BubbleController>()
    private val bubbleRootTask = mock<BubbleRootTask>()
    private val bubbleHelper = spy(BubbleHelperImpl(bubbleRootTask, mock<BubbleData>()))
    private val bubbleFeatureConfig = mock<BubbleFeatureConfig>()
    private val pinnedLayerHandler = mock<PinnedLayerHandler>()
    private val taskViewTransitions = mock<TaskViewTransitions>()
    private val normalAppLayerHandler = mock<NormalAppLayerHandler>()
    private val pipScheduler = mock<PipScheduler>()
    private val shellInit: ShellInit = ShellInit(TestShellExecutor())
    private val transition: Binder = Binder()

    private lateinit var bubbleTransitions: BubbleTransitions
    private lateinit var mixedHandler: DefaultMixedHandler

    @Before
    fun setUp() {
        bubbleTransitions =
            spy(
                BubbleTransitions(
                    mContext,
                    transitions,
                    mock(),
                    mock(),
                    mock(),
                    taskViewTransitions,
                    mock(),
                    bubbleHelper,
                )
            )
        mixedHandler =
            DefaultMixedHandler(
                shellInit,
                transitions,
                Optional.of(splitScreenController),
                pipTransitionController,
                Optional.of(pipScheduler),
                normalAppLayerHandler,
                pinnedLayerHandler,
                Optional.of(recentsTransitionHandler),
                keyguardTransitionHandler,
                Optional.of(desktopTasksController),
                desktopTasksTransitionHandler,
                Optional.of(unfoldTransitionHandler),
                Optional.of(activityEmbeddingController),
                Optional.of(displayDisconnectHandler),
                bubbleTransitions,
                bubbleHelper,
                bubbleFeatureConfig,
            )
        shellInit.init()
        doReturn(true)
            .`when`(recentsTransitionHandler)
            .startAnimation(any(), any(), any(), any(), any())
        bubbleTransitions.setBubbleController(bubbleController)
    }

    @Test
    fun test_startAnimation_recentsDuringDesktop() {
        val mixedTransition = createRecentsMixedTransition(TYPE_RECENTS_DURING_DESKTOP)
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val startT = mock<SurfaceControl.Transaction>()
        val finishT = mock<SurfaceControl.Transaction>()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()

        mixedTransition.startAnimation(transition, info, startT, finishT, finishCallback)

        verify(recentsTransitionHandler)
            .startAnimation(eq(transition), eq(info), eq(startT), eq(finishT), any())
    }

    @Test
    @EnableFlags(FLAG_ENABLE_RECENTS_DURING_BUBBLES_MIXED_TRANSITION)
    fun test_mergeAnimation_recentsDuringDesktop_bubbleTransition_flagEnabled_routesToTaskView() {
        val mixedTransition = createRecentsMixedTransition(TYPE_RECENTS_DURING_DESKTOP)
        bubbleFeatureConfig.stub { on { isPinningEnabled(any()) } doReturn true }
        val info = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        val startT = mock<SurfaceControl.Transaction>()
        val finishT = mock<SurfaceControl.Transaction>()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()

        val change = TransitionInfo.Change(mock(), mock())
        change.taskInfo = createRunningTask()
        info.addChange(change)
        doReturn(true).`when`(bubbleHelper).isBubbleTask(change.taskInfo)

        doReturn(true).`when`(taskViewTransitions).startAnimation(any(), any(), any(), any(), any())

        val startInfo = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        mixedHandler.startAnimation(transition, startInfo, mock(), mock(), finishCallback)
        mixedHandler.mergeAnimation(transition, info, startT, finishT, transition, finishCallback)

        verify(taskViewTransitions)
            .startAnimation(eq(transition), eq(info), eq(startT), eq(finishT), any())
    }

    @Test
    @EnableFlags(FLAG_ENABLE_RECENTS_DURING_BUBBLES_MIXED_TRANSITION)
    fun test_mergeAnimation_recentsDuringDesktop_nonBubbleTransition_flagEnabled_delegatesToLeftovers() {
        val mixedTransition = createRecentsMixedTransition(TYPE_RECENTS_DURING_DESKTOP)
        bubbleFeatureConfig.stub { on { isPinningEnabled(any()) } doReturn true }
        val info = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        val startT = mock<SurfaceControl.Transaction>()
        val finishT = mock<SurfaceControl.Transaction>()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()

        val change = TransitionInfo.Change(mock(), mock())
        change.taskInfo = createRunningTask()
        info.addChange(change)
        doReturn(false).`when`(bubbleHelper).isBubbleTask(change.taskInfo)

        val startInfo = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        mixedHandler.startAnimation(transition, startInfo, mock(), mock(), finishCallback)
        mixedHandler.mergeAnimation(transition, info, startT, finishT, transition, finishCallback)

        verify(recentsTransitionHandler)
            .mergeAnimation(
                eq(transition),
                eq(info),
                eq(startT),
                eq(finishT),
                eq(transition),
                any(),
            )
    }

    @Test
    @DisableFlags(FLAG_ENABLE_RECENTS_DURING_BUBBLES_MIXED_TRANSITION)
    fun test_mergeAnimation_recentsDuringDesktop_bubbleTransition_flagDisabled_delegatesToLeftovers() {
        val mixedTransition = createRecentsMixedTransition(TYPE_RECENTS_DURING_DESKTOP)
        bubbleFeatureConfig.stub { on { isPinningEnabled(any()) } doReturn true }
        val info = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        val startT = mock<SurfaceControl.Transaction>()
        val finishT = mock<SurfaceControl.Transaction>()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()

        val change = TransitionInfo.Change(mock(), mock())
        change.taskInfo = createRunningTask()
        info.addChange(change)
        doReturn(true).`when`(bubbleHelper).isBubbleTask(change.taskInfo)

        val startInfo = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        mixedHandler.startAnimation(transition, startInfo, mock(), mock(), finishCallback)
        mixedHandler.mergeAnimation(transition, info, startT, finishT, transition, finishCallback)

        verify(recentsTransitionHandler)
            .mergeAnimation(
                eq(transition),
                eq(info),
                eq(startT),
                eq(finishT),
                eq(transition),
                any(),
            )
    }

    private fun createRecentsMixedTransition(type: Int): RecentsMixedTransition {
        val mixed =
            RecentsMixedTransition(
                type,
                transition,
                transitions,
                mixedHandler,
                pipTransitionController,
                splitScreenController.transitionHandler as StageCoordinator,
                keyguardTransitionHandler,
                recentsTransitionHandler,
                desktopTasksController,
                displayDisconnectHandler,
                bubbleTransitions,
                bubbleHelper,
                taskViewTransitions,
                bubbleFeatureConfig,
                pinnedLayerHandler,
                /* displayId= */ 0,
            )
        mixedHandler.mActiveTransitions.add(mixed)
        return mixed
    }

    private fun createRunningTask(taskId: Int = 0): RunningTaskInfo {
        return RunningTaskInfo().apply {
            this.taskId = taskId
            this.token = MockToken().token()
            this.configuration.windowConfiguration.activityType = ACTIVITY_TYPE_STANDARD
        }
    }
}

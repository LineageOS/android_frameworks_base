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
package com.android.wm.shell.mixed

import android.animation.AnimatorTestRule
import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW
import android.app.WindowConfiguration.WindowingMode
import android.content.Intent
import android.graphics.PointF
import android.os.IBinder
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.view.Display
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CLOSE
import android.window.TransitionInfo
import android.window.TransitionInfo.FLAG_IS_WALLPAPER
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import com.android.internal.jank.InteractionJankMonitor
import com.android.testing.wm.util.ChangeBuilder
import com.android.testing.wm.util.TransitionInfoBuilder
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_CANCEL_DRAG_TO_DESKTOP
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_END_DRAG_TO_DESKTOP
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP
import com.android.wm.shell.desktopmode.DesktopModeVisualIndicator
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopTransitionPlanner
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.shared.animation.PhysicsAnimatorTestUtils
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.transition.TestTransitionMixpatcher
import com.android.wm.shell.windowdecor.MoveToDesktopAnimator
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener
import com.google.common.truth.Truth.assertThat
import java.util.function.Supplier
import junit.framework.Assert.assertEquals
import junit.framework.Assert.assertFalse
import junit.framework.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Tests of [DragAppHandleTransition]. */
@SmallTest
@RunWithLooper
@RunWith(AndroidTestingRunner::class)
class DragAppHandleTransitionTest : ShellTestCase() {
    @JvmField @Rule val mAnimatorTestRule = AnimatorTestRule(this)

    private val testMixpatcher = TestTransitionMixpatcher()
    private val splitScreenController = mock<SplitScreenController>()
    private val desktopTransitionPlanner = mock<DesktopTransitionPlanner>()
    private val desktopTasksController = mock<DesktopTasksController>()
    private val dragAnimator = mock<MoveToDesktopAnimator>()
    private val mockInteractionJankMonitor = mock<InteractionJankMonitor>()
    private val draggedTaskLeash = mock<SurfaceControl>()
    private val homeTaskLeash = mock<SurfaceControl>()
    private val wallpaperLeash = mock<SurfaceControl>()
    private val desktopUserRepositories = mock<DesktopUserRepositories>()
    private val visualIndicator = mock<DesktopModeVisualIndicator>()
    private val dragCancelCallback = mock<() -> Unit>()
    private val dragEndCallback = mock<() -> Unit>()
    private val onResizeAnimationListener = mock<OnTaskResizeAnimationListener>()
    private lateinit var desktopState: FakeDesktopState

    private val transactionSupplier = Supplier {
        val transaction = mock<SurfaceControl.Transaction>()
        whenever(transaction.setAlpha(any(), anyFloat())).thenReturn(transaction)
        whenever(transaction.setFrameTimeline(anyLong())).thenReturn(transaction)
        transaction
    }

    private lateinit var mDragAppHandleTransition: DragAppHandleTransition

    @Before
    fun setUp() {
        desktopState = FakeDesktopState()
        desktopState.canEnterDesktopMode = true
        whenever(
                desktopTasksController.moveRunningTaskToDeskAndActivate(any(), any(), any(), any())
            )
            .thenReturn { _ -> }
        mDragAppHandleTransition =
            DragAppHandleTransition(
                    context,
                    testMixpatcher.transitions,
                    desktopUserRepositories,
                    testMixpatcher.mainHandler,
                    mockInteractionJankMonitor,
                    desktopTransitionPlanner,
                    transactionSupplier,
                )
                .apply {
                    setSplitScreenController(splitScreenController)
                    setDesktopController(desktopTasksController)
                    onTaskResizeAnimationListener = onResizeAnimationListener
                }
        whenever(dragAnimator.computeCurrentVelocity()).thenReturn(PointF())
        PhysicsAnimatorTestUtils.prepareForTest()
    }

    @After
    fun tearDown() {
        PhysicsAnimatorTestUtils.tearDown()
    }

    @Test
    fun startDragToDesktop_animateDragWhenReady() {
        val task = createTask()
        // Simulate transition is started.
        val transition = startDragAppHandleTransition(task, dragAnimator)

        val info =
            createTransitionInfo(
                type = TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP,
                draggedTask = task,
            )
        testMixpatcher.callTransitionReady(transition, info)

        verify(dragAnimator).startAnimation()
    }

    @Test
    fun startDragToDesktopFromSplit_takesAllChanges() {
        val task = createTask()
        // Simulate transition is started.
        val transition = startDragAppHandleTransition(task, dragAnimator)
        val wallpaperToken = mock<WindowContainerToken>()

        val info =
            createTransitionInfo(
                type = TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP,
                draggedTask = task,
                splitStageChange = createSplitStageChange(),
                wallpaperToken = wallpaperToken,
            )
        testMixpatcher.callTransitionReady(transition, info)

        // Took everything except wallpaper
        assertEquals(1, testMixpatcher.unclaimedContainers.size)
        assertEquals(wallpaperToken, testMixpatcher.unclaimedContainers[0])
        verify(dragAnimator).startAnimation()
    }

    @Test
    fun startDragToDesktop_cancelledBeforeReady_startCancelTransition() {
        val task = createTask()

        testMixpatcher.wmStartedTransitions.clear()
        // Transition is started
        val transition = startDragAppHandleTransition(task, dragAnimator)

        // Cancel before ready
        mDragAppHandleTransition.cancelDrag()
        val info = createTransitionInfo(TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP, task)
        testMixpatcher.callTransitionReady(transition, info)
        testMixpatcher.flush()

        // Don't even animate the "drag" since it was already canceled.
        verify(dragAnimator, never()).startAnimation()

        assertTrue(
            testMixpatcher.wmStartedTransitions.any {
                it.type == TRANSIT_DESKTOP_MODE_CANCEL_DRAG_TO_DESKTOP
            }
        )
    }

    @Test
    fun startDragToDesktop_finishFullscreenBeforeReady_startCancelTransition() {
        val task = createTask()

        testMixpatcher.wmStartedTransitions.clear()
        // Transition is started
        val transition = startDragAppHandleTransition(task, dragAnimator)

        // Finish before ready
        mDragAppHandleTransition.finishDragToFullscreen()
        val info = createTransitionInfo(TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP, task)
        testMixpatcher.callTransitionReady(transition, info)
        testMixpatcher.flush()

        // Don't even animate the "drag" since it was already canceled.
        verify(dragAnimator, never()).startAnimation()

        assertTrue(
            testMixpatcher.wmStartedTransitions.any {
                it.type == TRANSIT_DESKTOP_MODE_CANCEL_DRAG_TO_DESKTOP
            }
        )
    }

    @Test
    fun startDragToDesktop_aborted_finishDropped() {
        val task = createTask()
        // Simulate transition is started.
        val transition = startDragAppHandleTransition(task, dragAnimator)
        // But the transition was aborted (doesn't contain dragtask)
        testMixpatcher.callTransitionReady(
            transition,
            TransitionInfo(TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP, 0),
        )

        testMixpatcher.wmStartedTransitions.clear()
        // Attempt to finish the failed drag start.
        mDragAppHandleTransition.finishDragToDesktop(task)

        // Should not be attempted and state should be reset.
        assertTrue(testMixpatcher.wmStartedTransitions.isEmpty())
        assertFalse(mDragAppHandleTransition.inProgress)
    }

    @Test
    fun startDragToDesktop_aborted_cancelDropped() {
        val task = createTask()
        // Simulate transition is started.
        val transition = startDragAppHandleTransition(task, dragAnimator)
        // But the transition was aborted (doesn't contain dragtask)
        testMixpatcher.callTransitionReady(
            transition,
            TransitionInfo(TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP, 0),
        )

        testMixpatcher.wmStartedTransitions.clear()
        // Attempt to finish the failed drag start.
        mDragAppHandleTransition.cancelDrag()

        // Should not be attempted and state should be reset.
        assertTrue(testMixpatcher.wmStartedTransitions.isEmpty())
        assertFalse(mDragAppHandleTransition.inProgress)
        // aborted, so consider it interrupted
        verify(dragCancelCallback).invoke()
        verify(dragEndCallback).invoke()
    }

    @Test
    fun startDragToDesktop_anotherTransitionInProgress_startDropped() {
        val task = createTask()

        testMixpatcher.wmStartedTransitions.clear()
        // Simulate attempt to start two drag to desktop transitions.
        startDragAppHandleTransition(task, dragAnimator)
        startDragAppHandleTransition(task, dragAnimator)

        // Verify transition only started once.
        assertThat(testMixpatcher.wmStartedTransitions.size).isEqualTo(1)
        assertThat(testMixpatcher.wmStartedTransitions.last().type)
            .isEqualTo(TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP)
    }

    @Test
    fun startDragToDesktop_onDefaultDisplay_usesHomeCategory() {
        val task = createTask().apply { displayId = Display.DEFAULT_DISPLAY }
        startDragAppHandleTransition(task, dragAnimator)

        val wct = testMixpatcher.wmStartedTransitions.last().wct!!
        val capturedIntent = wct.hierarchyOps.mapNotNull { it.activityIntent }.first()

        assertThat(capturedIntent.hasCategory(Intent.CATEGORY_HOME)).isTrue()
        assertThat(capturedIntent.hasCategory(Intent.CATEGORY_SECONDARY_HOME)).isFalse()
    }

    @Test
    fun startDragToDesktop_onSecondaryDisplay_usesSecondaryHomeCategory() {
        val task = createTask().apply { displayId = SECONDARY_DISPLAY }
        startDragAppHandleTransition(task, dragAnimator)

        val wct = testMixpatcher.wmStartedTransitions.last().wct!!
        val capturedIntent = wct.hierarchyOps.mapNotNull { it.activityIntent }.first()

        assertThat(capturedIntent.hasCategory(Intent.CATEGORY_HOME)).isFalse()
        assertThat(capturedIntent.hasCategory(Intent.CATEGORY_SECONDARY_HOME)).isTrue()
    }

    @Test
    fun isHomeChange_withoutTaskInfo_returnsFalse() {
        val change =
            TransitionInfo.Change(mock(), homeTaskLeash).apply {
                parent = null
                taskInfo = null
            }

        assertFalse(DragAppHandleTransition.isHomeChange(change))
    }

    @Test
    fun isHomeChange_withStandardActivityTaskInfo_returnsFalse() {
        val change =
            TransitionInfo.Change(mock(), homeTaskLeash).apply {
                parent = null
                taskInfo =
                    TestRunningTaskInfoBuilder().setActivityType(ACTIVITY_TYPE_STANDARD).build()
            }

        assertFalse(DragAppHandleTransition.isHomeChange(change))
    }

    @Test
    fun isHomeChange_withHomeActivityTaskInfo_returnsTrue() {
        val change =
            TransitionInfo.Change(mock(), homeTaskLeash).apply {
                parent = null
                taskInfo = TestRunningTaskInfoBuilder().setActivityType(ACTIVITY_TYPE_HOME).build()
            }

        assertTrue(DragAppHandleTransition.isHomeChange(change))
    }

    @Test
    fun isHomeChange_withSingleTranslucentHomeActivityTaskInfo_returnsFalse() {
        val change =
            TransitionInfo.Change(mock(), homeTaskLeash).apply {
                parent = null
                taskInfo =
                    TestRunningTaskInfoBuilder()
                        .setActivityType(ACTIVITY_TYPE_HOME)
                        .setTopActivityTransparent(true)
                        .setNumActivities(1)
                        .build()
            }

        assertFalse(DragAppHandleTransition.isHomeChange(change))
    }

    @Test
    fun cancelDragToDesktop_startWasReady_cancelled() {
        testMixpatcher.wmStartedTransitions.clear()
        testMixpatcher.wmFinishedTransitions.clear()
        val task = createTask()
        val startToken = startDrag(task)

        // Then user canceled after it had already started.
        mDragAppHandleTransition.cancelDrag()
        val cancelToken = testMixpatcher.wmStartedTransitions.last().token
        val info =
            createTransitionInfo(TRANSIT_DESKTOP_MODE_CANCEL_DRAG_TO_DESKTOP, draggedTask = task)
        testMixpatcher.callTransitionReady(cancelToken, info)

        // Cancel animation should run since it had already started.
        verify(dragAnimator).cancelAnimator()
        assertFalse(
            "Drag should not be in progress after cancelling",
            mDragAppHandleTransition.inProgress,
        )
        testMixpatcher.flush()
        assertEquals(
            testMixpatcher.wmStartedTransitions.size,
            testMixpatcher.wmFinishedTransitions.size,
        )
        verify(dragCancelCallback, never()).invoke()
        verify(dragEndCallback).invoke()
    }

    @Test
    fun finishDragToDesktop_startWasReady_cancelled() {
        testMixpatcher.wmStartedTransitions.clear()
        testMixpatcher.wmFinishedTransitions.clear()
        val task = createTask()
        val startToken = startDrag(task)

        // Finish to desktop after it had already started.
        mDragAppHandleTransition.finishDragToDesktop(task)
        val cancelToken = testMixpatcher.wmStartedTransitions.last().token
        val info =
            createTransitionInfo(TRANSIT_DESKTOP_MODE_END_DRAG_TO_DESKTOP, draggedTask = task)
        testMixpatcher.callTransitionReady(cancelToken, info)

        // Cancel animation should run since it had already started.
        verify(dragAnimator).cancelAnimator()
        assertFalse(
            "Drag should not be in progress after cancelling",
            mDragAppHandleTransition.inProgress,
        )
        testMixpatcher.flush()
        assertEquals(
            testMixpatcher.wmStartedTransitions.size,
            testMixpatcher.wmFinishedTransitions.size,
        )
        verify(dragCancelCallback, never()).invoke()
        verify(dragEndCallback).invoke()
    }

    @Test
    fun finishDragToFullscreen_startWasReady_cancelled() {
        testMixpatcher.wmStartedTransitions.clear()
        testMixpatcher.wmFinishedTransitions.clear()
        val task = createTask()
        val startToken = startDrag(task)

        // Finish to desktop after it had already started.
        mDragAppHandleTransition.finishDragToFullscreen()
        val cancelToken = testMixpatcher.wmStartedTransitions.last().token
        val info =
            createTransitionInfo(TRANSIT_DESKTOP_MODE_CANCEL_DRAG_TO_DESKTOP, draggedTask = task)
        testMixpatcher.callTransitionReady(cancelToken, info)

        // Cancel animation should run since it had already started.
        verify(dragAnimator).cancelAnimator()
        assertFalse(
            "Drag should not be in progress after cancelling",
            mDragAppHandleTransition.inProgress,
        )
        testMixpatcher.flush()
        assertEquals(
            testMixpatcher.wmStartedTransitions.size,
            testMixpatcher.wmFinishedTransitions.size,
        )
        verify(dragCancelCallback, never()).invoke()
        verify(dragEndCallback).invoke()
    }

    @Test
    fun startDrag_indicatorFlagEnabled_attachesIndicatorToTransitionRoot() {
        val task = createTask()
        val rootLeash = mock<SurfaceControl>()
        startDrag(task, transitionRootLeash = rootLeash)

        verify(visualIndicator).reparentAndShowLeash(any(), eq(rootLeash))
        verify(visualIndicator).fadeInIndicator()
    }

    @Test
    fun startDragToDesktop_interrupted_callsInterruptCallback() {
        val task = createTask()
        val transition = startDragAppHandleTransition(task, dragAnimator)
        testMixpatcher.callTransitionReady(
            transition,
            createTransitionInfo(TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP, draggedTask = task),
        )

        val interruptTransit =
            testMixpatcher.startTransition(
                null,
                TRANSIT_CLOSE,
                WindowContainerTransaction(),
                null, /* interest */
            )
        val interruptInfo =
            TransitionInfoBuilder(TRANSIT_CLOSE, 0)
                .addChange(ChangeBuilder.forContainer(task.token, TRANSIT_CLOSE).build())
                .build()
        testMixpatcher.callTransitionReady(interruptTransit, interruptInfo)

        verify(dragCancelCallback).invoke()
    }

    private fun startDrag(
        task: RunningTaskInfo = createTask(),
        homeChange: TransitionInfo.Change? = createHomeChange(),
        transitionRootLeash: SurfaceControl = mock(),
    ): IBinder {
        whenever(dragAnimator.position).thenReturn(PointF())
        val splitStageChange: TransitionInfo.Change? =
            if (task.windowingMode == WINDOWING_MODE_MULTI_WINDOW) {
                createSplitStageChange().let { change ->
                    task.parentTaskId = checkNotNull(change.taskInfo).taskId
                    change
                }
            } else {
                null
            }
        // Simulate transition is started and is ready to animate.
        val transition = startDragAppHandleTransition(task, dragAnimator)
        val info =
            createTransitionInfo(
                type = TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP,
                draggedTask = task,
                homeChange = homeChange,
                splitStageChange = splitStageChange,
                rootLeash = transitionRootLeash,
            )
        testMixpatcher.callTransitionReady(transition, info)
        return transition
    }

    private fun startDragAppHandleTransition(
        task: RunningTaskInfo,
        dragAnimator: MoveToDesktopAnimator,
    ): IBinder {
        whenever(dragAnimator.position).thenReturn(PointF())
        mDragAppHandleTransition.startDragTransition(
            task,
            mock(),
            dragAnimator,
            visualIndicator,
            dragCancelCallback,
            dragEndCallback,
        )
        assertEquals(
            TRANSIT_DESKTOP_MODE_START_DRAG_TO_DESKTOP,
            testMixpatcher.wmStartedTransitions.last().type,
        )
        return testMixpatcher.wmStartedTransitions.last().token
    }

    private fun createTask(
        @WindowingMode windowingMode: Int = WINDOWING_MODE_FULLSCREEN,
        isHome: Boolean = false,
    ): RunningTaskInfo {
        return TestRunningTaskInfoBuilder()
            .setActivityType(if (isHome) ACTIVITY_TYPE_HOME else ACTIVITY_TYPE_STANDARD)
            .setWindowingMode(windowingMode)
            .setUserId(mContext.userId)
            .setToken(mock())
            .build()
            .also {
                whenever(splitScreenController.isTaskInSplitScreen(it.taskId))
                    .thenReturn(windowingMode == WINDOWING_MODE_MULTI_WINDOW)
            }
    }

    private fun createTransitionInfo(
        type: Int,
        draggedTask: RunningTaskInfo,
        homeChange: TransitionInfo.Change? = createHomeChange(),
        rootLeash: SurfaceControl = mock(),
        splitStageChange: TransitionInfo.Change? = null,
        wallpaperToken: WindowContainerToken? = null,
    ) =
        TransitionInfo(type, /* flags= */ 0).apply {
            homeChange?.let { addChange(it) }
            addChange( // Dragged Task.
                TransitionInfo.Change(draggedTask.token, draggedTaskLeash).apply {
                    parent = splitStageChange?.taskInfo?.token
                    taskInfo = draggedTask
                    startAbsBounds.set(0, 0, 1920, 1080)
                    endAbsBounds.set(draggedTask.configuration.windowConfiguration.bounds)
                }
            )
            splitStageChange?.let { addChange(it) }
            addChange( // Wallpaper.
                TransitionInfo.Change(wallpaperToken ?: mock(), wallpaperLeash).apply {
                    parent = null
                    taskInfo = null
                    flags = flags or FLAG_IS_WALLPAPER
                }
            )
            addRootLeash(draggedTask.displayId, rootLeash, /* offsetLeft= */ 0, /* offsetTop= */ 0)
        }

    private fun createHomeChange() =
        TransitionInfo.Change(mock(), homeTaskLeash).apply {
            parent = null
            taskInfo = TestRunningTaskInfoBuilder().setActivityType(ACTIVITY_TYPE_HOME).build()
            flags = flags or FLAG_IS_WALLPAPER
        }

    private fun createSplitStageChange() =
        TransitionInfo.Change(mock(), mock()).apply {
            parent = null
            taskInfo = TestRunningTaskInfoBuilder().build()
        }

    private companion object {
        const val SECONDARY_DISPLAY = 2
    }
}

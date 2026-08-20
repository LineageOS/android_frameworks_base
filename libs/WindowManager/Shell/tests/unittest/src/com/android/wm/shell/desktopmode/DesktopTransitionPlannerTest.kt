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
package com.android.wm.shell.desktopmode

import android.animation.AnimatorTestRule
import android.animation.PropertyValuesHolder
import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WindowingMode
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.TransitionInfo
import android.window.TransitionInfo.FLAG_IS_WALLPAPER
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.util.LatencyTracker
import com.android.testing.wm.util.StubTransaction
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.animation.FloatProperties
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_END_DRAG_TO_DESKTOP
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.TRANSIT_ENTER_DESKTOP_FROM_APP_HANDLE_MENU_BUTTON
import com.android.wm.shell.desktopmode.animation.DesktopModeAnimationConfig
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.shared.animation.PhysicsAnimatorTestUtils
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.TestTransitionMixpatcher
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener
import com.android.wm.shell.windowdecor.SurfaceControlPropertyValuesHolder
import java.util.function.Supplier
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Tests of [DesktopTransitionPlanner]. */
@SmallTest
@RunWithLooper
@RunWith(AndroidTestingRunner::class)
class DesktopTransitionPlannerTest : ShellTestCase() {
    @JvmField @Rule val animatorTestRule = AnimatorTestRule(this)

    private val testMixpatcher = TestTransitionMixpatcher()
    private val desksOrganizer = mock<DesksOrganizer>()
    private val desktopConfig = mock<DesktopConfig>()
    private val mockInteractionJankMonitor = mock<InteractionJankMonitor>()
    private val mockLatencyTracker = mock<LatencyTracker>()
    private val desktopUserRepositories = mock<DesktopUserRepositories>()
    private val desktopRepository = mock<DesktopRepository>()
    private val onResizeAnimationListener = mock<OnTaskResizeAnimationListener>()
    private val mockDisplayController = mock<DisplayController>()
    private lateinit var desktopState: FakeDesktopState
    private lateinit var desktopAnimationConfig: DesktopModeAnimationConfig

    private val transactionSupplier = Supplier<SurfaceControl.Transaction> { StubTransaction() }

    private lateinit var desktopTransitionPlanner: DesktopTransitionPlanner

    private val desktopTasks = ArrayList<Int>()

    @Before
    fun setUp() {
        desktopState = FakeDesktopState()
        desktopState.canEnterDesktopMode = true
        desktopAnimationConfig = DesktopModeAnimationConfig(mContext, mockDisplayController)
        val shellInit = ShellInit(testMixpatcher.mainExecutor)
        desktopTransitionPlanner =
            DesktopTransitionPlanner(
                    context,
                    desksOrganizer,
                    desktopUserRepositories,
                    testMixpatcher.mainHandler,
                    mockInteractionJankMonitor,
                    transactionSupplier,
                    testMixpatcher.transitions,
                    shellInit,
                    desktopState,
                    desktopConfig,
                    desktopAnimationConfig,
                    mockLatencyTracker,
                )
                .apply { onTaskResizeAnimationListener = onResizeAnimationListener }
        shellInit.init()
        PhysicsAnimatorTestUtils.prepareForTest()
        whenever(desktopUserRepositories.getProfile(anyInt())).thenReturn(desktopRepository)
        whenever(desktopRepository.isActiveTask(anyInt())).thenAnswer { invoc ->
            desktopTasks.contains(invoc.getArgument(0))
        }
    }

    @After
    fun tearDown() {
        PhysicsAnimatorTestUtils.tearDown()
    }

    @Test
    fun animateToDesktop_callsOnAnimationCreate() {
        val task = createTask()

        // simulate enter-desktop from app-handle menu.
        val startTransition =
            testMixpatcher.startTransition(
                null,
                TRANSIT_ENTER_DESKTOP_FROM_APP_HANDLE_MENU_BUTTON,
                WindowContainerTransaction(),
                null, /* interest */
            )

        val info =
            createEnterDesktopTransitionInfo(
                type = TRANSIT_ENTER_DESKTOP_FROM_APP_HANDLE_MENU_BUTTON,
                enterDesktopTask = task,
                rootLeash = mock(),
            )
        desktopTasks.add(task.taskId)
        testMixpatcher.callTransitionReady(startTransition, info)
        verify(onResizeAnimationListener).onAnimationCreate(eq(task.taskId), any(), any())
    }

    @Test
    fun animateMenuButtonToDesktop_animatesSurfaceControlPropertyValuesHolder() {
        val task = createTask()

        // simulate enter-desktop from app-handle menu.
        val startTransition =
            testMixpatcher.startTransition(
                null,
                TRANSIT_ENTER_DESKTOP_FROM_APP_HANDLE_MENU_BUTTON,
                WindowContainerTransaction(),
                null, /* interest */
            )

        val info =
            createEnterDesktopTransitionInfo(
                type = TRANSIT_ENTER_DESKTOP_FROM_APP_HANDLE_MENU_BUTTON,
                enterDesktopTask = task,
                rootLeash = mock(),
            )
        desktopTasks.add(task.taskId)

        val mockUpdater = mock<(SurfaceControl.Transaction, String, Any) -> Unit>()
        whenever(onResizeAnimationListener.onAnimationCreate(eq(task.taskId), any(), any()))
            .thenReturn(
                SurfaceControlPropertyValuesHolder(
                    propertyValuesHolder = PropertyValuesHolder.ofFloat("Float", 0f, 1f),
                    propertyUpdater = mockUpdater,
                )
            )

        testMixpatcher.callTransitionReady(startTransition, info)
        testMixpatcher.flush()
        animatorTestRule.advanceTimeBy(TO_DESKTOP_ANIMATION_DURATION_MS)
        testMixpatcher.flush()
        verify(mockUpdater, atLeastOnce()).invoke(any(), any(), any())
    }

    @Test
    fun animateEndDragToDesktop_animatesSurfaceControlPropertyValuesHolder() {
        val task = createTask()

        // simulate drag end
        val startTransition =
            testMixpatcher.startTransition(
                null,
                TRANSIT_DESKTOP_MODE_END_DRAG_TO_DESKTOP,
                WindowContainerTransaction(),
                null, /* interest */
            )

        val info =
            createEnterDesktopTransitionInfo(
                type = TRANSIT_DESKTOP_MODE_END_DRAG_TO_DESKTOP,
                enterDesktopTask = task,
                rootLeash = mock(),
            )
        desktopTasks.add(task.taskId)

        val mockUpdater = mock<(SurfaceControl.Transaction, String, Any) -> Unit>()
        whenever(onResizeAnimationListener.onAnimationCreate(eq(task.taskId), any(), any()))
            .thenReturn(
                SurfaceControlPropertyValuesHolder(
                    propertyValuesHolder = PropertyValuesHolder.ofFloat("Float", 0f, 1f),
                    propertyUpdater = mockUpdater,
                )
            )

        testMixpatcher.callTransitionReady(startTransition, info)
        testMixpatcher.flush()
        PhysicsAnimatorTestUtils.blockUntilAnimationsEnd(FloatProperties.RECT_X)
        testMixpatcher.flush()
        verify(mockUpdater, atLeastOnce()).invoke(any(), any(), any())
    }

    @Test
    fun doesAnimation_endsLatencyTracking() {
        val task = createTask()

        // simulate enter-desktop from app-handle menu.
        val startTransition =
            testMixpatcher.startTransition(
                null,
                TRANSIT_ENTER_DESKTOP_FROM_APP_HANDLE_MENU_BUTTON,
                WindowContainerTransaction(),
                null, /* interest */
            )
        desktopTransitionPlanner.trackLatency(
            startTransition,
            LatencyTracker.ACTION_DESKTOP_MODE_ENTER_APP_HANDLE_MENU,
        )

        val info =
            createEnterDesktopTransitionInfo(
                type = TRANSIT_ENTER_DESKTOP_FROM_APP_HANDLE_MENU_BUTTON,
                enterDesktopTask = task,
                rootLeash = mock(),
            )
        desktopTasks.add(task.taskId)
        testMixpatcher.callTransitionReady(startTransition, info)
        verify(mockLatencyTracker, never()).onActionCancel(any())
        verify(mockLatencyTracker)
            .onActionEnd(eq(LatencyTracker.ACTION_DESKTOP_MODE_ENTER_APP_HANDLE_MENU))
    }

    @Test
    fun doesntAnimate_cancelsLatencyTracking() {
        val task = createTask()

        // simulate enter-desktop from app-handle menu.
        val startTransition =
            testMixpatcher.startTransition(
                null,
                TRANSIT_ENTER_DESKTOP_FROM_APP_HANDLE_MENU_BUTTON,
                WindowContainerTransaction(),
                null, /* interest */
            )
        desktopTransitionPlanner.trackLatency(
            startTransition,
            LatencyTracker.ACTION_DESKTOP_MODE_ENTER_APP_HANDLE_MENU,
        )

        // Empty info (no-op result) so there's no animation
        val info = TransitionInfo(TRANSIT_ENTER_DESKTOP_FROM_APP_HANDLE_MENU_BUTTON, /* flags */ 0)
        desktopTasks.add(task.taskId)
        testMixpatcher.callTransitionReady(startTransition, info)
        verify(mockLatencyTracker)
            .onActionCancel(eq(LatencyTracker.ACTION_DESKTOP_MODE_ENTER_APP_HANDLE_MENU))
        verify(mockLatencyTracker, never()).onActionEnd(any())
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
    }

    private fun createEnterDesktopTransitionInfo(
        type: Int,
        enterDesktopTask: RunningTaskInfo,
        rootLeash: SurfaceControl = mock(),
    ): TransitionInfo {
        return TransitionInfo(type, /* flags= */ 0).apply {
            addChange( // Dragged Task.
                TransitionInfo.Change(enterDesktopTask.token, mock()).apply {
                    mode = TRANSIT_CHANGE
                    taskInfo = enterDesktopTask
                    startAbsBounds.set(0, 0, 1920, 1080)
                    endAbsBounds.set(enterDesktopTask.configuration.windowConfiguration.bounds)
                }
            )
            // Most of these enter-desktop transitions involve other non-desktop changes, so
            // include one here to make sure we are testing somewhat realistic setups.
            addChange( // Wallpaper.
                TransitionInfo.Change(mock(), mock()).apply {
                    parent = null
                    taskInfo = null
                    flags = flags or FLAG_IS_WALLPAPER
                }
            )
            addRootLeash(
                enterDesktopTask.displayId,
                rootLeash,
                /* offsetLeft= */ 0,
                /* offsetTop= */ 0,
            )
        }
    }

    companion object {
        @JvmStatic val TO_DESKTOP_ANIMATION_DURATION_MS = 300L
    }
}

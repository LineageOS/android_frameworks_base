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

package com.android.wm.shell.fullscreen

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.app.WindowConfiguration.WINDOW_CONFIG_BOUNDS
import android.content.Context
import android.graphics.Rect
import android.os.IBinder
import android.platform.test.annotations.EnableFlags
import android.view.Display
import android.view.Display.DEFAULT_DISPLAY
import android.window.DisplayAreaInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.MockToken
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.RootTaskDisplayAreaOrganizer.RootTaskDisplayAreaListener
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.desktopmode.desktopfirst.DesktopDisplayModeController
import com.android.wm.shell.recents.RecentTasksController
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as whenever
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock

/**
 * Test class for {@link FullscreenReconnectHandler}
 *
 * Usage: atest WMShellUnitTests:FullscreenReconnectHandlerTest
 */
@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_DISPLAY_DISCONNECT_FULLSCREEN)
class FullscreenReconnectHandlerTest : ShellTestCase() {
    private val keyguardManager = mock(KeyguardManager::class.java)
    private val displayController = mock(DisplayController::class.java)
    private val transitions = mock(Transitions::class.java)
    private val shellTaskOrganizer = mock(ShellTaskOrganizer::class.java)
    private val recentTasksController = mock(RecentTasksController::class.java)
    private val rootTaskDisplayAreaOrganizer = mock(RootTaskDisplayAreaOrganizer::class.java)
    private val desktopState = mock(DesktopState::class.java)
    private val splitScreenController = mock(SplitScreenController::class.java)
    private val shellController = mock(ShellController::class.java)
    private val context = mock(Context::class.java)
    private val desktopDisplayModeController = mock(DesktopDisplayModeController::class.java)

    private val mockDisplay = mock(Display::class.java)
    private val tda = DisplayAreaInfo(MockToken().token(), TEST_DISPLAY_ID, 0)

    private val onRootTdaListenerCaptor = argumentCaptor<RootTaskDisplayAreaListener>()
    private val wctCaptor = ArgumentCaptor.forClass(WindowContainerTransaction::class.java)
    private val runningTasks = arrayListOf<ActivityManager.RunningTaskInfo>()
    private val mockBinder = mock(IBinder::class.java)

    private lateinit var handler: FullscreenReconnectHandler
    private val shellInit = mock(ShellInit::class.java)

    @Before
    fun setUp() {
        handler =
            FullscreenReconnectHandler(
                keyguardManager,
                displayController,
                transitions,
                shellTaskOrganizer,
                recentTasksController,
                rootTaskDisplayAreaOrganizer,
                desktopState,
                Optional.of(splitScreenController),
                shellController,
                Optional.of(desktopDisplayModeController),
                shellInit,
            )

        whenever(shellController.currentUserId).thenReturn(TEST_USER_ID)
        whenever(displayController.getDisplay(TEST_DISPLAY_ID)).thenReturn(mockDisplay)
        whenever(mockDisplay.uniqueId).thenReturn(TEST_UNIQUE_DISPLAY_ID)
        whenever(mockDisplay.canHostTasks()).thenReturn(true)
        whenever(rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(TEST_DISPLAY_ID)).thenReturn(tda)
        whenever(shellTaskOrganizer.getRunningTasks(DEFAULT_DISPLAY)).thenReturn(runningTasks)
        whenever(transitions.startTransition(anyInt(), any(), isNull())).thenReturn(mockBinder)
        // Default test cases will assume touch-first; special cases will assume desktop-first.
        whenever(desktopDisplayModeController.isDisplayDesktopFirstOrPending(TEST_DISPLAY_ID))
            .thenReturn(false)
        addDisplay(DEFAULT_DISPLAY)
        addDisplay(TEST_DISPLAY_ID)
    }

    @After
    fun tearDown() {
        runningTasks.clear()
    }

    @Test
    fun testHandlePotentialReconnect_onKeyguardUnlock() {
        tda.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        whenever(desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)).thenReturn(true)
        handler.preserveTask(
            taskId = TEST_TASK_ID,
            displayId = TEST_DISPLAY_ID,
            userId = TEST_USER_ID,
            isVisible = true,
        )
        whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
        val displaysByUniqueId = mapOf(TEST_UNIQUE_DISPLAY_ID to TEST_DISPLAY_ID)
        whenever(displayController.allDisplaysByUniqueId).thenReturn(displaysByUniqueId)
        val task = setupTask(TEST_TASK_ID, isVisible = true)

        handler.onKeyguardVisibilityChanged(
            visible = false,
            occluded = false,
            animatingDismiss = false,
        )

        verify(transitions).startTransition(anyInt(), wctCaptor.capture(), any())
        val wct = wctCaptor.value
        assertThat(wct.hasReparentHop(task.token, tda.token, true)).isTrue()
        assertThat(wct.hasBoundsChange(task.token, Rect())).isTrue()
        assertThat(wct.hasWindowingMode(task.token, WINDOWING_MODE_UNDEFINED)).isTrue()
    }

    @Test
    fun testHandlePotentialReconnect_onDisplayAdded() {
        tda.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        whenever(desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)).thenReturn(true)
        handler.preserveTask(
            taskId = TEST_TASK_ID,
            displayId = TEST_DISPLAY_ID,
            userId = TEST_USER_ID,
            isVisible = true,
        )
        whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
        whenever(desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)).thenReturn(true)
        val task = setupTask(TEST_TASK_ID, isVisible = true)

        onRootTdaListenerCaptor.lastValue.onDisplayAreaAppeared(
            createDisplayAreaInfo(TEST_DISPLAY_ID)
        )

        verify(transitions).startTransition(anyInt(), wctCaptor.capture(), any())
        val wct = wctCaptor.value
        assertThat(wct.hasReparentHop(task.token, tda.token, true)).isTrue()
        assertThat(wct.hasBoundsChange(task.token, Rect())).isTrue()
        assertThat(wct.hasWindowingMode(task.token, WINDOWING_MODE_UNDEFINED)).isTrue()
    }

    @Test
    fun testHandlePotentialReconnect_onUserChanged() {
        tda.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        val newUserId = TEST_USER_ID + 1
        handler.preserveTask(
            taskId = TEST_TASK_ID,
            displayId = TEST_DISPLAY_ID,
            userId = newUserId,
            isVisible = true,
        )
        whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
        whenever(displayController.allDisplaysByUniqueId)
            .thenReturn(mapOf(TEST_UNIQUE_DISPLAY_ID to TEST_DISPLAY_ID))
        val task = setupTask(TEST_TASK_ID, isVisible = true)

        handler.onUserChanged(newUserId, context)

        verify(transitions).startTransition(anyInt(), wctCaptor.capture(), any())
        val wct = wctCaptor.value
        assertThat(wct.hasReparentHop(task.token, tda.token, true)).isTrue()
        assertThat(wct.hasBoundsChange(task.token, Rect())).isTrue()
        assertThat(wct.hasWindowingMode(task.token, WINDOWING_MODE_UNDEFINED)).isTrue()
    }

    @Test
    fun testHandlePotentialReconnect_extendedMode_constructsWctToReparentTask() {
        tda.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        whenever(desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)).thenReturn(true)
        handler.preserveTask(
            taskId = TEST_TASK_ID,
            displayId = TEST_DISPLAY_ID,
            userId = TEST_USER_ID,
            isVisible = true,
        )
        whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
        val taskInfo = setupTask(TEST_TASK_ID, isVisible = true)
        val displaysByUniqueId = mapOf(TEST_UNIQUE_DISPLAY_ID to TEST_DISPLAY_ID)
        whenever(displayController.allDisplaysByUniqueId).thenReturn(displaysByUniqueId)

        handler.onKeyguardVisibilityChanged(
            visible = false,
            occluded = false,
            animatingDismiss = false,
        )

        verify(transitions).startTransition(anyInt(), wctCaptor.capture(), any())
        val wct = wctCaptor.value
        assertThat(wct.hasReparentHop(taskInfo.token, tda.token, true)).isTrue()
        assertThat(wct.hasBoundsChange(taskInfo.token, Rect())).isTrue()
        assertThat(wct.hasWindowingMode(taskInfo.token, WINDOWING_MODE_UNDEFINED)).isTrue()
    }

    @Test
    fun testHandlePotentialReconnect_notTriggeredWhileKeyguardLocked() {
        handler.preserveTask(
            taskId = TEST_TASK_ID,
            displayId = TEST_DISPLAY_ID,
            userId = TEST_USER_ID,
            isVisible = true,
        )
        setupTask(TEST_TASK_ID, isVisible = true)
        whenever(keyguardManager.isKeyguardLocked).thenReturn(true)
        val displaysByUniqueId = mapOf(TEST_UNIQUE_DISPLAY_ID to TEST_DISPLAY_ID)
        whenever(displayController.allDisplaysByUniqueId).thenReturn(displaysByUniqueId)

        handler.onDisplayAdded(TEST_DISPLAY_ID)

        verify(transitions, never()).startTransition(anyInt(), any(), any())
    }

    @Test
    fun testReconnect_projectedMode_excludesFrontTask() {
        whenever(desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)).thenReturn(false)
        val visibleTask = setupTask(taskId = 200, isVisible = true)
        handler.preserveTask(visibleTask.taskId, TEST_DISPLAY_ID, TEST_USER_ID, isVisible = false)

        handler.onDisplayAdded(TEST_DISPLAY_ID)

        verify(transitions, never()).startTransition(anyInt(), any(), any())
    }

    @Test
    fun testHandlePotentialReconnect_desktopFirst_taskWindowingModeIsFullscreen() {
        tda.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FREEFORM
        whenever(desktopDisplayModeController.isDisplayDesktopFirstOrPending(TEST_DISPLAY_ID))
            .thenReturn(true)
        handler.preserveTask(
            taskId = TEST_TASK_ID,
            displayId = TEST_DISPLAY_ID,
            userId = TEST_USER_ID,
            isVisible = true,
        )
        whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
        val taskInfo = setupTask(TEST_TASK_ID, isVisible = true)
        val displaysByUniqueId = mapOf(TEST_UNIQUE_DISPLAY_ID to TEST_DISPLAY_ID)
        whenever(displayController.allDisplaysByUniqueId).thenReturn(displaysByUniqueId)

        handler.onKeyguardVisibilityChanged(
            visible = false,
            occluded = false,
            animatingDismiss = false,
        )

        verify(transitions).startTransition(anyInt(), wctCaptor.capture(), any())
        val wct = wctCaptor.value
        assertThat(wct.hasReparentHop(taskInfo.token, tda.token, true)).isTrue()
        assertThat(wct.hasWindowingMode(taskInfo.token, WINDOWING_MODE_FULLSCREEN)).isTrue()
    }

    @Test
    fun testHandlePotentialReconnect_displayCannotHostTasks_doesNotRestore() {
        whenever(desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)).thenReturn(true)
        handler.preserveTask(
            taskId = TEST_TASK_ID,
            displayId = TEST_DISPLAY_ID,
            userId = TEST_USER_ID,
            isVisible = true,
        )
        whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
        val displaysByUniqueId = mapOf(TEST_UNIQUE_DISPLAY_ID to TEST_DISPLAY_ID)
        whenever(displayController.allDisplaysByUniqueId).thenReturn(displaysByUniqueId)
        whenever(mockDisplay.canHostTasks()).thenReturn(false)
        setupTask(TEST_TASK_ID, isVisible = true)

        handler.onKeyguardVisibilityChanged(
            visible = false,
            occluded = false,
            animatingDismiss = false,
        )

        verify(transitions, never()).startTransition(anyInt(), any(), any())
    }

    @Test
    fun testListener_onTransitionFinished_invokesListener_storesBinder() {
        var requestedTransition = false
        var appliedTransition = false
        val listener =
            object : FullscreenReconnectHandler.OnDisplayReconnectListener {
                override fun onDisplayReconnectRequested(
                    displayId: Int,
                    wct: WindowContainerTransaction,
                ) { requestedTransition = true }

                override fun onDisplayReconnectApplied(transition: IBinder, displayId: Int) {
                    appliedTransition = true
                }

                override fun onDisplayReconnectAborted(displayId: Int) {}
            }
        handler.addOnDisplayReconnectListener(listener)
        tda.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        whenever(desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)).thenReturn(true)
        handler.preserveTask(TEST_TASK_ID, TEST_DISPLAY_ID, TEST_USER_ID, true)
        whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
        val displaysByUniqueId = mapOf(TEST_UNIQUE_DISPLAY_ID to TEST_DISPLAY_ID)
        whenever(displayController.allDisplaysByUniqueId).thenReturn(displaysByUniqueId)
        setupTask(TEST_TASK_ID, isVisible = true)

        handler.onKeyguardVisibilityChanged(false, false, false)
        assertThat(requestedTransition).isTrue()
        handler.onTransitionFinished(mockBinder, false)
        assertThat(appliedTransition).isTrue()
    }

    @Test
    fun testListener_onTransitionMerged_invokesListener() {
        var requestedTransition = false
        var appliedTransition = false
        val listener =
            object : FullscreenReconnectHandler.OnDisplayReconnectListener {
                override fun onDisplayReconnectRequested(
                    displayId: Int,
                    wct: WindowContainerTransaction,
                ) { requestedTransition = true }

                override fun onDisplayReconnectApplied(transition: IBinder, displayId: Int) {
                    appliedTransition = true
                }

                override fun onDisplayReconnectAborted(displayId: Int) {}
            }
        handler.addOnDisplayReconnectListener(listener)
        tda.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        whenever(desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)).thenReturn(true)
        handler.preserveTask(TEST_TASK_ID, TEST_DISPLAY_ID, TEST_USER_ID, true)
        whenever(keyguardManager.isKeyguardLocked).thenReturn(false)
        val displaysByUniqueId = mapOf(TEST_UNIQUE_DISPLAY_ID to TEST_DISPLAY_ID)
        whenever(displayController.allDisplaysByUniqueId).thenReturn(displaysByUniqueId)
        setupTask(TEST_TASK_ID, isVisible = true)

        handler.onKeyguardVisibilityChanged(false, false, false)
        assertThat(requestedTransition).isTrue()
        handler.onTransitionMerged(mockBinder, android.os.Binder())
        assertThat(appliedTransition).isTrue()
    }

    // TODO (b/458088732): Consolidate these functions with their desktop counterparts.
    private fun setupTask(
        taskId: Int,
        windowingMode: Int = WINDOWING_MODE_FULLSCREEN,
        isVisible: Boolean,
    ): ActivityManager.RunningTaskInfo {
        val taskInfo = createTaskInfo(taskId, windowingMode, isVisible = isVisible)
        whenever(shellTaskOrganizer.getRunningTaskInfo(taskId)).thenReturn(taskInfo)
        runningTasks.add(taskInfo)
        return taskInfo
    }

    private fun createTaskInfo(
        taskId: Int,
        windowingMode: Int,
        isVisible: Boolean = false,
    ): ActivityManager.RunningTaskInfo {
        return TestRunningTaskInfoBuilder().setWindowingMode(windowingMode).build().apply {
            this.taskId = taskId
            this.isVisible = isVisible
            this.token = mock(WindowContainerToken::class.java)
        }
    }

    private fun WindowContainerTransaction.hasReparentHop(
        taskToken: WindowContainerToken,
        newParent: WindowContainerToken,
        toTop: Boolean,
    ): Boolean {
        return hierarchyOps.any { hop ->
            hop.isReparent &&
                hop.container == taskToken.asBinder() &&
                hop.newParent == newParent.asBinder() &&
                hop.toTop == toTop
        }
    }

    private fun WindowContainerTransaction.hasWindowingMode(
        taskToken: WindowContainerToken,
        windowingMode: Int,
    ): Boolean {
        return changes[taskToken.asBinder()]?.windowingMode == windowingMode
    }

    private fun WindowContainerTransaction.hasBoundsChange(
        token: WindowContainerToken,
        bounds: Rect,
    ): Boolean =
        this.changes.any { change ->
            change.key == token.asBinder() &&
                (change.value.windowSetMask and WINDOW_CONFIG_BOUNDS) != 0 &&
                change.value.configuration.windowConfiguration.bounds == bounds
        }

    private fun addDisplay(displayId: Int) {
        handler.onDisplayAdded(displayId)
        verify(rootTaskDisplayAreaOrganizer)
            .registerListener(eq(displayId), onRootTdaListenerCaptor.capture())
        onRootTdaListenerCaptor.lastValue.onDisplayAreaAppeared(createDisplayAreaInfo(displayId))
    }

    private fun createDisplayAreaInfo(displayId: Int) =
        DisplayAreaInfo(/* token= */ mock(), displayId, /* featureId= */ 0)

    companion object {
        private const val TEST_DISPLAY_ID = 1
        private const val TEST_UNIQUE_DISPLAY_ID = "test_unique_display_id"
        private const val TEST_TASK_ID = 101
        private const val TEST_USER_ID = 0
    }
}

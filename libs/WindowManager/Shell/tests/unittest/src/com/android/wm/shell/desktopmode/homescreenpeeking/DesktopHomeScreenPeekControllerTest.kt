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

package com.android.wm.shell.desktopmode.homescreenpeeking

import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.app.WindowConfiguration
import android.graphics.Rect
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.Display.DEFAULT_DISPLAY
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.TaskStackListenerCallback
import com.android.wm.shell.common.TaskStackListenerImpl
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.FakeShellDesktopState
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.desktopwallpaperactivity.DesktopWallpaperActivityTokenProvider
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.shared.R
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [DesktopHomeScreenPeekController].
 *
 * Usage: atest WMShellUnitTests:DesktopHomeScreenPeekControllerTest
 */
@SmallTest
@RunWith(JUnit4::class)
class DesktopHomeScreenPeekControllerTest : ShellTestCase() {
    private val desktopHomeScreenPeekState = DesktopHomeScreenPeekState()
    private val peekTransitionHandler = mock<DesktopHomeScreenPeekTransitionHandler>()
    private val displayController = mock<DisplayController>()
    private val displayLayout = mock<DisplayLayout>()
    private val shellController = mock<ShellController>()
    private val userRepositories = mock<DesktopUserRepositories>()
    private val shellTaskOrganizer = mock<ShellTaskOrganizer>()
    private val desktopRepository = mock<DesktopRepository>()
    private val desksOrganizer = mock<DesksOrganizer>()
    private val desktopState = FakeDesktopState()
    private val shellDesktopState = FakeShellDesktopState(desktopState)
    private val desktopWallpaperActivityTokenProvider =
        mock<DesktopWallpaperActivityTokenProvider>()
    private val taskStackListener = mock<TaskStackListenerImpl>()
    private val wallpaperToken = mock<android.window.WindowContainerToken>()
    private val wallpaperBinder = mock<android.os.IBinder>()
    private val peekListener = mock<DesktopHomeScreenPeekState.OnPeekStateChangeListener>()
    private val testExecutor = TestShellExecutor()
    private val shellInit = ShellInit(testExecutor)
    private val accessibilityManager = mock<AccessibilityManager>()

    private lateinit var peekController: DesktopHomeScreenPeekController

    @Before
    fun setUp() {
        whenever(shellController.currentUserId).thenReturn(0)
        whenever(accessibilityManager.isEnabled).thenReturn(true)
        whenever(accessibilityManager.isTouchExplorationEnabled).thenReturn(true)
        mContext.addMockSystemService(AccessibilityManager::class.java, accessibilityManager)
        whenever(displayController.getDisplayLayout(DEFAULT_DISPLAY)).thenReturn(displayLayout)
        whenever(userRepositories.getProfile(any())).thenReturn(desktopRepository)
        whenever(desktopRepository.getActiveDeskId(any())).thenReturn(0)
        whenever(desktopRepository.getExpandedTasksIdsInDeskOrdered(any()))
            .thenReturn(listOf(TASK_ID))
        whenever(displayLayout.width()).thenReturn(SCREEN_WIDTH)
        val resources = mContext.getOrCreateTestableResources()
        resources.addOverride(R.dimen.desktop_home_screen_peeking_visible_peek_amount, PEEK_AMOUNT)
        whenever(wallpaperToken.asBinder()).thenReturn(wallpaperBinder)
        whenever(desktopWallpaperActivityTokenProvider.getToken(any())).thenReturn(wallpaperToken)
        whenever(peekTransitionHandler.startTransition(any(), anyOrNull(), any()))
            .thenReturn(mock())
        whenever(desksOrganizer.getDeskIdFromTaskInfo(any())).thenReturn(DEFAULT_DESK_ID)
        desktopState.canEnterDesktopMode = true
        peekController =
            DesktopHomeScreenPeekController(
                mContext,
                desktopHomeScreenPeekState,
                peekTransitionHandler,
                displayController,
                shellController,
                userRepositories,
                shellTaskOrganizer,
                shellDesktopState,
                desktopWallpaperActivityTokenProvider,
                taskStackListener,
                desksOrganizer,
                shellInit,
            )
        shellInit.init()
        testExecutor.flushAll()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun peek_startsTransition_setsState() {
        val initialBounds = Rect(100, 100, 600, 600) // Center X = 350
        val desktopTask = createTask(initialBounds)
        whenever(shellTaskOrganizer.getRunningTaskInfo(any())).thenReturn(desktopTask)

        peekController.peek(DEFAULT_DISPLAY)

        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(peekTransitionHandler).startTransition(any(), wctCaptor.capture(), any())
        val wct = wctCaptor.firstValue
        val peekBounds = getWctBoundsForDesktopTask(wct, desktopTask)
        // Screen center is 1000. Task center 350 is left of center.
        // Expected left = -width + peekAmount = -500 + 48 = -452
        // Expected right = peekAmount = 48
        val expectedBounds = Rect(-(500 - PEEK_AMOUNT), 100, PEEK_AMOUNT, 600)
        assertEquals(expectedBounds, peekBounds)
        assertTrue(desktopHomeScreenPeekState.isPeeking(DEFAULT_DESK_ID))
        assertEquals(
            initialBounds,
            desktopHomeScreenPeekState.getRestoreBoundsForTask(DEFAULT_DESK_ID, desktopTask),
        )
        assertEquals(
            expectedBounds,
            desktopHomeScreenPeekState.getPeekedBoundsForTask(DEFAULT_DESK_ID, TASK_ID),
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun peek_differentDesks_maintainSeparatePeekStates() {
        val initialBounds = Rect(100, 100, 600, 600)
        val desktopTask = createTask(initialBounds)
        whenever(shellTaskOrganizer.getRunningTaskInfo(any())).thenReturn(desktopTask)

        // Desk 0 is active by default in setUp()
        peekController.peek(DEFAULT_DISPLAY)

        assertTrue(desktopHomeScreenPeekState.isPeeking(DEFAULT_DESK_ID))
        assertTrue(peekController.isPeeking(DEFAULT_DISPLAY))

        // Switch active desk to Desk 1
        val secondDeskId = 1
        whenever(desktopRepository.getActiveDeskId(any())).thenReturn(secondDeskId)

        assertFalse(desktopHomeScreenPeekState.isPeeking(secondDeskId))
        assertFalse(peekController.isPeeking(DEFAULT_DISPLAY))
        assertTrue(desktopHomeScreenPeekState.isPeeking(DEFAULT_DESK_ID))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun peek_startsTransition_notifiesListeners() {
        val initialBounds = Rect(100, 100, 600, 600)
        val desktopTask = createTask(initialBounds)
        whenever(shellTaskOrganizer.getRunningTaskInfo(any())).thenReturn(desktopTask)
        desktopHomeScreenPeekState.addListener(peekListener)

        peekController.peek(DEFAULT_DISPLAY)

        assertTrue(peekController.isPeeking(DEFAULT_DISPLAY))
        verify(peekListener).onPeekStarted(DEFAULT_DESK_ID)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onPeekFinished_sendsAccessibilityAnnouncement() {
        desktopHomeScreenPeekState.setPeekState(
            DEFAULT_DESK_ID,
            DesktopHomeScreenPeekState.PeekState.PEEKING,
        )

        val argumentCaptor = argumentCaptor<AccessibilityEvent>()
        verify(accessibilityManager).sendAccessibilityEvent(argumentCaptor.capture())
        val event = argumentCaptor.firstValue
        assertEquals(AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED, event.eventType)
        assertEquals(
            mContext.getString(com.android.wm.shell.R.string.desktop_mode_talkback_state_peeked),
            event.text.first().toString(),
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onUnpeekFinished_sendsAccessibilityAnnouncement() {
        desktopHomeScreenPeekState.setPeekState(
            DEFAULT_DESK_ID,
            DesktopHomeScreenPeekState.PeekState.PEEKING,
        )
        clearInvocations(accessibilityManager)

        desktopHomeScreenPeekState.setPeekState(
            DEFAULT_DESK_ID,
            DesktopHomeScreenPeekState.PeekState.UNPEEKING,
        )

        val argumentCaptor = argumentCaptor<AccessibilityEvent>()
        verify(accessibilityManager).sendAccessibilityEvent(argumentCaptor.capture())
        val event = argumentCaptor.firstValue
        assertEquals(AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED, event.eventType)
        assertEquals(
            mContext.getString(com.android.wm.shell.R.string.desktop_mode_talkback_state_unpeeked),
            event.text.first().toString(),
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onActivityRestartAttempt_peeking_activeTask_unpeeks() {
        val listenerCaptor = argumentCaptor<TaskStackListenerCallback>()
        verify(taskStackListener).addListener(listenerCaptor.capture())
        val listener = listenerCaptor.firstValue
        val originalBounds = Rect(0, 0, 100, 100)
        val desktopTask = createTask(originalBounds, taskId = TASK_ID, displayId = DEFAULT_DISPLAY)
        whenever(shellTaskOrganizer.getRunningTaskInfo(TASK_ID)).thenReturn(desktopTask)
        whenever(desktopRepository.isActiveTask(TASK_ID)).thenReturn(true)
        whenever(desktopRepository.getActiveDeskId(DEFAULT_DISPLAY)).thenReturn(0)
        whenever(desktopRepository.getExpandedTasksIdsInDeskOrdered(0)).thenReturn(listOf(TASK_ID))
        desktopHomeScreenPeekState.setPeekState(
            DEFAULT_DESK_ID,
            DesktopHomeScreenPeekState.PeekState.PEEKING,
        )
        desktopHomeScreenPeekState.updateTaskBoundsDuringPeek(
            DEFAULT_DESK_ID,
            mapOf(TASK_ID to originalBounds),
        )

        listener.onActivityRestartAttempt(desktopTask, false, false, false)

        verify(peekTransitionHandler).startTransition(/* isPeek= */ eq(false), any(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onActivityRestartAttempt_notPeeking_doesNothing() {
        val listenerCaptor = argumentCaptor<TaskStackListenerCallback>()
        verify(taskStackListener).addListener(listenerCaptor.capture())
        val listener = listenerCaptor.firstValue
        val desktopTask = createTask(Rect(0, 0, 100, 100), displayId = DEFAULT_DISPLAY)
        desktopHomeScreenPeekState.setPeekState(
            DEFAULT_DESK_ID,
            DesktopHomeScreenPeekState.PeekState.PEEKING,
        )

        listener.onActivityRestartAttempt(desktopTask, false, false, false)

        verify(peekTransitionHandler, never()).startTransition(any(), any(), any())
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun peek_flagDisabled_doesNothing() {
        peekController.peek(DEFAULT_DISPLAY)

        verify(peekTransitionHandler, never()).startTransition(any(), anyOrNull(), any())
        assertFalse(peekController.isPeeking(DEFAULT_DISPLAY))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun peek_alreadyPeeking_doesNothing() {
        val originalBounds = Rect(10, 10, 200, 200)
        val desktopTask = createTask(originalBounds)
        whenever(shellTaskOrganizer.getRunningTaskInfo(any())).thenReturn(desktopTask)
        desktopHomeScreenPeekState.setPeekState(
            DEFAULT_DESK_ID,
            DesktopHomeScreenPeekState.PeekState.PEEKING,
        )

        peekController.peek(DEFAULT_DISPLAY)

        verify(peekTransitionHandler, never()).startTransition(any(), anyOrNull(), any())
        assertTrue(peekController.isPeeking(DEFAULT_DISPLAY))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun peek_unsupportedDisplayId_doesNothing() {
        // Provide a display ID that does not match the supported display ID
        // (typically DEFAULT_DISPLAY)
        val unsupportedDisplayId = 99

        peekController.peek(displayId = unsupportedDisplayId)

        // Verify that the peek operation is aborted and no transition is started
        verify(peekTransitionHandler, never()).startTransition(any(), anyOrNull(), any())
        assertFalse(peekController.isPeeking(DEFAULT_DISPLAY))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun unpeek_startsTransition() {
        val originalBounds = Rect(10, 10, 200, 200)
        val desktopTask = createTask(originalBounds)
        whenever(shellTaskOrganizer.getRunningTaskInfo(any())).thenReturn(desktopTask)
        desktopHomeScreenPeekState.setPeekState(
            DEFAULT_DESK_ID,
            DesktopHomeScreenPeekState.PeekState.PEEKING,
        )
        desktopHomeScreenPeekState.updateTaskBoundsBeforePeek(
            DEFAULT_DESK_ID,
            mapOf(TASK_ID to originalBounds),
        )

        peekController.unpeek(DEFAULT_DISPLAY)

        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(peekTransitionHandler).startTransition(any(), wctCaptor.capture(), any())
        val wct = wctCaptor.firstValue
        val restoredBounds = getWctBoundsForDesktopTask(wct, desktopTask)
        assertEquals(originalBounds, restoredBounds)
    }

    @Test
    fun unpeek_notPeeking_doesNothing() {
        peekController.unpeek(DEFAULT_DISPLAY)

        verify(peekTransitionHandler, never()).startTransition(any(), anyOrNull(), any())
        assertFalse(peekController.isPeeking(DEFAULT_DISPLAY))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun peek_taskLeftOfCenter_boundsShiftedLeft() {
        val taskBounds = Rect(100, 100, 600, 600) // Center X = 350
        val taskInfo = createTask(taskBounds)
        whenever(shellTaskOrganizer.getRunningTaskInfo(any())).thenReturn(taskInfo)

        peekController.peek(DEFAULT_DISPLAY)

        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(peekTransitionHandler).startTransition(any(), wctCaptor.capture(), any())
        val wct = wctCaptor.firstValue
        val peekBounds = getWctBoundsForDesktopTask(wct, taskInfo)
        // Screen center is 1000. Task center 350 is left of center.
        // Expected X = -width + peekAmount = -500 + 48 = -452
        val expectedLeft = -taskBounds.width() + PEEK_AMOUNT
        assertThat(peekBounds?.left).isEqualTo(expectedLeft)
        assertThat(peekBounds?.top).isEqualTo(taskBounds.top)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun peek_taskRightOfCenter_boundsShiftedRight() {
        val taskBounds = Rect(1400, 100, 1900, 600) // Center X = 1650
        val taskInfo = createTask(taskBounds)
        whenever(shellTaskOrganizer.getRunningTaskInfo(any())).thenReturn(taskInfo)

        peekController.peek(DEFAULT_DISPLAY)

        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(peekTransitionHandler).startTransition(any(), wctCaptor.capture(), any())
        val wct = wctCaptor.firstValue
        val peekBounds = getWctBoundsForDesktopTask(wct, taskInfo)
        // Screen center is 1000. Task center 1650 is right of center.
        // Expected X = screenWidth - peekAmount
        val expectedLeft = SCREEN_WIDTH - PEEK_AMOUNT
        assertThat(peekBounds?.left).isEqualTo(expectedLeft)
        assertThat(peekBounds?.top).isEqualTo(taskBounds.top)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun peek_noVisibleTasks_doesNothing() {
        whenever(desktopRepository.getExpandedTasksIdsInDeskOrdered(any())).thenReturn(emptyList())

        peekController.peek(DEFAULT_DISPLAY)

        verify(peekTransitionHandler, never()).startTransition(any(), anyOrNull(), any())
        assertFalse(peekController.isPeeking(DEFAULT_DISPLAY))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun unpeek_originalBoundsNotAvailable_usesLastNonFullscreenBounds() {
        val originalBounds = Rect(10, 10, 200, 200)
        val lastNonFullscreenBounds = Rect(15, 15, 205, 205)
        val desktopTask =
            createTask(originalBounds).apply {
                this.lastNonFullscreenBounds = lastNonFullscreenBounds
            }
        // Do not add bounds to taskBoundsBeforePeek to force fallback
        whenever(shellTaskOrganizer.getRunningTaskInfo(any())).thenReturn(desktopTask)
        desktopHomeScreenPeekState.setPeekState(
            DEFAULT_DESK_ID,
            DesktopHomeScreenPeekState.PeekState.PEEKING,
        )

        peekController.unpeek(DEFAULT_DISPLAY)

        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(peekTransitionHandler).startTransition(any(), wctCaptor.capture(), any())
        val wct = wctCaptor.firstValue
        val restoredBounds = getWctBoundsForDesktopTask(wct, desktopTask)
        assertEquals(lastNonFullscreenBounds, restoredBounds)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun peek_wallpaperActivityEnabled_hidesWallpaperActivity() {
        val initialBounds = Rect(100, 100, 600, 600)
        val desktopTask = createTask(initialBounds)
        whenever(shellTaskOrganizer.getRunningTaskInfo(any())).thenReturn(desktopTask)

        peekController.peek(DEFAULT_DISPLAY)

        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(peekTransitionHandler).startTransition(any(), wctCaptor.capture(), any())
        val wct = wctCaptor.firstValue
        val change = wct.changes.entries.find { it.key == wallpaperToken.asBinder() }
        assertTrue(change!!.value.hidden)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun unpeek_wallpaperActivityEnabled_restoresWallpaperActivity() {
        setUpPeekState()

        peekController.unpeek(DEFAULT_DISPLAY)

        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(peekTransitionHandler).startTransition(any(), wctCaptor.capture(), any())
        val wct = wctCaptor.firstValue
        val change = wct.changes.entries.find { it.key == wallpaperToken.asBinder() }
        assertFalse(change!!.value.hidden)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun addUnpeekToWct_launchingTask_reordersToFront() {
        val launchingTask = createTask(Rect(0, 0, 100, 100), taskId = 456)
        val wct = WindowContainerTransaction()
        desktopHomeScreenPeekState.setPeekState(
            DEFAULT_DESK_ID,
            DesktopHomeScreenPeekState.PeekState.PEEKING,
        )

        peekController.addUnpeekToWct(wct, launchingTask = launchingTask)

        val reorderOp =
            wct.hierarchyOps.find {
                it.type == WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_REORDER &&
                    it.container == launchingTask.token.asBinder() &&
                    it.toTop
            }
        assertNotNull(reorderOp, "WCT should contain reorder op for taskId ${launchingTask.taskId}")
        assertEquals(
            DesktopHomeScreenPeekState.PeekState.UNPEEK_REQUESTED,
            desktopHomeScreenPeekState.getPeekState(DEFAULT_DESK_ID),
        )
    }

    private fun createTask(
        bounds: Rect,
        taskId: Int = TASK_ID,
        parentTaskId: Int = INVALID_TASK_ID,
        displayId: Int = DEFAULT_DISPLAY,
    ): RunningTaskInfo {
        return TestRunningTaskInfoBuilder()
            .setTaskId(taskId)
            .setParentTaskId(parentTaskId)
            .setBounds(bounds)
            .setVisible(true)
            .setDisplayId(displayId)
            .build()
    }

    private fun getWctBoundsForDesktopTask(
        wct: WindowContainerTransaction,
        desktopTask: RunningTaskInfo,
    ): Rect? =
        wct.changes.entries
            .find { (token, change) ->
                token == desktopTask.token.asBinder() &&
                    (change.windowSetMask and WindowConfiguration.WINDOW_CONFIG_BOUNDS) != 0
            }
            ?.value
            ?.configuration
            ?.windowConfiguration
            ?.bounds

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun isPeekInProgress_peekRequested_doesNotPeek() {
        desktopHomeScreenPeekState.setPeekState(
            DEFAULT_DESK_ID,
            DesktopHomeScreenPeekState.PeekState.PEEK_REQUESTED,
        )

        peekController.peek(DEFAULT_DISPLAY)

        verify(peekTransitionHandler, never()).startTransition(any(), anyOrNull(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun isPeekInProgress_unpeekRequested_doesNotUnpeek() {
        desktopHomeScreenPeekState.setPeekState(
            DEFAULT_DESK_ID,
            DesktopHomeScreenPeekState.PeekState.UNPEEK_REQUESTED,
        )

        peekController.unpeek(DEFAULT_DISPLAY)

        verify(peekTransitionHandler, never()).startTransition(any(), anyOrNull(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onDisplayConfigurationChanged_peeking_unpeeks() {
        val listenerCaptor = argumentCaptor<DisplayController.OnDisplaysChangedListener>()
        verify(displayController).addDisplayWindowListener(listenerCaptor.capture())
        val listener = listenerCaptor.firstValue
        setUpPeekState()

        listener.onDisplayConfigurationChanged(DEFAULT_DISPLAY, android.content.res.Configuration())

        verify(peekTransitionHandler).startTransition(eq(false), anyOrNull(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onDisplayConfigurationChanged_differentDisplayChanges_doesNotUnpeek() {
        val displayId = 999
        whenever(desktopRepository.getActiveDeskId(displayId)).thenReturn(INVALID_DESK_ID)
        val listenerCaptor = argumentCaptor<DisplayController.OnDisplaysChangedListener>()
        verify(displayController).addDisplayWindowListener(listenerCaptor.capture())
        val listener = listenerCaptor.firstValue
        setUpPeekState()

        listener.onDisplayConfigurationChanged(
            /* displayId= */ displayId,
            android.content.res.Configuration(),
        )

        verify(peekTransitionHandler, never()).startTransition(eq(false), anyOrNull(), any())
    }

    private fun setUpPeekState() {
        val originalBounds = Rect(10, 10, 200, 200)
        val desktopTask = createTask(originalBounds)
        whenever(shellTaskOrganizer.getRunningTaskInfo(any())).thenReturn(desktopTask)
        desktopHomeScreenPeekState.setPeekState(
            DEFAULT_DESK_ID,
            DesktopHomeScreenPeekState.PeekState.PEEKING,
        )
        desktopHomeScreenPeekState.updateTaskBoundsBeforePeek(
            DEFAULT_DESK_ID,
            mapOf(TASK_ID to originalBounds),
        )
    }

    companion object {
        private const val TASK_ID = 123
        private const val PEEK_AMOUNT = 48
        private const val SCREEN_WIDTH = 2000
        private const val DEFAULT_DESK_ID = 0
        private const val INVALID_DESK_ID = -1
    }
}

/*
 * Copyright (C) 2024 The Android Open Source Project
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
package com.android.wm.shell.desktopmode.multidesks

import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.ACTIVITY_TYPE_UNDEFINED
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.graphics.Rect
import android.os.Binder
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.AndroidTestingRunner
import android.view.Display.DEFAULT_DISPLAY
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_CLOSE
import android.view.WindowManager.TRANSIT_FLAG_AOD_APPEARING
import android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_APPEARING
import android.view.WindowManager.TRANSIT_TO_BACK
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.window.DisplayAreaInfo
import android.window.TransitionInfo
import android.window.TransitionInfo.Change
import android.window.WindowContainerTransaction
import android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_REORDER
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.MockToken
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.desktopmode.DesktopModeEventLogger
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.EnterReason
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.ExitReason
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createDesktopWallpaperActivityTask
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFreeformTask
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFullscreenTask
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createHomeTask
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.desktopfirst.DESKTOP_FIRST_DISPLAY_WINDOWING_MODE
import com.android.wm.shell.desktopmode.desktopfirst.isDisplayDesktopFirst
import com.android.wm.shell.desktopmode.desktopwallpaperactivity.DesktopWallpaperActivityTokenProvider
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekController
import com.android.wm.shell.shared.desktopmode.FakeDesktopConfig
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argThat
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever

/**
 * Tests for [DesksTransitionObserver].
 *
 * Build/Install/Run: atest WMShellUnitTests:DesksTransitionObserverTest
 */
@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidTestingRunner::class)
class DesksTransitionObserverTest : ShellTestCase() {

    @JvmField @Rule val setFlagsRule = SetFlagsRule()

    private val mockDesksOrganizer = mock<DesksOrganizer>()
    private val mockTransitions = mock<Transitions>()
    private val mockShellController = mock<ShellController>()
    private val mockDesktopWallpaperActivityTokenProvider =
        mock<DesktopWallpaperActivityTokenProvider>()
    private val mockDesktopModeEventLogger = mock<DesktopModeEventLogger>()
    private val mockDisplayController = mock<DisplayController>()
    private val mockDesktopHomeScreenPeekController = mock<DesktopHomeScreenPeekController>()
    private val mockRootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
    val testScope = TestScope()

    private lateinit var desktopUserRepositories: DesktopUserRepositories
    private lateinit var observer: DesksTransitionObserver
    private lateinit var desktopState: FakeDesktopState
    private lateinit var desktopConfig: FakeDesktopConfig

    private val repository: DesktopRepository
        get() = desktopUserRepositories.current

    @Before
    fun setUp() {
        desktopState = FakeDesktopState()
        desktopConfig = FakeDesktopConfig()
        whenever(mockShellController.currentUserId).thenReturn(USER_ID_1)
        desktopUserRepositories =
            DesktopUserRepositories(
                ShellInit(TestShellExecutor()),
                /* shellController= */ mockShellController,
                /* persistentRepository= */ mock(),
                /* repositoryInitializer= */ mock(),
                testScope.backgroundScope,
                testScope.backgroundScope,
                /* userManager= */ mock(),
                desktopState,
                desktopConfig,
            )
        observer =
            DesksTransitionObserver(
                desktopUserRepositories = desktopUserRepositories,
                desksOrganizer = mockDesksOrganizer,
                transitions = mockTransitions,
                desktopWallpaperActivityTokenProvider = mockDesktopWallpaperActivityTokenProvider,
                mainScope = testScope.backgroundScope,
                desktopModeEventLogger = mockDesktopModeEventLogger,
                shellController = mockShellController,
                displayController = mockDisplayController,
                desktopHomeScreenPeekController = mockDesktopHomeScreenPeekController,
                desktopState = desktopState,
                rootTaskDisplayAreaOrganizer = mockRootTaskDisplayAreaOrganizer,
            )
        whenever(mockDesksOrganizer.activateDesk(wct = any(), deskId = any(), skipReorder = any()))
            .thenAnswer { invocationOnMock ->
                (invocationOnMock.arguments[0] as WindowContainerTransaction).setLaunchRoot(
                    mock(),
                    intArrayOf(WINDOWING_MODE_FREEFORM, WINDOWING_MODE_UNDEFINED),
                    intArrayOf(ACTIVITY_TYPE_UNDEFINED, ACTIVITY_TYPE_STANDARD),
                )
            }
        whenever(
                mockDesksOrganizer.deactivateDesk(wct = any(), deskId = any(), skipReorder = any())
            )
            .thenAnswer { invocationOnMock ->
                (invocationOnMock.arguments[0] as WindowContainerTransaction).setLaunchRoot(
                    mock(),
                    null,
                    null,
                )
            }
        val dl = mock<DisplayLayout>()
        whenever(dl.width()).thenReturn(DISPLAY_BOUNDS.width())
        whenever(dl.height()).thenReturn(DISPLAY_BOUNDS.height())
        whenever(mockDisplayController.getDisplayLayout(DEFAULT_DISPLAY)).thenReturn(dl)

        val tda = DisplayAreaInfo(MockToken().token(), DEFAULT_DISPLAY, 0)
        tda.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        whenever(mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(DEFAULT_DISPLAY)).thenReturn(tda)
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun onTransitionReady_removeDesk_removesFromRepository() {
        val transition = Binder()
        val deskId = 5
        val removeTransition =
            DeskTransition.RemoveDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = deskId,
                tasks = setOf(10, 11),
                exitReason = ExitReason.DISPLAY_DISCONNECTED,
                onDeskRemovedListener = null,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = deskId)

        observer.addPendingTransition(removeTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CLOSE, /* flags= */ 0),
        )

        assertThat(repository.getDeskIds(DEFAULT_DISPLAY)).doesNotContain(deskId)
        verify(mockDesktopModeEventLogger, never())
            .logPendingSessionExit(eq(deskId), eq(ExitReason.DISPLAY_DISCONNECTED))
    }

    @Test
    fun onTransitionReady_removeLastDeskInDisplay_invokesOnRemoveListener() {

        val transition = Binder()
        val removeListener = TestOnDeskRemovedListener()
        val deskId = 5
        val removeTransition =
            DeskTransition.RemoveDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = deskId,
                tasks = setOf(10, 11),
                exitReason = ExitReason.DISPLAY_DISCONNECTED,
                onDeskRemovedListener = removeListener,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = deskId)

        observer.addPendingTransition(removeTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CLOSE, /* flags= */ 0),
        )

        assertThat(removeListener.lastDeskRemoved).isEqualTo(deskId)
        assertThat(removeListener.lastDeskRemovedWasOnlyDeskInDisplay).isTrue()
    }

    @Test
    fun onTransitionReady_removeDeskInDisplayWithOthersRemaining_invokesOnRemoveListener() {

        val transition = Binder()
        val removeListener = TestOnDeskRemovedListener()
        val deskId = 5
        val removeTransition =
            DeskTransition.RemoveDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = deskId,
                tasks = setOf(10, 11),
                exitReason = ExitReason.DISPLAY_DISCONNECTED,
                onDeskRemovedListener = removeListener,
            )
        // Add another desk first so the removed one isn't the last desk in this display.
        repository.addDesk(DEFAULT_DISPLAY, deskId = 4)
        repository.addDesk(DEFAULT_DISPLAY, deskId = deskId)

        observer.addPendingTransition(removeTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CLOSE, /* flags= */ 0),
        )

        assertThat(removeListener.lastDeskRemoved).isEqualTo(deskId)
        assertThat(removeListener.lastDeskRemovedWasOnlyDeskInDisplay).isFalse()
    }

    @Test
    fun onTransitionReady_removeInactiveDeskInDisplay_doesNotLogSessionExit() {
        val transition = Binder()
        val removeListener = TestOnDeskRemovedListener()
        val deskId = 5
        val removeTransition =
            DeskTransition.RemoveDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = deskId,
                tasks = setOf(10, 11),
                exitReason = ExitReason.DISPLAY_DISCONNECTED,
                onDeskRemovedListener = removeListener,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = deskId)
        repository.setDeskInactive(deskId)

        observer.addPendingTransition(removeTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CLOSE, /* flags= */ 0),
        )

        verify(mockDesktopModeEventLogger, never())
            .logPendingSessionExit(eq(deskId), eq(ExitReason.DISPLAY_DISCONNECTED))
    }

    @Test
    fun onTransitionReady_removeDesk_invokesRemovalCallback() {
        val transition = Binder()
        val callback: () -> Unit = mock()
        val removeTransition =
            DeskTransition.RemoveDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = 5,
                tasks = setOf(10, 11),
                onDeskRemovedListener = null,
                exitReason = ExitReason.UNKNOWN_EXIT,
                runOnTransitEnd = callback,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = 5)

        observer.addPendingTransition(removeTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CLOSE, /* flags= */ 0),
        )

        verify(callback).invoke()
    }

    @Test
    fun onTransitionReady_activateDesk_updatesRepository() {
        val transition = Binder()
        val change = Change(mock(), mock())
        val deskId = 5
        whenever(mockDesksOrganizer.isDeskActiveAtEnd(change, deskId = deskId)).thenReturn(true)
        val activateTransition =
            DeskTransition.ActivateDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = deskId,
                enterReason = EnterReason.APP_FREEFORM_INTENT,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = 5)

        observer.addPendingTransition(activateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_TO_FRONT, /* flags= */ 0).apply { addChange(change) },
        )

        assertThat(repository.getActiveDeskId(DEFAULT_DISPLAY)).isEqualTo(deskId)
        verify(mockDesktopModeEventLogger)
            .logSessionEnter(eq(deskId), eq(EnterReason.APP_FREEFORM_INTENT))
        verifyNoMoreInteractions(mockDesktopModeEventLogger)
    }

    @Test
    fun onTransitionReady_activateDesk_noDoubleActivation() {
        val transition = Binder()
        val change = Change(mock(), mock())
        val deskId = 5
        whenever(mockDesksOrganizer.isDeskActiveAtEnd(change, deskId = deskId)).thenReturn(true)
        val activateTransition =
            DeskTransition.ActivateDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = deskId,
                enterReason = EnterReason.APP_FREEFORM_INTENT,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = deskId)

        observer.addPendingTransition(activateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_TO_FRONT, /* flags= */ 0).apply { addChange(change) },
        )

        verify(mockDesksOrganizer, never())
            .activateDesk(any(), deskId = eq(deskId), skipReorder = any())
        verify(mockDesktopModeEventLogger)
            .logSessionEnter(eq(deskId), eq(EnterReason.APP_FREEFORM_INTENT))
    }

    @Test
    fun onTransitionReady_activateDesk_runsActivationCallback() {
        val transition = Binder()
        val change = Change(mock(), mock())
        val callback: () -> Unit = mock()
        whenever(mockDesksOrganizer.isDeskActiveAtEnd(change, deskId = 5)).thenReturn(true)
        val activateTransition =
            DeskTransition.ActivateDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = 5,
                enterReason = EnterReason.UNKNOWN_ENTER,
                runOnTransitEnd = callback,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = 5)

        observer.addPendingTransition(activateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_TO_FRONT, /* flags= */ 0).apply { addChange(change) },
        )

        verify(callback).invoke()
    }

    @Test
    fun onTransitionReady_activateDeskWithTask_updatesRepository() =
        testScope.runTest {
            val deskId = 5
            val task = createFreeformTask(DEFAULT_DISPLAY).apply { isVisibleRequested = true }
            val transition = Binder()
            val change = Change(mock(), mock()).apply { taskInfo = task }
            whenever(mockDesksOrganizer.isDeskChange(change, deskId = deskId)).thenReturn(true)
            whenever(mockDesksOrganizer.getDeskAtEnd(change)).thenReturn(deskId)
            val activateTransition =
                DeskTransition.ActivateDeskWithTask(
                    transition,
                    userId = USER_ID_1,
                    displayId = DEFAULT_DISPLAY,
                    deskId = deskId,
                    enterTaskId = task.taskId,
                    enterReason = EnterReason.APP_FREEFORM_INTENT,
                )
            repository.addDesk(DEFAULT_DISPLAY, deskId = deskId)

            observer.addPendingTransition(activateTransition)
            observer.onTransitionReady(
                transition = transition,
                info = TransitionInfo(TRANSIT_TO_FRONT, /* flags= */ 0).apply { addChange(change) },
            )

            assertThat(repository.getActiveDeskId(DEFAULT_DISPLAY)).isEqualTo(deskId)
            assertThat(repository.getActiveTaskIdsInDesk(deskId)).contains(task.taskId)
            verify(mockDesktopModeEventLogger)
                .logSessionEnter(eq(deskId), eq(EnterReason.APP_FREEFORM_INTENT))
            verifyNoMoreInteractions(mockDesktopModeEventLogger)
        }

    @Test
    fun onTransitionReady_activateDeskWithTask_trampolineTask_updatesRepositoryForDesk() =
        testScope.runTest {
            val deskId = 5
            val task = createFreeformTask(DEFAULT_DISPLAY).apply { isVisibleRequested = true }
            val task2 = createFreeformTask(DEFAULT_DISPLAY).apply { isVisibleRequested = true }
            val transition = Binder()
            val change = Change(mock(), mock()).apply { taskInfo = task2 }
            whenever(mockDesksOrganizer.isDeskChange(change, deskId = deskId)).thenReturn(true)
            whenever(mockDesksOrganizer.getDeskAtEnd(change)).thenReturn(deskId)
            val activateTransition =
                DeskTransition.ActivateDeskWithTask(
                    transition,
                    userId = USER_ID_1,
                    displayId = DEFAULT_DISPLAY,
                    deskId = deskId,
                    // Request was for |task|, but it will trampoline launch another task.
                    enterTaskId = task.taskId,
                    enterReason = EnterReason.APP_FREEFORM_INTENT,
                )
            repository.addDesk(DEFAULT_DISPLAY, deskId = deskId)

            observer.addPendingTransition(activateTransition)
            observer.onTransitionReady(
                transition = transition,
                info =
                    TransitionInfo(TRANSIT_TO_FRONT, /* flags= */ 0)
                        // Actual task in change is |task2|.
                        .apply { addChange(change) },
            )

            // Desk is activated regardless of |task| not appearing in the transition.
            assertThat(repository.getActiveDeskId(DEFAULT_DISPLAY)).isEqualTo(deskId)
            verify(mockDesktopModeEventLogger)
                .logSessionEnter(eq(deskId), eq(EnterReason.APP_FREEFORM_INTENT))
            verifyNoMoreInteractions(mockDesktopModeEventLogger)
        }

    @Test
    fun onTransitionReady_activateDeskWithTask_runsActivationCallback() =
        testScope.runTest {
            val deskId = 5
            val task = createFreeformTask(DEFAULT_DISPLAY).apply { isVisibleRequested = true }
            val transition = Binder()
            val callback: () -> Unit = mock()
            val change = Change(mock(), mock()).apply { taskInfo = task }
            whenever(mockDesksOrganizer.getDeskAtEnd(change)).thenReturn(deskId)
            val activateTransition =
                DeskTransition.ActivateDeskWithTask(
                    transition,
                    userId = USER_ID_1,
                    displayId = DEFAULT_DISPLAY,
                    deskId = deskId,
                    enterTaskId = task.taskId,
                    enterReason = EnterReason.UNKNOWN_ENTER,
                    runOnTransitEnd = callback,
                )
            repository.addDesk(DEFAULT_DISPLAY, deskId = deskId)

            observer.addPendingTransition(activateTransition)
            observer.onTransitionReady(
                transition = transition,
                info = TransitionInfo(TRANSIT_TO_FRONT, /* flags= */ 0).apply { addChange(change) },
            )

            verify(callback).invoke()
        }

    @Test
    fun onTransitionReady_activateDesk_noTransitChange_updatesRepository() {
        val transition = Binder()
        val deskId = 5
        val activateTransition =
            DeskTransition.ActivateDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = deskId,
                enterReason = EnterReason.APP_FREEFORM_INTENT,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = 5)

        observer.addPendingTransition(activateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_TO_FRONT, /* flags= */ 0), // no changes.
        )

        assertThat(repository.getActiveDeskId(DEFAULT_DISPLAY)).isEqualTo(deskId)
        verify(mockDesktopModeEventLogger)
            .logSessionEnter(eq(deskId), eq(EnterReason.APP_FREEFORM_INTENT))
        verifyNoMoreInteractions(mockDesktopModeEventLogger)
    }

    @Test
    fun onTransitionReady_deactivateDesk_updatesRepository() {
        val transition = Binder()
        val deskChange = Change(mock(), mock())
        val deskId = 5
        whenever(mockDesksOrganizer.isDeskChange(deskChange, deskId = deskId)).thenReturn(true)
        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = deskId,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.DRAG_TO_EXIT,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = deskId)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = deskId)

        observer.addPendingTransition(deactivateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0).apply { addChange(deskChange) },
        )

        assertThat(repository.getActiveDeskId(DEFAULT_DISPLAY)).isNull()
        verify(mockDesktopModeEventLogger)
            .logPendingSessionExit(eq(deskId), eq(ExitReason.DRAG_TO_EXIT))
        verifyNoMoreInteractions(mockDesktopModeEventLogger)
    }

    @Test
    fun onTransitionReady_deactivateDesk_userSwitch_keepsDeskActiveInRepo() {
        val transition = Binder()
        val deskChange = Change(mock(), mock())
        whenever(mockDesksOrganizer.isDeskChange(deskChange, deskId = 5)).thenReturn(true)
        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = 5,
                displayId = DEFAULT_DISPLAY,
                switchingUser = true,
                exitReason = ExitReason.UNKNOWN_EXIT,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = 5)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = 5)

        observer.addPendingTransition(deactivateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0).apply { addChange(deskChange) },
        )

        assertThat(repository.getActiveDeskId(DEFAULT_DISPLAY)).isEqualTo(5)
        verify(mockDesktopModeEventLogger, never()).logPendingSessionExit(any(), any())
    }

    @Test
    fun onTransitionReady_deactivateDesk_noDoubleDeactivation() {
        val transition = Binder()
        val deskChange = Change(mock(), mock())
        whenever(mockDesksOrganizer.isDeskChange(deskChange, deskId = 5)).thenReturn(true)
        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = 5,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.DRAG_TO_EXIT,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = 5)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = 5)

        observer.addPendingTransition(deactivateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0).apply { addChange(deskChange) },
        )

        verify(mockDesksOrganizer, never())
            .deactivateDesk(any(), deskId = eq(5), skipReorder = any())
        verify(mockDesktopModeEventLogger).logPendingSessionExit(eq(5), eq(ExitReason.DRAG_TO_EXIT))
    }

    @Test
    fun onTransitionReady_deactivateDesk_deactivationCallbackInvoked() {
        val transition = Binder()
        val deskChange = Change(mock(), mock())
        val callback: () -> Unit = mock()
        whenever(mockDesksOrganizer.isDeskChange(deskChange, deskId = 5)).thenReturn(true)
        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                    transition,
                    userId = USER_ID_1,
                    deskId = 5,
                    displayId = DEFAULT_DISPLAY,
                    switchingUser = false,
                    exitReason = ExitReason.UNKNOWN_EXIT,
                )
                .also { it.runOnTransitEnd = callback }
        repository.addDesk(DEFAULT_DISPLAY, deskId = 5)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = 5)

        observer.addPendingTransition(deactivateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0).apply { addChange(deskChange) },
        )

        verify(callback).invoke()
    }

    @Test
    fun onTransitionReady_deactivateDeskWithExitingTask_doesNotUpdateRepository() {
        val transition = Binder()
        val exitingTask = createFreeformTask(DEFAULT_DISPLAY)
        val exitingTaskChange = Change(mock(), mock()).apply { taskInfo = exitingTask }
        whenever(mockDesksOrganizer.getDeskAtEnd(exitingTaskChange)).thenReturn(null)
        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = 5,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.DRAG_TO_EXIT,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = 5)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = 5)
        repository.addTaskToDesk(
            displayId = DEFAULT_DISPLAY,
            deskId = 5,
            taskId = exitingTask.taskId,
            isVisible = true,
            taskBounds = exitingTask.configuration.windowConfiguration.bounds,
        )
        assertThat(repository.isActiveTaskInDesk(deskId = 5, taskId = exitingTask.taskId)).isTrue()

        observer.addPendingTransition(deactivateTransition)
        observer.onTransitionReady(
            transition = transition,
            info =
                TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0).apply {
                    addChange(exitingTaskChange)
                },
        )

        // Let the task remain in the desk, desktop task state updates are the responsibility of
        // [DesktopTaskChangeListener]
        assertThat(repository.isActiveTaskInDesk(deskId = 5, taskId = exitingTask.taskId)).isTrue()
        verify(mockDesktopModeEventLogger).logPendingSessionExit(eq(5), eq(ExitReason.DRAG_TO_EXIT))
    }

    @Test
    fun onTransitionReady_deactivateDeskWithoutVisibleChange_updatesRepository() {
        val transition = Binder()
        val deskId = 5
        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = deskId,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.DRAG_TO_EXIT,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = deskId)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = deskId)

        observer.addPendingTransition(deactivateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0),
        )

        assertThat(repository.getActiveDeskId(DEFAULT_DISPLAY)).isNull()
        verify(mockDesktopModeEventLogger)
            .logPendingSessionExit(eq(deskId), eq(ExitReason.DRAG_TO_EXIT))
        verifyNoMoreInteractions(mockDesktopModeEventLogger)
    }

    @Test
    fun onTransitionReady_deactivateDesk_isPeekingHomeScreen_keepsDeskActiveInRepo() {
        val transition = Binder()
        val deskChange =
            Change(mock(), mock()).apply { setDisplayId(DEFAULT_DISPLAY, DEFAULT_DISPLAY) }
        whenever(mockDesksOrganizer.isDeskChange(deskChange, deskId = 5)).thenReturn(true)
        whenever(mockDesktopHomeScreenPeekController.isPeeking(DEFAULT_DISPLAY)).thenReturn(true)
        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = 5,
                displayId = DEFAULT_DISPLAY,
                switchingUser = true,
                exitReason = ExitReason.UNKNOWN_EXIT,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = 5)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = 5)

        observer.addPendingTransition(deactivateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0).apply { addChange(deskChange) },
        )

        assertThat(repository.getActiveDeskId(DEFAULT_DISPLAY)).isEqualTo(5)
        verify(mockDesktopModeEventLogger, never()).logPendingSessionExit(any(), any())
    }

    @Test
    fun onTransitionReady_addTaskToDesk_restoresMinimizedTask() {
        val transition = Binder()
        repository.addDesk(SECOND_DISPLAY_ID, deskId = 5)
        val addTaskToDeskTransition =
            DeskTransition.AddTaskToDesk(
                transition,
                userId = repository.userId,
                displayId = SECOND_DISPLAY_ID,
                deskId = 5,
                taskId = 10,
                minimized = true,
                taskBounds = Rect(100, 100, 500, 500),
            )

        observer.addPendingTransition(addTaskToDeskTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0),
        )

        assertThat(repository.getMinimizedTaskIdsInDesk(5)).containsExactly(10)
        assertThat(repository.getActiveTaskIdsInDesk(5)).containsExactly(10)
    }

    @Test
    fun onTransitionReady_addTaskToDesk_restoresNonMinimizedTask() {
        val transition = Binder()
        repository.addDesk(SECOND_DISPLAY_ID, deskId = 5)
        val addTaskToDeskTransition =
            DeskTransition.AddTaskToDesk(
                transition,
                userId = repository.userId,
                displayId = SECOND_DISPLAY_ID,
                deskId = 5,
                taskId = 10,
                minimized = false,
                taskBounds = Rect(100, 100, 500, 500),
            )

        observer.addPendingTransition(addTaskToDeskTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0),
        )

        assertThat(repository.getMinimizedTaskIdsInDesk(5)).isEmpty()
        assertThat(repository.getActiveTaskIdsInDesk(5)).containsExactly(10)
    }

    @Test
    fun onTransitionFinish_deactivateDesk_updatesRepository() {
        val transition = Binder()
        val deskId = 5
        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = deskId,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.DRAG_TO_EXIT,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = deskId)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = deskId)

        observer.addPendingTransition(deactivateTransition)
        observer.onTransitionFinished(transition)

        assertThat(repository.getActiveDeskId(DEFAULT_DISPLAY)).isNull()
        verify(mockDesktopModeEventLogger)
            .logPendingSessionExit(eq(deskId), eq(ExitReason.DRAG_TO_EXIT))
        verifyNoMoreInteractions(mockDesktopModeEventLogger)
    }

    @Test
    fun onTransitionMergedAndFinished_deactivateDesk_updatesRepository() {
        val transition = Binder()
        val deskId = 5
        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = deskId,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.DRAG_TO_EXIT,
            )
        repository.addDesk(DEFAULT_DISPLAY, deskId = deskId)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = deskId)

        observer.addPendingTransition(deactivateTransition)
        val bookEndTransition = Binder()
        observer.onTransitionMerged(merged = transition, playing = bookEndTransition)
        observer.onTransitionFinished(bookEndTransition)

        assertThat(repository.getActiveDeskId(DEFAULT_DISPLAY)).isNull()
        verify(mockDesktopModeEventLogger)
            .logPendingSessionExit(eq(deskId), eq(ExitReason.DRAG_TO_EXIT))
        verifyNoMoreInteractions(mockDesktopModeEventLogger)
    }

    @Test
    fun onTransitionReady_twoPendingTransitions_handlesBoth() {
        val transition = Binder()
        // Active one desk and deactivate another in different displays, such as in some
        // move-to-next-display CUJs.
        repository.addDesk(displayId = 0, deskId = 1)
        repository.addDesk(displayId = 1, deskId = 2)
        repository.setActiveDesk(displayId = 0, deskId = 1)
        repository.setDeskInactive(2)
        val activateTransition =
            DeskTransition.ActivateDesk(
                transition,
                userId = USER_ID_1,
                displayId = 1,
                deskId = 2,
                enterReason = EnterReason.APP_FREEFORM_INTENT,
            )
        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = 1,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.DRAG_TO_EXIT,
            )

        observer.addPendingTransition(activateTransition)
        observer.addPendingTransition(deactivateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0),
        )

        assertThat(repository.getActiveDeskId(displayId = 0)).isNull()
        assertThat(repository.getActiveDeskId(displayId = 1)).isEqualTo(2)
        verify(mockDesktopModeEventLogger)
            .logSessionEnter(eq(2), eq(EnterReason.APP_FREEFORM_INTENT))
        verify(mockDesktopModeEventLogger).logPendingSessionExit(eq(1), eq(ExitReason.DRAG_TO_EXIT))
        verifyNoMoreInteractions(mockDesktopModeEventLogger)
    }

    @Test
    fun onTransitionReady_changeDeskDisplay_updatesRepository() {
        val transition = Binder()
        val deskChange = Change(mock(), mock())
        val changeDisplayTransition =
            DeskTransition.ChangeDeskDisplay(
                transition,
                userId = USER_ID_1,
                deskId = 5,
                displayId = DEFAULT_DISPLAY,
                uniqueDisplayId = DEFAULT_DISPLAY_UNIQUE_ID,
            )
        repository.addDesk(SECOND_DISPLAY_ID, deskId = 5)
        repository.setActiveDesk(SECOND_DISPLAY_ID, deskId = 5)
        whenever(mockDesksOrganizer.isDeskChange(deskChange, deskId = 5)).thenReturn(true)

        observer.addPendingTransition(changeDisplayTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0).apply { addChange(deskChange) },
        )

        assertThat(repository.getDeskIds(SECOND_DISPLAY_ID)).isEmpty()
        assertThat(repository.getDeskIds(DEFAULT_DISPLAY)).containsExactly(5)
    }

    @Test
    @DisableFlags(Flags.FLAG_UNIQUE_GLOBAL_DESK_IDS)
    fun onTransitionReady_changeDeskDisplay_updatesAllRepositories() {
        desktopUserRepositories.onUserChanged(USER_ID_1, mock())
        desktopUserRepositories.getProfile(USER_ID_1)
        repository.addDesk(SECOND_DISPLAY_ID, deskId = 5)
        desktopUserRepositories.onUserChanged(USER_ID_2, mock())
        desktopUserRepositories.getProfile(USER_ID_2)
        repository.addDesk(SECOND_DISPLAY_ID, deskId = 5)
        val transition = Binder()
        val deskChange = Change(mock(), mock())
        val firstRepository = desktopUserRepositories.getProfile(USER_ID_1)
        val secondRepository = desktopUserRepositories.getProfile(USER_ID_2)
        val changeDisplayTransition =
            DeskTransition.ChangeDeskDisplay(
                transition,
                userId = USER_ID_1,
                deskId = 5,
                displayId = DEFAULT_DISPLAY,
                uniqueDisplayId = DEFAULT_DISPLAY_UNIQUE_ID,
            )
        observer.addPendingTransition(changeDisplayTransition)
        whenever(mockDesksOrganizer.isDeskChange(deskChange, deskId = 5)).thenReturn(true)

        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0).apply { addChange(deskChange) },
        )

        assertThat(firstRepository.getDeskIds(SECOND_DISPLAY_ID)).isEmpty()
        assertThat(firstRepository.getDeskIds(DEFAULT_DISPLAY)).containsExactly(5)
        assertThat(secondRepository.getDeskIds(SECOND_DISPLAY_ID)).isEmpty()
        assertThat(secondRepository.getDeskIds(DEFAULT_DISPLAY)).containsExactly(5)
    }

    @Test
    fun onTransitionReady_removeDisplay_updatesRepository() {
        val transition = Binder()
        val changeDisplayTransition =
            DeskTransition.RemoveDisplay(
                transition,
                userId = USER_ID_1,
                displayId = SECOND_DISPLAY_ID,
            )
        repository.addDesk(SECOND_DISPLAY_ID, deskId = 5)
        repository.setActiveDesk(SECOND_DISPLAY_ID, deskId = 5)

        observer.addPendingTransition(changeDisplayTransition)
        observer.onTransitionReady(
            transition = transition,
            info = TransitionInfo(TRANSIT_CHANGE, /* flags= */ 0),
        )

        assertThat(repository.getDeskIds(SECOND_DISPLAY_ID)).isEmpty()
    }

    @Test
    fun independentDeskTransition_deskToFront_activatesSkippingReorder() =
        testScope.runTest {
            val deskId = 5
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, deskId)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addDeskChange(
                            deskId = deskId,
                            mode = TRANSIT_TO_FRONT,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
            )
            runCurrent()

            val wctCaptor = argumentCaptor<WindowContainerTransaction>()
            verify(mockDesksOrganizer)
                .activateDesk(wct = wctCaptor.capture(), deskId = eq(5), skipReorder = eq(true))
            assertThat(repository.getActiveDeskId(displayId)).isEqualTo(deskId)
            verify(mockTransitions)
                .startTransition(TRANSIT_CHANGE, wctCaptor.firstValue, /* handler= */ null)
            verify(mockDesktopModeEventLogger).logSessionEnter(eq(5), eq(EnterReason.UNKNOWN_ENTER))
        }

    @Test
    fun independentDeskTransition_deskToTop_modeIsChangeWithTopFlag_activatesSkippingReorder() =
        testScope.runTest {
            val deskId = 5
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, deskId)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addDeskChange(
                            deskId = deskId,
                            mode = TRANSIT_CHANGE,
                            flags = TransitionInfo.FLAG_MOVED_TO_TOP,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
            )
            runCurrent()

            val wctCaptor = argumentCaptor<WindowContainerTransaction>()
            verify(mockDesksOrganizer)
                .activateDesk(wct = wctCaptor.capture(), deskId = eq(5), skipReorder = eq(true))
            assertThat(repository.getActiveDeskId(displayId)).isEqualTo(deskId)
            verify(mockTransitions)
                .startTransition(TRANSIT_CHANGE, wctCaptor.firstValue, /* handler= */ null)
            verify(mockDesktopModeEventLogger).logSessionEnter(eq(5), eq(EnterReason.UNKNOWN_ENTER))
        }

    @Test
    fun independentDeskTransition_deskToBack_deactivatesSkippingReorder() =
        testScope.runTest {
            val deskId = 5
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, deskId)
            repository.setActiveDesk(displayId, deskId)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addHomeChange(
                            mode = TRANSIT_TO_FRONT,
                            userId = repository.userId,
                            displayId = displayId,
                        )
                        .addDeskChange(
                            deskId = deskId,
                            mode = TRANSIT_TO_BACK,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
            )
            runCurrent()

            val wctCaptor = argumentCaptor<WindowContainerTransaction>()
            verify(mockDesksOrganizer)
                .deactivateDesk(wctCaptor.capture(), deskId = eq(5), skipReorder = eq(true))
            assertThat(repository.getActiveDeskId(displayId)).isNull()
            verify(mockTransitions)
                .startTransition(TRANSIT_CHANGE, wctCaptor.firstValue, /* handler= */ null)
            verify(mockDesktopModeEventLogger)
                .logPendingSessionExit(eq(5), eq(ExitReason.UNKNOWN_EXIT))
        }

    @Test
    fun independentDeskTransition_deskToBack_deskWithNonCurrentUserId_deactivatesCurrentUserDesk() =
        testScope.runTest {
            val deskId = 5
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, deskId)
            repository.setActiveDesk(displayId, deskId)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addHomeChange(
                            mode = TRANSIT_TO_FRONT,
                            userId = repository.userId,
                            displayId = displayId,
                        )
                        .addDeskChange(
                            deskId = deskId,
                            mode = TRANSIT_TO_BACK,
                            // User another userId, which could happen if the desk was initially
                            // created by this other user.
                            userId = USER_ID_2,
                            displayId = displayId,
                        ),
            )
            runCurrent()

            // The desk is deactivated for the correct user repository (USER_ID_1).
            assertThat(repository.getActiveDeskId(displayId)).isNull()
        }

    @Test
    fun independentDeskTransition_wallpaperOverActiveDesk_reactivatesDeskWithOrder() =
        testScope.runTest {
            val deskId = 5
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, deskId)
            repository.setActiveDesk(displayId, deskId)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addDesktopWallpaperChange(
                            mode = TRANSIT_TO_FRONT,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
            )
            runCurrent()

            // The desk root must be reactivated (with order) to move it back in front of the
            // wallpaper.
            val wctCaptor = argumentCaptor<WindowContainerTransaction>()
            verify(mockDesksOrganizer)
                .activateDesk(wctCaptor.capture(), deskId = eq(5), skipReorder = eq(false))
            verify(mockTransitions)
                .startTransition(TRANSIT_CHANGE, wctCaptor.firstValue, /* handler= */ null)
            verify(mockDesktopModeEventLogger)
                .logSessionEnter(eq(deskId), eq(EnterReason.UNKNOWN_ENTER))
        }

    @Test
    fun independentDeskTransition_wallpaperOverInactiveDesk_dismissesDesktopWallpaper() =
        testScope.runTest {
            val deskId = 5
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, deskId)
            repository.setDeskInactive(deskId)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addDesktopWallpaperChange(
                            mode = TRANSIT_TO_FRONT,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
            )
            runCurrent()

            // Can't keep the wallpaper active if there is no active desk, moving it back.
            verify(mockTransitions)
                .startTransition(
                    eq(TRANSIT_CHANGE),
                    argThat { wct ->
                        wct.hierarchyOps.any { hop ->
                            hop.type == HIERARCHY_OP_TYPE_REORDER && !hop.toTop
                        }
                    },
                    /* handler= */ eq(null),
                )
        }

    @Test
    fun independentDeskTransition_wallpaperOverInactiveDesk_differentUser_dismissesDesktopWallpaper() =
        testScope.runTest {
            val deskId = 5
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, deskId)
            repository.setDeskInactive(deskId)

            // Also set that same desk as active for the non-current user to make sure we read from
            // user 1 even if the wallpaper activity was created for user 2, and don't mistakenly
            // interpret that as the desk having to become active.
            val repository2 = desktopUserRepositories.getProfile(USER_ID_2)
            repository2.addDesk(displayId, deskId)
            repository2.setActiveDesk(displayId, deskId)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        // Use a different user id than the current one.
                        .addDesktopWallpaperChange(
                            mode = TRANSIT_TO_FRONT,
                            userId = USER_ID_2,
                            displayId = displayId,
                        ),
            )
            runCurrent()

            // Can't keep the wallpaper active if there is no active desk, moving it back.
            verify(mockTransitions)
                .startTransition(
                    eq(TRANSIT_CHANGE),
                    argThat { wct ->
                        wct.hierarchyOps.any { hop ->
                            hop.type == HIERARCHY_OP_TYPE_REORDER && !hop.toTop
                        }
                    },
                    /* handler= */ eq(null),
                )
            verify(mockDesksOrganizer, never())
                .activateDesk(any(), deskId = eq(5), skipReorder = any())
        }

    @Test
    fun independentDeskTransition_wallpaperToBackWithoutDesk_deactivatesDeskWithoutOrder() =
        testScope.runTest {
            val deskId = 5
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, deskId)
            repository.setActiveDesk(displayId, deskId)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addDesktopWallpaperChange(
                            mode = TRANSIT_TO_BACK,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
                // No desk change, as seen when the desk is empty.
            )
            runCurrent()

            // The desk root must be deactivated (without order) to clear the launch root.
            assertDeskDeactivatedWithoutReorder(repository, deskId = 5, displayId = displayId)
        }

    @Test
    @EnableFlags(Flags.FLAG_DEACTIVATE_DESK_ON_HOME_TOBACK)
    fun independentDeskTransition_homeToBackWithoutDesk_deactivatesDeskWithoutOrder() =
        testScope.runTest {
            desktopState.shouldShowHomeBehindDesktop = true
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, DESK_ID_1)
            repository.setActiveDesk(displayId, DESK_ID_1)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addHomeChange(
                            mode = TRANSIT_TO_BACK,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
                // No desk change, as seen when the desk is empty.
            )
            runCurrent()

            // The desk root must be deactivated (without order) to clear the launch root.
            assertDeskDeactivatedWithoutReorder(
                repository,
                deskId = DESK_ID_1,
                displayId = displayId,
            )
        }

    @Test
    @DisableFlags(Flags.FLAG_DEACTIVATE_DESK_ON_HOME_TOBACK)
    fun independentDeskTransition_homeToBackWithoutDesk_flagDisabled_doesNotDeactivateDesk() =
        testScope.runTest {
            desktopState.shouldShowHomeBehindDesktop = true
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, DESK_ID_1)
            repository.setActiveDesk(displayId, DESK_ID_1)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addHomeChange(
                            mode = TRANSIT_TO_BACK,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
                // No desk change, as seen when the desk is empty.
            )
            runCurrent()

            // The desk root must be deactivated (without order) to clear the launch root.
            assertDeskNotDeactivated(repository, deskId = DESK_ID_1, displayId = displayId)
        }

    @Test
    @EnableFlags(Flags.FLAG_DEACTIVATE_DESK_ON_HOME_TOBACK)
    fun independentDeskTransition_homeToBackWithoutDesk_shouldShowHomeFalse_doesNotDeactivateDesk() =
        testScope.runTest {
            desktopState.shouldShowHomeBehindDesktop = false
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, DESK_ID_1)
            repository.setActiveDesk(displayId, DESK_ID_1)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addHomeChange(
                            mode = TRANSIT_TO_BACK,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
                // No desk change, as seen when the desk is empty.
            )
            runCurrent()

            assertDeskNotDeactivated(repository, deskId = DESK_ID_1, displayId = displayId)
        }

    @Test
    @EnableFlags(Flags.FLAG_DEACTIVATE_DESK_ON_HOME_TOBACK)
    fun independentDeskTransition_homeAndWallpaperToBackWithoutDesk_deactivatesDeskWithoutOrder() =
        testScope.runTest {
            desktopState.shouldShowHomeBehindDesktop = true
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, DESK_ID_1)
            repository.setActiveDesk(displayId, DESK_ID_1)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addDesktopWallpaperChange(
                            mode = TRANSIT_TO_BACK,
                            userId = repository.userId,
                            displayId = displayId,
                        )
                        .addHomeChange(
                            mode = TRANSIT_TO_BACK,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
                // No desk change, as seen when the desk is empty.
            )
            runCurrent()

            // The desk root must be deactivated (without order) to clear the launch root.
            assertDeskDeactivatedWithoutReorder(
                repository,
                deskId = DESK_ID_1,
                displayId = displayId,
            )
        }

    @Test
    @EnableFlags(Flags.FLAG_DEACTIVATE_DESK_ON_HOME_TOBACK)
    fun independentDeskTransition_homeToFront_shouldShowHomeTrueAndDesktopFirst_reactivatesDesk() =
        testScope.runTest {
            desktopState.shouldShowHomeBehindDesktop = true
            val displayId = DEFAULT_DISPLAY
            val tda = mockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(displayId)
                ?: error("expected to find DisplayAreaInfo")
            tda.configuration.windowConfiguration.windowingMode =
                DESKTOP_FIRST_DISPLAY_WINDOWING_MODE
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, DESK_ID_1)
            repository.setActiveDesk(displayId, DESK_ID_1)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addHomeChange(
                            mode = TRANSIT_TO_FRONT,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
            )
            runCurrent()

            // The desk root must be activated (without order) to clear the launch root.
            verify(mockDesksOrganizer, never())
                .deactivateDesk(any(), deskId = eq(5), skipReorder = any())
            assertThat(repository.getActiveDeskId(displayId)).isEqualTo(DESK_ID_1)
        }

    @Test
    fun independentDeskTransition_wallpaperToBackWithoutDeskWhileKeyguardAppears_keepsDeskActive() =
        testScope.runTest {
            val deskId = 5
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, deskId)
            repository.setActiveDesk(displayId, deskId)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo(
                            TRANSIT_FLAG_KEYGUARD_APPEARING or TRANSIT_FLAG_AOD_APPEARING
                        )
                        .addDesktopWallpaperChange(
                            mode = TRANSIT_TO_BACK,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
                // No desk change, as seen when the desk is empty.
            )
            runCurrent()

            // The desk root must be deactivated (without order) to clear the launch root.
            val wctCaptor = argumentCaptor<WindowContainerTransaction>()
            verify(mockDesksOrganizer)
                .deactivateDesk(wctCaptor.capture(), deskId = eq(5), skipReorder = eq(true))
            verify(mockTransitions)
                .startTransition(TRANSIT_CHANGE, wctCaptor.firstValue, /* handler= */ null)
            // But never mark it inactive in the repository or log an exit.
            assertThat(repository.getActiveDeskId(displayId)).isEqualTo(5)
            verify(mockDesktopModeEventLogger, never()).logPendingSessionExit(eq(5), any())
        }

    @Test
    fun independentDeskTransition_desktopWallpaperMovingToBackWithoutDesk_differentUser_deactivates() =
        testScope.runTest {
            val deskId = 5
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, deskId)
            repository.setActiveDesk(displayId, deskId)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo().apply {
                        // Use a different user id than the current one.
                        addDesktopWallpaperChange(TRANSIT_TO_BACK, USER_ID_2, displayId)
                    },
            )
            runCurrent()

            // Desk of the current user is deactivated.
            val wctCaptor = argumentCaptor<WindowContainerTransaction>()
            verify(mockDesksOrganizer)
                .deactivateDesk(wctCaptor.capture(), deskId = eq(5), skipReorder = eq(true))
            verify(mockTransitions)
                .startTransition(TRANSIT_CHANGE, wctCaptor.firstValue, /* handler= */ null)
            assertThat(repository.isDeskActive(deskId)).isFalse()
        }

    @Test
    fun independentDeskTransition_wallpaperToBackWithoutDeskAndEnteringFullImmersive_keepsDeskAsLaunchRootAndActive() =
        testScope.runTest {
            val deskId = 5
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, deskId)
            repository.setActiveDesk(displayId, deskId)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        .addFullImmersiveTaskChange(
                            deskId = deskId,
                            userId = repository.userId,
                            displayId = displayId,
                        )
                        .addDesktopWallpaperChange(
                            mode = TRANSIT_TO_BACK,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
                // No desk change, as seen when the desk is empty.
            )
            runCurrent()

            // The desk root must stay activated and the repository activation doesn't change.
            verify(mockDesksOrganizer, never())
                .deactivateDesk(any(), deskId = eq(5), skipReorder = any())
            assertThat(repository.getActiveDeskId(displayId)).isEqualTo(deskId)
            verify(mockDesktopModeEventLogger, never()).logPendingSessionExit(eq(5), any())
        }

    @Test
    fun independentDeskTransition_closingLastDeskTask_deactivatesDeskWithoutOrderAndKeepsRepoActive() =
        testScope.runTest {
            val deskId = 5
            val displayId = DEFAULT_DISPLAY
            val repository = desktopUserRepositories.getProfile(USER_ID_1)
            repository.addDesk(displayId, deskId)
            repository.setActiveDesk(displayId, deskId)

            observer.onTransitionReady(
                transition = Binder(),
                info =
                    buildTransitionInfo()
                        // Closing last desk task moves the next focusable task to front, the
                        // desktop wallpaper.
                        .addDesktopWallpaperChange(
                            mode = TRANSIT_TO_FRONT,
                            userId = repository.userId,
                            displayId = displayId,
                        )
                        // And the desk is moved to back.
                        .addDeskChange(
                            deskId = deskId,
                            mode = TRANSIT_TO_BACK,
                            userId = repository.userId,
                            displayId = displayId,
                        ),
            )
            runCurrent()

            // The desk root must be activated (with order) to be in front of the wallpaper.
            val wctCaptor = argumentCaptor<WindowContainerTransaction>()
            verify(mockDesksOrganizer)
                .activateDesk(wctCaptor.capture(), deskId = eq(5), skipReorder = eq(false))
            // To-back of desk should not be interpreted as wanting to deactivate the desk.
            verify(mockDesksOrganizer, never())
                .deactivateDesk(wctCaptor.capture(), deskId = eq(5), skipReorder = any())
            verify(mockTransitions)
                .startTransition(TRANSIT_CHANGE, wctCaptor.firstValue, /* handler= */ null)
            // Desk remains active (now empty).
            assertThat(repository.getActiveDeskId(displayId)).isEqualTo(deskId)
            verify(mockDesktopModeEventLogger, never()).logPendingSessionExit(any(), any())
        }

    @Test
    fun independentDeskTransition_nullContainerChange_notTreatedAsWallpaperChange() =
        testScope.runTest {
            val displayId = DEFAULT_DISPLAY
            // Set up a change with a null container
            val nullContainerChange =
                Change(null /* container */, mock()).apply {
                    this.mode = TRANSIT_TO_FRONT
                    this.taskInfo =
                        createFullscreenTask(displayId).apply { this.userId = USER_ID_1 }
                    setDisplayId(displayId, displayId)
                }
            // Ensure the wallpaper token provider returns null for this display
            whenever(mockDesktopWallpaperActivityTokenProvider.getToken(displayId)).thenReturn(null)

            observer.onTransitionReady(
                transition = Binder(),
                info = buildTransitionInfo().apply { addChange(nullContainerChange) },
            )
            runCurrent()

            // Verify that no transition is started, because the change should not be identified
            // as a desktop wallpaper change, and thus no action should be taken.
            verify(mockTransitions, never()).startTransition(any(), any(), any())
        }

    @Test
    fun findDeskToDeskTransition_noRunningTransition_returnsNull() {
        val transition = Binder()
        val result = observer.findDeskToDeskTransition(transition)
        assertThat(result).isNull()
    }

    @Test
    fun findDeskToDeskTransition_multipleUsers_returnsNull() {
        val transition = Binder()
        val repo1 = desktopUserRepositories.getProfile(USER_ID_1)
        repo1.addDesk(DEFAULT_DISPLAY, deskId = 1)
        repo1.setActiveDesk(DEFAULT_DISPLAY, deskId = 1)

        val repo2 = desktopUserRepositories.getProfile(USER_ID_2)
        repo2.addDesk(DEFAULT_DISPLAY, deskId = 2)

        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = 1,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.UNKNOWN_EXIT,
            )
        val activateTransition =
            DeskTransition.ActivateDesk(
                transition,
                userId = USER_ID_2,
                displayId = DEFAULT_DISPLAY,
                deskId = 2,
                enterReason = EnterReason.UNKNOWN_ENTER,
            )
        observer.addPendingTransition(deactivateTransition)
        observer.addPendingTransition(activateTransition)
        observer.onTransitionReady(
            transition = transition,
            info =
                buildTransitionInfo()
                    .addDeskChange(deskId = 1, mode = TRANSIT_TO_BACK, userId = USER_ID_1)
                    .addDeskChange(deskId = 2, mode = TRANSIT_TO_FRONT, userId = USER_ID_2),
        )

        val result = observer.findDeskToDeskTransition(transition)

        assertThat(result).isNull()
    }

    @Test
    fun findDeskToDeskTransition_noFromDesk_returnsNull() {
        val transition = Binder()
        val repository = desktopUserRepositories.getProfile(USER_ID_1)
        repository.addDesk(DEFAULT_DISPLAY, deskId = 2)

        val activateTransition =
            DeskTransition.ActivateDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = 2,
                enterReason = EnterReason.UNKNOWN_ENTER,
            )
        observer.addPendingTransition(activateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = buildTransitionInfo().addDeskChange(deskId = 2, mode = TRANSIT_TO_FRONT),
        )

        val result = observer.findDeskToDeskTransition(transition)

        assertThat(result).isNull()
    }

    @Test
    fun findDeskToDeskTransition_noToDesk_returnsNull() {
        val transition = Binder()
        val repository = desktopUserRepositories.getProfile(USER_ID_1)
        repository.addDesk(DEFAULT_DISPLAY, deskId = 1)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = 1)

        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = 1,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.UNKNOWN_EXIT,
            )
        observer.addPendingTransition(deactivateTransition)
        observer.onTransitionReady(
            transition = transition,
            info = buildTransitionInfo().addDeskChange(deskId = 1, mode = TRANSIT_TO_BACK),
        )

        val result = observer.findDeskToDeskTransition(transition)

        assertThat(result).isNull()
    }

    @Test
    fun findDeskToDeskTransition_sameFromAndToDesk_returnsNull() {
        val transition = Binder()
        repository.addDesk(DEFAULT_DISPLAY, deskId = 1)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = 1)

        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = 1,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.UNKNOWN_EXIT,
            )
        val activateTransition =
            DeskTransition.ActivateDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = 1,
                enterReason = EnterReason.UNKNOWN_ENTER,
            )
        observer.addPendingTransition(deactivateTransition)
        observer.addPendingTransition(activateTransition)
        observer.onTransitionReady(
            transition = transition,
            info =
                buildTransitionInfo()
                    .addDeskChange(deskId = 1, mode = TRANSIT_TO_BACK)
                    .addDeskChange(deskId = 1, mode = TRANSIT_TO_FRONT),
        )

        val result = observer.findDeskToDeskTransition(transition)

        assertThat(result).isNull()
    }

    @Test
    fun findDeskToDeskTransition_validTransition_returnsDeskToDeskTransition() {
        val transition = Binder()
        val repository = desktopUserRepositories.getProfile(USER_ID_1)
        repository.addDesk(DEFAULT_DISPLAY, deskId = 1)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = 1)
        repository.addDesk(DEFAULT_DISPLAY, deskId = 2)

        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = 1,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.UNKNOWN_EXIT,
            )
        val activateTransition =
            DeskTransition.ActivateDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = 2,
                enterReason = EnterReason.UNKNOWN_ENTER,
            )
        observer.addPendingTransition(deactivateTransition)
        observer.addPendingTransition(activateTransition)
        observer.onTransitionReady(
            transition = transition,
            info =
                buildTransitionInfo()
                    .addDeskChange(deskId = 1, mode = TRANSIT_TO_BACK)
                    .addDeskChange(deskId = 2, mode = TRANSIT_TO_FRONT),
        )

        val result = observer.findDeskToDeskTransition(transition)

        assertThat(result).isNotNull()
        assertThat(result?.displayId).isEqualTo(DEFAULT_DISPLAY)
        assertThat(result?.userId).isEqualTo(USER_ID_1)
        assertThat(result?.fromDeskId).isEqualTo(1)
        assertThat(result?.toDeskId).isEqualTo(2)
    }

    @Test
    fun findDeskToDeskTransition_validTransitionWithActivateTask_returnsDeskToDeskTransition() {
        val transition = Binder()
        val repository = desktopUserRepositories.getProfile(USER_ID_1)
        repository.addDesk(DEFAULT_DISPLAY, deskId = 1)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = 1)
        repository.addDesk(DEFAULT_DISPLAY, deskId = 2)

        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = 1,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.UNKNOWN_EXIT,
            )
        val activateTransition =
            DeskTransition.ActivateDeskWithTask(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = 2,
                enterTaskId = 123,
                enterReason = EnterReason.UNKNOWN_ENTER,
            )
        observer.addPendingTransition(deactivateTransition)
        observer.addPendingTransition(activateTransition)
        observer.onTransitionReady(
            transition = transition,
            info =
                buildTransitionInfo()
                    .addDeskChange(deskId = 1, mode = TRANSIT_TO_BACK)
                    .addDeskChange(deskId = 2, mode = TRANSIT_TO_FRONT),
        )

        val result = observer.findDeskToDeskTransition(transition)

        assertThat(result).isNotNull()
        assertThat(result?.displayId).isEqualTo(DEFAULT_DISPLAY)
        assertThat(result?.userId).isEqualTo(USER_ID_1)
        assertThat(result?.fromDeskId).isEqualTo(1)
        assertThat(result?.toDeskId).isEqualTo(2)
    }

    @Test
    fun onTransitionFinished_mergedToken_doesNotClearPlayingTransitionState() {
        val mergedTransition = Binder()
        val playingTransition = Binder()
        val repository = desktopUserRepositories.getProfile(USER_ID_1)
        repository.addDesk(DEFAULT_DISPLAY, deskId = 1)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = 1)
        repository.addDesk(DEFAULT_DISPLAY, deskId = 2)

        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                playingTransition,
                userId = USER_ID_1,
                deskId = 1,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.UNKNOWN_EXIT,
            )
        val activateTransition =
            DeskTransition.ActivateDesk(
                mergedTransition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = 2,
                enterReason = EnterReason.UNKNOWN_ENTER,
            )
        observer.addPendingTransition(deactivateTransition)
        observer.addPendingTransition(activateTransition)
        observer.onTransitionReady(
            transition = playingTransition,
            info = buildTransitionInfo().addDeskChange(deskId = 1, mode = TRANSIT_TO_BACK),
        )
        observer.onTransitionReady(
            transition = mergedTransition,
            info = buildTransitionInfo().addDeskChange(deskId = 2, mode = TRANSIT_TO_FRONT),
        )

        // Merge the transition
        observer.onTransitionMerged(merged = mergedTransition, playing = playingTransition)

        // Verify the state for the playing transition is still present
        val result = observer.findDeskToDeskTransition(playingTransition)
        assertThat(result).isNotNull()
        assertThat(result?.fromDeskId).isEqualTo(1)
        assertThat(result?.toDeskId).isEqualTo(2)
    }

    @Test
    fun findDeskToDeskTransition_multiDisplay_returnsCorrectTransition() {
        val transition = Binder()
        val repository = desktopUserRepositories.getProfile(USER_ID_1)
        // Setup display 1
        repository.addDesk(DEFAULT_DISPLAY, deskId = 1)
        repository.setActiveDesk(DEFAULT_DISPLAY, deskId = 1)
        repository.addDesk(DEFAULT_DISPLAY, deskId = 2)
        // Setup display 2
        repository.addDesk(SECOND_DISPLAY_ID, deskId = 3)

        val deactivateTransition =
            DeskTransition.DeactivateDesk(
                transition,
                userId = USER_ID_1,
                deskId = 1,
                displayId = DEFAULT_DISPLAY,
                switchingUser = false,
                exitReason = ExitReason.UNKNOWN_EXIT,
            )
        val activateTransition =
            DeskTransition.ActivateDesk(
                transition,
                userId = USER_ID_1,
                displayId = DEFAULT_DISPLAY,
                deskId = 2,
                enterReason = EnterReason.UNKNOWN_ENTER,
            )
        val activateOnOtherDisplayTransition =
            DeskTransition.ActivateDesk(
                transition,
                userId = USER_ID_1,
                displayId = SECOND_DISPLAY_ID,
                deskId = 3,
                enterReason = EnterReason.UNKNOWN_ENTER,
            )
        observer.addPendingTransition(deactivateTransition)
        observer.addPendingTransition(activateTransition)
        observer.addPendingTransition(activateOnOtherDisplayTransition)
        observer.onTransitionReady(
            transition = transition,
            info =
                buildTransitionInfo()
                    .addDeskChange(deskId = 1, mode = TRANSIT_TO_BACK, displayId = DEFAULT_DISPLAY)
                    .addDeskChange(deskId = 2, mode = TRANSIT_TO_FRONT, displayId = DEFAULT_DISPLAY)
                    .addDeskChange(
                        deskId = 3,
                        mode = TRANSIT_TO_FRONT,
                        displayId = SECOND_DISPLAY_ID,
                    ),
        )

        val result = observer.findDeskToDeskTransition(transition)

        assertThat(result).isNotNull()
        assertThat(result?.displayId).isEqualTo(DEFAULT_DISPLAY)
        assertThat(result?.userId).isEqualTo(USER_ID_1)
        assertThat(result?.fromDeskId).isEqualTo(1)
        assertThat(result?.toDeskId).isEqualTo(2)
    }

    private fun assertDeskNotDeactivated(repo: DesktopRepository, deskId: Int, displayId: Int) {
        verify(mockDesksOrganizer, never())
            .deactivateDesk(any(), deskId = eq(deskId), skipReorder = any())
        verify(mockTransitions, never())
            .startTransition(eq(TRANSIT_CHANGE), /* wct= */ any(), /* handler= */ anyOrNull())
        assertThat(repo.getActiveDeskId(displayId)).isNotNull()
        verify(mockDesktopModeEventLogger, never())
            .logPendingSessionExit(eq(deskId), eq(ExitReason.UNKNOWN_EXIT))
    }

    private fun assertDeskDeactivatedWithoutReorder(
        repo: DesktopRepository,
        deskId: Int,
        displayId: Int,
    ) {
        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(mockDesksOrganizer)
            .deactivateDesk(wctCaptor.capture(), deskId = eq(deskId), skipReorder = eq(true))
        verify(mockTransitions)
            .startTransition(TRANSIT_CHANGE, wctCaptor.firstValue, /* handler= */ null)
        // Also mark it inactive in the repository
        assertThat(repo.getActiveDeskId(displayId)).isNull()
        verify(mockDesktopModeEventLogger)
            .logPendingSessionExit(eq(deskId), eq(ExitReason.UNKNOWN_EXIT))
    }

    private fun buildTransitionInfo(flags: Int = 0) = TransitionInfo(TRANSIT_CHANGE, flags)

    private fun TransitionInfo.addDeskChange(
        deskId: Int,
        @TransitionInfo.TransitionMode mode: Int,
        @TransitionInfo.ChangeFlags flags: Int = TransitionInfo.FLAG_NONE,
        userId: Int = USER_ID_1,
        displayId: Int = DEFAULT_DISPLAY,
    ): TransitionInfo {
        addChange(
            Change(mock(), mock())
                .apply {
                    this.mode = mode
                    this.flags = flags
                    this.taskInfo = createFreeformTask(displayId).apply { this.userId = userId }
                    setDisplayId(displayId, displayId)
                }
                .also {
                    whenever(mockDesksOrganizer.isDeskChange(it)).thenReturn(true)
                    whenever(mockDesksOrganizer.getDeskIdFromChange(it)).thenReturn(deskId)
                }
        )
        return this
    }

    private fun TransitionInfo.addHomeChange(
        @TransitionInfo.TransitionMode mode: Int,
        userId: Int = USER_ID_1,
        displayId: Int = DEFAULT_DISPLAY,
    ): TransitionInfo {
        addChange(
            Change(mock(), mock()).apply {
                this.mode = mode
                this.taskInfo = createHomeTask(displayId, userId)
                setDisplayId(displayId, displayId)
            }
        )
        return this
    }

    private fun TransitionInfo.addDesktopWallpaperChange(
        @TransitionInfo.TransitionMode mode: Int,
        userId: Int = USER_ID_1,
        displayId: Int = DEFAULT_DISPLAY,
    ): TransitionInfo {
        addChange(
            Change(mock(), mock())
                .apply {
                    this.mode = mode
                    this.taskInfo =
                        createDesktopWallpaperActivityTask(displayId).apply { this.userId = userId }
                    setDisplayId(displayId, displayId)
                }
                .also { c ->
                    whenever(mockDesktopWallpaperActivityTokenProvider.getToken(displayId))
                        .thenReturn(c.container)
                }
        )
        return this
    }

    private fun TransitionInfo.addFullImmersiveTaskChange(
        deskId: Int,
        userId: Int = USER_ID_1,
        displayId: Int = DEFAULT_DISPLAY,
    ): TransitionInfo {
        addChange(
            Change(mock(), mock())
                .apply {
                    this.mode = TRANSIT_CHANGE
                    this.taskInfo =
                        createFreeformTask(displayId, bounds = DISPLAY_BOUNDS).apply {
                            this.userId = userId
                        }
                    setDisplayId(displayId, displayId)
                    setEndAbsBounds(DISPLAY_BOUNDS)
                }
                .also { c -> whenever(mockDesksOrganizer.getDeskAtEnd(c)).thenReturn(deskId) }
        )
        return this
    }

    private class TestOnDeskRemovedListener : OnDeskRemovedListener {
        var lastDeskRemoved: Int? = null
            private set

        var lastDeskRemovedWasOnlyDeskInDisplay: Boolean = false
            private set

        override fun onDeskRemoved(
            lastDisplayId: Int,
            deskId: Int,
            userId: Int,
            onlyDeskInDisplay: Boolean,
        ) {
            lastDeskRemoved = deskId
            lastDeskRemovedWasOnlyDeskInDisplay = onlyDeskInDisplay
        }
    }

    companion object {
        private const val SECOND_DISPLAY_ID = 1
        private const val DEFAULT_DISPLAY_UNIQUE_ID = "unique_id"
        private const val USER_ID_1 = 6
        private const val USER_ID_2 = 7
        private const val DESK_ID_1 = 101
        private val DISPLAY_BOUNDS = Rect(0, 0, 1200, 1800)
    }
}

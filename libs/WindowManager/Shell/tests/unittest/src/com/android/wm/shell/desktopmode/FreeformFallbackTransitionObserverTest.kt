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

import android.app.ActivityManager
import android.app.TaskInfo
import android.graphics.Rect
import android.os.Binder
import android.os.IBinder
import android.testing.AndroidTestingRunner
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_CLOSE
import android.view.WindowManager.TRANSIT_OPEN
import android.view.WindowManager.TRANSIT_TO_BACK
import android.window.TransitionInfo
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFreeformTask
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFullscreenTask
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.multidesks.DesksController
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.transition.Transitions
import java.util.Optional
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for {@link FreeformFallbackTransitionObserver}
 *
 * Build/Install/Run: atest WMShellUnitTests:FreeformFallbackTransitionObserverTest
 */
@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidTestingRunner::class)
class FreeformFallbackTransitionObserverTest : ShellTestCase() {

    private val transitions = mock<Transitions>()
    private val testScope = TestScope()
    private val pinnedLayerController: PinnedLayerController = mock()
    private val desktopTasksController: DesktopTasksController = mock()
    private val desktopTasksControllerLazy: () -> Optional<DesktopTasksController> = {
        Optional.of(desktopTasksController)
    }
    private val desktopUserRepositories = mock<DesktopUserRepositories>()
    private val desktopRepository = mock<DesktopRepository>()
    private val desksOrganizer = mock<DesksOrganizer>()
    private val desksController = mock<DesksController>()
    private val desktopConfig = mock<DesktopConfig>()
    private val freeformFallbackTransitionHandler = mock<FreeformFallbackTransitionHandler>()
    private val displayController = mock<DisplayController>()
    private val desktopMixedTransitionHandler = mock<DesktopMixedTransitionHandler>()
    private val shellTaskOrganizer = mock<ShellTaskOrganizer>()

    private lateinit var transitionObserver: FreeformFallbackTransitionObserver

    private lateinit var displayLayout: DisplayLayout

    @Before
    fun setup() {
        displayLayout = DisplayLayout(mContext, mContext.display)
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(desktopUserRepositories.getProfile(any())).thenReturn(desktopRepository)
        whenever(desktopRepository.getDefaultDeskId(any())).thenReturn(MOCK_DESK_ID)
        whenever(desktopRepository.isDeskActive(any())).thenReturn(true)
        doAnswer { invocation ->
                val runnable = invocation.getArgument<Runnable>(0)
                runnable.run()
                testScope.advanceUntilIdle()
            }
            .whenever(transitions)
            .runOnIdle(any())
        whenever(transitions.startTransition(any(), any(), anyOrNull())).thenAnswer {
            mock<IBinder>()
        }
        // TODO(b/541285094): To avoid workaround like this test-only hierarchy op to avoid the
        //  [wct.isEmpty] early return that prevents verification, consider improving this class
        //  by not relying so much on mocks.
        whenever(desksOrganizer.moveTaskToDesk(any(), any(), any(), any(), any())).thenAnswer {
            invocation ->
            val wct = invocation.arguments[0] as WindowContainerTransaction
            val task = invocation.arguments[2] as TaskInfo
            wct.reorder(task.token, true)
        }

        transitionObserver =
            FreeformFallbackTransitionObserver(
                transitions,
                testScope,
                Optional.of(pinnedLayerController),
                desktopTasksControllerLazy,
                desktopUserRepositories,
                desksOrganizer,
                desksController,
                desktopConfig,
                Optional.of(freeformFallbackTransitionHandler),
                displayController,
                Optional.of(desktopMixedTransitionHandler),
                shellTaskOrganizer,
            )
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun onTransitionReady_validOrphanFreeformTasks_movedToDesk() {
        testScope.runTest {
            // Setup transition info changes with freeform task.
            val info = mock<TransitionInfo>()
            val mockChange = mock<TransitionInfo.Change>()
            val mockTaskInfo = createFreeformTask()
            whenever(mockChange.taskInfo).thenReturn(mockTaskInfo)
            whenever(mockChange.mode).thenReturn(TRANSIT_OPEN)
            whenever(info.changes).thenReturn(listOf(mockChange))

            // Set task as not pinned.
            whenever(pinnedLayerController.isPinned(any())).thenReturn(false)

            transitionObserver.onTransitionReady(mock(), info)

            verify(desksOrganizer)
                .moveTaskToDesk(any(), eq(MOCK_DESK_ID), eq(mockTaskInfo), any(), any())
            verify(transitions).startTransition(any(), any(), any())
        }
    }

    @Test
    fun onTransitionReady_validOrphanFreeformTasks_FullscreenTaskBounds_initialBoundsCalculated() {
        testScope.runTest {
            // Setup transition info changes with freeform task.
            val info = mock<TransitionInfo>()
            val mockChange = mock<TransitionInfo.Change>()
            val mockTaskInfo = createFreeformTask()
            // Set task bounds to be larger than stable bounds.
            val fullscreenBounds = Rect(0, 0, displayLayout.width(), displayLayout.height())
            mockTaskInfo.configuration.windowConfiguration.setBounds(fullscreenBounds)
            whenever(mockChange.taskInfo).thenReturn(mockTaskInfo)
            whenever(mockChange.mode).thenReturn(TRANSIT_OPEN)
            whenever(info.changes).thenReturn(listOf(mockChange))

            // Set task as not pinned.
            whenever(pinnedLayerController.isPinned(any())).thenReturn(false)

            transitionObserver.onTransitionReady(mock(), info)

            verify(desktopTasksController).getInitialBounds(any(), eq(mockTaskInfo), any())
            verify(transitions).startTransition(any(), any(), any())
        }
    }

    @Test
    fun onTransitionReady_pinnedOrphanFreeformTasks_notMovedToDesk() {
        testScope.runTest {
            // Setup transition info changes with freeform task.
            val info = mock<TransitionInfo>()
            val mockChange = mock<TransitionInfo.Change>()
            val mockTaskInfo = createFreeformTask()
            whenever(mockChange.taskInfo).thenReturn(mockTaskInfo)
            whenever(mockChange.mode).thenReturn(TRANSIT_OPEN)
            whenever(info.changes).thenReturn(listOf(mockChange))

            // Set task as pinned.
            whenever(pinnedLayerController.isPinned(any())).thenReturn(true)

            transitionObserver.onTransitionReady(mock(), info)

            verify(desksOrganizer, never())
                .moveTaskToDesk(any(), eq(MOCK_DESK_ID), eq(mockTaskInfo), any(), any())
            verify(transitions, never()).startTransition(any(), any(), any())
        }
    }

    @Test
    fun onTransitionReady_noOrphanFreeformTasks_doesNothing() {
        testScope.runTest {
            // Setup transition info changes with freeform task.
            val info = mock<TransitionInfo>()
            val mockChange = mock<TransitionInfo.Change>()
            val mockTaskInfo = createFreeformTask()
            whenever(mockChange.taskInfo).thenReturn(mockTaskInfo)
            whenever(mockChange.mode).thenReturn(TRANSIT_OPEN)
            whenever(info.changes).thenReturn(listOf(mockChange))

            // Mark task as active so it is not an orphan
            whenever(desktopRepository.isActiveTask(any())).thenReturn(true)

            transitionObserver.onTransitionReady(mock(), info)

            verify(desksOrganizer, never())
                .moveTaskToDesk(any(), eq(MOCK_DESK_ID), eq(mockTaskInfo), any(), any())
            verify(transitions, never()).startTransition(any(), any(), any())
        }
    }

    @Test
    fun onTransitionReady_noFreeformTasks_doesNothing() {
        testScope.runTest {
            // Setup transition info changes with fullscreen task.
            val info = mock<TransitionInfo>()
            val mockChange = mock<TransitionInfo.Change>()
            val mockTaskInfo = createFullscreenTask()
            whenever(mockChange.taskInfo).thenReturn(mockTaskInfo)
            whenever(mockChange.mode).thenReturn(TRANSIT_OPEN)
            whenever(info.changes).thenReturn(listOf(mockChange))

            transitionObserver.onTransitionReady(mock(), info)

            verify(desksOrganizer, never())
                .moveTaskToDesk(any(), eq(MOCK_DESK_ID), eq(mockTaskInfo), any(), any())
            verify(transitions, never()).startTransition(any(), any(), any())
        }
    }

    @Test
    fun onTransitionReady_closingOrphanFreeformTasks_doesNothing() {
        testScope.runTest {
            // Setup transition info changes with freeform task.
            val info = mock<TransitionInfo>()
            val mockChange = mock<TransitionInfo.Change>()
            val mockTaskInfo = createFreeformTask()
            whenever(mockChange.taskInfo).thenReturn(mockTaskInfo)
            whenever(mockChange.mode).thenReturn(TRANSIT_CLOSE)
            whenever(info.changes).thenReturn(listOf(mockChange))

            transitionObserver.onTransitionReady(mock(), info)

            verify(desksOrganizer, never())
                .moveTaskToDesk(any(), eq(MOCK_DESK_ID), eq(mockTaskInfo), any(), any())
            verify(transitions, never()).startTransition(any(), any(), any())
        }
    }

    @Test
    fun onTransitionReady_hideAndRemoveTransition_doesNothingToToBack() {
        testScope.runTest {
            val transition = mock<IBinder>()
            whenever(desktopMixedTransitionHandler.hasHideAndRemoveTransition(transition))
                .thenReturn(true)
            val info = mock<TransitionInfo>()
            val mockChange = mock<TransitionInfo.Change>()
            val mockTaskInfo = createFreeformTask()
            whenever(mockChange.taskInfo).thenReturn(mockTaskInfo)
            whenever(mockChange.mode).thenReturn(TRANSIT_TO_BACK)
            whenever(info.changes).thenReturn(listOf(mockChange))

            transitionObserver.onTransitionReady(transition, info)

            verify(desktopMixedTransitionHandler).hasHideAndRemoveTransition(transition)
            verify(desksOrganizer, never())
                .moveTaskToDesk(any(), eq(MOCK_DESK_ID), eq(mockTaskInfo), any(), any())
            verify(transitions, never()).startTransition(any(), any(), any())
        }
    }

    @Test
    fun onTransitionReady_multipleOrphanFreeformTasks_maintainZOrder() {
        testScope.runTest {
            // Setup transition info changes with two freeform tasks.
            val info = mock<TransitionInfo>()
            val mockChange1 = mock<TransitionInfo.Change>()
            val mockTaskInfo1 = createFreeformTask(displayId = 0)
            whenever(mockChange1.taskInfo).thenReturn(mockTaskInfo1)
            whenever(mockChange1.mode).thenReturn(TRANSIT_OPEN)

            val mockChange2 = mock<TransitionInfo.Change>()
            val mockTaskInfo2 = createFreeformTask(displayId = 0)
            whenever(mockChange2.taskInfo).thenReturn(mockTaskInfo2)
            whenever(mockChange2.mode).thenReturn(TRANSIT_OPEN)

            // Info changes are ordered top-to-bottom: [Task1 (Top), Task2 (Bottom)]
            whenever(info.changes).thenReturn(listOf(mockChange1, mockChange2))

            transitionObserver.onTransitionReady(mock(), info)

            // Verify they are processed in reverse order (bottom-to-top) to maintain Z-order.
            // Move Task2 to front first, then Task1 to front.
            val inOrder = org.mockito.kotlin.inOrder(desksOrganizer)
            inOrder
                .verify(desksOrganizer)
                .moveTaskToDesk(any(), eq(MOCK_DESK_ID), eq(mockTaskInfo2), any(), any())
            inOrder
                .verify(desksOrganizer)
                .moveTaskToDesk(any(), eq(MOCK_DESK_ID), eq(mockTaskInfo1), any(), any())
        }
    }

    @Test
    fun onTransitionReady_toBackOrphanFreeformTasks_movedToDeskMinimizedAndDeskNotActivated() {
        testScope.runTest {
            val info = mock<TransitionInfo>()
            val mockChange = mock<TransitionInfo.Change>()
            val mockTaskInfo = createFreeformTask()
            whenever(mockChange.taskInfo).thenReturn(mockTaskInfo)
            whenever(mockChange.mode).thenReturn(TRANSIT_TO_BACK)
            whenever(info.changes).thenReturn(listOf(mockChange))
            whenever(transitions.startTransition(eq(TRANSIT_CHANGE), any(), any()))
                .thenReturn(Binder())

            whenever(pinnedLayerController.isPinned(any())).thenReturn(false)
            whenever(desktopRepository.isDeskActive(MOCK_DESK_ID)).thenReturn(false)

            transitionObserver.onTransitionReady(mock(), info)

            verify(desksOrganizer)
                .moveTaskToDesk(
                    any(),
                    eq(MOCK_DESK_ID),
                    eq(mockTaskInfo),
                    /* minimized= */ eq(true),
                    any(),
                )
            verify(desktopTasksController, never())
                .addDeskActivationChanges(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            verify(transitions).startTransition(any(), any(), any())
        }
    }

    @Test
    fun onTransitionReady_changingOrphanFreeformTasks_movedToDeskExpandedAndDeskActivated() {
        testScope.runTest {
            val info = mock<TransitionInfo>()
            val mockChange = mock<TransitionInfo.Change>()
            val mockTaskInfo = createFreeformTask()
            whenever(mockChange.taskInfo).thenReturn(mockTaskInfo)
            whenever(mockChange.mode).thenReturn(TRANSIT_CHANGE)
            whenever(info.changes).thenReturn(listOf(mockChange))
            whenever(
                    desktopTasksController.addDeskActivationChanges(
                        eq(MOCK_DESK_ID),
                        any(),
                        eq(mockTaskInfo),
                        anyOrNull(),
                        any(),
                        any(),
                        any(),
                        any(),
                        any(),
                        any(),
                        any(),
                    )
                )
                .thenReturn {}
            whenever(transitions.startTransition(eq(TRANSIT_CHANGE), any(), any()))
                .thenReturn(Binder())

            whenever(pinnedLayerController.isPinned(any())).thenReturn(false)
            whenever(desktopRepository.isDeskActive(MOCK_DESK_ID)).thenReturn(false)

            transitionObserver.onTransitionReady(mock(), info)

            verify(desksOrganizer)
                .moveTaskToDesk(
                    any(),
                    eq(MOCK_DESK_ID),
                    eq(mockTaskInfo),
                    /* minimized= */ eq(false),
                    any(),
                )
            verify(desktopTasksController)
                .addDeskActivationChanges(
                    eq(MOCK_DESK_ID),
                    any(),
                    eq(mockTaskInfo),
                    anyOrNull(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            verify(transitions).startTransition(any(), any(), any())
        }
    }

    @Test
    fun onTransitionFinished_abortedEmptyTransition_taskRescued_callsListener() =
        testScope.runTest {
            val transition = Binder()
            whenever(transitions.startTransition(any(), any(), anyOrNull())).thenReturn(transition)

            val mockTaskInfo = createFreeformTask(displayId = 0)
            val info =
                TransitionInfo(TRANSIT_TO_BACK, 0).apply {
                    addChange(
                        TransitionInfo.Change(mockTaskInfo.token, mock()).apply {
                            taskInfo = mockTaskInfo
                            mode = TRANSIT_TO_BACK
                        }
                    )
                }

            whenever(pinnedLayerController.isPinned(any())).thenReturn(false)
            whenever(desktopRepository.isDeskActive(MOCK_DESK_ID)).thenReturn(false)
            whenever(desktopTasksController.getInitialBounds(any(), any(), any()))
                .thenReturn(Rect())

            val listener = mock<(ActivityManager.RunningTaskInfo) -> Unit>()
            transitionObserver.addOnNonTransitionInvisibleTaskRescuedListener(listener)

            // This sets up pendingRescueTransitions with the rescued task (simulating our WCT
            // observer start)
            transitionObserver.onTransitionReady(mock(), info)
            verify(desksOrganizer)
                .moveTaskToDesk(any(), eq(MOCK_DESK_ID), eq(mockTaskInfo), any(), any())
            verify(transitions).startTransition(eq(TRANSIT_CHANGE), any(), anyOrNull())

            whenever(shellTaskOrganizer.getRunningTaskInfo(mockTaskInfo.taskId))
                .thenReturn(mockTaskInfo)
            whenever(desksOrganizer.getDeskIdFromTaskInfo(mockTaskInfo)).thenReturn(MOCK_DESK_ID)

            // Finish transition that actually fired (aborted = true) simulating the empty WCT abort
            transitionObserver.onTransitionFinished(transition, aborted = true)

            verify(listener).invoke(mockTaskInfo)
        }

    @Test
    fun onTransitionFinished_mixedTransition_taskRescued_callsListenerForInvisibleTaskOnly() =
        testScope.runTest {
            val transition = Binder()
            whenever(transitions.startTransition(any(), any(), anyOrNull())).thenReturn(transition)

            // The invisible task that we are trying to rescue
            val hideTaskInfo = createFreeformTask(displayId = 0, taskId = 1)

            // The visible task that is bundled in the same transition
            val openTaskInfo = createFreeformTask(displayId = 0, taskId = 2)

            // Setup initial observer tracking
            val initialInfo =
                TransitionInfo(TRANSIT_TO_BACK, 0).apply {
                    addChange(
                        TransitionInfo.Change(hideTaskInfo.token, mock()).apply {
                            taskInfo = hideTaskInfo
                            mode = TRANSIT_TO_BACK
                        }
                    )
                    addChange(
                        TransitionInfo.Change(openTaskInfo.token, mock()).apply {
                            taskInfo = openTaskInfo
                            mode = TRANSIT_OPEN
                        }
                    )
                }

            whenever(pinnedLayerController.isPinned(any())).thenReturn(false)
            val listener = mock<(ActivityManager.RunningTaskInfo) -> Unit>()
            transitionObserver.addOnNonTransitionInvisibleTaskRescuedListener(listener)

            // Trigger initial observer tracking for both tasks
            transitionObserver.onTransitionReady(mock(), initialInfo)
            verify(desksOrganizer)
                .moveTaskToDesk(any(), eq(MOCK_DESK_ID), eq(hideTaskInfo), any(), any())
            verify(desksOrganizer)
                .moveTaskToDesk(any(), eq(MOCK_DESK_ID), eq(openTaskInfo), any(), any())
            verify(transitions).startTransition(eq(TRANSIT_CHANGE), any(), anyOrNull())

            // Simulate repository updates following a successful rescue
            whenever(desktopRepository.isActiveTask(openTaskInfo.taskId)).thenReturn(true)

            // Mixed TransitionInfo presented to onTransitionReady
            // Notice it ONLY contains the openTaskInfo (visible), mimicking Core WM omitting the
            // invisible changes
            val mixedInfo =
                TransitionInfo(TRANSIT_CHANGE, 0).apply {
                    addChange(
                        TransitionInfo.Change(openTaskInfo.token, mock()).apply {
                            taskInfo = openTaskInfo
                            mode = TRANSIT_CHANGE
                        }
                    )
                }

            // We call onTransitionReady on this mixed rescue transition
            // This will filter our pendingRescueTransitions and leave hideTaskInfo since it is NOT
            // in mixedInfo
            transitionObserver.onTransitionReady(transition, mixedInfo)

            whenever(shellTaskOrganizer.getRunningTaskInfo(hideTaskInfo.taskId))
                .thenReturn(hideTaskInfo)
            whenever(desksOrganizer.getDeskIdFromTaskInfo(hideTaskInfo)).thenReturn(MOCK_DESK_ID)

            whenever(shellTaskOrganizer.getRunningTaskInfo(openTaskInfo.taskId))
                .thenReturn(openTaskInfo)
            whenever(desksOrganizer.getDeskIdFromTaskInfo(openTaskInfo)).thenReturn(MOCK_DESK_ID)

            // Finish transition that actually fired (aborted = false) since the mixed transition
            // had visual changes
            transitionObserver.onTransitionFinished(transition, aborted = false)

            verify(listener).invoke(hideTaskInfo)
            verify(listener, never()).invoke(openTaskInfo)
        }

    @Test
    fun onTransitionFinished_realAbortedTransition_taskNotRescued_doesNotCallListener() =
        testScope.runTest {
            val transition = Binder()
            whenever(transitions.startTransition(any(), any(), anyOrNull())).thenReturn(transition)

            val mockTaskInfo = createFreeformTask(displayId = 0)
            val info =
                TransitionInfo(TRANSIT_TO_BACK, 0).apply {
                    addChange(
                        TransitionInfo.Change(mockTaskInfo.token, mock()).apply {
                            taskInfo = mockTaskInfo
                            mode = TRANSIT_TO_BACK
                        }
                    )
                }

            whenever(pinnedLayerController.isPinned(any())).thenReturn(false)
            whenever(desktopRepository.isDeskActive(MOCK_DESK_ID)).thenReturn(false)
            whenever(desktopTasksController.getInitialBounds(any(), any(), any()))
                .thenReturn(Rect())

            val listener = mock<(ActivityManager.RunningTaskInfo) -> Unit>()
            transitionObserver.addOnNonTransitionInvisibleTaskRescuedListener(listener)

            // This sets up pendingRescueTransitions with the rescued task
            transitionObserver.onTransitionReady(mock(), info)
            verify(desksOrganizer)
                .moveTaskToDesk(any(), eq(MOCK_DESK_ID), eq(mockTaskInfo), any(), any())
            verify(transitions).startTransition(eq(TRANSIT_CHANGE), any(), anyOrNull())

            whenever(shellTaskOrganizer.getRunningTaskInfo(mockTaskInfo.taskId))
                .thenReturn(mockTaskInfo)
            // Simulate real abort by NOT assigning a desk ID to the task
            whenever(desksOrganizer.getDeskIdFromTaskInfo(mockTaskInfo)).thenReturn(null)

            // Finish transition (aborted = true)
            transitionObserver.onTransitionFinished(transition, aborted = true)

            verify(listener, never()).invoke(any())
        }

    companion object {
        private const val MOCK_DESK_ID = 0
    }
}

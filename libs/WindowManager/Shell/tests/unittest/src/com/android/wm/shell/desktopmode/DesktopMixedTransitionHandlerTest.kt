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

package com.android.wm.shell.desktopmode

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW
import android.app.WindowConfiguration.WindowingMode
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_NONE
import android.view.WindowManager.TRANSIT_OPEN
import android.view.WindowManager.TRANSIT_TO_BACK
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.view.WindowManager.TransitionType
import android.window.IWindowContainerToken
import android.window.TransitionInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_REMOVE_TASK
import androidx.test.filters.SmallTest
import com.android.internal.jank.InteractionJankMonitor
import com.android.testing.wm.util.StubTransaction
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.common.ClientFullscreenRequestController
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.desktopmode.DesktopMixedTransitionHandler.PendingMixedTransition
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.TRANSIT_DESKTOP_MODE_TASK_LIMIT_MINIMIZE
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFreeformTask
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFullscreenTask
import com.android.wm.shell.desktopmode.animation.DesktopModeAnimationConfig
import com.android.wm.shell.desktopmode.api.ITaskbarIconPositionLocator
import com.android.wm.shell.desktopmode.clientfullscreenrequest.DesktopFullscreenRequestHandler
import com.android.wm.shell.desktopmode.compatui.SystemModalsTransitionHandler
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.desktopwallpaperactivity.DesktopWallpaperActivityTokenProvider
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekTransitionHandler
import com.android.wm.shell.desktopmode.multidesks.DeskExitPolicy
import com.android.wm.shell.desktopmode.multidesks.DeskSwitchTransitionHandler
import com.android.wm.shell.desktopmode.multidesks.DesksController
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.desktopmode.multidesks.DesksTransitionObserver
import com.android.wm.shell.freeform.FreeformTaskTransitionHandler
import com.android.wm.shell.recents.RecentTasksController
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.OneShotRemoteHandler
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.transition.Transitions.TRANSIT_MINIMIZE
import com.android.wm.shell.transition.Transitions.TransitionFinishCallback
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Answers
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.Mockito.verify
import org.mockito.kotlin.KArgumentCaptor
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argThat
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.whenever

/**
 * Test class for [DesktopMixedTransitionHandler]
 *
 * Usage: atest WMShellUnitTests:DesktopMixedTransitionHandlerTest
 */
@SmallTest
@RunWithLooper
@RunWith(AndroidTestingRunner::class)
class DesktopMixedTransitionHandlerTest : ShellTestCase() {

    @Mock lateinit var transitions: Transitions
    @Mock lateinit var userRepositories: DesktopUserRepositories
    @Mock lateinit var freeformTaskTransitionHandler: FreeformTaskTransitionHandler
    @Mock lateinit var closeDesktopTaskTransitionHandler: CloseDesktopTaskTransitionHandler
    @Mock lateinit var desktopMinimizationTransitionHandler: DesktopMinimizationTransitionHandler
    @Mock
    lateinit var desktopModeDragAndDropTransitionHandler: DesktopModeDragAndDropTransitionHandler
    @Mock lateinit var systemModalsTransitionHandler: SystemModalsTransitionHandler
    @Mock
    lateinit var desktopHomeScreenPeekTransitionHandler: DesktopHomeScreenPeekTransitionHandler
    @Mock
    lateinit var slideToDeskFromFullscreenTransitionHandler:
        SlideToDeskFromFullscreenTransitionHandler
    @Mock lateinit var desktopImmersiveController: DesktopImmersiveController
    @Mock lateinit var interactionJankMonitor: InteractionJankMonitor
    @Mock lateinit var mockHandler: Handler
    @Mock lateinit var closingTaskLeash: SurfaceControl
    @Mock lateinit var shellInit: ShellInit
    @Mock lateinit var rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer
    @Mock lateinit var deskSwitchTransitionHandler: DeskSwitchTransitionHandler
    @Mock lateinit var desksTransitionObserver: DesksTransitionObserver
    @Mock private lateinit var desktopRepository: DesktopRepository
    @Mock lateinit var desksOrganizer: DesksOrganizer
    @Mock lateinit var recentTasksController: RecentTasksController

    private val startTx = mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val finishTx = mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val slideInFromDeskToFullscreenHandler = mock<SlideInFromDeskToFullscreenHandler>()
    private val desktopToHomeAnimation = mock<DesktopToHomeAnimation>()
    @Mock lateinit var transactionSupplier: TransactionSupplier

    private lateinit var desktopFullscreenRequestHandler: TestDesktopFullscreenRequestHandler
    private lateinit var mixedHandler: DesktopMixedTransitionHandler

    @Before
    fun setUp() {
        whenever(userRepositories.current).thenReturn(desktopRepository)
        whenever(userRepositories.getProfile(Mockito.anyInt())).thenReturn(desktopRepository)
        whenever(
                desktopMinimizationTransitionHandler.startAnimation(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            )
            .thenReturn(true)
        whenever(
                slideToDeskFromFullscreenTransitionHandler.startAnimation(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            )
            .thenReturn(true)
        desktopFullscreenRequestHandler =
            TestDesktopFullscreenRequestHandler(
                shellInit = shellInit,
                context = context,
                desktopUserRepositories = userRepositories,
                desksOrganizer = mock(),
                desksController = mock(),
                deskExitPolicy = mock(),
                desktopWallpaperActivityTokenProvider = mock(),
                displayController = mock(),
                clientFullscreenRequestController = Optional.empty(),
                desktopConfig = mock(),
            )
        mixedHandler =
            DesktopMixedTransitionHandler(
                context,
                transitions,
                userRepositories,
                freeformTaskTransitionHandler,
                closeDesktopTaskTransitionHandler,
                Optional.of(desktopImmersiveController),
                desktopFullscreenRequestHandler,
                desktopMinimizationTransitionHandler,
                desktopModeDragAndDropTransitionHandler,
                Optional.of(systemModalsTransitionHandler),
                desktopHomeScreenPeekTransitionHandler,
                interactionJankMonitor,
                mockHandler,
                shellInit,
                rootTaskDisplayAreaOrganizer,
                desksTransitionObserver,
                deskSwitchTransitionHandler,
                slideToDeskFromFullscreenTransitionHandler,
                slideInFromDeskToFullscreenHandler,
                desksOrganizer,
                desktopToHomeAnimation,
                recentTasksController,
                transactionSupplier,
            )
        whenever(desktopToHomeAnimation.handleTransition(any(), any(), any(), any(), any(), any()))
            .thenReturn(false)
        whenever(transactionSupplier.get()).thenReturn(StubTransaction())
    }

    @Test
    fun startWindowingModeTransition_callsFreeformTaskTransitionHandler() {
        val windowingMode = WINDOWING_MODE_FULLSCREEN
        val wct = WindowContainerTransaction()

        mixedHandler.startWindowingModeTransition(windowingMode, wct)

        verify(freeformTaskTransitionHandler).startWindowingModeTransition(windowingMode, wct)
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun startRemoveTransition_startsHideAndRemoveTransition() {
        val wct = WindowContainerTransaction()
        val transition = Binder()
        whenever(transitions.startTransition(WindowManager.TRANSIT_CLOSE, wct, mixedHandler))
            .thenReturn(transition)

        mixedHandler.startRemoveTransition(wct, 1, mock(), useHideAndRemove = true)

        verify(transitions).startTransition(WindowManager.TRANSIT_CLOSE, wct, mixedHandler)
        assertThat(mixedHandler.hasHideAndRemoveTransition(transition)).isTrue()
    }

    @Test
    @DisableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun startRemoveTransition_desktopHideAndRemoveDisabled_startsCloseTransition() {
        val wct = WindowContainerTransaction()
        val transition = Binder()
        whenever(transitions.startTransition(WindowManager.TRANSIT_CLOSE, wct, mixedHandler))
            .thenReturn(transition)

        mixedHandler.startRemoveTransition(wct, 1, mock(), useHideAndRemove = true)

        verify(transitions).startTransition(WindowManager.TRANSIT_CLOSE, wct, mixedHandler)
        assertThat(mixedHandler.hasHideAndRemoveTransition(transition)).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun startRemoveTransition_useHideAndRemoveFalse_startsCloseTransition() {
        val wct = WindowContainerTransaction()
        val transition = Binder()
        whenever(transitions.startTransition(WindowManager.TRANSIT_CLOSE, wct, mixedHandler))
            .thenReturn(transition)

        mixedHandler.startRemoveTransition(wct, 1, mock(), useHideAndRemove = false)

        verify(transitions).startTransition(WindowManager.TRANSIT_CLOSE, wct, mixedHandler)
        assertThat(mixedHandler.hasHideAndRemoveTransition(transition)).isFalse()
    }

    @Test
    fun handleRequest_returnsNull() {
        assertNull(mixedHandler.handleRequest(mock(), mock()))
    }

    @Test
    fun startAnimation_withoutClosingDesktopTask_returnsFalse() {
        val transition = mock<IBinder>()
        val transitionInfo =
            createCloseTransitionInfo(
                changeMode = TRANSIT_OPEN,
                task = createTask(WINDOWING_MODE_FREEFORM),
            )
        whenever(freeformTaskTransitionHandler.startAnimation(any(), any(), any(), any(), any()))
            .thenReturn(true)

        val started =
            mixedHandler.startAnimation(
                transition = transition,
                info = transitionInfo,
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertFalse("Should not start animation without closing desktop task", started)
    }

    @Test
    fun startAnimation_withClosingDesktopTask_callsCloseTaskHandler() {
        val wct = WindowContainerTransaction()
        val transition = mock<IBinder>()
        val transitionInfo = createCloseTransitionInfo(task = createTask(WINDOWING_MODE_FREEFORM))
        whenever(
                closeDesktopTaskTransitionHandler.startAnimation(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any<Boolean>(),
                )
            )
            .thenReturn(true)
        whenever(closeDesktopTaskTransitionHandler.getCloseChanges(any(), any()))
            .thenReturn(transitionInfo.changes)
        whenever(transitions.startTransition(anyInt(), eq(wct), eq(mixedHandler)))
            .thenReturn(transition)
        mixedHandler.startRemoveTransition(wct, 1, mock(), useHideAndRemove = false)

        val started =
            mixedHandler.startAnimation(
                transition = transition,
                info = transitionInfo,
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertTrue("Should delegate animation to close transition handler", started)
        verify(closeDesktopTaskTransitionHandler)
            .startAnimation(eq(transition), eq(transitionInfo), any(), any(), any(), eq(false))
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun animateCloseDesktopTaskTransition_hideAndRemove_requestsTaskRemovalOnFinish() {
        val wct = WindowContainerTransaction()
        val transition = mock<IBinder>()
        val task = createTask(WINDOWING_MODE_FREEFORM)
        val transitionInfo =
            createCloseTransitionInfo(
                transitType = WindowManager.TRANSIT_CLOSE,
                changeMode = WindowManager.TRANSIT_TO_BACK,
                task = task,
            )

        whenever(
                closeDesktopTaskTransitionHandler.startAnimation(
                    eq(transition),
                    eq(transitionInfo),
                    any(),
                    any(),
                    any(),
                    eq(true),
                )
            )
            .thenReturn(true)
        whenever(closeDesktopTaskTransitionHandler.getCloseChanges(any(), any()))
            .thenReturn(transitionInfo.changes)
        whenever(
                transitions.startTransition(
                    eq(WindowManager.TRANSIT_CLOSE),
                    eq(wct),
                    eq(mixedHandler),
                )
            )
            .thenReturn(transition)

        mixedHandler.startRemoveTransition(wct, task.taskId, task.token, useHideAndRemove = true)
        val finishCallback = mock<TransitionFinishCallback>()

        mixedHandler.startAnimation(
            transition = transition,
            info = transitionInfo,
            startTransaction = mock(),
            finishTransaction = mock(),
            finishCallback = finishCallback,
        )

        // Verify task removal transition is started via runOnIdle
        val runnableCaptor = argumentCaptor<Runnable>()
        verify(transitions).runOnIdle(runnableCaptor.capture())
        runnableCaptor.firstValue.run()

        val removalWctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(transitions)
            .startTransition(eq(WindowManager.TRANSIT_CLOSE), removalWctCaptor.capture(), eq(null))
        assertThat(
                removalWctCaptor.firstValue.hierarchyOps.any {
                    it.container == task.token.asBinder() &&
                        it.type == HIERARCHY_OP_TYPE_REMOVE_TASK
                }
            )
            .isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun animateCloseDesktopTaskTransition_hideAndRemove_tokenMismatch_throwsException() {
        val wct = WindowContainerTransaction()
        val transition = mock<IBinder>()
        val task = createTask(WINDOWING_MODE_FREEFORM)
        val registeredToken = mock<WindowContainerToken>()
        val transitionInfo =
            createCloseTransitionInfo(
                transitType = WindowManager.TRANSIT_CLOSE,
                changeMode = WindowManager.TRANSIT_TO_BACK,
                task = task,
            )

        whenever(
                transitions.startTransition(
                    eq(WindowManager.TRANSIT_CLOSE),
                    eq(wct),
                    eq(mixedHandler),
                )
            )
            .thenReturn(transition)

        mixedHandler.startRemoveTransition(
            wct,
            task.taskId,
            registeredToken,
            useHideAndRemove = true,
        )

        assertThrows(IllegalStateException::class.java) {
            mixedHandler.startAnimation(
                transition = transition,
                info = transitionInfo,
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = mock(),
            )
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun onTransitionConsumed_hideAndRemove_requestsTaskRemovalOnFinish() {
        val wct = WindowContainerTransaction()
        val transition = mock<IBinder>()
        val task = createTask(WINDOWING_MODE_FREEFORM)

        whenever(
                transitions.startTransition(
                    eq(WindowManager.TRANSIT_CLOSE),
                    eq(wct),
                    eq(mixedHandler),
                )
            )
            .thenReturn(transition)

        mixedHandler.startRemoveTransition(wct, task.taskId, task.token, useHideAndRemove = true)

        mixedHandler.onTransitionConsumed(transition, aborted = false, finishTransaction = null)

        val runnableCaptor = argumentCaptor<Runnable>()
        verify(transitions).runOnIdle(runnableCaptor.capture())
        runnableCaptor.firstValue.run()

        val removalWctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(transitions)
            .startTransition(eq(WindowManager.TRANSIT_CLOSE), removalWctCaptor.capture(), eq(null))
        assertThat(
                removalWctCaptor.firstValue.hierarchyOps.any {
                    it.container == task.token.asBinder() &&
                        it.type == HIERARCHY_OP_TYPE_REMOVE_TASK
                }
            )
            .isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun onTransitionConsumed_notHideAndRemove_doesNotRemoveTask() {
        val wct = WindowContainerTransaction()
        val transition = mock<IBinder>()
        val task = createTask(WINDOWING_MODE_FREEFORM)

        whenever(
                transitions.startTransition(
                    eq(WindowManager.TRANSIT_CLOSE),
                    eq(wct),
                    eq(mixedHandler),
                )
            )
            .thenReturn(transition)

        mixedHandler.startRemoveTransition(wct, task.taskId, task.token, useHideAndRemove = false)

        mixedHandler.onTransitionConsumed(transition, aborted = false, finishTransaction = null)

        verify(transitions, never()).runOnIdle(any())
    }

    @Test
    fun startAnimation_withClosingLastDesktopTask_dispatchesTransition() {
        val wct = WindowContainerTransaction()
        val transition = mock<IBinder>()
        val transitionInfo =
            createCloseTransitionInfo(
                task = createTask(WINDOWING_MODE_FREEFORM),
                withWallpaper = true,
            )
        whenever(transitions.dispatchTransition(any(), any(), any(), any(), any(), any()))
            .thenReturn(mock())
        whenever(transitions.startTransition(anyInt(), eq(wct), eq(mixedHandler)))
            .thenReturn(transition)
        mixedHandler.startRemoveTransition(wct, 1, mock(), useHideAndRemove = false)

        mixedHandler.startAnimation(
            transition = transition,
            info = transitionInfo,
            startTransaction = mock(),
            finishTransaction = mock(),
            finishCallback = {},
        )

        verify(transitions)
            .dispatchTransition(
                eq(transition),
                eq(transitionInfo),
                any(),
                any(),
                any(),
                eq(mixedHandler),
            )
    }

    @Test
    @EnableFlags(com.android.wm.shell.Flags.FLAG_ENABLE_BUBBLE_PINNING)
    fun startAnimation_withClosingDesktopTask_dispatchesLeftoverTransitions() {
        val wct = WindowContainerTransaction()
        val transition = mock<IBinder>()
        // Create mixed transition with two changes.
        val closingChange =
            createClosingChange(WindowManager.TRANSIT_CLOSE, createTask(WINDOWING_MODE_FREEFORM))
        val otherChange = createChange(createTask(WINDOWING_MODE_MULTI_WINDOW), TRANSIT_CHANGE)
        val info =
            TransitionInfo(WindowManager.TRANSIT_CLOSE, /* flags= */ 0).apply {
                addChange(closingChange)
                addChange(otherChange)
            }

        whenever(
                closeDesktopTaskTransitionHandler.startAnimation(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any<Boolean>(),
                )
            )
            .thenReturn(true)
        whenever(closeDesktopTaskTransitionHandler.getCloseChanges(any(), any()))
            .thenReturn(listOf(closingChange))
        whenever(transitions.startTransition(anyInt(), eq(wct), eq(mixedHandler)))
            .thenReturn(transition)

        mixedHandler.startRemoveTransition(wct, 1, mock(), useHideAndRemove = false)

        mixedHandler.startAnimation(
            transition,
            info,
            SurfaceControl.Transaction(),
            SurfaceControl.Transaction(),
        ) {}

        // Leftover transition is dispatched, with the processed close change removed.
        verify(transitions)
            .dispatchTransition(
                eq(transition),
                argThat { info ->
                    info.changes.contains(otherChange) && !info.changes.contains(closingChange)
                },
                any(),
                any(),
                any(),
                eq(mixedHandler),
            )
    }

    @Test
    @DisableFlags(Flags.FLAG_DISABLE_DESKTOP_WINDOWING_FULL_IMMERSIVE)
    fun startLaunchTransition_immersiveMixEnabled_usesMixedHandler() {
        val wct = WindowContainerTransaction()
        val task = createTask(WINDOWING_MODE_FREEFORM)
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()))
            .thenReturn(Binder())

        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_OPEN,
            wct = wct,
            taskId = task.taskId,
            exitingImmersiveTask = null,
        )

        verify(transitions).startTransition(TRANSIT_OPEN, wct, mixedHandler)
    }

    @Test
    fun startLaunchTransition_desktopAppLaunchEnabled_usesMixedHandler() {
        val wct = WindowContainerTransaction()
        val task = createTask(WINDOWING_MODE_FREEFORM)
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()))
            .thenReturn(Binder())

        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_OPEN,
            wct = wct,
            taskId = task.taskId,
            exitingImmersiveTask = null,
        )

        verify(transitions).startTransition(TRANSIT_OPEN, wct, mixedHandler)
    }

    @Test
    fun startAndAnimateLaunchTransition_withoutImmersiveChange_dispatchesAllChangesToLeftOver() {
        val wct = WindowContainerTransaction()
        val launchingTask = createTask(WINDOWING_MODE_FREEFORM)
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()))
            .thenReturn(transition)

        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_OPEN,
            wct = wct,
            taskId = launchingTask.taskId,
            exitingImmersiveTask = null,
        )
        val launchTaskChange = createChange(launchingTask)
        val otherChange = createChange(createTask(WINDOWING_MODE_FREEFORM))
        mixedHandler.startAnimation(
            transition,
            createTransitionInfo(TRANSIT_OPEN, listOf(launchTaskChange, otherChange)),
            SurfaceControl.Transaction(),
            SurfaceControl.Transaction(),
        ) {}

        verify(transitions)
            .dispatchTransition(
                eq(transition),
                argThat { info ->
                    info.changes.contains(launchTaskChange) && info.changes.contains(otherChange)
                },
                any(),
                any(),
                any(),
                eq(mixedHandler),
            )
    }

    @Test
    @DisableFlags(Flags.FLAG_DISABLE_DESKTOP_WINDOWING_FULL_IMMERSIVE)
    fun startAndAnimateLaunchTransition_withImmersiveChange_mixesAnimations() {
        val wct = WindowContainerTransaction()
        val launchingTask = createTask(WINDOWING_MODE_FREEFORM)
        val immersiveTask = createTask(WINDOWING_MODE_FREEFORM)
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()))
            .thenReturn(transition)

        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_OPEN,
            wct = wct,
            taskId = launchingTask.taskId,
            exitingImmersiveTask = immersiveTask.taskId,
        )
        val launchTaskChange = createChange(launchingTask)
        val immersiveChange = createChange(immersiveTask)
        mixedHandler.startAnimation(
            transition,
            createTransitionInfo(TRANSIT_OPEN, listOf(launchTaskChange, immersiveChange)),
            SurfaceControl.Transaction(),
            SurfaceControl.Transaction(),
        ) {}

        verify(desktopImmersiveController)
            .animateResizeChange(eq(immersiveChange), any(), any(), any())
        verify(transitions)
            .dispatchTransition(
                eq(transition),
                argThat { info ->
                    info.changes.contains(launchTaskChange) &&
                        !info.changes.contains(immersiveChange)
                },
                any(),
                any(),
                any(),
                eq(mixedHandler),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_TASKBAR_DESK_TO_FULLSCREEN_SWITCH)
    fun startAnimation_desktopTaskConvertedToFullscreen_inDesktopMode_usesSlideIn() {
        val wct = WindowContainerTransaction()
        val launchingTask = createTask(WINDOWING_MODE_FREEFORM)
        val transition = Binder()
        val launchTaskChange = createChange(launchingTask, TRANSIT_OPEN)
        val deskTask = createTask(WINDOWING_MODE_FREEFORM)
        val deskChange = createClosingChange(task = deskTask)
        val info = createTransitionInfo(TRANSIT_TO_FRONT, listOf(launchTaskChange, deskChange))

        transitions.stub {
            on { startTransition(eq(TRANSIT_TO_FRONT), eq(wct), anyOrNull()) } doReturn transition
        }
        desksOrganizer.stub { on { isDeskChange(deskChange) } doReturn true }
        slideInFromDeskToFullscreenHandler.stub {
            on { startAnimation(any(), any(), any(), any(), any()) } doReturn true
        }

        // Start a launch transition with null taskId (new task)
        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_TO_FRONT,
            wct = wct,
            taskId = null,
            exitingImmersiveTask = null,
        )

        // Convert desktop task into the fullscreen.
        launchingTask.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        desktopRepository.stub { on { isActiveTask(launchingTask.taskId) } doReturn false }

        // Start animating Launch transition.
        val finished = mixedHandler.startAnimation(transition, info, startTx, finishTx) {}

        assertThat(finished).isTrue()
        verify(slideInFromDeskToFullscreenHandler)
            .startAnimation(eq(transition), eq(info), eq(startTx), eq(finishTx), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_TASKBAR_DESK_TO_FULLSCREEN_SWITCH)
    fun startAnimation_desktopTaskConvertedToFullscreen_withClosingTopTransTask_usesSlideInAndCallsModalsHandler() {
        val wct = WindowContainerTransaction()
        val launchingTask = createTask(WINDOWING_MODE_FREEFORM)
        val closingTopTransparentTask = createTask(WINDOWING_MODE_FULLSCREEN)
        val transition = Binder()
        val launchTaskChange = createChange(launchingTask, TRANSIT_OPEN)
        val closingTopTransparentTaskChange = createChange(closingTopTransparentTask)
        val deskTask = createTask(WINDOWING_MODE_FREEFORM)
        val deskChange = createClosingChange(task = deskTask)
        val info =
            createTransitionInfo(
                TRANSIT_TO_FRONT,
                listOf(launchTaskChange, closingTopTransparentTaskChange, deskChange),
            )

        transitions.stub {
            on { startTransition(eq(TRANSIT_TO_FRONT), eq(wct), anyOrNull()) } doReturn transition
        }
        desksOrganizer.stub { on { isDeskChange(deskChange) } doReturn true }
        slideInFromDeskToFullscreenHandler.stub {
            on { startAnimation(any(), any(), any(), any(), any()) } doReturn true
        }

        // Start a launch transition with null taskId (new task) and closingTopTransparentTaskId
        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_TO_FRONT,
            wct = wct,
            taskId = null,
            closingTopTransparentTaskId = closingTopTransparentTask.taskId,
            exitingImmersiveTask = null,
        )

        // Convert desktop task into the fullscreen.
        launchingTask.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        desktopRepository.stub { on { isActiveTask(launchingTask.taskId) } doReturn false }

        // Start animating Launch transition.
        val finished = mixedHandler.startAnimation(transition, info, startTx, finishTx) {}

        assertThat(finished).isTrue()
        verify(slideInFromDeskToFullscreenHandler)
            .startAnimation(eq(transition), eq(info), eq(startTx), eq(finishTx), any())
        verify(systemModalsTransitionHandler)
            .animateSystemModal(
                eq(closingTopTransparentTaskChange.leash),
                any(),
                any(),
                any(),
                any(),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_TASKBAR_DESK_TO_FULLSCREEN_SWITCH)
    fun startAnimation_movedFullscreenAppToTop_inDesktopMode_usesSlideIn() {
        val wct = WindowContainerTransaction()
        val launchingTask = createTask(WINDOWING_MODE_FULLSCREEN)
        val transition = Binder()
        val launchTaskChange = createChange(launchingTask, TRANSIT_TO_FRONT)
        val deskTask = createTask(WINDOWING_MODE_FREEFORM)
        val deskChange = createClosingChange(task = deskTask)
        val info = createTransitionInfo(TRANSIT_TO_FRONT, listOf(launchTaskChange, deskChange))

        transitions.stub {
            on { startTransition(eq(TRANSIT_TO_FRONT), eq(wct), anyOrNull()) } doReturn transition
        }
        desksOrganizer.stub { on { isDeskChange(deskChange) } doReturn true }
        slideInFromDeskToFullscreenHandler.stub {
            on { startAnimation(any(), any(), any(), any(), any()) } doReturn true
        }

        // Start a launch transition with a specific taskId
        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_TO_FRONT,
            wct = wct,
            taskId = launchingTask.taskId,
            exitingImmersiveTask = null,
        )

        // Animate Launch transition.
        val finished = mixedHandler.startAnimation(transition, info, startTx, finishTx) {}

        assertThat(finished).isTrue()
        verify(slideInFromDeskToFullscreenHandler)
            .startAnimation(eq(transition), eq(info), eq(startTx), eq(finishTx), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_TASKBAR_DESK_TO_FULLSCREEN_SWITCH)
    fun startAnimation_launchedFullscreenTask_notInDesktopMode_skipsAnimation() {
        val wct = WindowContainerTransaction()
        val launchingTask = createTask(WINDOWING_MODE_FULLSCREEN)
        val transition = Binder()
        transitions.stub {
            on { startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()) } doReturn transition
        }

        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_OPEN,
            wct = wct,
            taskId = null,
            exitingImmersiveTask = null,
        )

        val launchTaskChange = createChange(launchingTask, TRANSIT_OPEN)
        val info = createTransitionInfo(TRANSIT_OPEN, listOf(launchTaskChange))
        val startTx = SurfaceControl.Transaction()
        val finishTx = SurfaceControl.Transaction()
        val finished = mixedHandler.startAnimation(transition, info, startTx, finishTx) {}

        assertThat(finished).isFalse()
        verify(slideInFromDeskToFullscreenHandler, Mockito.never())
            .startAnimation(any(), any(), any(), any(), any())
    }

    @Test
    fun startAnimation_pendingTransition_noLaunchChange_returnsFalse() {
        val wct = WindowContainerTransaction()
        val launchingTask = createTask(WINDOWING_MODE_FREEFORM)
        val nonLaunchTaskChange = createChange(createTask(WINDOWING_MODE_FREEFORM))
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()))
            .thenReturn(transition)
        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.Launch(
                transition = transition,
                launchingTask = launchingTask.taskId,
                closingTopTransparentTask = null,
                exitingImmersiveTask = null,
            )
        )

        val started =
            mixedHandler.startAnimation(
                transition,
                createTransitionInfo(TRANSIT_OPEN, listOf(nonLaunchTaskChange)),
                SurfaceControl.Transaction(),
                SurfaceControl.Transaction(),
            ) {}

        assertFalse("Should not start animation without launching desktop task", started)
    }

    @Test
    fun startLaunchTransition_unknownLaunchingTask_animates() {
        val wct = WindowContainerTransaction()
        val task = createTask(WINDOWING_MODE_FREEFORM)
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()))
            .thenReturn(transition)
        whenever(transitions.dispatchTransition(eq(transition), any(), any(), any(), any(), any()))
            .thenReturn(mock())

        mixedHandler.startLaunchTransition(transitionType = TRANSIT_OPEN, wct = wct, taskId = null)

        val started =
            mixedHandler.startAnimation(
                transition,
                createTransitionInfo(TRANSIT_OPEN, listOf(createChange(task, mode = TRANSIT_OPEN))),
                StubTransaction(),
                StubTransaction(),
            ) {}

        assertThat(started).isEqualTo(true)
    }

    @Test
    @DisableFlags(Flags.FLAG_DISABLE_DESKTOP_WINDOWING_FULL_IMMERSIVE)
    fun startLaunchTransition_unknownLaunchingTaskOverImmersive_animatesImmersiveChange() {
        val wct = WindowContainerTransaction()
        val immersiveTask = createTask(WINDOWING_MODE_FREEFORM)
        val openingTask = createTask(WINDOWING_MODE_FREEFORM)
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()))
            .thenReturn(transition)
        whenever(transitions.dispatchTransition(eq(transition), any(), any(), any(), any(), any()))
            .thenReturn(mock())

        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_OPEN,
            wct = wct,
            taskId = null,
            exitingImmersiveTask = immersiveTask.taskId,
        )

        val immersiveChange = createChange(immersiveTask, mode = TRANSIT_CHANGE)
        val openingChange = createChange(openingTask, mode = TRANSIT_OPEN)
        val started =
            mixedHandler.startAnimation(
                transition,
                createTransitionInfo(TRANSIT_OPEN, listOf(immersiveChange, openingChange)),
                StubTransaction(),
                StubTransaction(),
            ) {}

        assertThat(started).isEqualTo(true)
        verify(desktopImmersiveController)
            .animateResizeChange(eq(immersiveChange), any(), any(), any())
    }

    @Test
    fun startMinimizedModeTransition_notLastTask_callsMinimizationHandler() {
        val wct = WindowContainerTransaction()
        val minimizingTask = createTask(WINDOWING_MODE_FREEFORM)
        val minimizingTaskChange = createChange(minimizingTask)
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_MINIMIZE), eq(wct), anyOrNull()))
            .thenReturn(transition)

        mixedHandler.startMinimizedModeTransition(
            wct = wct,
            taskId = minimizingTask.taskId,
            isLastTask = false,
        )
        val started =
            mixedHandler.startAnimation(
                transition = transition,
                info = createTransitionInfo(TRANSIT_MINIMIZE, listOf(minimizingTaskChange)),
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertTrue("Should delegate animation to minimization transition handler", started)
        verify(desktopMinimizationTransitionHandler)
            .startAnimation(
                eq(transition),
                argThat { info -> info.changes.contains(minimizingTaskChange) },
                any(),
                any(),
                any(),
            )
    }

    @Test
    @DisableFlags(Flags.FLAG_DESKTOP_MINIMIZE_LAST_TASK_BUGFIX)
    fun startMinimizedModeTransition_lastTaskFlagDisabled_minimizingLastTask_dispatchesTransition() {
        val wct = WindowContainerTransaction()
        val minimizingTask = createTask(WINDOWING_MODE_FREEFORM)
        val transitionInfo =
            createTransitionInfo(TRANSIT_MINIMIZE, listOf(createChange(minimizingTask)))
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_MINIMIZE), eq(wct), anyOrNull()))
            .thenReturn(transition)

        mixedHandler.startMinimizedModeTransition(
            wct = wct,
            taskId = minimizingTask.taskId,
            isLastTask = true,
        )
        mixedHandler.startAnimation(
            transition = transition,
            info = transitionInfo,
            startTransaction = mock(),
            finishTransaction = mock(),
            finishCallback = {},
        )

        verify(transitions)
            .dispatchTransition(
                eq(transition),
                eq(transitionInfo),
                any(),
                any(),
                any(),
                eq(mixedHandler),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_MINIMIZE_LAST_TASK_BUGFIX)
    fun startMinimizedModeTransition_lastTaskFlagEnabled_callsMinimizeHandler() {
        val wct = WindowContainerTransaction()
        val minimizingTask = createTask(WINDOWING_MODE_FREEFORM)
        val transitionInfo =
            createTransitionInfo(TRANSIT_MINIMIZE, listOf(createChange(minimizingTask)))
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_MINIMIZE), eq(wct), anyOrNull()))
            .thenReturn(transition)

        mixedHandler.startMinimizedModeTransition(
            wct = wct,
            taskId = minimizingTask.taskId,
            isLastTask = false,
        )
        mixedHandler.startAnimation(
            transition = transition,
            info = transitionInfo,
            startTransaction = mock(),
            finishTransaction = mock(),
            finishCallback = {},
        )

        verify(desktopMinimizationTransitionHandler)
            .startAnimation(eq(transition), eq(transitionInfo), any(), any(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_NOTIFY_RECENTS_MINIMIZE)
    fun startMinimizedModeTransition_flagEnabled_notifiesRecentTasksController() {
        val wct = WindowContainerTransaction()
        val minimizingTask = createTask(WINDOWING_MODE_FREEFORM)
        val minimizingTaskChange = createChange(minimizingTask)
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_MINIMIZE), eq(wct), anyOrNull()))
            .thenReturn(transition)

        mixedHandler.startMinimizedModeTransition(
            wct = wct,
            taskId = minimizingTask.taskId,
            isLastTask = false,
        )
        mixedHandler.startAnimation(
            transition = transition,
            info = createTransitionInfo(TRANSIT_MINIMIZE, listOf(minimizingTaskChange)),
            startTransaction = mock(),
            finishTransaction = mock(),
            finishCallback = {},
        )

        verify(recentTasksController).notifyTaskMinimized(minimizingTaskChange.taskInfo)
    }

    @Test
    @DisableFlags(Flags.FLAG_NOTIFY_RECENTS_MINIMIZE)
    fun startMinimizedModeTransition_flagDisabled_doesNotNotifyRecentTasksController() {
        val wct = WindowContainerTransaction()
        val minimizingTask = createTask(WINDOWING_MODE_FREEFORM)
        val minimizingTaskChange = createChange(minimizingTask)
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_MINIMIZE), eq(wct), anyOrNull()))
            .thenReturn(transition)

        mixedHandler.startMinimizedModeTransition(
            wct = wct,
            taskId = minimizingTask.taskId,
            isLastTask = false,
        )
        mixedHandler.startAnimation(
            transition = transition,
            info = createTransitionInfo(TRANSIT_MINIMIZE, listOf(minimizingTaskChange)),
            startTransaction = mock(),
            finishTransaction = mock(),
            finishCallback = {},
        )

        verify(recentTasksController, never()).notifyTaskMinimized(any())
    }

    @Test
    fun startTaskLimitMinimizeTransition_callsMinimizationHandler() {
        val wct = WindowContainerTransaction()
        val minimizingTask = createTask(WINDOWING_MODE_FREEFORM)
        val minimizingTaskChange = createChange(minimizingTask)
        val transition = Binder()
        whenever(
                transitions.startTransition(
                    eq(TRANSIT_DESKTOP_MODE_TASK_LIMIT_MINIMIZE),
                    eq(wct),
                    anyOrNull(),
                )
            )
            .thenReturn(transition)

        mixedHandler.startTaskLimitMinimizeTransition(
            wct = wct,
            taskIds = listOf(minimizingTask.taskId),
        )
        val started =
            mixedHandler.startAnimation(
                transition = transition,
                info =
                    createTransitionInfo(
                        TRANSIT_DESKTOP_MODE_TASK_LIMIT_MINIMIZE,
                        listOf(minimizingTaskChange),
                    ),
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertTrue("Should delegate animation to minimization transition handler", started)
        verify(desktopMinimizationTransitionHandler)
            .startAnimation(
                eq(transition),
                argThat { info -> info.changes.contains(minimizingTaskChange) },
                any(),
                any(),
                any(),
            )
    }

    @Test
    fun startAndAnimateLaunchTransition_removesPendingMixedTransition() {
        val wct = WindowContainerTransaction()
        val launchingTask = createTask(WINDOWING_MODE_FREEFORM)
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()))
            .thenReturn(transition)

        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_OPEN,
            wct = wct,
            taskId = launchingTask.taskId,
            exitingImmersiveTask = null,
        )
        val launchTaskChange = createChange(launchingTask)
        mixedHandler.startAnimation(
            transition,
            createTransitionInfo(TRANSIT_OPEN, listOf(launchTaskChange)),
            SurfaceControl.Transaction(),
            SurfaceControl.Transaction(),
        ) {}

        assertThat(mixedHandler.pendingMixedTransitions).isEmpty()
    }

    @Test
    fun startAndAnimateLaunchTransition_aborted_removesPendingMixedTransition() {
        val wct = WindowContainerTransaction()
        val launchingTask = createTask(WINDOWING_MODE_FREEFORM)
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()))
            .thenReturn(transition)

        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_OPEN,
            wct = wct,
            taskId = launchingTask.taskId,
            exitingImmersiveTask = null,
        )
        mixedHandler.onTransitionConsumed(
            transition = transition,
            aborted = true,
            finishTransaction = SurfaceControl.Transaction(),
        )

        assertThat(mixedHandler.pendingMixedTransitions).isEmpty()
    }

    @Test
    fun startAndAnimateLaunchTransition_withClosingTopTransTask_callsModalsTransitionHandler() {
        val launchingTask = createTask(WINDOWING_MODE_FREEFORM)
        val closingTopTransparentTask = createTask(WINDOWING_MODE_FULLSCREEN)
        val launchTaskChange = createChange(launchingTask)
        val closingTopTransparentTaskChange = createChange(closingTopTransparentTask)
        val transitionInfo =
            createTransitionInfo(
                TRANSIT_OPEN,
                listOf(launchTaskChange, closingTopTransparentTaskChange),
            )
        val transition = Binder()

        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.Launch(
                transition = transition,
                launchingTask = launchingTask.taskId,
                closingTopTransparentTask = closingTopTransparentTask.taskId,
                exitingImmersiveTask = null,
            )
        )
        mixedHandler.startAnimation(
            transition = transition,
            info = transitionInfo,
            startTransaction = mock(),
            finishTransaction = mock(),
            finishCallback = {},
        )

        verify(systemModalsTransitionHandler)
            .animateSystemModal(
                eq(closingTopTransparentTaskChange.leash),
                any(),
                any(),
                any(),
                any(),
            )
    }

    @Test
    fun startAnimation_withMinimizingDesktopTask_callsMinimizationHandler() {
        val minimizingTask = createTask(WINDOWING_MODE_FREEFORM)
        val transition = Binder()
        whenever(desktopRepository.getExpandedTaskCount(any())).thenReturn(2)
        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.Minimize(
                transition = transition,
                minimizingTasks = listOf(minimizingTask.taskId),
                isLastTask = false,
            )
        )

        val minimizingTaskChange = createChange(minimizingTask)
        val started =
            mixedHandler.startAnimation(
                transition = transition,
                info = createTransitionInfo(TRANSIT_TO_BACK, listOf(minimizingTaskChange)),
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertTrue("Should delegate animation to back navigation transition handler", started)
        verify(desktopMinimizationTransitionHandler)
            .startAnimation(
                eq(transition),
                argThat { info -> info.changes.contains(minimizingTaskChange) },
                any(),
                any(),
                any(),
            )
    }

    @Test
    @DisableFlags(Flags.FLAG_DESKTOP_MINIMIZE_LAST_TASK_BUGFIX)
    fun startAnimation_closingDesktop_dispatchesTransition() {
        val minimizingTask = createTask(WINDOWING_MODE_FREEFORM)
        val transition = Binder()
        whenever(desktopRepository.getExpandedTaskCount(any())).thenReturn(2)
        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.Minimize(
                transition = transition,
                minimizingTasks = listOf(minimizingTask.taskId),
                isLastTask = true,
            )
        )

        val transitionInfo =
            createTransitionInfo(
                TRANSIT_TO_BACK,
                listOf(createChange(minimizingTask), createClosingWallpaperChange()),
            )
        mixedHandler.startAnimation(
            transition = transition,
            info = transitionInfo,
            startTransaction = mock(),
            finishTransaction = mock(),
            finishCallback = {},
        )

        verify(transitions)
            .dispatchTransition(
                eq(transition),
                eq(transitionInfo),
                any(),
                any(),
                any(),
                eq(mixedHandler),
            )
    }

    @Test
    fun startAnimation_deskToDeskTransition_delegatesToDeskSwitchHandler() {
        val transition = Binder()
        val fromDeskId = 1
        val toDeskId = 2
        val userId = 10
        val deskToDeskTransition =
            DesksTransitionObserver.DeskToDeskTransition(
                displayId = DEFAULT_DISPLAY,
                userId = userId,
                fromDeskId = fromDeskId,
                toDeskId = toDeskId,
            )
        whenever(desksTransitionObserver.findDeskToDeskTransition(transition))
            .thenReturn(deskToDeskTransition)
        whenever(deskSwitchTransitionHandler.startAnimation(any(), any(), any(), any(), any()))
            .thenReturn(true)

        val started =
            mixedHandler.startAnimation(
                transition = transition,
                info = createTransitionInfo(TRANSIT_CHANGE),
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertTrue("Should start animation", started)
        verify(deskSwitchTransitionHandler)
            .addPendingTransition(
                eq(transition),
                eq(userId),
                eq(DEFAULT_DISPLAY),
                eq(fromDeskId),
                eq(toDeskId),
            )
        verify(deskSwitchTransitionHandler)
            .startAnimation(eq(transition), any(), any(), any(), any())
    }

    @Test
    fun startAnimation_deskToDeskTransition_whilePeeking_chainsUnpeekAndSlide() {
        val fromDeskId = 1
        val toDeskId = 2
        whenever(desksTransitionObserver.findDeskToDeskTransition(TRANSITION))
            .thenReturn(
                DesksTransitionObserver.DeskToDeskTransition(
                    displayId = DEFAULT_DISPLAY,
                    userId = USER_ID_10,
                    fromDeskId = fromDeskId,
                    toDeskId = toDeskId,
                )
            )
        val peekHandlerStartAnimationCaptor = mockStartPeekAnimation(returnValue = true)
        mockDeskSwitchStartAnimation(returnValue = true)

        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.SwitchDesk(transition = TRANSITION, isPeeking = true)
        )
        val parentFinishCallback = mock<TransitionFinishCallback>()
        val info = createTransitionInfo(TRANSIT_CHANGE)
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()

        val started =
            mixedHandler.startAnimation(
                transition = TRANSITION,
                info = info,
                startTransaction = startTransaction,
                finishTransaction = finishTransaction,
                finishCallback = parentFinishCallback,
            )

        assertTrue("Should start animation", started)
        verify(desktopHomeScreenPeekTransitionHandler)
            .markTransition(
                transition = eq(TRANSITION),
                isPeek = eq(false),
                displayIds = eq(setOf(DEFAULT_DISPLAY)),
                deskId = eq(fromDeskId),
            )
        verify(desktopHomeScreenPeekTransitionHandler)
            .startPeekAnimation(
                transition = eq(TRANSITION),
                info = eq(info),
                startTransaction = any(),
                finishTransaction = eq(finishTransaction),
                finishCallback = any(),
                dispatchRemaining = eq(false),
            )
        verify(deskSwitchTransitionHandler, never())
            .startAnimation(
                transition = any(),
                info = any(),
                startTransaction = any(),
                finishTransaction = any(),
                finishCallback = any(),
            )

        peekHandlerStartAnimationCaptor.firstValue.onTransitionFinished(/* wct= */ null)

        val slideHandlerFinishCallbackCaptor = argumentCaptor<TransitionFinishCallback>()
        verify(deskSwitchTransitionHandler)
            .startAnimation(
                transition = eq(TRANSITION),
                info = eq(info),
                startTransaction = any(),
                finishTransaction = eq(finishTransaction),
                finishCallback = slideHandlerFinishCallbackCaptor.capture(),
            )
        verify(parentFinishCallback, never()).onTransitionFinished(anyOrNull())

        slideHandlerFinishCallbackCaptor.firstValue.onTransitionFinished(/* wct= */ null)
        verify(parentFinishCallback).onTransitionFinished(/* wct= */ null)
    }

    @Test
    fun startAnimation_deskToDeskTransition_doesNotUnpeek_runsDeskSwitchHandler() {
        val fromDeskId = 1
        val toDeskId = 2
        whenever(desksTransitionObserver.findDeskToDeskTransition(TRANSITION))
            .thenReturn(
                DesksTransitionObserver.DeskToDeskTransition(
                    displayId = DEFAULT_DISPLAY,
                    userId = USER_ID_10,
                    fromDeskId = fromDeskId,
                    toDeskId = toDeskId,
                )
            )
        mockStartPeekAnimation(returnValue = false)
        mockDeskSwitchStartAnimation(returnValue = true)

        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.SwitchDesk(transition = TRANSITION, isPeeking = true)
        )
        val parentFinishCallback = mock<TransitionFinishCallback>()
        val info = createTransitionInfo(TRANSIT_CHANGE)
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()

        val started =
            mixedHandler.startAnimation(
                transition = TRANSITION,
                info = info,
                startTransaction = startTransaction,
                finishTransaction = finishTransaction,
                finishCallback = parentFinishCallback,
            )

        // Should still start (due to fallback)
        assertTrue("Should start animation", started)
        verify(desktopHomeScreenPeekTransitionHandler)
            .markTransition(
                transition = eq(TRANSITION),
                isPeek = eq(false),
                displayIds = eq(setOf(DEFAULT_DISPLAY)),
                deskId = eq(fromDeskId),
            )
        verify(desktopHomeScreenPeekTransitionHandler)
            .startPeekAnimation(
                transition = eq(TRANSITION),
                info = eq(info),
                startTransaction = any(),
                finishTransaction = eq(finishTransaction),
                finishCallback = any(),
                dispatchRemaining = eq(false),
            )
        // Verify we immediately fallback and start desk switch animation
        verify(deskSwitchTransitionHandler)
            .startAnimation(
                transition = eq(TRANSITION),
                info = eq(info),
                startTransaction = eq(startTransaction),
                finishTransaction = eq(finishTransaction),
                finishCallback = eq(parentFinishCallback),
            )
    }

    @Test
    fun startAnimation_slideToDeskTransition_delegatesToSlideToDeskHandler() {
        val transition = Binder()
        val fromDeskId = 1
        val desktopTask = createFreeformTask().apply { parentTaskId = fromDeskId }
        val finishCallback = mock<TransitionFinishCallback>()
        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.SlideToDeskFromFullscreen(
                transition = transition,
                toDesktopTask = desktopTask.taskId,
            )
        )

        val started =
            mixedHandler.startAnimation(
                transition = transition,
                info =
                    createTransitionInfo(
                        TRANSIT_OPEN,
                        changes = listOf(createChange(task = desktopTask, mode = TRANSIT_OPEN)),
                    ),
                startTransaction = StubTransaction(),
                finishTransaction = StubTransaction(),
                finishCallback = finishCallback,
            )

        assertTrue("Should start animation", started)
        verify(slideToDeskFromFullscreenTransitionHandler)
            .startAnimation(eq(transition), any(), any(), any(), any())
    }

    @Test
    fun startAnimation_slideToDeskTransition_returnsSlideToDeskStartAnimReturnValue() {
        whenever(
                slideToDeskFromFullscreenTransitionHandler.startAnimation(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            )
            .thenReturn(false)
        val transition = Binder()
        val fromDeskId = 1
        val desktopTask = createFreeformTask().apply { parentTaskId = fromDeskId }
        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.SlideToDeskFromFullscreen(
                transition = transition,
                toDesktopTask = desktopTask.taskId,
            )
        )

        val started =
            mixedHandler.startAnimation(
                transition = transition,
                info =
                    createTransitionInfo(
                        TRANSIT_OPEN,
                        changes = listOf(createChange(task = desktopTask, mode = TRANSIT_OPEN)),
                    ),
                startTransaction = StubTransaction(),
                finishTransaction = StubTransaction(),
                finishCallback = mock<TransitionFinishCallback>(),
            )

        assertFalse("Should not start animation", started)
        verify(slideToDeskFromFullscreenTransitionHandler)
            .startAnimation(eq(transition), any(), any(), any(), any())
    }

    @Test
    fun startAnimation_clientEnterFullscreenTransition_delegatesToClientFullscreenHandler() {
        val transition = Binder()
        val fromDeskId = 1
        val desktopTask = createFreeformTask().apply { parentTaskId = fromDeskId }
        val finishCallback = mock<TransitionFinishCallback>()
        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.ClientEnterFullscreenFromDesktop(
                transition = transition,
                fromDesktopTask = desktopTask.taskId,
            )
        )

        val started =
            mixedHandler.startAnimation(
                transition = transition,
                info =
                    createTransitionInfo(
                        TRANSIT_CHANGE,
                        changes = listOf(createChange(task = desktopTask, mode = TRANSIT_CHANGE)),
                    ),
                startTransaction = StubTransaction(),
                finishTransaction = StubTransaction(),
                finishCallback = finishCallback,
            )

        assertTrue("Should start animation", started)
        assertThat(desktopFullscreenRequestHandler.lastTransitionHandled).isEqualTo(transition)
        verify(finishCallback).onTransitionFinished(null)
    }

    @Test
    fun startAnimation_clientExitFullscreenTransition_delegatesToClientFullscreenHandler() {
        val transition = Binder()
        val fullscreenTask = createFullscreenTask()
        val finishCallback = mock<TransitionFinishCallback>()
        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.ClientExitFullscreenToDesktop(
                transition = transition,
                toDesktopTask = fullscreenTask.taskId,
                closingTopTransparentTask = null,
            )
        )

        val started =
            mixedHandler.startAnimation(
                transition = transition,
                info =
                    createTransitionInfo(
                        TRANSIT_CHANGE,
                        changes = listOf(createChange(task = fullscreenTask, mode = TRANSIT_CHANGE)),
                    ),
                startTransaction = StubTransaction(),
                finishTransaction = StubTransaction(),
                finishCallback = finishCallback,
            )

        assertTrue("Should start animation", started)
        assertThat(desktopFullscreenRequestHandler.lastTransitionHandled).isEqualTo(transition)
        verify(finishCallback).onTransitionFinished(null)
    }

    @Test
    fun startAnimation_slideFromDeskToFullscreenTransition_canBeAdded() {
        val transition = Binder()

        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.SlideFromDeskToFullscreen(transition = transition)
        )

        assertThat(mixedHandler.pendingMixedTransitions.size).isEqualTo(1)
        assertThat(mixedHandler.pendingMixedTransitions[0])
            .isEqualTo(PendingMixedTransition.SlideFromDeskToFullscreen(transition = transition))
    }

    @Test
    fun startAnimation_slideFromDeskToFullscreen_notPeeking_delegatesToSlideHandler() {
        mockSlideInStartAnimation(returnValue = true)
        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.SlideFromDeskToFullscreen(
                transition = TRANSITION,
                isPeeking = false,
            )
        )
        val parentFinishCallback = mock<TransitionFinishCallback>()
        val info = createTransitionInfo(TRANSIT_CHANGE)
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()

        val started =
            mixedHandler.startAnimation(
                transition = TRANSITION,
                info = info,
                startTransaction = startTransaction,
                finishTransaction = finishTransaction,
                finishCallback = parentFinishCallback,
            )

        assertTrue("Should start animation", started)
        verify(slideInFromDeskToFullscreenHandler)
            .startAnimation(
                transition = eq(TRANSITION),
                info = eq(info),
                startTransaction = eq(startTransaction),
                finishTransaction = eq(finishTransaction),
                finishCallback = eq(parentFinishCallback),
            )
        verify(desktopHomeScreenPeekTransitionHandler, never())
            .startPeekAnimation(any(), any(), any(), any(), any(), any())
    }

    @Test
    fun startAnimation_slideFromDeskToFullscreen_whilePeeking_chainsUnpeekAndSlide() {
        val fromDeskId = 1
        val peekHandlerStartAnimationCaptor = mockStartPeekAnimation(returnValue = true)
        mockSlideInStartAnimation(returnValue = true)

        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.SlideFromDeskToFullscreen(
                transition = TRANSITION,
                isPeeking = true,
                displayId = DEFAULT_DISPLAY,
                deskId = fromDeskId,
            )
        )
        val parentFinishCallback = mock<TransitionFinishCallback>()
        val info = createTransitionInfo(TRANSIT_CHANGE)
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()

        val started =
            mixedHandler.startAnimation(
                transition = TRANSITION,
                info = info,
                startTransaction = startTransaction,
                finishTransaction = finishTransaction,
                finishCallback = parentFinishCallback,
            )

        assertTrue("Should start animation", started)
        verify(desktopHomeScreenPeekTransitionHandler)
            .markTransition(
                transition = eq(TRANSITION),
                isPeek = eq(false),
                displayIds = eq(setOf(DEFAULT_DISPLAY)),
                deskId = eq(fromDeskId),
            )
        verify(desktopHomeScreenPeekTransitionHandler)
            .startPeekAnimation(
                transition = eq(TRANSITION),
                info = eq(info),
                startTransaction = any(),
                finishTransaction = eq(finishTransaction),
                finishCallback = any(),
                dispatchRemaining = eq(false),
            )
        verify(slideInFromDeskToFullscreenHandler, never())
            .startAnimation(any(), any(), any(), any(), any())

        peekHandlerStartAnimationCaptor.firstValue.onTransitionFinished(/* wct= */ null)

        val slideHandlerFinishCallbackCaptor = argumentCaptor<TransitionFinishCallback>()
        verify(slideInFromDeskToFullscreenHandler)
            .startAnimation(
                transition = eq(TRANSITION),
                info = eq(info),
                startTransaction = any(),
                finishTransaction = eq(finishTransaction),
                finishCallback = slideHandlerFinishCallbackCaptor.capture(),
            )
        verify(parentFinishCallback, never()).onTransitionFinished(anyOrNull())

        slideHandlerFinishCallbackCaptor.firstValue.onTransitionFinished(/* wct= */ null)
        verify(parentFinishCallback).onTransitionFinished(/* wct= */ null)
    }

    @Test
    fun startAnimation_slideFromDeskToFullscreen_whilePeeking_unpeekFails_delegatesToSlideHandler() {
        val fromDeskId = 1
        mockStartPeekAnimation(returnValue = false)
        mockSlideInStartAnimation(returnValue = true)

        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.SlideFromDeskToFullscreen(
                transition = TRANSITION,
                isPeeking = true,
                displayId = DEFAULT_DISPLAY,
                deskId = fromDeskId,
            )
        )
        val parentFinishCallback = mock<TransitionFinishCallback>()
        val info = createTransitionInfo(TRANSIT_CHANGE)
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()

        val started =
            mixedHandler.startAnimation(
                transition = TRANSITION,
                info = info,
                startTransaction = startTransaction,
                finishTransaction = finishTransaction,
                finishCallback = parentFinishCallback,
            )

        assertTrue("Should start animation", started)
        verify(desktopHomeScreenPeekTransitionHandler)
            .markTransition(
                transition = eq(TRANSITION),
                isPeek = eq(false),
                displayIds = eq(setOf(DEFAULT_DISPLAY)),
                deskId = eq(fromDeskId),
            )
        verify(desktopHomeScreenPeekTransitionHandler)
            .startPeekAnimation(
                transition = eq(TRANSITION),
                info = eq(info),
                startTransaction = any(),
                finishTransaction = eq(finishTransaction),
                finishCallback = any(),
                dispatchRemaining = eq(false),
            )
        verify(slideInFromDeskToFullscreenHandler)
            .startAnimation(
                transition = eq(TRANSITION),
                info = eq(info),
                startTransaction = eq(startTransaction),
                finishTransaction = eq(finishTransaction),
                finishCallback = eq(parentFinishCallback),
            )
    }

    @Test
    fun setTaskbarIconPositionLocator_callsDesktopMinimizationHandler() {
        val taskbarIconPositionLocator = mock<ITaskbarIconPositionLocator>()
        mixedHandler.setTaskbarIconPositionLocator(taskbarIconPositionLocator)
        verify(desktopMinimizationTransitionHandler)
            .setTaskbarIconPositionLocator(eq(taskbarIconPositionLocator))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_TO_DESK_SLIDE_ON_LAUNCH)
    fun startAndAnimateLaunchTransition_withClosingFullscreen_flagEnabled_callsSlideHandler() {
        val wct = WindowContainerTransaction()
        val launchingTask = createTask(WINDOWING_MODE_FREEFORM)
        val fullscreenTask = createTask(WINDOWING_MODE_FULLSCREEN)
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()))
            .thenReturn(transition)

        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_OPEN,
            wct = wct,
            taskId = launchingTask.taskId,
            exitingImmersiveTask = null,
        )
        val launchTaskChange = createChange(launchingTask, mode = TRANSIT_OPEN)
        val fullscreenTaskChange = createChange(fullscreenTask, mode = TRANSIT_TO_BACK)

        val started =
            mixedHandler.startAnimation(
                transition,
                createTransitionInfo(TRANSIT_OPEN, listOf(launchTaskChange, fullscreenTaskChange)),
                SurfaceControl.Transaction(),
                SurfaceControl.Transaction(),
            ) {}

        assertTrue("Should start slide animation", started)
        verify(slideToDeskFromFullscreenTransitionHandler)
            .startAnimation(eq(transition), any(), any(), any(), any())
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_FULLSCREEN_TO_DESK_SLIDE_ON_LAUNCH)
    fun startAndAnimateLaunchTransition_withClosingFullscreen_flagDisabled_dispatchesToLeftOver() {
        val wct = WindowContainerTransaction()
        val launchingTask = createTask(WINDOWING_MODE_FREEFORM)
        val fullscreenTask = createTask(WINDOWING_MODE_FULLSCREEN)
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()))
            .thenReturn(transition)

        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_OPEN,
            wct = wct,
            taskId = launchingTask.taskId,
            exitingImmersiveTask = null,
        )
        val launchTaskChange = createChange(launchingTask, mode = TRANSIT_OPEN)
        val fullscreenTaskChange = createChange(fullscreenTask, mode = TRANSIT_TO_BACK)

        mixedHandler.startAnimation(
            transition,
            createTransitionInfo(TRANSIT_OPEN, listOf(launchTaskChange, fullscreenTaskChange)),
            SurfaceControl.Transaction(),
            SurfaceControl.Transaction(),
        ) {}

        verify(transitions)
            .dispatchTransition(
                eq(transition),
                argThat { info ->
                    info.changes.contains(launchTaskChange) &&
                        info.changes.contains(fullscreenTaskChange)
                },
                any(),
                any(),
                any(),
                eq(mixedHandler),
            )
        verify(slideToDeskFromFullscreenTransitionHandler, Mockito.never())
            .startAnimation(any(), any(), any(), any(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_FULLSCREEN_TO_DESK_SLIDE_ON_LAUNCH)
    fun startAndAnimateLaunchTransition_withClosingFullscreen_notStandardActivity_dispatchesToLeftOver() {
        val wct = WindowContainerTransaction()
        val launchingTask = createTask(WINDOWING_MODE_FREEFORM)
        val fullscreenHomeTask =
            TestRunningTaskInfoBuilder()
                .setActivityType(android.app.WindowConfiguration.ACTIVITY_TYPE_HOME)
                .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
                .build()
        val transition = Binder()
        whenever(transitions.startTransition(eq(TRANSIT_OPEN), eq(wct), anyOrNull()))
            .thenReturn(transition)

        mixedHandler.startLaunchTransition(
            transitionType = TRANSIT_OPEN,
            wct = wct,
            taskId = launchingTask.taskId,
            exitingImmersiveTask = null,
        )
        val launchTaskChange = createChange(launchingTask, mode = TRANSIT_OPEN)
        val fullscreenTaskChange = createChange(fullscreenHomeTask, mode = TRANSIT_TO_BACK)

        mixedHandler.startAnimation(
            transition,
            createTransitionInfo(TRANSIT_OPEN, listOf(launchTaskChange, fullscreenTaskChange)),
            SurfaceControl.Transaction(),
            SurfaceControl.Transaction(),
        ) {}

        verify(transitions)
            .dispatchTransition(
                eq(transition),
                argThat { info ->
                    info.changes.contains(launchTaskChange) &&
                        info.changes.contains(fullscreenTaskChange)
                },
                any(),
                any(),
                any(),
                eq(mixedHandler),
            )
        verify(slideToDeskFromFullscreenTransitionHandler, Mockito.never())
            .startAnimation(any(), any(), any(), any(), any())
    }

    @Test
    fun startAnimation_remoteUnpeekTransition_delegatesToPeekAndRemoteHandler() {
        val transition = Binder()
        val remoteHandler = mock<OneShotRemoteHandler>()
        val unpeekChange = createChange(createTask(WINDOWING_MODE_FREEFORM), mode = TRANSIT_CHANGE)
        val info = createTransitionInfo(TRANSIT_OPEN, listOf(unpeekChange))
        whenever(desktopHomeScreenPeekTransitionHandler.getHandledChanges(any()))
            .thenReturn(listOf(unpeekChange))
        whenever(
                desktopHomeScreenPeekTransitionHandler.startPeekAnimation(
                    any<IBinder>(),
                    any<TransitionInfo>(),
                    any<SurfaceControl.Transaction>(),
                    any<SurfaceControl.Transaction>(),
                    any<TransitionFinishCallback>(),
                    any<Boolean>(),
                )
            )
            .thenReturn(true)
        whenever(
                remoteHandler.startAnimation(
                    any<IBinder>(),
                    any<TransitionInfo>(),
                    any<SurfaceControl.Transaction>(),
                    any<SurfaceControl.Transaction>(),
                    any<TransitionFinishCallback>(),
                )
            )
            .thenReturn(true)
        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.RemoteUnpeekTransition(transition, remoteHandler)
        )

        val started =
            mixedHandler.startAnimation(transition, info, StubTransaction(), StubTransaction()) {}

        assertTrue(started)
        verify(desktopHomeScreenPeekTransitionHandler).markTransition(transition, isPeek = false)
        verify(desktopHomeScreenPeekTransitionHandler)
            .startPeekAnimation(
                eq(transition),
                any<TransitionInfo>(),
                any<SurfaceControl.Transaction>(),
                any<SurfaceControl.Transaction>(),
                any<TransitionFinishCallback>(),
                any<Boolean>(),
            )
        verify(remoteHandler)
            .startAnimation(
                eq(transition),
                eq(info),
                any<SurfaceControl.Transaction>(),
                any<SurfaceControl.Transaction>(),
                any<TransitionFinishCallback>(),
            )
        assertThat(mixedHandler.pendingMixedTransitions).isEmpty()
    }

    @Test
    fun startAnimation_remoteUnpeekTransition_unpeekFails_delegatesToRemoteHandler() {
        val transition = Binder()
        val remoteHandler = mock<OneShotRemoteHandler>()
        val unpeekChange = createChange(createTask(WINDOWING_MODE_FREEFORM), mode = TRANSIT_CHANGE)
        val info = createTransitionInfo(TRANSIT_OPEN, listOf(unpeekChange))
        whenever(desktopHomeScreenPeekTransitionHandler.getHandledChanges(any()))
            .thenReturn(listOf(unpeekChange))
        whenever(
                desktopHomeScreenPeekTransitionHandler.startPeekAnimation(
                    any<IBinder>(),
                    any<TransitionInfo>(),
                    any<SurfaceControl.Transaction>(),
                    any<SurfaceControl.Transaction>(),
                    any<TransitionFinishCallback>(),
                    any<Boolean>(),
                )
            )
            .thenReturn(false)
        whenever(
                remoteHandler.startAnimation(
                    any<IBinder>(),
                    any<TransitionInfo>(),
                    any<SurfaceControl.Transaction>(),
                    any<SurfaceControl.Transaction>(),
                    any<TransitionFinishCallback>(),
                )
            )
            .thenReturn(true)
        mixedHandler.addPendingMixedTransition(
            PendingMixedTransition.RemoteUnpeekTransition(transition, remoteHandler)
        )

        val started =
            mixedHandler.startAnimation(transition, info, StubTransaction(), StubTransaction()) {}

        assertTrue(started)
        verify(desktopHomeScreenPeekTransitionHandler).markTransition(transition, isPeek = false)
        verify(desktopHomeScreenPeekTransitionHandler)
            .startPeekAnimation(
                eq(transition),
                any<TransitionInfo>(),
                any<SurfaceControl.Transaction>(),
                any<SurfaceControl.Transaction>(),
                any<TransitionFinishCallback>(),
                any<Boolean>(),
            )
        verify(remoteHandler)
            .startAnimation(
                eq(transition),
                eq(info),
                any<SurfaceControl.Transaction>(),
                any<SurfaceControl.Transaction>(),
                any<TransitionFinishCallback>(),
            )
        assertThat(mixedHandler.pendingMixedTransitions).isEmpty()
    }

    private fun createCloseTransitionInfo(
        changeMode: Int = WindowManager.TRANSIT_CLOSE,
        task: RunningTaskInfo,
        withWallpaper: Boolean = false,
        transitType: Int = WindowManager.TRANSIT_CLOSE,
    ): TransitionInfo =
        TransitionInfo(transitType, /* flags= */ 0).apply {
            addChange(createClosingChange(changeMode, task))
            if (withWallpaper) {
                addChange(createClosingWallpaperChange())
            }
        }

    private fun createTransitionInfo(
        @TransitionType type: Int,
        changes: List<TransitionInfo.Change> = emptyList(),
    ): TransitionInfo =
        TransitionInfo(type, /* flags= */ 0).apply {
            changes.forEach { change -> addChange(change) }
        }

    private fun createChange(
        task: RunningTaskInfo,
        @TransitionInfo.TransitionMode mode: Int = TRANSIT_NONE,
    ): TransitionInfo.Change =
        TransitionInfo.Change(task.token, SurfaceControl()).apply {
            taskInfo = task
            setMode(mode)
        }

    private fun createTask(@WindowingMode windowingMode: Int): RunningTaskInfo {
        val task =
            TestRunningTaskInfoBuilder()
                .setActivityType(ACTIVITY_TYPE_STANDARD)
                .setWindowingMode(windowingMode)
                .build()

        if (windowingMode == WINDOWING_MODE_FREEFORM) {
            // Historically, the class assumed FREEFORM = desktop.
            desktopRepository.stub { on { it.isActiveTask(task.taskId) } doReturn true }
        }

        return task
    }

    private fun createClosingChange(
        changeMode: Int = WindowManager.TRANSIT_CLOSE,
        task: RunningTaskInfo,
    ) =
        TransitionInfo.Change(mock(), closingTaskLeash).apply {
            mode = changeMode
            parent = null
            taskInfo = task
        }

    private fun createClosingWallpaperChange() =
        TransitionInfo.Change(/* container= */ mock(), /* leash= */ mock()).apply {
            mode = WindowManager.TRANSIT_CLOSE
            parent = null
            taskInfo = createWallpaperTask()
        }

    private fun createWallpaperTask() =
        RunningTaskInfo().apply {
            token = WindowContainerToken(mock<IWindowContainerToken>())
            baseIntent =
                Intent().apply { component = DesktopWallpaperActivity.wallpaperActivityComponent }
        }

    @Test
    fun startAnimation_desktopToHomeTransition_handledByAnimation() {
        val transition = Binder()
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        whenever(desktopToHomeAnimation.handleTransition(any(), any(), any(), any(), any(), any()))
            .thenReturn(true)

        val started =
            mixedHandler.startAnimation(
                transition = transition,
                info = info,
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertTrue("Should handle transition", started)
        verify(desktopToHomeAnimation)
            .handleTransition(eq(transition), eq(info), any(), any(), any(), any())
    }

    @Test
    fun startAnimation_nonDesktopToHomeTransition_ignoredByAnimation() {
        val transition = Binder()
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        whenever(desktopToHomeAnimation.handleTransition(any(), any(), any(), any(), any(), any()))
            .thenReturn(false)

        val started =
            mixedHandler.startAnimation(
                transition = transition,
                info = info,
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertFalse("Should not handle transition", started)
        verify(desktopToHomeAnimation)
            .handleTransition(eq(transition), eq(info), any(), any(), any(), any())
    }

    /** A test handler that immediately finishes the animation. */
    private class TestDesktopFullscreenRequestHandler(
        shellInit: ShellInit,
        context: Context,
        desktopUserRepositories: DesktopUserRepositories,
        desksOrganizer: DesksOrganizer,
        desksController: DesksController,
        deskExitPolicy: DeskExitPolicy,
        desktopWallpaperActivityTokenProvider: DesktopWallpaperActivityTokenProvider,
        displayController: DisplayController,
        clientFullscreenRequestController: Optional<ClientFullscreenRequestController>,
        desktopConfig: DesktopConfig,
    ) :
        DesktopFullscreenRequestHandler(
            context,
            shellInit,
            DesktopModeAnimationConfig(context, displayController),
            desktopUserRepositories,
            desksOrganizer,
            desksController,
            deskExitPolicy,
            desktopWallpaperActivityTokenProvider,
            displayController,
            clientFullscreenRequestController,
            desktopConfig,
        ) {
        var lastTransitionHandled: IBinder? = null
            private set

        override fun startEnterFullscreenFromDesktopAnimation(
            taskId: Int,
            transition: IBinder,
            info: TransitionInfo,
            startTransaction: SurfaceControl.Transaction,
            finishTransaction: SurfaceControl.Transaction,
            finishCallback: TransitionFinishCallback,
        ) {
            lastTransitionHandled = transition
            finishCallback.onTransitionFinished(null)
        }

        override fun startExitFullscreenToDesktopAnimation(
            taskId: Int,
            transition: IBinder,
            info: TransitionInfo,
            startTransaction: SurfaceControl.Transaction,
            finishTransaction: SurfaceControl.Transaction,
            finishCallback: TransitionFinishCallback,
        ) {
            lastTransitionHandled = transition
            finishCallback.onTransitionFinished(null)
        }
    }

    private fun mockStartPeekAnimation(
        returnValue: Boolean
    ): KArgumentCaptor<TransitionFinishCallback> {
        val captor = argumentCaptor<TransitionFinishCallback>()
        whenever(
                desktopHomeScreenPeekTransitionHandler.startPeekAnimation(
                    transition = eq(TRANSITION),
                    info = any(),
                    startTransaction = any(),
                    finishTransaction = any(),
                    finishCallback = captor.capture(),
                    dispatchRemaining = eq(false),
                )
            )
            .thenReturn(returnValue)
        return captor
    }

    private fun mockDeskSwitchStartAnimation(returnValue: Boolean) {
        whenever(
                deskSwitchTransitionHandler.startAnimation(
                    transition = eq(TRANSITION),
                    info = any(),
                    startTransaction = any(),
                    finishTransaction = any(),
                    finishCallback = any(),
                )
            )
            .thenReturn(returnValue)
    }

    private fun mockSlideInStartAnimation(returnValue: Boolean) {
        whenever(
                slideInFromDeskToFullscreenHandler.startAnimation(
                    transition = eq(TRANSITION),
                    info = any(),
                    startTransaction = any(),
                    finishTransaction = any(),
                    finishCallback = any(),
                )
            )
            .thenReturn(returnValue)
    }

    companion object {
        private val TRANSITION = Binder()
        private val USER_ID_10 = 10
    }
}

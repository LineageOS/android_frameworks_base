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

import android.animation.AnimatorTestRule
import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.content.ComponentName
import android.graphics.Rect
import android.os.Handler
import android.os.IBinder
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_OPEN
import android.view.WindowManager.TRANSIT_TO_BACK
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_HOME_SCREEN_PEEK
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_HOME_SCREEN_UNPEEK
import com.android.internal.jank.InteractionJankMonitor
import com.android.testing.wm.util.ChangeBuilder
import com.android.testing.wm.util.TransitionInfoBuilder
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.desktopwallpaperactivity.DesktopWallpaperActivityTokenProvider
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import java.util.function.Supplier
import kotlin.test.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [DesktopHomeScreenPeekTransitionHandler].
 *
 * Usage: atest WMShellUnitTests:DesktopHomeScreenPeekTransitionHandlerTest
 */
@SmallTest
@RunWithLooper
@RunWith(AndroidTestingRunner::class)
class DesktopHomeScreenPeekTransitionHandlerTest : ShellTestCase() {
    @JvmField @Rule val animatorTestRule = AnimatorTestRule(this)
    private val desktopHomeScreenPeekState = mock<DesktopHomeScreenPeekState>()
    private val mainExecutor = TestShellExecutor()
    private val transitions = mock<Transitions>()
    private val transactionSupplier = mock<Supplier<SurfaceControl.Transaction>>()
    private val transaction = mock<SurfaceControl.Transaction>()
    private val desktopWallpaperActivityTokenProvider =
        mock<DesktopWallpaperActivityTokenProvider>()
    private val interactionJankMonitor = mock<InteractionJankMonitor>()
    private val desksOrganizer = mock<DesksOrganizer>()
    private val userRepositories = mock<DesktopUserRepositories>()
    private val shellController = mock<ShellController>()
    private val handler = mock<Handler>()
    private val shellInit = mock<ShellInit>()

    private lateinit var peekTransitionHandler: DesktopHomeScreenPeekTransitionHandler

    @Before
    fun setUp() {
        whenever(transactionSupplier.get()).thenReturn(transaction)
        stubTransaction(transaction)

        whenever(transitions.startTransition(any(), any(), any())).thenReturn(mock())
        whenever(transitions.dispatchTransition(any(), any(), any(), any(), any(), any()))
            .thenReturn(mock<Transitions.TransitionHandler>())

        whenever(desksOrganizer.getDeskIdFromTaskInfo(any())).thenReturn(DEFAULT_DESK_ID)
        whenever(shellController.currentUserId).thenReturn(0)
        whenever(userRepositories.getProfile(any())).thenReturn(mock())

        peekTransitionHandler =
            DesktopHomeScreenPeekTransitionHandler(
                mContext,
                desktopHomeScreenPeekState,
                mainExecutor,
                transitions,
                transactionSupplier,
                desktopWallpaperActivityTokenProvider,
                interactionJankMonitor,
                desksOrganizer,
                userRepositories,
                shellController,
                handler,
                shellInit,
            )
    }

    private fun stubTransaction(t: SurfaceControl.Transaction) {
        whenever(t.show(any())).thenReturn(t)
        whenever(t.hide(any())).thenReturn(t)
        whenever(t.setLayer(any(), any())).thenReturn(t)
        whenever(t.setAlpha(any(), any())).thenReturn(t)
        whenever(t.setPosition(any(), any(), any())).thenReturn(t)
    }

    @Test
    fun startTransition_startsWct() {
        val wct = mock<WindowContainerTransaction>()

        peekTransitionHandler.startTransition(true, wct)

        verify(transitions).startTransition(eq(TRANSIT_CHANGE), eq(wct), eq(peekTransitionHandler))
    }

    @Test
    fun request_returnsNull() {
        val request = TransitionRequestInfo(TRANSIT_OPEN, null, null)

        val wct = peekTransitionHandler.handleRequest(mock(), request)

        assertNull(wct)
    }

    @Test
    fun startAnimation_peeking_animates() {
        val taskInfo = createDesktopTask(1)
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(1))).thenReturn(true)
        val change = createChange(taskInfo, Rect(0, 0, 100, 100), Rect(50, 0, 150, 100))
        val nonDesktopChange =
            createChange(createDesktopTask(2), Rect(0, 0, 100, 100), Rect(50, 0, 150, 100))
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(2))).thenReturn(false)
        val info =
            TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(change)
                .addChange(nonDesktopChange)
                .build()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()
        val transition = mock<IBinder>()
        peekTransitionHandler.markTransition(transition, isPeek = false)

        val result =
            peekTransitionHandler.startAnimation(
                transition,
                info,
                mockTransaction(),
                mockTransaction(),
                finishCallback,
            )

        assertTrue(result)
        // Simulate completion of delegated transition
        val syncedFinishCbCaptor = argumentCaptor<Transitions.TransitionFinishCallback>()
        verify(transitions)
            .dispatchTransition(any(), any(), any(), any(), syncedFinishCbCaptor.capture(), any())
        syncedFinishCbCaptor.firstValue.onTransitionFinished(null)

        mainExecutor.flushAll()
        animatorTestRule.advanceTimeBy(TIME_MS)

        verify(finishCallback).onTransitionFinished(any())
    }

    @Test
    fun startAnimation_peeking_animatesOnlyLocally() {
        val taskInfo = createDesktopTask(1)
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(1))).thenReturn(true)
        val change = createChange(taskInfo, Rect(0, 0, 100, 100), Rect(50, 0, 150, 100))
        val info = TransitionInfoBuilder(TRANSIT_CHANGE).addChange(change).build()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(any(), any(), any())).thenReturn(transition)
        peekTransitionHandler.startTransition(false, WindowContainerTransaction())

        val result =
            peekTransitionHandler.startAnimation(
                transition,
                info,
                mockTransaction(),
                mockTransaction(),
                finishCallback,
            )

        assertTrue(result)
        mainExecutor.flushAll()
        animatorTestRule.advanceTimeBy(TIME_MS)
        verify(finishCallback).onTransitionFinished(anyOrNull())
    }

    @Test
    fun startAnimation_parallelAnimation_dispatchesAndAnimatesLocally() {
        val taskInfo = createDesktopTask(1)
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(1))).thenReturn(true)
        val nonDesktopChange =
            createChange(createDesktopTask(2), Rect(0, 0, 100, 100), Rect(50, 0, 150, 100))
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(2))).thenReturn(false)
        val change = createChange(taskInfo, Rect(0, 0, 100, 100), Rect(50, 0, 150, 100))
        val info =
            TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(change)
                .addChange(nonDesktopChange)
                .build()
        val startTransaction = mockTransaction()
        val finishTransaction = mockTransaction()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()
        val transition = mock<IBinder>()
        peekTransitionHandler.markTransition(transition, isPeek = true)

        val result =
            peekTransitionHandler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )

        assertTrue(result)
        // Verify we dispatched the transition to continue in parallel
        verify(transitions)
            .dispatchTransition(
                any(),
                any(),
                eq(startTransaction),
                eq(finishTransaction),
                any(),
                any(),
            )
        // Verify local animator started
        assertTrue(mainExecutor.getCallbacks().isNotEmpty())
        mainExecutor.flushAll()
    }

    @Test
    fun startAnimation_noDesktopChanges_delegatesTransition() {
        val info = TransitionInfoBuilder(TRANSIT_CHANGE).build()

        val result =
            peekTransitionHandler.startAnimation(
                mock(),
                info,
                mockTransaction(),
                mockTransaction(),
                mock(),
            )

        assertFalse(result)
    }

    @Test
    fun startAnimation_withNonDesktopTasks_filtersOutNonDesktop() {
        // Active desktop task
        val desktopTaskInfo = createDesktopTask(1)
        val desktopChange =
            createChange(desktopTaskInfo, Rect(0, 0, 100, 100), Rect(50, 0, 150, 100))
        val desktopLeash = desktopChange.leash
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(1))).thenReturn(true)
        // Non-desktop task
        val nonDesktopTaskInfo = createDesktopTask(2)
        val nonDesktopChange =
            createChange(nonDesktopTaskInfo, Rect(0, 0, 100, 100), Rect(50, 0, 150, 100))
        val nonDesktopLeash = nonDesktopChange.leash
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(2))).thenReturn(false)
        // Transition Info
        val info =
            TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(desktopChange)
                .addChange(nonDesktopChange)
                .build()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(any(), any(), any())).thenReturn(transition)
        peekTransitionHandler.startTransition(true, WindowContainerTransaction())

        val result =
            peekTransitionHandler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )
        mainExecutor.flushAll()
        animatorTestRule.advanceTimeBy(TIME_MS)

        assertTrue(result)
        // desktop task was animated
        verify(startTransaction).setPosition(eq(desktopLeash), any(), any())
        verify(finishTransaction).setPosition(eq(desktopLeash), any(), any())
        // non-desktop task was ignored
        verify(startTransaction, never()).setPosition(eq(nonDesktopLeash), any(), any())
        verify(finishTransaction, never()).setPosition(eq(nonDesktopLeash), any(), any())
    }

    @Test
    fun startAnimation_peeking_animatesHomeAndWallpaper() {
        val desktopTaskInfo = createDesktopTask(1)
        val desktopChange =
            createChange(desktopTaskInfo, Rect(0, 0, 100, 100), Rect(50, 0, 150, 100))
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(1))).thenReturn(true)
        val homeTaskInfo =
            TestRunningTaskInfoBuilder().setTaskId(2).setActivityType(ACTIVITY_TYPE_HOME).build()
        val homeChange =
            createChange(homeTaskInfo, Rect(0, 0, 1000, 1000), Rect(0, 0, 1000, 1000)).apply {
                mode = TRANSIT_TO_FRONT
            }
        val wallpaperToken = mock<android.window.WindowContainerToken>()
        whenever(desktopWallpaperActivityTokenProvider.getToken(any())).thenReturn(wallpaperToken)
        val wallpaperTaskInfo =
            TestRunningTaskInfoBuilder().setTaskId(3).setToken(wallpaperToken).build()
        val wallpaperChange = createChange(wallpaperTaskInfo, Rect(), Rect())
        val info =
            TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(desktopChange)
                .addChange(homeChange)
                .addChange(wallpaperChange)
                .build()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(any(), any(), any())).thenReturn(transition)
        peekTransitionHandler.startTransition(true, WindowContainerTransaction())

        val result =
            peekTransitionHandler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )

        assertTrue(result)
        // Assert start states
        verify(startTransaction).setAlpha(eq(homeChange.leash), eq(0f))
        verify(startTransaction).setAlpha(eq(wallpaperChange.leash), eq(1f))
        mainExecutor.flushAll()
        animatorTestRule.advanceTimeBy(TIME_MS)
        // Assert finish states
        verify(finishTransaction).setAlpha(eq(homeChange.leash), eq(1f))
        verify(finishTransaction).setAlpha(eq(wallpaperChange.leash), eq(0f))
        verify(finishCallback).onTransitionFinished(null)
    }

    @Test
    fun startAnimation_unpeeking_animatesHomeAndWallpaper() {
        val desktopTaskInfo = createDesktopTask(1)
        val desktopChange =
            createChange(desktopTaskInfo, Rect(50, 0, 150, 100), Rect(0, 0, 100, 100))
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(1))).thenReturn(true)
        val homeTaskInfo =
            TestRunningTaskInfoBuilder().setTaskId(2).setActivityType(ACTIVITY_TYPE_HOME).build()
        val homeChange =
            createChange(homeTaskInfo, Rect(0, 0, 1000, 1000), Rect(0, 0, 1000, 1000)).apply {
                mode = android.view.WindowManager.TRANSIT_TO_BACK
            }
        val wallpaperToken = mock<android.window.WindowContainerToken>()
        whenever(desktopWallpaperActivityTokenProvider.getToken(any())).thenReturn(wallpaperToken)
        val wallpaperTaskInfo =
            TestRunningTaskInfoBuilder().setTaskId(3).setToken(wallpaperToken).build()
        val wallpaperChange = createChange(wallpaperTaskInfo, Rect(), Rect())
        val info =
            TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(desktopChange)
                .addChange(homeChange)
                .addChange(wallpaperChange)
                .build()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(any(), any(), any())).thenReturn(transition)
        peekTransitionHandler.startTransition(false, WindowContainerTransaction())

        val result =
            peekTransitionHandler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )

        assertTrue(result)
        // Unpeeking: start states
        verify(startTransaction).setAlpha(eq(wallpaperChange.leash), eq(0f))
        mainExecutor.flushAll()
        animatorTestRule.advanceTimeBy(TIME_MS)
        // Assert finish states
        verify(finishTransaction).setAlpha(eq(wallpaperChange.leash), eq(1f))
        verify(finishCallback).onTransitionFinished(null)
    }

    @Test
    fun startAnimation_peeking_multiDisplay_animatesHomeAndWallpaper() {
        val displayId1 = DEFAULT_DISPLAY
        val displayId2 = 1
        val desktopTaskInfo = createDesktopTask(1, displayId = displayId1)
        val desktopChange =
            createChange(
                desktopTaskInfo,
                Rect(0, 0, 100, 100),
                Rect(50, 0, 150, 100),
                displayId = displayId1,
            )
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(1))).thenReturn(true)
        val homeChange0 = createHomeChange(2, displayId1, TRANSIT_TO_FRONT)
        val wallpaperChange0 = createWallpaperChange(3, displayId1)
        val homeChange1 = createHomeChange(4, displayId2, TRANSIT_TO_FRONT)
        val wallpaperChange1 = createWallpaperChange(5, displayId2)
        val info =
            TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(desktopChange)
                .addChange(homeChange0)
                .addChange(wallpaperChange0)
                .addChange(homeChange1)
                .addChange(wallpaperChange1)
                .build()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(any(), any(), any())).thenReturn(transition)
        peekTransitionHandler.startTransition(
            true,
            WindowContainerTransaction(),
            setOf(displayId1, displayId2),
        )

        val result =
            peekTransitionHandler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )

        assertTrue(result)
        verify(startTransaction).setAlpha(eq(homeChange0.leash), eq(0f))
        verify(startTransaction).setAlpha(eq(wallpaperChange0.leash), eq(1f))
        verify(startTransaction).setAlpha(eq(homeChange1.leash), eq(0f))
        verify(startTransaction).setAlpha(eq(wallpaperChange1.leash), eq(1f))
        mainExecutor.flushAll()
        animatorTestRule.advanceTimeBy(TIME_MS)
        verify(finishTransaction).setAlpha(eq(homeChange0.leash), eq(1f))
        verify(finishTransaction).setAlpha(eq(wallpaperChange0.leash), eq(0f))
        verify(finishTransaction).setAlpha(eq(homeChange1.leash), eq(1f))
        verify(finishTransaction).setAlpha(eq(wallpaperChange1.leash), eq(0f))
        verify(finishCallback).onTransitionFinished(null)
    }

    @Test
    fun startAnimation_unpeeking_multiDisplay_animatesHomeAndWallpaper() {
        val displayId1 = DEFAULT_DISPLAY
        val displayId2 = 1
        val desktopTaskInfo = createDesktopTask(1, displayId = displayId1)
        val desktopChange =
            createChange(
                desktopTaskInfo,
                Rect(50, 0, 150, 100),
                Rect(0, 0, 100, 100),
                displayId = displayId1,
            )
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(1))).thenReturn(true)
        val homeChange0 = createHomeChange(2, displayId1, TRANSIT_TO_BACK)
        val wallpaperChange0 = createWallpaperChange(3, displayId1)
        val homeChange1 = createHomeChange(4, displayId2, TRANSIT_TO_BACK)
        val wallpaperChange1 = createWallpaperChange(5, displayId2)
        val info =
            TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(desktopChange)
                .addChange(homeChange0)
                .addChange(wallpaperChange0)
                .addChange(homeChange1)
                .addChange(wallpaperChange1)
                .build()
        val finishCallback = mock<Transitions.TransitionFinishCallback>()
        val startTransaction = mock<SurfaceControl.Transaction>()
        val finishTransaction = mock<SurfaceControl.Transaction>()
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(any(), any(), any())).thenReturn(transition)
        peekTransitionHandler.startTransition(
            false,
            WindowContainerTransaction(),
            setOf(displayId1, displayId2),
        )

        val result =
            peekTransitionHandler.startAnimation(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback,
            )

        assertTrue(result)
        verify(startTransaction).setAlpha(eq(wallpaperChange0.leash), eq(0f))
        verify(startTransaction).setAlpha(eq(wallpaperChange1.leash), eq(0f))
        mainExecutor.flushAll()
        animatorTestRule.advanceTimeBy(TIME_MS)
        verify(finishTransaction).setAlpha(eq(wallpaperChange0.leash), eq(1f))
        verify(finishTransaction).setAlpha(eq(wallpaperChange1.leash), eq(1f))
        verify(finishCallback).onTransitionFinished(null)
    }

    @Test
    fun startAnimation_unpeekingWithLaunch_setsCorrectZOrderAndReparenting() {
        val desktopRootLeash = mock<SurfaceControl>()
        val launchedRootLeash = mock<SurfaceControl>()
        val desktopChange = createChange(createDesktopTask(1), displayId = 1)
        val homeChange =
            createChange(
                TestRunningTaskInfoBuilder()
                    .setTaskId(2)
                    .setActivityType(ACTIVITY_TYPE_HOME)
                    .build(),
                mode = TRANSIT_TO_FRONT,
                displayId = 1,
            )
        val launchedChange = createChange(createDesktopTask(3), mode = TRANSIT_OPEN, displayId = 2)
        val info =
            TransitionInfo(TRANSIT_CHANGE, 0).apply {
                addRoot(TransitionInfo.Root(1, desktopRootLeash, 0, 0))
                addRoot(TransitionInfo.Root(2, launchedRootLeash, 0, 0))
                addChange(desktopChange)
                addChange(homeChange)
                addChange(launchedChange)
            }
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(1))).thenReturn(true)
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(2))).thenReturn(false)
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(3))).thenReturn(false)
        val startTransaction = mockTransaction()
        val transition = mock<IBinder>()
        peekTransitionHandler.markTransition(transition, isPeek = false)

        peekTransitionHandler.startAnimation(
            transition,
            info,
            startTransaction,
            mockTransaction(),
            mock(),
        )

        verify(startTransaction).setLayer(eq(homeChange.leash), eq(-2))
        verify(startTransaction).setLayer(eq(desktopChange.leash), eq(-1))
        // Launched task should be reparented to desktopRootLeash and have high layer.
        verify(startTransaction).reparent(eq(launchedChange.leash), eq(desktopRootLeash))
        verify(startTransaction).setLayer(eq(launchedChange.leash), eq(0))
    }

    @Test
    fun startAnimation_unpeeking_usesStoredPeekedBoundsAsStart() {
        val taskId = 1
        val taskInfo = createDesktopTask(taskId)
        val incorrectStartBounds = Rect(200, 200, 400, 400)
        val storedPeekedBounds = Rect(800, 0, 1000, 200)
        val endBounds = Rect(100, 100, 300, 300)
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(taskId))).thenReturn(true)
        whenever(desktopHomeScreenPeekState.getPeekedBoundsForTask(any(), eq(taskId)))
            .thenReturn(storedPeekedBounds)
        val change = createChange(taskInfo, incorrectStartBounds, endBounds)
        val info = TransitionInfoBuilder(TRANSIT_CHANGE).addChange(change).build()
        val startTransaction = mockTransaction()
        val finishTransaction = mockTransaction()
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(any(), any(), any())).thenReturn(transition)
        peekTransitionHandler.startTransition(false, WindowContainerTransaction())

        peekTransitionHandler.startAnimation(
            transition,
            info,
            startTransaction,
            finishTransaction,
            mock(),
        )

        verify(startTransaction)
            .setPosition(
                eq(change.leash),
                eq(storedPeekedBounds.left.toFloat()),
                eq(storedPeekedBounds.top.toFloat()),
            )
        verify(finishTransaction)
            .setPosition(
                eq(change.leash),
                eq(endBounds.left.toFloat()),
                eq(endBounds.top.toFloat()),
            )
        mainExecutor.flushAll()
        verify(transaction)
            .setPosition(
                eq(change.leash),
                eq(storedPeekedBounds.left.toFloat()),
                eq(storedPeekedBounds.top.toFloat()),
            )
    }

    @Test
    fun startAnimation_peek_interactionJankMonitor() {
        val desktopTaskInfo = createDesktopTask(1)
        val desktopChange =
            createChange(desktopTaskInfo, Rect(0, 0, 100, 100), Rect(50, 0, 150, 100))
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(1))).thenReturn(true)
        val info = TransitionInfoBuilder(TRANSIT_CHANGE).addChange(desktopChange).build()
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(any(), any(), any())).thenReturn(transition)
        peekTransitionHandler.startTransition(true, WindowContainerTransaction())

        peekTransitionHandler.startAnimation(
            transition,
            info,
            mockTransaction(),
            mockTransaction(),
            mock(),
        )
        mainExecutor.flushAll()

        verify(interactionJankMonitor).begin(any())
        animatorTestRule.advanceTimeBy(TIME_MS)
        verify(interactionJankMonitor).end(eq(CUJ_DESKTOP_MODE_HOME_SCREEN_PEEK))
    }

    @Test
    fun startAnimation_unpeek_interactionJankMonitor() {
        val desktopTaskInfo = createDesktopTask(1)
        val desktopChange =
            createChange(desktopTaskInfo, Rect(50, 0, 150, 100), Rect(0, 0, 100, 100))
        whenever(desktopHomeScreenPeekState.isTaskPeeked(any(), eq(1))).thenReturn(true)
        val info = TransitionInfoBuilder(TRANSIT_CHANGE).addChange(desktopChange).build()
        val transition = mock<IBinder>()
        whenever(transitions.startTransition(any(), any(), any())).thenReturn(transition)
        peekTransitionHandler.startTransition(false, WindowContainerTransaction())

        peekTransitionHandler.startAnimation(
            transition,
            info,
            mockTransaction(),
            mockTransaction(),
            mock(),
        )
        mainExecutor.flushAll()

        verify(interactionJankMonitor).begin(any())
        animatorTestRule.advanceTimeBy(TIME_MS)
        verify(interactionJankMonitor).end(eq(CUJ_DESKTOP_MODE_HOME_SCREEN_UNPEEK))
    }

    private fun mockTransaction(): SurfaceControl.Transaction {
        val t = mock<SurfaceControl.Transaction>()
        stubTransaction(t)
        return t
    }

    private fun createDesktopTask(id: Int, displayId: Int = DEFAULT_DISPLAY): RunningTaskInfo {
        return TestRunningTaskInfoBuilder()
            .setTaskId(id)
            .setWindowingMode(WINDOWING_MODE_FREEFORM)
            .setVisible(true)
            .setDisplayId(displayId)
            .setBaseActivity(ComponentName("com.example", "DesktopActivity"))
            .build()
    }

    private fun createChange(
        taskInfo: RunningTaskInfo,
        startBounds: Rect = Rect(),
        endBounds: Rect = Rect(),
        mode: Int = TRANSIT_CHANGE,
        displayId: Int = 1,
    ): TransitionInfo.Change =
        ChangeBuilder(taskInfo, mode).build().apply {
            startAbsBounds.set(startBounds)
            endAbsBounds.set(endBounds)
            setDisplayId(displayId, displayId)
        }

    private fun createHomeChange(
        id: Int,
        displayId: Int = DEFAULT_DISPLAY,
        transitionMode: Int = TRANSIT_TO_FRONT,
    ): TransitionInfo.Change {
        val taskInfo =
            TestRunningTaskInfoBuilder()
                .setTaskId(id)
                .setActivityType(ACTIVITY_TYPE_HOME)
                .setDisplayId(displayId)
                .build()
        return createChange(
                taskInfo,
                Rect(0, 0, 1000, 1000),
                Rect(0, 0, 1000, 1000),
                displayId = displayId,
            )
            .apply { mode = transitionMode }
    }

    private fun createWallpaperChange(
        id: Int,
        displayId: Int = DEFAULT_DISPLAY,
    ): TransitionInfo.Change {
        val wallpaperToken = mock<android.window.WindowContainerToken>()
        whenever(desktopWallpaperActivityTokenProvider.getToken(displayId))
            .thenReturn(wallpaperToken)
        val taskInfo =
            TestRunningTaskInfoBuilder()
                .setTaskId(id)
                .setToken(wallpaperToken)
                .setDisplayId(displayId)
                .build()
        return createChange(taskInfo, Rect(), Rect(), displayId = displayId)
    }

    private companion object {
        private const val TIME_MS = 500L
        private const val DEFAULT_DESK_ID = 0
    }
}

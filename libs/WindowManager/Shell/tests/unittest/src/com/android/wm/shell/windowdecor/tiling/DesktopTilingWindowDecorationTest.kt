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
package com.android.wm.shell.windowdecor.tiling

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Rect
import android.os.IBinder
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_PIP
import android.view.WindowManager.TRANSIT_TO_BACK
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.window.TransitionInfo
import android.window.TransitionInfo.Change
import android.window.WindowContainerTransaction
import androidx.test.annotation.UiThreadTest
import androidx.test.filters.SmallTest
import com.android.internal.jank.InteractionJankMonitor
import com.android.wm.shell.R
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.SyncTransactionQueue
import com.android.wm.shell.desktopmode.DesktopModeEventLogger
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.ResizeTrigger
import com.android.wm.shell.desktopmode.DesktopScrimController
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFreeformTask
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createPinnedTask
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.ReturnToDragStartAnimator
import com.android.wm.shell.desktopmode.ToggleResizeDesktopTaskTransitionHandler
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekState
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.transition.FocusTransitionObserver
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.transition.Transitions.TRANSIT_END_RECENTS_TRANSITION
import com.android.wm.shell.transition.Transitions.TRANSIT_MINIMIZE
import com.android.wm.shell.transition.Transitions.TRANSIT_START_RECENTS_TRANSITION
import com.android.wm.shell.windowdecor.WindowDecorationWrapper
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader
import com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry
import com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.DisabledEdge
import com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.DisabledEdge.NONE
import com.android.wm.shell.windowdecor.tiling.DesktopTilingWindowDecoration.AppResizingHelper
import com.android.wm.shell.windowdecor.tiling.DesktopTilingWindowDecorationTest.TaskState.MINIMIZED
import com.android.wm.shell.windowdecor.tiling.DesktopTilingWindowDecorationTest.TaskState.REMOVED
import com.android.wm.shell.windowdecor.tiling.DesktopTilingWindowDecorationTest.TaskState.VISIBLE
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainCoroutineDispatcher
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Captor
import org.mockito.Mockito.reset
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.capture
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidTestingRunner::class)
class DesktopTilingWindowDecorationTest : ShellTestCase() {

    private val context: Context = mock()

    private val syncQueue: SyncTransactionQueue = mock()

    private val displayController: DisplayController = mock()
    private val displayId: Int = 0
    private val deskId: Int = 0
    private val rootTdaOrganizer: RootTaskDisplayAreaOrganizer = mock()

    private val transitions: Transitions = mock()

    private val shellTaskOrganizer: ShellTaskOrganizer = mock()

    private val toggleResizeDesktopTaskTransitionHandler: ToggleResizeDesktopTaskTransitionHandler =
        mock()

    private val returnToDragStartAnimator: ReturnToDragStartAnimator = mock()

    private val windowDecoration: WindowDecorationWrapper = mock()

    private val displayLayout: DisplayLayout = mock()

    private val resources: Resources = mock()
    private val taskSurface: SurfaceControl = mock()
    private val transaction: SurfaceControl.Transaction = mock()
    private val tiledTaskHelper: AppResizingHelper = mock()
    private val transition: IBinder = mock()
    private val info: TransitionInfo = mock()
    private val finishCallback: Transitions.TransitionFinishCallback = mock()
    private val userRepositories: DesktopUserRepositories = mock()
    private val desktopModeEventLogger: DesktopModeEventLogger = mock()
    private val desktopTilingDividerWindowManager: DesktopTilingDividerWindowManager = mock()
    private val motionEvent: MotionEvent = mock()
    private val desktopRepository: DesktopRepository = mock()
    private val mainDispatcher: MainCoroutineDispatcher = mock()
    private val mainScope: CoroutineScope = mock()
    private val bgScope: CoroutineScope = mock()
    private val taskResourceLoader: WindowDecorTaskResourceLoader = mock()
    private val focusTransitionObserver: FocusTransitionObserver = mock()
    private val shellController: ShellController = mock()
    private val decorThemeUtilFactory: DecorThemeUtil.Factory = mock()
    private val mainExecutor: ShellExecutor = mock()
    private val configuration: Configuration = mock()
    private val jankMonitor: InteractionJankMonitor = mock()
    private val desksOrganizer: DesksOrganizer = mock()
    private val desktopScrimController: DesktopScrimController = mock()
    private lateinit var tilingDecoration: DesktopTilingWindowDecoration
    private lateinit var desktopState: FakeDesktopState

    private val split_divider_width = 10

    @Captor private lateinit var wctCaptor: ArgumentCaptor<WindowContainerTransaction>
    @Captor private lateinit var callbackCaptor: ArgumentCaptor<(() -> Unit)>

    @Before
    fun setUp() {
        desktopState = FakeDesktopState()
        desktopState.canEnterDesktopMode = true
        tilingDecoration =
            DesktopTilingWindowDecoration(
                context,
                mainDispatcher,
                mainScope,
                bgScope,
                syncQueue,
                displayController,
                taskResourceLoader,
                displayId,
                deskId,
                rootTdaOrganizer,
                transitions,
                shellTaskOrganizer,
                toggleResizeDesktopTaskTransitionHandler,
                returnToDragStartAnimator,
                userRepositories,
                desktopModeEventLogger,
                focusTransitionObserver,
                mainExecutor,
                desktopState,
                shellController,
                jankMonitor,
                decorThemeUtilFactory = decorThemeUtilFactory,
                desksOrganizer = desksOrganizer,
                desktopScrimController = desktopScrimController,
            )
        whenever(context.createContextAsUser(any(), any())).thenReturn(context)
        whenever(userRepositories.current).thenReturn(desktopRepository)
        whenever(shellController.lastConfiguration).thenReturn(configuration)
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_USE_DIVIDER_BAR_SIGNAL)
    fun showDividerBar_notifiesScrimController() {
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager
        tilingDecoration.showDividerBar(false)
        verify(desktopScrimController).onTilingDividerBarStateChanged(displayId, isVisible = true)
    }

    @Test
    @DisableFlags(com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_USE_DIVIDER_BAR_SIGNAL)
    fun showDividerBar_flagDisabled_doesNotNotifyScrimController() {
        tilingDecoration.showDividerBar(false)
        verify(desktopScrimController, never()).onTilingDividerBarStateChanged(any(), any())
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_USE_DIVIDER_BAR_SIGNAL)
    fun hideDividerBar_notifiesScrimController() {
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager
        tilingDecoration.hideDividerBar()
        verify(desktopScrimController).onTilingDividerBarStateChanged(displayId, isVisible = false)
    }

    @Test
    @DisableFlags(com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_USE_DIVIDER_BAR_SIGNAL)
    fun hideDividerBar_flagDisabled_doesNotNotifyScrimController() {
        tilingDecoration.hideDividerBar()
        verify(desktopScrimController, never()).onTilingDividerBarStateChanged(any(), any())
    }

    @Test
    fun taskTiled_toCorrectBounds_leftTile() {
        val task1 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(displayController.getDisplayContext(any())).thenReturn(context)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)

        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        verify(toggleResizeDesktopTaskTransitionHandler)
            .startTransition(capture(wctCaptor), any(), any(), any(), eq(true), anyOrNull())
        for (change in wctCaptor.value.changes) {
            val bounds = change.value.configuration.windowConfiguration.bounds
            val leftBounds = getDefaultLeftTaskBounds()
            assertRectEqual(bounds, leftBounds)
        }
    }

    @Test
    @UiThreadTest
    fun dividerWidthCorrect_afterDpiChange() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayController.getDisplayContext(any())).thenReturn(context)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(userRepositories.current.isVisibleTask(eq(task1.taskId))).thenReturn(true)
        whenever(userRepositories.current.isVisibleTask(eq(task2.taskId))).thenReturn(true)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)
        whenever(focusTransitionObserver.isFocusedOnDisplay(task1)).thenReturn(true)
        task1.isFocused = true

        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.isTilingManagerInitialised = true
        whenever(resources.getDimensionPixelSize(any())).thenReturn(3 * split_divider_width)
        assertThrows(NullPointerException::class.java) {
            tilingDecoration.onDisplayLayoutChanged(configuration, STABLE_BOUNDS_MOCK, 1.0)
        }
        assertThat(tilingDecoration.getDividerBounds().width()).isEqualTo(3 * split_divider_width)
    }

    @Test
    fun taskTiled_toCorrectBounds_rightTile() {
        // Setup
        val task1 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(displayController.getDisplayContext(any())).thenReturn(context)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)

        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        verify(toggleResizeDesktopTaskTransitionHandler)
            .startTransition(capture(wctCaptor), any(), any(), any(), eq(true), anyOrNull())
        for (change in wctCaptor.value.changes) {
            val bounds = change.value.configuration.windowConfiguration.bounds
            val leftBounds = getDefaultRightTaskBounds()
            assertRectEqual(bounds, leftBounds)
        }
    }

    @Test
    fun taskTiled_notAnimated_whenTilingPositionNotChange() {
        val task1 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayController.getDisplayContext(any())).thenReturn(context)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)

        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        task1.configuration.windowConfiguration.setBounds(getDefaultLeftTaskBounds())
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            NON_STABLE_BOUNDS_MOCK,
            destinationBoundsOverride = null,
        )

        verify(toggleResizeDesktopTaskTransitionHandler, times(1))
            .startTransition(capture(wctCaptor), any(), any(), any(), eq(true), anyOrNull())
        verify(returnToDragStartAnimator, times(1)).start(any(), any(), any(), any(), any())
        for (change in wctCaptor.value.changes) {
            val bounds = change.value.configuration.windowConfiguration.bounds
            val leftBounds = getDefaultLeftTaskBounds()
            assertRectEqual(bounds, leftBounds)
        }
    }

    @Test
    fun taskNotTiled_notBroughtToFront_tilingNotInitialised() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)

        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        assertThat(tilingDecoration.moveTiledPairToFront(task2.taskId, false)).isFalse()
        verify(transitions, never()).startTransition(any(), any(), any())
    }

    @Test
    fun taskNotTiled_notBroughtToFront_taskNotTiled() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val task3 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)

        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        assertThat(tilingDecoration.moveTiledPairToFront(task3.taskId, false)).isFalse()
        verify(transitions, never()).startTransition(any(), any(), any())
    }

    @Test
    @UiThreadTest
    fun taskTiled_broughtToFront_alreadyInFrontStillReorder() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayController.getDisplayContext(any())).thenReturn(mContext)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(userRepositories.current.isVisibleTask(eq(task1.taskId))).thenReturn(true)
        whenever(userRepositories.current.isVisibleTask(eq(task2.taskId))).thenReturn(true)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)

        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        verify(toggleResizeDesktopTaskTransitionHandler, times(2))
            .startTransition(
                capture(wctCaptor),
                any(),
                any(),
                capture(callbackCaptor),
                eq(true),
                anyOrNull(),
            )
        (callbackCaptor.value).invoke()
        // Ensures tiling isn't brought to front if tasks aren't focused, for example when
        // initializing tiling from persistence.
        verify(transitions, never()).startTransition(eq(TRANSIT_TO_FRONT), any(), eq(null))

        whenever(focusTransitionObserver.isFocusedOnDisplay(task1)).thenReturn(true)
        task1.isFocused = true

        assertThat(tilingDecoration.moveTiledPairToFront(task1.taskId, isFocusedOnDisplay = true))
            .isTrue()
        verify(transitions, times(1)).startTransition(eq(TRANSIT_TO_FRONT), any(), eq(null))
    }

    @Test
    @UiThreadTest
    fun taskTiled_broughtToFront_uponTilingFocusedTasks() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayController.getDisplayContext(any())).thenReturn(mContext)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(userRepositories.current.isVisibleTask(eq(task1.taskId))).thenReturn(true)
        whenever(userRepositories.current.isVisibleTask(eq(task2.taskId))).thenReturn(true)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)
        whenever(focusTransitionObserver.isFocusedOnDisplay(task1)).thenReturn(true)
        whenever(focusTransitionObserver.isFocusedOnDisplay(task2)).thenReturn(true)
        task1.isFocused = true
        task2.isFocused = true

        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        verify(toggleResizeDesktopTaskTransitionHandler, times(2))
            .startTransition(
                capture(wctCaptor),
                any(),
                any(),
                capture(callbackCaptor),
                eq(true),
                anyOrNull(),
            )
        (callbackCaptor.value).invoke()

        verify(transitions, times(1)).startTransition(eq(TRANSIT_TO_FRONT), any(), eq(null))
    }

    @Test
    @UiThreadTest
    fun taskTiled_broughtToFront_bringToFront() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val task3 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)
        whenever(userRepositories.current.isVisibleTask(any())).thenReturn(true)
        whenever(displayController.getDisplayContext(any())).thenReturn(mContext)
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        whenever(focusTransitionObserver.isFocusedOnDisplay(task1)).thenReturn(true)
        whenever(focusTransitionObserver.isFocusedOnDisplay(task3)).thenReturn(true)
        task1.isFocused = true
        task3.isFocused = true
        verify(toggleResizeDesktopTaskTransitionHandler, times(2))
            .startTransition(
                capture(wctCaptor),
                any(),
                any(),
                capture(callbackCaptor),
                eq(true),
                anyOrNull(),
            )
        (callbackCaptor.value).invoke()

        assertThat(tilingDecoration.moveTiledPairToFront(task3.taskId, true)).isFalse()
        assertThat(tilingDecoration.moveTiledPairToFront(task1.taskId, true)).isTrue()
        verify(transitions, times(1)).startTransition(eq(TRANSIT_TO_FRONT), any(), eq(null))
    }

    @Test
    @UiThreadTest
    fun taskTiled_broughtToFront_taskInfoNotUpdated_bringToFront() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val task3 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)
        whenever(userRepositories.current.isVisibleTask(any())).thenReturn(true)
        whenever(displayController.getDisplayContext(any())).thenReturn(mContext)
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        verify(toggleResizeDesktopTaskTransitionHandler, times(2))
            .startTransition(
                capture(wctCaptor),
                any(),
                any(),
                capture(callbackCaptor),
                eq(true),
                anyOrNull(),
            )
        (callbackCaptor.value).invoke()

        assertThat(tilingDecoration.moveTiledPairToFront(task3.taskId, isFocusedOnDisplay = true))
            .isFalse()
        assertThat(tilingDecoration.moveTiledPairToFront(task1.taskId, isFocusedOnDisplay = true))
            .isTrue()
        verify(transitions, times(1)).startTransition(eq(TRANSIT_TO_FRONT), any(), eq(null))
    }

    @Test
    fun taskTiledTasks_NotResized_BeforeTouchEndArrival() {
        // Setup
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(windowDecoration.taskInfo).thenReturn(task1)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)
        whenever(taskSurface.isValid).thenReturn(true)
        task1.minWidth = 0
        task1.minHeight = 0
        task1.defaultMinSize = 0
        whenever(resources.getDimensionPixelSize(R.dimen.desktop_mode_minimum_window_width))
            .thenReturn(0)
        initTiledTaskHelperMock(task1)
        whenever(windowDecoration.decorWindowContext).thenReturn(context)
        whenever(resources.getBoolean(any())).thenReturn(true)

        // Act
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper
        tilingDecoration.rightTaskResizingHelper = tiledTaskHelper
        tilingDecoration.onDividerHandleMoved(BOUNDS, transaction)

        // Assert
        verify(transaction, times(1)).apply()
        // Show should be called twice for each tiled app, to show the veil and the icon for each
        // of them.
        verify(tiledTaskHelper, times(2)).showVeil(any())

        // Move again
        tilingDecoration.onDividerHandleMoved(BOUNDS, transaction)
        verify(tiledTaskHelper, times(2)).updateVeil(any())
        verify(transitions, never()).startTransition(any(), any(), any())

        // End moving, no startTransition because bounds did not change.
        tiledTaskHelper.newBounds.set(BOUNDS)
        tilingDecoration.onDividerHandleDragEnd(BOUNDS, transaction, motionEvent)
        verify(tiledTaskHelper, times(2)).hideVeil()
        verify(transitions, never()).startTransition(any(), any(), any())

        // Move then end again with bounds changing to ensure startTransition is called.
        tilingDecoration.onDividerHandleMoved(BOUNDS, transaction)
        tilingDecoration.onDividerHandleDragEnd(BOUNDS, transaction, motionEvent)
        verify(transitions, times(1))
            .startTransition(eq(TRANSIT_CHANGE), any(), eq(tilingDecoration))
        // No hide veil until start animation is called.
        verify(tiledTaskHelper, times(2)).hideVeil()

        tilingDecoration.startAnimation(transition, info, transaction, transaction, finishCallback)
        // the startAnimation function should hide the veils.
        verify(tiledTaskHelper, times(4)).hideVeil()
    }

    @Test
    fun startAnimation_setsWindowCropForAllChanges() {
        // This test verifies that when startAnimation is called, it iterates through all
        // changes in the TransitionInfo and applies a window crop based on the endAbsBounds
        // of each change. This is important for ensuring all surfaces, not just the tiled
        // task surfaces, are correctly sized at the end of the animation.

        // Setup: Ensure tiling is initialized with two tasks so that startAnimation doesn't
        // return early.
        val leftTask = createVisibleTask()
        val rightTask = createVisibleTask()
        val leftTaskHelper: AppResizingHelper = mock()
        val rightTaskHelper: AppResizingHelper = mock()
        whenever(leftTaskHelper.taskInfo).thenReturn(leftTask)
        whenever(rightTaskHelper.taskInfo).thenReturn(rightTask)
        tilingDecoration.leftTaskResizingHelper = leftTaskHelper
        tilingDecoration.rightTaskResizingHelper = rightTaskHelper

        // Setup: Create mock transactions and a finish callback.
        val startTransaction: SurfaceControl.Transaction = mock()
        val finishTransaction: SurfaceControl.Transaction = mock()
        val finishCallback: Transitions.TransitionFinishCallback = mock()

        // Setup: Create a transition info with multiple mocked changes.
        // The Change object's endAbsBounds is a 'val', so we must mock the Change object
        // itself to control the value returned by endAbsBounds for the test.
        val transitionInfo = TransitionInfo(TRANSIT_CHANGE, 0)

        val change1 = mock<Change>()
        val change1Leash = mock<SurfaceControl>()
        val change1EndBounds = Rect(0, 0, 100, 200)
        whenever(change1.leash).thenReturn(change1Leash)
        whenever(change1.endAbsBounds).thenReturn(change1EndBounds)
        transitionInfo.addChange(change1)

        val change2 = mock<Change>()
        val change2Leash = mock<SurfaceControl>()
        val change2EndBounds = Rect(100, 0, 200, 200)
        whenever(change2.leash).thenReturn(change2Leash)
        whenever(change2.endAbsBounds).thenReturn(change2EndBounds)
        transitionInfo.addChange(change2)

        // Action: Call the method under test.
        val result =
            tilingDecoration.startAnimation(
                transition,
                transitionInfo,
                startTransaction,
                finishTransaction,
                finishCallback,
            )

        // Assertions: The method should handle the transition and return true.
        assertThat(result).isTrue()

        // Verify window crop is set correctly for the first change on both transactions.
        verify(startTransaction)
            .setWindowCrop(
                eq(change1Leash),
                eq(change1EndBounds.width()),
                eq(change1EndBounds.height()),
            )
        verify(finishTransaction)
            .setWindowCrop(
                eq(change1Leash),
                eq(change1EndBounds.width()),
                eq(change1EndBounds.height()),
            )

        // Verify window crop is set correctly for the second change on both transactions.
        verify(startTransaction)
            .setWindowCrop(
                eq(change2Leash),
                eq(change2EndBounds.width()),
                eq(change2EndBounds.height()),
            )
        verify(finishTransaction)
            .setWindowCrop(
                eq(change2Leash),
                eq(change2EndBounds.width()),
                eq(change2EndBounds.height()),
            )

        // Verify other expected side effects of the animation start.
        verify(startTransaction).apply()
        verify(leftTaskHelper).hideVeil()
        verify(rightTaskHelper).hideVeil()
        verify(finishCallback).onTransitionFinished(null)
    }

    @Test
    fun tiledTasksResizedUsingDividerHandle_shouldLogResizingEvents() {
        // Setup
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(windowDecoration.taskInfo).thenReturn(task1)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)
        whenever(taskSurface.isValid).thenReturn(true)
        task1.minWidth = 0
        task1.minHeight = 0
        task1.defaultMinSize = 0
        whenever(resources.getDimensionPixelSize(R.dimen.desktop_mode_minimum_window_width))
            .thenReturn(0)
        initTiledTaskHelperMock(task1)
        whenever(windowDecoration.decorWindowContext).thenReturn(context)
        whenever(resources.getBoolean(any())).thenReturn(true)

        // Act
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper
        tilingDecoration.rightTaskResizingHelper = tiledTaskHelper
        tilingDecoration.onDividerHandleDragStart(motionEvent)
        // Log start event for task1 and task2, but the tasks are the same in
        // this test, so we verify the same log twice.
        verify(desktopModeEventLogger, times(2))
            .logTaskResizingStarted(
                ResizeTrigger.TILING_DIVIDER,
                DesktopModeEventLogger.Companion.InputMethod.UNKNOWN_INPUT_METHOD,
                task1,
                BOUNDS.width() / 2,
                BOUNDS.height(),
                displayController,
                deskId,
            )

        tilingDecoration.onDividerHandleMoved(BOUNDS, transaction)
        tilingDecoration.onDividerHandleDragEnd(BOUNDS, transaction, motionEvent)
        // Log end event for task1 and task2, but the tasks are the same in
        // this test, so we verify the same log twice.
        verify(desktopModeEventLogger, times(2))
            .logTaskResizingEnded(
                ResizeTrigger.TILING_DIVIDER,
                DesktopModeEventLogger.Companion.InputMethod.UNKNOWN_INPUT_METHOD,
                task1,
                BOUNDS.width(),
                BOUNDS.height(),
                displayController,
                deskId,
            )
    }

    @Test
    fun taskTiled_shouldBeRemoved_whenTileBroken() {
        val task1 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper

        tilingDecoration.removeTaskIfTiled(task1.taskId)

        assertThat(tilingDecoration.leftTaskResizingHelper).isNull()
        verify(windowDecoration, times(1)).removeDragResizeListener(any())
        verify(windowDecoration, times(1))
            .updateDisabledResizingEdge(eq(DragResizeWindowGeometry.DisabledEdge.NONE), eq(false))
        verify(tiledTaskHelper, times(1)).dispose()
    }

    @Test
    fun taskTiled_shouldBeRemoved_whenEnteringPip() {
        val task1 = createPipTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper
        val changeInfo = createPipChangeTransition(task1)
        tilingDecoration.onTransitionReady(
            transition = mock(),
            info = changeInfo,
            startTransaction = mock(),
            finishTransaction = mock(),
        )

        assertThat(tilingDecoration.leftTaskResizingHelper).isNull()
        verify(tiledTaskHelper, times(1)).dispose()
    }

    @Test
    fun tilingDivider_shouldBeShown_whenTiledTasksBecomeVisible() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val additionalTaskHelper: AppResizingHelper = mock()
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        whenever(additionalTaskHelper.taskInfo).thenReturn(task2)
        whenever(additionalTaskHelper.windowDecoration).thenReturn(windowDecoration)

        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper
        tilingDecoration.rightTaskResizingHelper = additionalTaskHelper
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager
        val changeInfo = createTransitFrontTransition(task1, task2)
        tilingDecoration.onTransitionReady(
            transition = mock(),
            info = changeInfo,
            startTransaction = mock(),
            finishTransaction = mock(),
        )

        verify(desktopTilingDividerWindowManager, times(1)).showDividerBar(equals(false))
    }

    @Test
    @UiThreadTest
    fun transitToFront_onExplodedViewTransitionReady() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayController.getDisplayContext(any())).thenReturn(mContext)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(userRepositories.current.isVisibleTask(eq(task1.taskId))).thenReturn(true)
        whenever(userRepositories.current.isVisibleTask(eq(task2.taskId))).thenReturn(true)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)

        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        verify(toggleResizeDesktopTaskTransitionHandler, times(2))
            .startTransition(
                capture(wctCaptor),
                any(),
                any(),
                capture(callbackCaptor),
                eq(true),
                anyOrNull(),
            )
        (callbackCaptor.value).invoke()

        val changeInfo = createTransitRecentsEnds()
        whenever(focusTransitionObserver.isFocusedOnDisplay(task1)).thenReturn(true)
        task1.isFocused = true
        tilingDecoration.explodedViewTopTaskId = task1.taskId
        tilingDecoration.isTilingManagerInitialised = true
        tilingDecoration.onTransitionReady(
            transition = mock(),
            info = changeInfo,
            startTransaction = mock(),
            finishTransaction = mock(),
        )

        verify(transitions, times(1)).startTransition(eq(TRANSIT_TO_FRONT), any(), eq(null))
        assertThat(tilingDecoration.explodedViewTopTaskId).isNull()
    }

    fun themeChange_notifiesTilingManager() {
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager
        tilingDecoration.onThemeChanged()

        verify(desktopTilingDividerWindowManager, times(1)).onThemeChange()
    }

    fun uiModeChange_notifiesTilingManager() {
        whenever(configuration.uiMode).thenReturn(Configuration.UI_MODE_NIGHT_YES)
        val newConfig: Configuration = mock()
        whenever(configuration.uiMode).thenReturn(-1)
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager
        tilingDecoration.isTilingManagerInitialised = true
        tilingDecoration.onDisplayConfigurationChanged(displayId, newConfig)
        verify(desktopTilingDividerWindowManager, times(1)).onThemeChange()
    }

    // Construction of a tiling divider with null config expects a null pointer here
    // which is a sign a new divider is being created due to dpi changes.
    @Test
    fun tilingDividerDestroyed_whenDpiChanges() {
        val task1 = createVisibleTask()
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(displayController.getDisplayContext(any())).thenReturn(context)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)

        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager
        tilingDecoration.isTilingManagerInitialised = true
        assertThrows(NullPointerException::class.java) {
            tilingDecoration.onDisplayLayoutChanged(configuration, STABLE_BOUNDS_MOCK, 1.0)
        }
    }

    @Test
    fun showDividerWithFadeIn_afterRecentsTransition() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val additionalTaskHelper: AppResizingHelper = mock()
        val manager = desktopTilingDividerWindowManager
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        whenever(additionalTaskHelper.taskInfo).thenReturn(task2)
        whenever(additionalTaskHelper.windowDecoration).thenReturn(windowDecoration)

        tilingDecoration.apply {
            leftTaskResizingHelper = tiledTaskHelper
            rightTaskResizingHelper = additionalTaskHelper
            this.desktopTilingDividerWindowManager = manager
            isTilingManagerInitialised = true
        }
        val changeInfoWithRecents =
            createTransitFrontTransition(task1, task2, TRANSIT_START_RECENTS_TRANSITION)
        tilingDecoration.onTransitionReady(
            transition = mock(),
            info = changeInfoWithRecents,
            startTransaction = mock(),
            finishTransaction = mock(),
        )

        verify(desktopTilingDividerWindowManager, times(1)).hideDividerBar()

        tilingDecoration.onRecentsAnimationEndedToSameDesk()

        // First transition won't result in transit to front as there are no tiled tasks.
        verify(desktopTilingDividerWindowManager, times(1)).showDividerBar(equals(true))
    }

    @Test
    fun taskNotTiled_shouldNotBeRemoved_whenNotTiled() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper

        tilingDecoration.removeTaskIfTiled(task2.taskId)

        assertThat(tilingDecoration.leftTaskResizingHelper).isNotNull()
        verify(windowDecoration, never()).removeDragResizeListener(any())
        verify(windowDecoration, never()).updateDisabledResizingEdge(any(), any())
        verify(tiledTaskHelper, never()).dispose()
    }

    @Test
    fun tasksTiled_shouldBeRemoved_whenSessionDestroyed() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper
        tilingDecoration.rightTaskResizingHelper = tiledTaskHelper
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager

        tilingDecoration.resetTilingSession()

        assertThat(tilingDecoration.leftTaskResizingHelper).isNull()
        assertThat(tilingDecoration.rightTaskResizingHelper).isNull()
        verify(windowDecoration, times(2)).removeDragResizeListener(any())
        verify(tiledTaskHelper, times(2)).dispose()
        verify(context, never()).getApplicationContext()
    }

    @Test
    fun addLeftTiledTask_updatesTaskRepository_whenLeftTileInitializedOrBroken() {
        val task1 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        verify(desktopRepository, times(1)).addLeftTiledTaskToDesk(displayId, task1.taskId, deskId)
        verify(desktopRepository, never()).addRightTiledTaskToDesk(displayId, task1.taskId, deskId)

        tilingDecoration.removeTaskIfTiled(task1.taskId)

        verify(desktopRepository, times(1)).removeLeftTiledTaskFromDesk(displayId, deskId)
        verify(desktopRepository, never()).removeRightTiledTaskFromDesk(displayId, deskId)
    }

    @Test
    fun addRightTiledTask_updatesTaskRepository_whenRightTileInitializedOrBroken() {
        val task1 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)

        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        verify(desktopRepository, times(1)).addRightTiledTaskToDesk(displayId, task1.taskId, deskId)
        verify(desktopRepository, never()).addLeftTiledTaskToDesk(displayId, task1.taskId, deskId)

        tilingDecoration.removeTaskIfTiled(task1.taskId)

        verify(desktopRepository, times(1)).removeRightTiledTaskFromDesk(displayId, deskId)
        verify(desktopRepository, never()).removeLeftTiledTaskFromDesk(displayId, deskId)
    }

    @Test
    fun onTaskLaunchStarted_suppressesFocusChangeReorder() {
        val task1 = createVisibleTask()
        setupTiledSession(task1)
        whenever(focusTransitionObserver.isFocusedOnDisplay(task1)).thenReturn(true)

        tilingDecoration.onTaskLaunchStarted()
        // Update focus (happens during recents exit/ task launch)
        tilingDecoration.onFocusedTaskChanged(
            task1,
            isFocusedOnDisplay = true,
            isFocusedGlobally = true,
        )

        // Check transition was NOT triggered because the flag was set
        verify(transitions, never()).startTransition(eq(TRANSIT_TO_FRONT), any(), anyOrNull())
    }

    @Test
    fun onFocusedTaskChanged_notFocusedGlobally_doesNotReorder() {
        val task1 = createVisibleTask()
        setupTiledSession(task1)
        whenever(focusTransitionObserver.isFocusedOnDisplay(task1)).thenReturn(true)

        tilingDecoration.onFocusedTaskChanged(
            task1,
            isFocusedOnDisplay = true,
            isFocusedGlobally = false,
        )

        verify(transitions, never()).startTransition(eq(TRANSIT_TO_FRONT), any(), anyOrNull())
    }

    @Test
    fun onFocusedTaskChanged_differentDisplay_doesNotReorder() {
        val taskOnOtherDisplay =
            createFreeformTask(displayId = 1).also {
                whenever(userRepositories.current.isVisibleTask(eq(it.taskId))).thenReturn(true)
            }
        val task1 = createVisibleTask()
        setupTiledSession(task1)
        whenever(focusTransitionObserver.isFocusedOnDisplay(taskOnOtherDisplay)).thenReturn(true)

        tilingDecoration.onFocusedTaskChanged(
            taskOnOtherDisplay,
            isFocusedOnDisplay = true,
            isFocusedGlobally = true,
        )

        verify(transitions, never()).startTransition(eq(TRANSIT_TO_FRONT), any(), anyOrNull())
    }

    @Test
    fun onFocusedTaskChanged_focusedGloballyOnSameDisplay_reorders() {
        val task1 = createVisibleTask()
        setupTiledSession(task1)
        whenever(focusTransitionObserver.isFocusedOnDisplay(task1)).thenReturn(true)

        tilingDecoration.onFocusedTaskChanged(
            task1,
            isFocusedOnDisplay = true,
            isFocusedGlobally = true,
        )

        verify(transitions).startTransition(eq(TRANSIT_TO_FRONT), any(), anyOrNull())
    }

    @Test
    fun onTaskLaunchStarted_setsLaunchFlagToTrue() {
        assertThat(tilingDecoration.isLaunchInProgress).isFalse()

        tilingDecoration.onTaskLaunchStarted()

        assertThat(tilingDecoration.isLaunchInProgress).isTrue()
    }

    @Test
    fun onTransitionReady_resetsLaunchFlag() {
        tilingDecoration.isLaunchInProgress = true

        tilingDecoration.onTransitionReady(mock(), mock(), mock(), mock())
        val runnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        verify(mainExecutor).execute(runnableCaptor.capture())
        // Update isLaunchInProgress to false
        runnableCaptor.value.run()

        assertThat(tilingDecoration.isLaunchInProgress).isFalse()
    }

    @Test
    fun onDividerHandleMoved_invalidSurface_returnsFalse() {
        val task1 = createVisibleTask()
        setupTiledSession(task1)

        whenever(taskSurface.isValid).thenReturn(false)
        val result = tilingDecoration.onDividerHandleMoved(BOUNDS, transaction)

        assertThat(result).isFalse()
        verify(transaction, never()).apply()
    }

    @Test
    fun removeTaskIfTiled_taskVanished_startsTransition() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()

        // Setup tiling with two tasks
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper

        val rightTaskHelper: AppResizingHelper = mock()
        whenever(rightTaskHelper.taskInfo).thenReturn(task2)
        whenever(rightTaskHelper.windowDecoration).thenReturn(windowDecoration)
        tilingDecoration.rightTaskResizingHelper = rightTaskHelper

        val newBounds = Rect(0, 0, 50, 100)
        whenever(tiledTaskHelper.bounds).thenReturn(Rect(0, 0, 100, 100))
        whenever(tiledTaskHelper.newBounds).thenReturn(newBounds)
        whenever(desktopRepository.isVisibleTask(task1.taskId)).thenReturn(true)

        tilingDecoration.removeTaskIfTiled(task2.taskId, taskVanished = true)
        assertThat(tilingDecoration.rightTaskResizingHelper).isNull()
        verify(transitions).startTransition(eq(TRANSIT_CHANGE), any(), eq(tilingDecoration))
    }

    private fun initTiledTaskHelperMock(taskInfo: RunningTaskInfo) {
        whenever(tiledTaskHelper.bounds).thenReturn(BOUNDS)
        whenever(tiledTaskHelper.taskInfo).thenReturn(taskInfo)
        whenever(tiledTaskHelper.newBounds).thenReturn(Rect(BOUNDS))
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
    }

    private fun assertRectEqual(rect1: Rect, rect2: Rect) {
        assertThat(rect1.left).isEqualTo(rect2.left)
        assertThat(rect1.right).isEqualTo(rect2.right)
        assertThat(rect1.top).isEqualTo(rect2.top)
        assertThat(rect1.bottom).isEqualTo(rect2.bottom)
        return
    }

    private fun getDefaultRightTaskBounds(): Rect {
        val stableBounds = STABLE_BOUNDS_MOCK
        val destinationWidth = stableBounds.width() / 2
        val leftBound = stableBounds.right - destinationWidth + split_divider_width / 2
        return Rect(leftBound, stableBounds.top, stableBounds.right, stableBounds.bottom)
    }

    private fun getDefaultLeftTaskBounds(): Rect {
        val stableBounds = STABLE_BOUNDS_MOCK
        val destinationWidth = stableBounds.width() / 2
        val rightBound = stableBounds.left + destinationWidth - split_divider_width / 2
        return Rect(stableBounds.left, stableBounds.top, rightBound, stableBounds.bottom)
    }

    @Test
    fun taskTiled_crossDisplay_reparented() {
        val task1 = createVisibleTask()
        task1.displayId = 1 // Task is on a different display

        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(displayController.getDisplayContext(any())).thenReturn(context)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)

        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        verify(desksOrganizer).moveTaskToDesk(any(), eq(deskId), eq(task1), any(), any())
        verify(toggleResizeDesktopTaskTransitionHandler)
            .startTransition(capture(wctCaptor), any(), any(), any(), eq(true), anyOrNull())
        val wct = wctCaptor.value
        // Ensure reorder is called including parents
        val reorderOp =
            wct.hierarchyOps.find {
                it.getType() == WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_REORDER &&
                    it.getContainer() == task1.token.asBinder() &&
                    it.getToTop() &&
                    it.includingParents()
            }
        assertThat(reorderOp).isNotNull()
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onRecentsAnimationEndedToSameDesk_whilePeeking_dividerIsNotShown() {
        val peekState = mock<DesktopHomeScreenPeekState> { on { isPeeking(any()) } doReturn true }
        tilingDecoration.onRecentsAnimationEndedToSameDesk(peekState)
        verify(desktopTilingDividerWindowManager, never()).showDividerBar(any())
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENABLE_HOME_SCREEN_PEEKING)
    fun onRecentsAnimationEndedToSameDesk_notPeeking_dividerIsShown() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val additionalTaskHelper: AppResizingHelper = mock()
        val manager = desktopTilingDividerWindowManager
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        whenever(additionalTaskHelper.taskInfo).thenReturn(task2)
        whenever(additionalTaskHelper.windowDecoration).thenReturn(windowDecoration)
        tilingDecoration.apply {
            leftTaskResizingHelper = tiledTaskHelper
            rightTaskResizingHelper = additionalTaskHelper
            this.desktopTilingDividerWindowManager = manager
            isTilingManagerInitialised = true
        }
        val peekState = mock<DesktopHomeScreenPeekState> { on { isPeeking(any()) } doReturn false }
        tilingDecoration.onRecentsAnimationEndedToSameDesk(peekState)
        verify(desktopTilingDividerWindowManager).showDividerBar(any())
    }

    @Test
    @UiThreadTest
    fun onDisplayLayoutChanged_updatesInitializationFlag() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayController.getDisplayContext(any())).thenReturn(context)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)
        whenever(userRepositories.current.isVisibleTask(eq(task1.taskId))).thenReturn(true)
        whenever(userRepositories.current.isVisibleTask(eq(task2.taskId))).thenReturn(true)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)

        // Initial setup
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        tilingDecoration.isTilingManagerInitialised = true

        assertThrows(NullPointerException::class.java) {
            tilingDecoration.onDisplayLayoutChanged(configuration, STABLE_BOUNDS_MOCK, 1.0)
        }

        assertThat(tilingDecoration.isTilingManagerInitialised).isTrue()
    }

    private fun createVisibleTask() =
        createFreeformTask().also {
            whenever(userRepositories.current.isVisibleTask(eq(it.taskId))).thenReturn(true)
        }

    private fun createPipTask() =
        createPinnedTask().also {
            whenever(userRepositories.current.isVisibleTask(eq(it.taskId))).thenReturn(true)
        }

    private fun createPipChangeTransition(task: RunningTaskInfo?, type: Int = TRANSIT_PIP) =
        TransitionInfo(type, /* flags= */ 0).apply {
            addChange(
                Change(mock(), mock()).apply {
                    mode = TRANSIT_PIP
                    parent = null
                    taskInfo = task
                    flags = flags
                }
            )
        }

    private fun createTransitFrontTransition(
        task1: RunningTaskInfo?,
        task2: RunningTaskInfo?,
        type: Int = TRANSIT_TO_FRONT,
    ) =
        TransitionInfo(type, /* flags= */ 0).apply {
            addChange(
                Change(mock(), mock()).apply {
                    mode = TRANSIT_TO_FRONT
                    parent = null
                    taskInfo = task1
                    flags = flags
                }
            )
            addChange(
                Change(mock(), mock()).apply {
                    mode = TRANSIT_TO_FRONT
                    parent = null
                    taskInfo = task2
                    flags = flags
                }
            )
        }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_USE_DIVIDER_BAR_SIGNAL)
    fun removeTaskIfTiled_lastTask_notifiesScrimController() {
        val task1 = createVisibleTask()
        setupTiledSession(task1)
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager

        tilingDecoration.removeTaskIfTiled(task1.taskId)

        verify(desktopScrimController).onTilingDividerBarStateChanged(displayId, isVisible = false)
    }

    @Test
    @UiThreadTest
    @EnableFlags(com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_USE_DIVIDER_BAR_SIGNAL)
    fun onDensityChanged_notifiesScrimController() {
        val task1 = createVisibleTask()
        setupTiledSession(task1)
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayController.getDisplayContext(any())).thenReturn(mContext)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)

        val realConfig = Configuration()
        tilingDecoration.onDisplayLayoutChanged(realConfig, stableBounds, 1.0)

        // Verifies shown for new manager
        verify(desktopScrimController).onTilingDividerBarStateChanged(displayId, isVisible = true)
    }

    @Test
    @UiThreadTest
    @EnableFlags(com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_USE_DIVIDER_BAR_SIGNAL)
    fun onAppTiled_dualTiling_notifiesScrimController() {
        whenever(displayController.getDisplayContext(any())).thenReturn(mContext)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)

        // First app
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        // Second app triggers initialization
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        // The callback is passed to toggleResizeDesktopTaskTransitionHandler, invoke it.
        verify(toggleResizeDesktopTaskTransitionHandler, times(2))
            .startTransition(any(), any(), any(), capture(callbackCaptor), any(), anyOrNull())
        callbackCaptor.allValues[1].invoke()

        verify(desktopScrimController).onTilingDividerBarStateChanged(displayId, isVisible = true)
    }

    private fun setupTiledSession(task: RunningTaskInfo) {
        whenever(tiledTaskHelper.taskInfo).thenReturn(task)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)

        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper
        tilingDecoration.rightTaskResizingHelper = tiledTaskHelper
        tilingDecoration.isTilingManagerInitialised = true
    }

    private fun createTransitRecentsEnds() =
        TransitionInfo(TRANSIT_END_RECENTS_TRANSITION, /* flags= */ 0)

    companion object {
        private val NON_STABLE_BOUNDS_MOCK = Rect(50, 55, 100, 100)
        private val STABLE_BOUNDS_MOCK = Rect(0, 0, 100, 100)
        private val BOUNDS = Rect(1, 2, 3, 4)
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_RESTORE_TILING_ON_UNMINIMIZE)
    fun onTransitionReady_minimizeTiledTask_hidesDividerButKeepsHelpers() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val additionalTaskHelper: AppResizingHelper = mock()
        val additionalWindowDecoration: WindowDecorationWrapper = mock()
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        whenever(additionalTaskHelper.taskInfo).thenReturn(task2)
        whenever(additionalTaskHelper.windowDecoration).thenReturn(additionalWindowDecoration)

        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper
        tilingDecoration.rightTaskResizingHelper = additionalTaskHelper
        tilingDecoration.isTilingManagerInitialised = true
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager

        val minimizeInfo =
            TransitionInfo(TRANSIT_MINIMIZE, 0).apply {
                addChange(
                    Change(mock(), mock()).apply {
                        mode = TRANSIT_TO_BACK
                        taskInfo = task1
                    }
                )
            }

        tilingDecoration.onTransitionReady(mock(), minimizeInfo, mock(), mock())

        // Verify divider hidden
        verify(desktopTilingDividerWindowManager).hideDividerBar()
        // Verify helpers are NOT cleared
        assertThat(tilingDecoration.leftTaskResizingHelper).isNotNull()
        assertThat(tilingDecoration.rightTaskResizingHelper).isNotNull()

        // Verify resizing edges are made fully resizable (NONE disabled)
        verify(additionalWindowDecoration).updateDisabledResizingEdge(eq(NONE), eq(false))
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_RESTORE_TILING_ON_UNMINIMIZE)
    fun onTransitionReady_restoreMinimizedTiledTask_showsDividerWhenPartnerLastFocused() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val additionalTaskHelper: AppResizingHelper = mock()
        val additionalWindowDecoration: WindowDecorationWrapper = mock()
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(tiledTaskHelper.windowDecoration).thenReturn(windowDecoration)
        whenever(additionalTaskHelper.taskInfo).thenReturn(task2)
        whenever(additionalTaskHelper.windowDecoration).thenReturn(additionalWindowDecoration)

        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper
        tilingDecoration.rightTaskResizingHelper = additionalTaskHelper
        tilingDecoration.isTilingManagerInitialised = true
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager

        // 1. Minimize task1
        val minimizeInfo =
            TransitionInfo(TRANSIT_MINIMIZE, 0).apply {
                addChange(
                    Change(mock(), mock()).apply {
                        mode = TRANSIT_TO_BACK
                        taskInfo = task1
                    }
                )
            }
        tilingDecoration.onTransitionReady(mock(), minimizeInfo, mock(), mock())

        // 2. Mock partner (task2) as last focused in Z-order (before just unminimized task)
        whenever(userRepositories.current.getExpandedTasksIdsInDeskOrdered(deskId))
            .thenReturn(arrayListOf(task1.taskId, task2.taskId))

        // 3. Bring task1 to front
        val restoreInfo =
            TransitionInfo(TRANSIT_TO_FRONT, 0).apply {
                addChange(
                    Change(mock(), mock()).apply {
                        mode = TRANSIT_TO_FRONT
                        taskInfo = task1
                    }
                )
            }
        tilingDecoration.onTransitionReady(mock(), restoreInfo, mock(), mock())

        // Verify divider shown
        verify(desktopTilingDividerWindowManager).showDividerBar(eq(false))

        // Verify resizing edges are restored (left is RIGHT, right is LEFT)
        verify(windowDecoration).updateDisabledResizingEdge(eq(DisabledEdge.RIGHT), eq(false))
        verify(additionalWindowDecoration)
            .updateDisabledResizingEdge(eq(DisabledEdge.LEFT), eq(false))
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_RESTORE_TILING_ON_UNMINIMIZE)
    fun onTransitionReady_restoreMinimizedTiledTask_doesNotShowDividerWhenPartnerNotFocused() {
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val task3 = createVisibleTask()
        val additionalTaskHelper: AppResizingHelper = mock()
        whenever(tiledTaskHelper.taskInfo).thenReturn(task1)
        whenever(additionalTaskHelper.taskInfo).thenReturn(task2)

        tilingDecoration.leftTaskResizingHelper = tiledTaskHelper
        tilingDecoration.rightTaskResizingHelper = additionalTaskHelper
        tilingDecoration.isTilingManagerInitialised = true
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager

        // 1. Minimize task1
        val minimizeInfo =
            TransitionInfo(TRANSIT_MINIMIZE, 0).apply {
                addChange(
                    Change(mock(), mock()).apply {
                        mode = TRANSIT_TO_BACK
                        taskInfo = task1
                    }
                )
            }
        tilingDecoration.onTransitionReady(mock(), minimizeInfo, mock(), mock())

        // 2. Mock some other task (task3) as focused in Z-order
        whenever(userRepositories.current.getFreeformTasksInZOrder(displayId))
            .thenReturn(arrayListOf(task3.taskId, task2.taskId, task1.taskId))

        // 3. Bring task1 to front
        val restoreInfo =
            TransitionInfo(TRANSIT_TO_FRONT, 0).apply {
                addChange(
                    Change(mock(), mock()).apply {
                        mode = TRANSIT_TO_FRONT
                        taskInfo = task1
                    }
                )
            }
        tilingDecoration.onTransitionReady(mock(), restoreInfo, mock(), mock())

        // Verify divider NOT shown again
        verify(desktopTilingDividerWindowManager, never()).showDividerBar(any())
    }

    @Test
    @UiThreadTest
    @EnableFlags(
        com.android.window.flags.Flags.FLAG_RESTORE_TILING_ON_UNMINIMIZE,
        com.android.window.flags.Flags.FLAG_DESKTOP_SCRIM_USE_DIVIDER_BAR_SIGNAL,
    )
    fun onAppTiled_visibleAppSnappedWhenPartnerMinimized_scrimAndDividerStayHidden() {
        whenever(displayController.getDisplayContext(any())).thenReturn(mContext)
        whenever(windowDecoration.taskSurface).thenReturn(taskSurface)
        val task1 = createVisibleTask()
        val task2 = createVisibleTask()
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)

        // 1. First app (left)
        tilingDecoration.onAppTiled(
            task1,
            windowDecoration,
            DesktopTasksController.SnapPosition.LEFT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        // 2. Second app (right)
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        // Capture and execute transition callback
        verify(toggleResizeDesktopTaskTransitionHandler, times(2))
            .startTransition(any(), any(), any(), capture(callbackCaptor), any(), anyOrNull())
        (callbackCaptor.value).invoke()

        // Verify scrim was initially shown
        verify(desktopScrimController).onTilingDividerBarStateChanged(displayId, isVisible = true)

        // Mock the divider window manager
        tilingDecoration.desktopTilingDividerWindowManager = desktopTilingDividerWindowManager

        // 3. Minimize task1 (left task)
        val minimizeInfo =
            TransitionInfo(TRANSIT_MINIMIZE, 0).apply {
                addChange(
                    Change(mock(), mock()).apply {
                        mode = TRANSIT_TO_BACK
                        taskInfo = task1
                    }
                )
            }
        tilingDecoration.onTransitionReady(mock(), minimizeInfo, mock(), mock())

        // Verify divider was hidden upon minimization
        verify(desktopTilingDividerWindowManager).hideDividerBar()
        assertThat(tilingDecoration.hiddenByMinimize).isTrue()
        // And notifyScrimController was called with false
        verify(desktopScrimController).onTilingDividerBarStateChanged(displayId, isVisible = false)

        // Mock that task1 is no longer a visible task (minimized) but task2 is visible
        whenever(userRepositories.current.isVisibleTask(task1.taskId)).thenReturn(false)
        whenever(userRepositories.current.isVisibleTask(task2.taskId)).thenReturn(true)

        // Reset the mock to verify subsequent interactions
        reset(desktopScrimController)

        // 4. Snap task2 (right task) again to the RIGHT position
        tilingDecoration.onAppTiled(
            task2,
            windowDecoration,
            DesktopTasksController.SnapPosition.RIGHT,
            BOUNDS,
            destinationBoundsOverride = null,
        )

        // Invoke callback of the new transition for task2
        verify(toggleResizeDesktopTaskTransitionHandler, times(3))
            .startTransition(any(), any(), any(), capture(callbackCaptor), any(), anyOrNull())
        (callbackCaptor.value).invoke()

        // Verify that the scrim controller was NOT notified as visible (remained hidden)
        verify(desktopScrimController, never())
            .onTilingDividerBarStateChanged(displayId, isVisible = true)
        // Verify that the divider manager hiddenByMinimize state is maintained
        assertThat(tilingDecoration.hiddenByMinimize).isTrue()
    }

    private fun setupTasksAndMockVisibility(
        leftState: TaskState,
        rightState: TaskState,
        customLeftBounds: Rect,
        customRightBounds: Rect,
    ) {
        val stableBounds = STABLE_BOUNDS_MOCK
        whenever(displayController.getDisplayLayout(any())).thenReturn(displayLayout)
        whenever(displayLayout.getStableBounds(any())).thenAnswer { i ->
            (i.arguments.first() as Rect).set(stableBounds)
        }
        whenever(context.resources).thenReturn(resources)
        whenever(displayController.getDisplayContext(any())).thenReturn(context)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(split_divider_width)

        // Set left helper based on state
        val leftTask = createVisibleTask()
        val rightTask = createVisibleTask()

        when (leftState) {
            VISIBLE -> {
                tilingDecoration.leftTaskResizingHelper =
                    mock<AppResizingHelper> {
                        on { taskInfo } doReturn leftTask
                        on { bounds } doReturn customLeftBounds
                    }
                whenever(desktopRepository.isVisibleTask(leftTask.taskId)).thenReturn(true)
            }
            MINIMIZED -> {
                tilingDecoration.leftTaskResizingHelper =
                    mock<AppResizingHelper> {
                        on { taskInfo } doReturn leftTask
                        on { bounds } doReturn customLeftBounds
                    }
                whenever(desktopRepository.isVisibleTask(leftTask.taskId)).thenReturn(false)
            }
            REMOVED -> tilingDecoration.leftTaskResizingHelper = null
        }

        // Set right helper based on state
        when (rightState) {
            VISIBLE -> {
                tilingDecoration.rightTaskResizingHelper =
                    mock<AppResizingHelper> {
                        on { taskInfo } doReturn rightTask
                        on { bounds } doReturn customRightBounds
                    }
                whenever(desktopRepository.isVisibleTask(rightTask.taskId)).thenReturn(true)
            }
            MINIMIZED -> {
                tilingDecoration.rightTaskResizingHelper =
                    mock<AppResizingHelper> {
                        on { taskInfo } doReturn rightTask
                        on { bounds } doReturn customRightBounds
                    }
                whenever(desktopRepository.isVisibleTask(rightTask.taskId)).thenReturn(false)
            }
            REMOVED -> tilingDecoration.rightTaskResizingHelper = null
        }
    }

    private enum class TaskState {
        VISIBLE,
        MINIMIZED,
        REMOVED,
    }

    @Test
    fun getSnapBounds_leftVisible_rightVisible() {
        val customLeft = Rect(0, 0, 30, 100)
        val customRight = Rect(40, 0, 100, 100)
        setupTasksAndMockVisibility(
            leftState = VISIBLE,
            rightState = VISIBLE,
            customLeft,
            customRight,
        )

        assertThat(tilingDecoration.getLeftSnapBoundsIfTiled()).isEqualTo(customLeft)
        assertThat(tilingDecoration.getRightSnapBoundsIfTiled()).isEqualTo(customRight)
    }

    @Test
    fun getSnapBounds_leftVisible_rightMinimized() {
        val customLeft = Rect(0, 0, 30, 100)
        val customRight = Rect(40, 0, 100, 100)
        setupTasksAndMockVisibility(
            leftState = VISIBLE,
            rightState = MINIMIZED,
            customLeft,
            customRight,
        )

        assertThat(tilingDecoration.getLeftSnapBoundsIfTiled()).isEqualTo(customLeft)
        assertThat(tilingDecoration.getRightSnapBoundsIfTiled()).isEqualTo(customRight)
    }

    @Test
    fun getSnapBounds_leftVisible_rightRemoved() {
        val customLeft = Rect(0, 0, 30, 100)
        val customRight = Rect(40, 0, 100, 100)
        setupTasksAndMockVisibility(
            leftState = VISIBLE,
            rightState = REMOVED,
            customLeft,
            customRight,
        )

        assertThat(tilingDecoration.getLeftSnapBoundsIfTiled()).isEqualTo(customLeft)
        assertThat(tilingDecoration.getRightSnapBoundsIfTiled()).isEqualTo(customRight)
    }

    @Test
    fun getSnapBounds_leftMinimized_rightVisible() {
        val customLeft = Rect(0, 0, 30, 100)
        val customRight = Rect(40, 0, 100, 100)
        setupTasksAndMockVisibility(
            leftState = MINIMIZED,
            rightState = VISIBLE,
            customLeft,
            customRight,
        )

        assertThat(tilingDecoration.getLeftSnapBoundsIfTiled()).isEqualTo(customLeft)
        assertThat(tilingDecoration.getRightSnapBoundsIfTiled()).isEqualTo(customRight)
    }

    @Test
    fun getSnapBounds_leftMinimized_rightMinimized() {
        val customLeft = Rect(0, 0, 30, 100)
        val customRight = Rect(40, 0, 100, 100)
        setupTasksAndMockVisibility(
            leftState = MINIMIZED,
            rightState = MINIMIZED,
            customLeft,
            customRight,
        )

        assertThat(tilingDecoration.getLeftSnapBoundsIfTiled())
            .isEqualTo(getDefaultLeftTaskBounds())
        assertThat(tilingDecoration.getRightSnapBoundsIfTiled())
            .isEqualTo(getDefaultRightTaskBounds())
    }

    @Test
    fun getSnapBounds_leftMinimized_rightRemoved() {
        val customLeft = Rect(0, 0, 30, 100)
        val customRight = Rect(40, 0, 100, 100)
        setupTasksAndMockVisibility(
            leftState = MINIMIZED,
            rightState = REMOVED,
            customLeft,
            customRight,
        )

        assertThat(tilingDecoration.getLeftSnapBoundsIfTiled())
            .isEqualTo(getDefaultLeftTaskBounds())
        assertThat(tilingDecoration.getRightSnapBoundsIfTiled())
            .isEqualTo(getDefaultRightTaskBounds())
    }

    @Test
    fun getSnapBounds_leftRemoved_rightVisible() {
        val customLeft = Rect(0, 0, 30, 100)
        val customRight = Rect(40, 0, 100, 100)
        setupTasksAndMockVisibility(
            leftState = REMOVED,
            rightState = VISIBLE,
            customLeft,
            customRight,
        )

        assertThat(tilingDecoration.getLeftSnapBoundsIfTiled()).isEqualTo(customLeft)
        assertThat(tilingDecoration.getRightSnapBoundsIfTiled()).isEqualTo(customRight)
    }

    @Test
    fun getSnapBounds_leftRemoved_rightMinimized() {
        val customLeft = Rect(0, 0, 30, 100)
        val customRight = Rect(40, 0, 100, 100)
        setupTasksAndMockVisibility(
            leftState = REMOVED,
            rightState = MINIMIZED,
            customLeft,
            customRight,
        )

        assertThat(tilingDecoration.getLeftSnapBoundsIfTiled())
            .isEqualTo(getDefaultLeftTaskBounds())
        assertThat(tilingDecoration.getRightSnapBoundsIfTiled())
            .isEqualTo(getDefaultRightTaskBounds())
    }

    @Test
    fun getSnapBounds_leftRemoved_rightRemoved() {
        val customLeft = Rect(0, 0, 30, 100)
        val customRight = Rect(40, 0, 100, 100)
        setupTasksAndMockVisibility(
            leftState = REMOVED,
            rightState = REMOVED,
            customLeft,
            customRight,
        )

        assertThat(tilingDecoration.getLeftSnapBoundsIfTiled())
            .isEqualTo(getDefaultLeftTaskBounds())
        assertThat(tilingDecoration.getRightSnapBoundsIfTiled())
            .isEqualTo(getDefaultRightTaskBounds())
    }
}

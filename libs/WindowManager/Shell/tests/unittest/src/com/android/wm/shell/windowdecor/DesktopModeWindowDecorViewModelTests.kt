/* Copyright (C) 2022 The Android Open Source Project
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

package com.android.wm.shell.windowdecor

import android.app.ActivityManager
import android.app.ActivityManager.RecentTaskInfo
import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.ACTIVITY_TYPE_UNDEFINED
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW
import android.app.WindowConfiguration.WINDOWING_MODE_PINNED
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.app.WindowConfiguration.WindowingMode
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.Intent.ACTION_MAIN
import android.content.res.Configuration
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.Region
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.input.InputManager
import android.net.Uri
import android.os.IBinder
import android.os.SystemClock
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.view.Display.DEFAULT_DISPLAY
import android.view.ISystemGestureExclusionListener
import android.view.InputDevice
import android.view.InsetsSource
import android.view.InsetsState
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceView
import android.view.View
import android.view.ViewRootImpl
import android.view.WindowInsets.Type.statusBars
import android.window.TaskSnapshot
import android.window.TransitionInfo
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.android.testing.wm.util.StubTransaction
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.desktopmode.DesktopImmersiveController
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.InputMethod
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.MinimizeReason
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.ResizeTrigger
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.UnminimizeReason
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopTasksController.SnapPosition
import com.android.wm.shell.desktopmode.common.ToggleTaskSizeInteraction
import com.android.wm.shell.shared.desktopmode.DesktopModeTransitionSource
import com.android.wm.shell.splitscreen.SplitScreen
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.windowdecor.DesktopModeWindowDecorViewModel.DefaultWindowDecorationActions
import com.android.wm.shell.windowdecor.common.WindowDecorationGestureExclusionTracker
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallbackUtility
import com.google.common.truth.Truth.assertThat
import java.util.ArrayList
import junit.framework.Assert.assertFalse
import junit.framework.Assert.assertTrue
import junit.framework.Assert.fail
import kotlin.test.assertIs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.kotlin.KArgumentCaptor
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argThat
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.doNothing
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNotNull
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.mockito.quality.Strictness

/**
 * Tests of [DesktopModeWindowDecorViewModel]
 *
 * Usage: atest WMShellUnitTests:DesktopModeWindowDecorViewModelTests
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidTestingRunner::class)
@RunWithLooper
class DesktopModeWindowDecorViewModelTests : DesktopModeWindowDecorViewModelTestsBase() {

    @Before
    fun setUp() {
        mockitoSession =
            ExtendedMockito.mockitoSession()
                .strictness(Strictness.LENIENT)
                .spyStatic(DragPositioningCallbackUtility::class.java)
                .startMocking()

        desktopState.canEnterDesktopMode = true
        desktopState.overridesShowAppHandle = false
        desktopState.isFreeformEnabled = true

        setUpCommon()
    }

    @Test
    fun testSetLayerPropertyTargetByIdToRecents() {
        verify(mockLayerPropertyTargetHelper).taskLayerPropertyHandoverTargetById = any()
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun testDeleteCaptionOnChangeTransitionWhenNecessary() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)

        onTaskOpening(task, taskSurface)
        assertTrue(windowDecorByTaskIdSpy.contains(task.taskId))

        task.setWindowingMode(WINDOWING_MODE_UNDEFINED)
        task.setActivityType(ACTIVITY_TYPE_UNDEFINED)
        onTaskChanging(task, taskSurface)

        assertFalse(windowDecorByTaskIdSpy.contains(task.taskId))
        verify(decoration).close()
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun testCreateCaptionOnChangeTransitionWhenNecessary() {
        val task =
            createTask(
                windowingMode = WINDOWING_MODE_UNDEFINED,
                activityType = ACTIVITY_TYPE_UNDEFINED,
            )
        val taskSurface = SurfaceControl()
        setUpMockDecorationForTask(task)

        onTaskChanging(task, taskSurface)
        assertFalse(windowDecorByTaskIdSpy.contains(task.taskId))

        task.setWindowingMode(WINDOWING_MODE_FREEFORM)
        task.setActivityType(ACTIVITY_TYPE_STANDARD)
        onTaskChanging(task, taskSurface)
        assertTrue(windowDecorByTaskIdSpy.contains(task.taskId))
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_HANDLE_INPUT_FIX)
    fun testCreateAndDisposeEventReceiver() {
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        desktopModeWindowDecorViewModel.destroyWindowDecoration(decor.taskInfo)

        verify(mockInputMonitorFactory).create(any(), any())
        verify(mockInputMonitor).dispose()
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_HANDLE_INPUT_FIX)
    fun testEventReceiversOnMultipleDisplays() {
        val secondaryDisplay = createVirtualDisplay() ?: return
        val secondaryDisplayId = secondaryDisplay.display.displayId
        val task = createTask(displayId = DEFAULT_DISPLAY, windowingMode = WINDOWING_MODE_FREEFORM)
        val secondTask =
            createTask(displayId = secondaryDisplayId, windowingMode = WINDOWING_MODE_FREEFORM)
        val thirdTask =
            createTask(displayId = secondaryDisplayId, windowingMode = WINDOWING_MODE_FREEFORM)
        setUpMockDecorationsForTasks(task, secondTask, thirdTask)

        onTaskOpening(task)
        onTaskOpening(secondTask)
        onTaskOpening(thirdTask)
        desktopModeWindowDecorViewModel.destroyWindowDecoration(thirdTask)
        desktopModeWindowDecorViewModel.destroyWindowDecoration(task)
        secondaryDisplay.release()

        verify(mockInputMonitorFactory, times(2)).create(any(), any())
        verify(mockInputMonitor, times(1)).dispose()
    }

    @Test
    fun snapToHalfScreen_callsCorrectPersistenceFunction() {
        val task = createTask(displayId = DEFAULT_DISPLAY, windowingMode = WINDOWING_MODE_FREEFORM)
        desktopModeWindowDecorViewModel.snapToHalfScreen(
            task,
            INITIAL_BOUNDS,
            DesktopTasksController.SnapPosition.LEFT,
            DEFAULT_DISPLAY,
        )

        verify(mockTilingWindowDecoration, times(1))
            .snapToHalfScreen(
                any(),
                anyOrNull(),
                any(),
                any(),
                eq(DEFAULT_DISPLAY),
                isNull(),
                anyOrNull(),
            )

        desktopModeWindowDecorViewModel.snapPersistedTaskToHalfScreen(
            task,
            INITIAL_BOUNDS,
            DesktopTasksController.SnapPosition.LEFT,
        )

        verify(mockTilingWindowDecoration, times(1))
            .snapToHalfScreen(
                any(),
                anyOrNull(),
                any(),
                any(),
                eq(DEFAULT_DISPLAY),
                isNotNull(),
                anyOrNull(),
            )
    }

    @Test
    fun overviewAnimationChanges_shouldNotifyTiling() {
        desktopModeWindowDecorViewModel.onRecentsAnimationEndedToSameDesk()

        verify(mockTilingWindowDecoration, times(1)).onOverviewAnimationEndedToSameDesk()
    }

    @Test
    fun testBackEventHasRightDisplayId() {
        val secondaryDisplay = createVirtualDisplay() ?: return
        val secondaryDisplayId = secondaryDisplay.display.displayId
        val task =
            createTask(displayId = secondaryDisplayId, windowingMode = WINDOWING_MODE_FREEFORM)
        val windowDecor = setUpMockDecorationForTask(task)

        onTaskOpening(task)
        val onClickListenerCaptor = argumentCaptor<View.OnClickListener>()
        verify(windowDecor)
            .setCaptionListeners(onClickListenerCaptor.capture(), any(), any(), any())

        val onClickListener = onClickListenerCaptor.firstValue
        val view = mock<View> { on { id } doReturn R.id.back_button }

        val inputManager = mock<InputManager>()
        spyContext.addMockSystemService(InputManager::class.java, inputManager)

        onClickListener.onClick(view)

        val eventCaptor = argumentCaptor<KeyEvent>()
        verify(inputManager, times(2)).injectInputEvent(eventCaptor.capture(), any<Int>())

        assertThat(eventCaptor.firstValue.displayId).isEqualTo(secondaryDisplayId)
        assertThat(eventCaptor.secondValue.displayId).isEqualTo(secondaryDisplayId)
    }

    @Test
    fun testCloseButtonInFreeform_withStateChangeAnnouncementFlag_closeWindow() {
        val onClickListenerCaptor = argumentCaptor<View.OnClickListener>()
        val decor =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                onCaptionButtonClickListener = onClickListenerCaptor,
            )
        val taskInfo = decor.taskInfo

        val view = mock<View> { on { id } doReturn R.id.close_window }
        whenever(mockDesktopTasksController.closeTask(taskInfo))
            .thenReturn(DesktopTasksController.CloseTaskResult.CLOSED_DESKTOP)

        onClickListenerCaptor.firstValue.onClick(view)

        verify(mockDesktopTasksController).closeTask(taskInfo)
    }

    @Test
    fun testCloseButtonInFreeformPinned_closePinnedWindow() {
        val onClickListenerCaptor = argumentCaptor<View.OnClickListener>()
        val decor =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                onCaptionButtonClickListener = onClickListenerCaptor,
            )
        whenever(mockPinnedLayerController.isPinned(decor.taskInfo.taskId)).thenReturn(true)

        val view = mock<View> { on { id } doReturn R.id.close_window }
        onClickListenerCaptor.firstValue.onClick(view)

        verify(mockPinnedLayerController).closeTask(decor.taskInfo)
    }

    @Test
    fun testMinimizeButtonInFreeform_withStateChangeAnnouncementFlag_minimizeWindow() {
        val onClickListenerCaptor = argumentCaptor<View.OnClickListener>()
        val decor =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                onCaptionButtonClickListener = onClickListenerCaptor,
            )
        val taskInfo = decor.taskInfo

        val view = mock<View> { on { id } doReturn R.id.minimize_window }

        onClickListenerCaptor.firstValue.onClick(view)

        verify(mockDesktopTasksController).minimizeTask(taskInfo, MinimizeReason.MINIMIZE_BUTTON)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun testDecorationIsNotCreatedForNoDisplayActivities() {
        val task =
            createTask(windowingMode = WINDOWING_MODE_FULLSCREEN).apply {
                isTopActivityNoDisplay = true
            }
        onTaskOpening(task)

        assertFalse(windowDecorByTaskIdSpy.contains(task.taskId))
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun testDecorationIsNotCreatedForTopTranslucentActivities() {
        val task =
            createTask(windowingMode = WINDOWING_MODE_FULLSCREEN).apply {
                isActivityStackTransparent = true
                numActivities = 1
            }
        onTaskOpening(task)

        assertFalse(windowDecorByTaskIdSpy.contains(task.taskId))
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun testDecorationIsNotCreatedForSystemUIActivities() {
        // Set task as systemUI package
        val systemUIPackageName =
            context.resources.getString(com.android.internal.R.string.config_systemUi)
        val baseComponent = ComponentName(systemUIPackageName, /* class */ "")
        val task =
            createTask(windowingMode = WINDOWING_MODE_FULLSCREEN).apply {
                baseActivity = baseComponent
            }

        onTaskOpening(task)

        assertFalse(windowDecorByTaskIdSpy.contains(task.taskId))
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun testDecorationIsNotCreatedForDefaultHomePackage() {
        val task =
            createTask(windowingMode = WINDOWING_MODE_FULLSCREEN).apply {
                baseActivity = homeComponentName
            }

        onTaskOpening(task)

        assertFalse(windowDecorByTaskIdSpy.contains(task.taskId))
    }

    @Test
    fun testInsetsStateChanged_notifiesAllDecorsInDisplay() {
        val task1 = createTask(windowingMode = WINDOWING_MODE_FREEFORM, displayId = 1)
        val decoration1 = setUpMockDecorationForTask(task1)
        onTaskOpening(task1)
        val task2 = createTask(windowingMode = WINDOWING_MODE_FREEFORM, displayId = 2)
        val decoration2 = setUpMockDecorationForTask(task2)
        onTaskOpening(task2)
        val task3 = createTask(windowingMode = WINDOWING_MODE_FREEFORM, displayId = 2)
        val decoration3 = setUpMockDecorationForTask(task3)
        onTaskOpening(task3)

        // Add status bar insets source
        val insetsState =
            InsetsState().apply {
                addSource(InsetsSource(0 /* id */, statusBars()).apply { isVisible = false })
            }
        desktopModeOnInsetsChangedListener.insetsChanged(2 /* displayId */, insetsState)

        verify(decoration1, never()).onInsetsStateChanged(insetsState)
        verify(decoration2).onInsetsStateChanged(insetsState)
        verify(decoration3).onInsetsStateChanged(insetsState)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SWIPE_DOWN_TO_SHOW_FULLSCREEN_HEADER)
    fun testOnSwipeFromTop_notifiesOnlyDecorsInDisplay() {
        val task1 = createTask(windowingMode = WINDOWING_MODE_FREEFORM, displayId = 1)
        val decoration1 = setUpMockDecorationForTask(task1)
        onTaskOpening(task1)
        val task2 = createTask(windowingMode = WINDOWING_MODE_FREEFORM, displayId = 2)
        val decoration2 = setUpMockDecorationForTask(task2)
        onTaskOpening(task2)

        desktopModeOnInsetsChangedListener.onSwipeFromTop(2 /* displayId */)

        verify(decoration1, never()).onSwipeFromTop()
        verify(decoration2).onSwipeFromTop()
    }

    @Test
    fun testKeyguardState_notifiesAllDecors() {
        val decoration1 = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        val decoration2 = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        val decoration3 = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)

        desktopModeOnKeyguardChangedListener.onKeyguardVisibilityChanged(
            true /* visible */,
            true /* occluded */,
            false, /* animatingDismiss */
        )

        verify(decoration1).cancelDrag()
        verify(decoration1).onKeyguardStateChanged(true /* visible */, true /* occluded */)
        verify(decoration2).cancelDrag()
        verify(decoration2).onKeyguardStateChanged(true /* visible */, true /* occluded */)
        verify(decoration3).cancelDrag()
        verify(decoration3).onKeyguardStateChanged(true /* visible */, true /* occluded */)
    }

    @Test
    fun testKeyguardState_invisible_doesNotCancelDrag() {
        val decoration = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)

        desktopModeOnKeyguardChangedListener.onKeyguardVisibilityChanged(
            false /* visible */,
            false /* occluded */,
            false, /* animatingDismiss */
        )

        verify(decoration, never()).cancelDrag()
        verify(decoration).onKeyguardStateChanged(false /* visible */, false /* occluded */)
    }

    @Test
    fun testDestroyWindowDecoration_closesBeforeCleanup() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val decoration = setUpMockDecorationForTask(task)
        val inOrder = Mockito.inOrder(decoration, windowDecorByTaskIdSpy)

        onTaskOpening(task)
        desktopModeWindowDecorViewModel.destroyWindowDecoration(task)

        inOrder.verify(decoration).close()
        inOrder.verify(windowDecorByTaskIdSpy).remove(task.taskId)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    fun testWindowDecor_deviceEligibleForDesktopMode_decorCreated() {
        val task = createTask(windowingMode = WINDOWING_MODE_FULLSCREEN)
        setUpMockDecorationsForTasks(task)

        onTaskOpening(task)
        assertTrue(task.taskId in windowDecorByTaskIdSpy)
    }

    @Test
    fun testOnDecorMaximizedOrRestored_togglesTaskSize_maximize() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)

        windowDecorationActions.onMaximizeOrRestore(
            decor.taskInfo.taskId,
            ToggleTaskSizeInteraction.AmbiguousSource.HEADER_BUTTON,
            InputMethod.UNKNOWN_INPUT_METHOD,
        )

        verify(mockDesktopTasksController)
            .toggleDesktopTaskSize(
                eq(decor.taskInfo),
                eq(
                    ToggleTaskSizeInteraction(
                        ToggleTaskSizeInteraction.Direction.MAXIMIZE,
                        ToggleTaskSizeInteraction.Source.HEADER_BUTTON_TO_MAXIMIZE,
                        InputMethod.UNKNOWN_INPUT_METHOD,
                    )
                ),
                anyOrNull(),
            )
    }

    @Test
    fun testOnDecorMaximizedOrRestored_isPinned_doesNothing() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        whenever(mockPinnedLayerController.isPinned(decor.taskInfo.taskId)).thenReturn(true)

        windowDecorationActions.onMaximizeOrRestore(
            decor.taskInfo.taskId,
            ToggleTaskSizeInteraction.AmbiguousSource.HEADER_BUTTON,
            InputMethod.UNKNOWN_INPUT_METHOD,
        )

        verify(mockDesktopTasksController, never()).toggleDesktopTaskSize(any(), any(), anyOrNull())
    }

    @Test
    fun testOnDecorMaximizedOrRestored_togglesTaskSize_maximizeFromMaximizedSize() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        val movedMaximizedBounds = Rect(STABLE_BOUNDS)
        movedMaximizedBounds.offset(10, 10)
        decor.taskInfo.configuration.windowConfiguration.bounds.set(movedMaximizedBounds)

        windowDecorationActions.onMaximizeOrRestore(
            decor.taskInfo.taskId,
            ToggleTaskSizeInteraction.AmbiguousSource.HEADER_BUTTON,
            InputMethod.UNKNOWN_INPUT_METHOD,
        )

        verify(mockDesktopTasksController)
            .toggleDesktopTaskSize(
                eq(decor.taskInfo),
                eq(
                    ToggleTaskSizeInteraction(
                        ToggleTaskSizeInteraction.Direction.MAXIMIZE,
                        ToggleTaskSizeInteraction.Source.HEADER_BUTTON_TO_MAXIMIZE,
                        InputMethod.UNKNOWN_INPUT_METHOD,
                    )
                ),
                anyOrNull(),
            )
    }

    @Test
    fun testOnDecorMaximizedOrRestored_togglesTaskSize_restore() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        decor.taskInfo.configuration.windowConfiguration.bounds.set(STABLE_BOUNDS)

        windowDecorationActions.onMaximizeOrRestore(
            decor.taskInfo.taskId,
            ToggleTaskSizeInteraction.AmbiguousSource.HEADER_BUTTON,
            InputMethod.UNKNOWN_INPUT_METHOD,
        )

        verify(mockDesktopTasksController)
            .toggleDesktopTaskSize(
                eq(decor.taskInfo),
                eq(
                    ToggleTaskSizeInteraction(
                        ToggleTaskSizeInteraction.Direction.RESTORE,
                        ToggleTaskSizeInteraction.Source.HEADER_BUTTON_TO_RESTORE,
                        InputMethod.UNKNOWN_INPUT_METHOD,
                    )
                ),
                anyOrNull(),
            )
    }

    @Test
    fun testOnDecorSnappedLeft_snapResizes() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)

        windowDecorationActions.onLeftSnap(decor.taskInfo.taskId, InputMethod.UNKNOWN_INPUT_METHOD)

        verify(mockDesktopTasksController)
            .handleInstantSnapResizingTask(
                eq(decor.taskInfo),
                eq(SnapPosition.LEFT),
                eq(ResizeTrigger.SNAP_LEFT_MENU),
                eq(InputMethod.UNKNOWN_INPUT_METHOD),
            )
    }

    @Test
    fun testOnSnapResizeLeft_nonResizable_decorNotSnapped() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor =
            createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM).apply {
                taskInfo.isResizeable = false
            }

        val currentBounds = decor.taskInfo.configuration.windowConfiguration.bounds
        windowDecorationActions.onLeftSnap(decor.taskInfo.taskId, InputMethod.UNKNOWN_INPUT_METHOD)

        verify(mockDesktopTasksController, never())
            .snapToHalfScreen(
                eq(decor.taskInfo),
                eq(currentBounds),
                eq(SnapPosition.LEFT),
                eq(ResizeTrigger.MAXIMIZE_BUTTON),
                eq(InputMethod.UNKNOWN_INPUT_METHOD),
                eq(DEFAULT_DISPLAY),
                onAnimationStart = anyOrNull(),
            )
    }

    @Test
    fun testOnDecorSnappedRight_snapResizes() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)

        windowDecorationActions.onRightSnap(decor.taskInfo.taskId, InputMethod.UNKNOWN_INPUT_METHOD)

        verify(mockDesktopTasksController)
            .handleInstantSnapResizingTask(
                eq(decor.taskInfo),
                eq(SnapPosition.RIGHT),
                eq(ResizeTrigger.SNAP_RIGHT_MENU),
                eq(InputMethod.UNKNOWN_INPUT_METHOD),
            )
    }

    @Test
    fun testOnSnapResizeRight_nonResizable_decorNotSnapped() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor =
            createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM).apply {
                taskInfo.isResizeable = false
            }

        val currentBounds = decor.taskInfo.configuration.windowConfiguration.bounds
        windowDecorationActions.onRightSnap(decor.taskInfo.taskId, InputMethod.UNKNOWN_INPUT_METHOD)

        verify(mockDesktopTasksController, never())
            .snapToHalfScreen(
                eq(decor.taskInfo),
                eq(currentBounds),
                eq(SnapPosition.RIGHT),
                eq(ResizeTrigger.MAXIMIZE_BUTTON),
                eq(InputMethod.UNKNOWN_INPUT_METHOD),
                eq(DEFAULT_DISPLAY),
                onAnimationStart = anyOrNull(),
            )
    }

    @Test
    fun testDecor_onClickToDesktop_movesToDesktopWithSource() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FULLSCREEN)

        windowDecorationActions.onToDesktop(
            decor.taskInfo.taskId,
            DesktopModeTransitionSource.APP_HANDLE_MENU_BUTTON,
        )

        verify(mockDesktopTasksController)
            .moveTaskToDefaultDeskAndActivate(
                eq(decor.taskInfo.taskId),
                any(),
                eq(DesktopModeTransitionSource.APP_HANDLE_MENU_BUTTON),
                anyOrNull(),
            )
    }

    @Test
    fun testDecor_onClickToFullscreen_isFreeform_movesToFullscreen() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)

        windowDecorationActions.onToFullscreen(decor.taskInfo.taskId)

        verify(mockDesktopTasksController)
            .moveToFullscreen(
                decor.taskInfo.taskId,
                DesktopModeTransitionSource.APP_HANDLE_MENU_BUTTON,
                remoteTransition = null,
            )
    }

    @Test
    fun testDecor_onClickToFullscreen_isSplit_movesToFullscreen() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_MULTI_WINDOW)

        windowDecorationActions.onToFullscreen(decor.taskInfo.taskId)

        verify(mockSplitScreenController)
            .moveTaskToFullscreen(
                decor.taskInfo.taskId,
                SplitScreenController.EXIT_REASON_DESKTOP_MODE,
            )
    }

    @Test
    fun testDecor_onClickToFullscreen_nullDecoration_doesNothing() {
        val windowDecorationActions = createDefaultWindowActions()
        val nonExistentTaskId = 999

        windowDecorationActions.onToFullscreen(nonExistentTaskId)

        verify(mockDesktopTasksController, never()).moveToFullscreen(any(), any(), anyOrNull())
        verify(mockSplitScreenController, never()).moveTaskToFullscreen(any(), any())
    }

    @Test
    fun testDecor_onClickToSplitScreen_inPortrait_requestsSplitToTop() {
        // GIVEN the device is in portrait orientation
        val windowDecorationActions = createDefaultWindowActions()
        val resources = spyContext.resources
        val configuration = resources.configuration
        configuration.orientation = Configuration.ORIENTATION_PORTRAIT

        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_MULTI_WINDOW)

        windowDecorationActions.onToSplitScreen(decor.taskInfo.taskId)

        verify(mockDesktopTasksController).requestSplit(decor.taskInfo, leftOrTop = true)
    }

    @Test
    fun testDecor_onClickToSplitScreen_inLandscape_requestsSplitToSide() {
        // GIVEN the device is in landscape orientation
        val windowDecorationActions = createDefaultWindowActions()
        val resources = spyContext.resources
        val configuration = resources.configuration
        configuration.orientation = Configuration.ORIENTATION_LANDSCAPE

        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_MULTI_WINDOW)

        windowDecorationActions.onToSplitScreen(decor.taskInfo.taskId)

        verify(mockDesktopTasksController).requestSplit(decor.taskInfo, leftOrTop = false)
    }

    @Test
    fun testDecor_onClickToOpenBrowser_opensBrowser() {
        doNothing().whenever(spyContext).startActivity(any())
        val uri = Uri.parse("https://www.google.com")
        val intent = Intent(ACTION_MAIN, uri)
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FULLSCREEN)

        windowDecorationActions.onOpenInBrowser(decor.taskInfo.taskId, intent)

        verify(spyContext)
            .startActivityAsUser(
                argThat { intent -> uri.equals(intent.data) && intent.action == ACTION_MAIN },
                any(),
                eq(mockUserHandle),
            )
    }

    @Test
    fun testOnSwitchToBrowser_opensBrowserAndClosesTask() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FULLSCREEN)
        val taskInfo = decor.taskInfo
        val uri = Uri.parse("https://www.google.com")
        val intent = Intent(ACTION_MAIN, uri)
        whenever(mockDesktopTasksController.closeTask(taskInfo))
            .thenReturn(DesktopTasksController.CloseTaskResult.CLOSED_DESKTOP)

        windowDecorationActions.onSwitchToBrowser(taskInfo, intent)

        // Verify that the browser is opened.
        verify(spyContext)
            .startActivityAsUser(
                argThat { intentArg ->
                    uri.equals(intentArg.data) && intentArg.action == ACTION_MAIN
                },
                any(),
                eq(mockUserHandle),
            )
        // Verify that the task is closed.
        verify(mockDesktopTasksController).closeTask(taskInfo, true)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_APP_HANDLE_EDUCATION)
    fun testDecor_createWindowDecoration_setsAppHandleEducationTooltipClickCallbacks() {
        desktopState.canEnterDesktopMode = true

        shellInit.init()

        verify(mockAppHandleEducationController, times(1))
            .setAppHandleEducationTooltipCallbacks(any(), any())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @EnableFlags(com.android.wm.shell.Flags.FLAG_ENABLE_APP_HANDLE_EDU_POPUP)
    @DisableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_APP_HANDLE_EDUCATION)
    fun testDecor_appHandleEduPopupEnabled_setsAppHandleEducationTooltipClickCallbacks() {
        desktopState.canEnterDesktopMode = true

        shellInit.init()

        verify(mockAppHandleEducationController, times(1))
            .setAppHandleEducationTooltipCallbacks(any(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_APP_HANDLE_EDUCATION)
    fun testDecor_invokeOpenHandleMenuCallback_openHandleMenu() {
        desktopState.canEnterDesktopMode = true
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val decor = setUpMockDecorationForTask(task)
        val handleMenuController = mock<HandleMenuController>()
        whenever(decor.handleMenuController).thenReturn(handleMenuController)
        val openHandleMenuCallbackCaptor = argumentCaptor<(Int) -> Unit>()
        // Set task as gmail
        val gmailPackageName = "com.google.android.gm"
        val baseComponent = ComponentName(gmailPackageName, /* class */ "")
        task.baseActivity = baseComponent

        onTaskOpening(task)
        verify(mockAppHandleEducationController, times(1))
            .setAppHandleEducationTooltipCallbacks(openHandleMenuCallbackCaptor.capture(), any())
        openHandleMenuCallbackCaptor.lastValue.invoke(task.taskId)
        bgExecutor.flushAll()
        testShellExecutor.flushAll()

        verify(handleMenuController, times(1)).createHandleMenu(any<Boolean>())
    }

    @Test
    @DisableFlags(
        Flags.FLAG_ENABLE_DESKTOP_WINDOWING_APP_HANDLE_EDUCATION,
        com.android.wm.shell.Flags.FLAG_ENABLE_APP_HANDLE_EDU_POPUP,
    )
    fun testDecor_openTaskWithFlagDisabled_doNotOpenHandleMenu() {
        desktopState.canEnterDesktopMode = true
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        setUpMockDecorationForTask(task)
        val openHandleMenuCallbackCaptor = argumentCaptor<(Int) -> Unit>()
        // Set task as gmail
        val gmailPackageName = "com.google.android.gm"
        val baseComponent = ComponentName(gmailPackageName, /* class */ "")
        task.baseActivity = baseComponent

        onTaskOpening(task)
        verify(mockAppHandleEducationController, never())
            .setAppHandleEducationTooltipCallbacks(openHandleMenuCallbackCaptor.capture(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_APP_HANDLE_EDUCATION)
    fun testDecor_opensHandleMenu_failsNumberOfInstancesCheckWithOneInstance() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        task.baseIntent = Intent()
        task.baseIntent.component = ComponentName.createRelative(context, ".Activity1")
        val decor = setUpMockDecorationForTask(task)
        val handleMenuController = mock<HandleMenuController>()
        whenever(decor.handleMenuController).thenReturn(handleMenuController)

        val recentTask = ActivityManager.RecentTaskInfo()
        recentTask.taskId = task.taskId
        recentTask.baseIntent = task.baseIntent

        onTaskOpening(task)

        val openHandleMenuCallbackCaptor = argumentCaptor<(Int) -> Unit>()
        verify(mockAppHandleEducationController, times(1))
            .setAppHandleEducationTooltipCallbacks(openHandleMenuCallbackCaptor.capture(), any())

        whenever(mockActivityTaskManager.getRecentTasks(any(), any(), any()))
            .thenReturn(listOf(recentTask))

        openHandleMenuCallbackCaptor.lastValue.invoke(task.taskId)
        bgExecutor.flushAll()
        testShellExecutor.flushAll()

        verify(handleMenuController).createHandleMenu(false)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_APP_HANDLE_EDUCATION)
    fun testDecor_opensHandleMenu_passesNumberOfInstancesCheckWithTwoInstances() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        task.baseIntent = Intent()
        task.baseIntent.component = ComponentName.createRelative(context, ".Activity1")
        val decor = setUpMockDecorationForTask(task)
        val handleMenuController = mock<HandleMenuController>()
        whenever(decor.handleMenuController).thenReturn(handleMenuController)

        val recentTask1 = ActivityManager.RecentTaskInfo()
        recentTask1.taskId = task.taskId
        recentTask1.baseIntent = task.baseIntent
        val recentTask2 = ActivityManager.RecentTaskInfo()
        recentTask2.taskId = task.taskId + 1
        recentTask2.baseIntent = Intent()
        recentTask2.baseIntent.component = ComponentName.createRelative(context, ".Activity2")

        onTaskOpening(task)

        val openHandleMenuCallbackCaptor = argumentCaptor<(Int) -> Unit>()
        verify(mockAppHandleEducationController, times(1))
            .setAppHandleEducationTooltipCallbacks(openHandleMenuCallbackCaptor.capture(), any())

        whenever(mockActivityTaskManager.getRecentTasks(any(), any(), any()))
            .thenReturn(listOf(recentTask1, recentTask2))

        openHandleMenuCallbackCaptor.lastValue.invoke(task.taskId)
        bgExecutor.flushAll()
        testShellExecutor.flushAll()

        verify(handleMenuController).createHandleMenu(true)
    }

    @Test
    fun testOpenHandleMenu_nullDecoration_doesNotExecuteOnBgThread() {
        val windowDecorationActions = createDefaultWindowActions()
        val nonExistentTaskId = 999

        windowDecorationActions.onOpenHandleMenu(nonExistentTaskId)

        verify(mockActivityTaskManager, never()).getRecentTasks(any(), any(), any())
    }

    @Test
    fun testOpenHandleMenu_nullTaskInfoOnBgThread_doesNotCreateHandleMenu() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskId = decor.taskInfo.taskId
        val handleMenuController = mock<HandleMenuController>()
        whenever(decor.handleMenuController).thenReturn(handleMenuController)

        // Simulate taskInfo becoming null before background execution
        whenever(decor.taskInfo).thenReturn(null)

        windowDecorationActions.onOpenHandleMenu(taskId)
        bgExecutor.flushAll()
        testShellExecutor.flushAll()

        verify(mockActivityTaskManager, never()).getRecentTasks(any(), any(), any())
        verify(handleMenuController, never()).createHandleMenu(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_APP_HANDLE_EDUCATION)
    fun testDecor_invokeOnToDesktopCallback_setsAppHandleEducationTooltipClickCallbacks() {
        desktopState.canEnterDesktopMode = true
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        setUpMockDecorationsForTasks(task)
        onTaskOpening(task)
        val onToDesktopCallbackCaptor = argumentCaptor<(Int, DesktopModeTransitionSource) -> Unit>()

        verify(mockAppHandleEducationController, times(1))
            .setAppHandleEducationTooltipCallbacks(any(), onToDesktopCallbackCaptor.capture())
        onToDesktopCallbackCaptor.lastValue.invoke(
            task.taskId,
            DesktopModeTransitionSource.APP_HANDLE_MENU_BUTTON,
        )

        verify(mockDesktopTasksController, times(1))
            .moveTaskToDefaultDeskAndActivate(any(), any(), any(), anyOrNull())
    }

    @Test
    fun testOnDisplayRotation_tasksOutOfValidArea_taskBoundsUpdated() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val secondTask =
            createTask(displayId = task.displayId, windowingMode = WINDOWING_MODE_FREEFORM)
        val thirdTask =
            createTask(displayId = task.displayId, windowingMode = WINDOWING_MODE_FREEFORM)

        ExtendedMockito.doReturn(true).`when` {
            DragPositioningCallbackUtility.snapTaskBoundsIfNecessary(any(), any())
        }
        setUpMockDecorationsForTasks(task, secondTask, thirdTask)

        onTaskOpening(task)
        onTaskOpening(secondTask)
        onTaskOpening(thirdTask)

        val wct = mock<WindowContainerTransaction>()

        displayChangingListener.onDisplayChange(
            task.displayId,
            Surface.ROTATION_0,
            Surface.ROTATION_90,
            null,
            wct,
        )

        verify(wct).setBounds(eq(task.token), any())
        verify(wct).setBounds(eq(secondTask.token), any())
        verify(wct).setBounds(eq(thirdTask.token), any())
    }

    @Test
    fun testOnDisplayRotation_taskInValidArea_taskBoundsNotUpdated() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val secondTask =
            createTask(displayId = task.displayId, windowingMode = WINDOWING_MODE_FREEFORM)
        val thirdTask =
            createTask(displayId = task.displayId, windowingMode = WINDOWING_MODE_FREEFORM)

        ExtendedMockito.doReturn(false).`when` {
            DragPositioningCallbackUtility.snapTaskBoundsIfNecessary(any(), any())
        }
        setUpMockDecorationsForTasks(task, secondTask, thirdTask)

        onTaskOpening(task)
        onTaskOpening(secondTask)
        onTaskOpening(thirdTask)

        val wct = mock<WindowContainerTransaction>()
        displayChangingListener.onDisplayChange(
            task.displayId,
            Surface.ROTATION_0,
            Surface.ROTATION_90,
            null,
            wct,
        )

        verify(wct, never()).setBounds(eq(task.token), any())
        verify(wct, never()).setBounds(eq(secondTask.token), any())
        verify(wct, never()).setBounds(eq(thirdTask.token), any())
    }

    @Test
    fun testOnDisplayRotation_sameOrientationRotation_taskBoundsNotUpdated() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val secondTask =
            createTask(displayId = task.displayId, windowingMode = WINDOWING_MODE_FREEFORM)
        val thirdTask =
            createTask(displayId = task.displayId, windowingMode = WINDOWING_MODE_FREEFORM)

        setUpMockDecorationsForTasks(task, secondTask, thirdTask)

        onTaskOpening(task)
        onTaskOpening(secondTask)
        onTaskOpening(thirdTask)

        val wct = mock<WindowContainerTransaction>()
        displayChangingListener.onDisplayChange(
            task.displayId,
            Surface.ROTATION_0,
            Surface.ROTATION_180,
            null,
            wct,
        )

        verify(wct, never()).setBounds(eq(task.token), any())
        verify(wct, never()).setBounds(eq(secondTask.token), any())
        verify(wct, never()).setBounds(eq(thirdTask.token), any())
    }

    @Test
    fun testOnDisplayRotation_differentDisplayId_taskBoundsNotUpdated() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val secondTask = createTask(displayId = -2, windowingMode = WINDOWING_MODE_FREEFORM)
        val thirdTask = createTask(displayId = -3, windowingMode = WINDOWING_MODE_FREEFORM)

        ExtendedMockito.doReturn(true).`when` {
            DragPositioningCallbackUtility.snapTaskBoundsIfNecessary(any(), any())
        }
        setUpMockDecorationsForTasks(task, secondTask, thirdTask)

        onTaskOpening(task)
        onTaskOpening(secondTask)
        onTaskOpening(thirdTask)

        val wct = mock<WindowContainerTransaction>()
        displayChangingListener.onDisplayChange(
            task.displayId,
            Surface.ROTATION_0,
            Surface.ROTATION_90,
            null,
            wct,
        )

        verify(wct).setBounds(eq(task.token), any())
        verify(wct, never()).setBounds(eq(secondTask.token), any())
        verify(wct, never()).setBounds(eq(thirdTask.token), any())
    }

    @Test
    fun testOnDisplayRotation_nonFreeformTask_taskBoundsNotUpdated() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val secondTask = createTask(displayId = -2, windowingMode = WINDOWING_MODE_FULLSCREEN)
        val thirdTask = createTask(displayId = -3, windowingMode = WINDOWING_MODE_PINNED)

        ExtendedMockito.doReturn(true).`when` {
            DragPositioningCallbackUtility.snapTaskBoundsIfNecessary(any(), any())
        }
        setUpMockDecorationsForTasks(task, secondTask, thirdTask)

        onTaskOpening(task)
        onTaskOpening(secondTask)
        onTaskOpening(thirdTask)

        val wct = mock<WindowContainerTransaction>()
        displayChangingListener.onDisplayChange(
            task.displayId,
            Surface.ROTATION_0,
            Surface.ROTATION_90,
            null,
            wct,
        )

        verify(wct).setBounds(eq(task.token), any())
        verify(wct, never()).setBounds(eq(secondTask.token), any())
        verify(wct, never()).setBounds(eq(thirdTask.token), any())
    }

    @Test
    fun testOnTopologyChanged_cancelsDrag() {
        val decoration1 = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        val decoration2 = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        val decoration3 = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)

        val listenerArgumentCaptor = argumentCaptor<DisplayController.OnDisplaysChangedListener>()
        verify(mockDisplayController, atLeastOnce())
            .addDisplayWindowListener(listenerArgumentCaptor.capture())
        listenerArgumentCaptor.allValues.forEach { it.onTopologyChanged(mock()) }

        verify(decoration1).cancelDrag()
        verify(decoration2).cancelDrag()
        verify(decoration3).cancelDrag()
    }

    @Test
    fun testCloseButtonInFreeform_closeWindow_ignoreMoveEventsWithoutBoundsChange() {
        val onClickListenerCaptor = argumentCaptor<View.OnClickListener>()
        val gestureInterceptorCaptor = argumentCaptor<WindowDecorLinearLayout.GestureInterceptor>()
        val decor =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                onCaptionButtonClickListener = onClickListenerCaptor,
                gestureInterceptor = gestureInterceptorCaptor,
            )

        mockTaskPositioner.stub {
            on { onDragPositioningStart(any(), any(), any(), any(), any()) } doReturn INITIAL_BOUNDS
            on { onDragPositioningMove(any(), any(), any()) } doReturn
                DragPositioningCallback.OnDragPositioningResult(INITIAL_BOUNDS)
            on { onDragPositioningEnd(any(), any(), any()) } doReturn INITIAL_BOUNDS
        }

        val viewRootImpl = mock<ViewRootImpl> { on { inputToken } doReturn null }
        val view =
            mock<View> {
                on { id } doReturn R.id.close_window
                on { getViewRootImpl() } doReturn viewRootImpl
            }

        gestureInterceptorCaptor.firstValue.onTouch(
            view,
            MotionEvent.obtain(
                SystemClock.uptimeMillis(),
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_DOWN,
                /* x= */ 0f,
                /* y= */ 0f,
                /* metaState= */ 0,
            ),
        )
        gestureInterceptorCaptor.firstValue.onTouch(
            view,
            MotionEvent.obtain(
                SystemClock.uptimeMillis(),
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_MOVE,
                /* x= */ 0f,
                /* y= */ 0f,
                /* metaState= */ 0,
            ),
        )
        gestureInterceptorCaptor.firstValue.onTouch(
            view,
            MotionEvent.obtain(
                SystemClock.uptimeMillis(),
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP,
                /* x= */ 0f,
                /* y= */ 0f,
                /* metaState= */ 0,
            ),
        )
        onClickListenerCaptor.firstValue.onClick(view)

        verify(mockDesktopTasksController).closeTask(decor.taskInfo)
    }

    @Test
    fun testOnTouchWithClassification_doesNothing() {
        val onClickListenerCaptor = argumentCaptor<View.OnClickListener>()
        val gestureInterceptorCaptor = argumentCaptor<WindowDecorLinearLayout.GestureInterceptor>()
        val decor =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                onCaptionButtonClickListener = onClickListenerCaptor,
                gestureInterceptor = gestureInterceptorCaptor,
            )

        val view = mock<View> { on { id } doReturn R.id.desktop_mode_caption }

        val onTouchListener = gestureInterceptorCaptor.firstValue
        assertFalse(
            onTouchListener.onTouch(
                view,
                createMotionEvent(
                    MotionEvent.ACTION_DOWN,
                    x = 0f,
                    y = 0f,
                    source = InputDevice.SOURCE_MOUSE,
                    classification = MotionEvent.CLASSIFICATION_TWO_FINGER_SWIPE,
                ),
            )
        )

        verify(mockDesktopTasksController, never())
            .moveTaskToFront(
                anyOrNull<RunningTaskInfo>(),
                anyOrNull(),
                anyOrNull<UnminimizeReason>(),
            )

        assertFalse(
            onTouchListener.onTouch(
                view,
                createMotionEvent(
                    MotionEvent.ACTION_UP,
                    x = 0f,
                    y = 0f,
                    source = InputDevice.SOURCE_MOUSE,
                    classification = MotionEvent.CLASSIFICATION_TWO_FINGER_SWIPE,
                ),
            )
        )
    }

    @Test
    @DisableFlags(Flags.FLAG_DISABLE_DESKTOP_WINDOWING_FULL_IMMERSIVE)
    fun testImmersiveRestoreButtonClick_exitsImmersiveMode() {
        val onClickListenerCaptor = argumentCaptor<View.OnClickListener>()
        val decor =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                onCaptionButtonClickListener = onClickListenerCaptor,
                requestingImmersive = true,
            )
        val view = mock<View> { on { id } doReturn R.id.maximize_window }
        mockDesktopRepository.stub {
            on { isTaskInFullImmersiveState(decor.taskInfo.taskId) } doReturn true
        }

        onClickListenerCaptor.firstValue.onClick(view)

        verify(mockDesktopImmersiveController)
            .moveTaskToNonImmersive(
                decor.taskInfo,
                DesktopImmersiveController.ExitReason.USER_INTERACTION,
            )
    }

    @Test
    fun testMaximizeButtonClick_notRequestingImmersive_togglesDesktopTaskSize() {
        val onClickListenerCaptor = argumentCaptor<View.OnClickListener>()
        val decor =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                onCaptionButtonClickListener = onClickListenerCaptor,
                requestingImmersive = false,
            )
        val view = mock<View> { on { id } doReturn R.id.maximize_window }

        onClickListenerCaptor.firstValue.onClick(view)

        verify(mockDesktopTasksController)
            .toggleDesktopTaskSize(
                eq(decor.taskInfo),
                eq(
                    ToggleTaskSizeInteraction(
                        ToggleTaskSizeInteraction.Direction.MAXIMIZE,
                        ToggleTaskSizeInteraction.Source.HEADER_BUTTON_TO_MAXIMIZE,
                        InputMethod.UNKNOWN_INPUT_METHOD,
                    )
                ),
                anyOrNull(),
            )
    }

    @Test
    @DisableFlags(Flags.FLAG_DISABLE_DESKTOP_WINDOWING_FULL_IMMERSIVE)
    fun testImmersiveMenuOptionClick_entersImmersiveMode() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                requestingImmersive = true,
            )
        mockDesktopRepository.stub {
            on { isTaskInFullImmersiveState(decor.taskInfo.taskId) } doReturn false
        }

        windowDecorationActions.onImmersiveOrRestore(decor.taskInfo)

        verify(mockDesktopImmersiveController).moveTaskToImmersive(decor.taskInfo)
    }

    @Test
    @DisableFlags(Flags.FLAG_DISABLE_DESKTOP_WINDOWING_FULL_IMMERSIVE)
    fun testImmersiveMenuOptionClick_exitsTiling() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                requestingImmersive = true,
            )
        mockDesktopRepository.stub {
            on { isTaskInFullImmersiveState(decor.taskInfo.taskId) } doReturn false
        }

        windowDecorationActions.onImmersiveOrRestore(decor.taskInfo)

        verify(mockTilingWindowDecoration)
            .removeTaskIfTiled(decor.taskInfo.displayId, decor.taskInfo.taskId)
    }

    @Test
    fun testOnTaskInfoChanged_enableShellTransitionsFlag() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)

        onTaskOpening(task, taskSurface)
        assertTrue(windowDecorByTaskIdSpy.contains(task.taskId))

        whenever(decoration.hasGlobalFocus).thenReturn(true)
        desktopModeWindowDecorViewModel.onTaskInfoChanged(task)
        verify(decoration).relayout(eq(task), eq(true), anyOrNull())

        whenever(decoration.hasGlobalFocus).thenReturn(false)
        desktopModeWindowDecorViewModel.onTaskInfoChanged(task)
        verify(decoration).relayout(eq(task), eq(false), anyOrNull())
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_WINDOW_DECOR_RELAYOUT_DURING_TOGGLE_RESIZE)
    fun testOnTaskInfoChanged_duringToggleResizing_defersRelayout() {
        val listenerCaptor = argumentCaptor<OnTaskResizeAnimationListener>()
        shellInit.init()
        verify(mockDesktopTasksController)
            .setOnTaskResizeAnimationListener(listenerCaptor.capture())
        val resizeListener = listenerCaptor.firstValue

        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)

        onTaskOpening(task, taskSurface)
        assertTrue(windowDecorByTaskIdSpy.contains(task.taskId))

        whenever(mockDesktopTasksController.isToggleResizing(task.taskId)).thenReturn(true)

        desktopModeWindowDecorViewModel.onTaskInfoChanged(task)

        verify(decoration, never()).relayout(any(), any(), any())
        verify(decoration).updateTaskInfo(task)

        whenever(mockDesktopTasksController.isToggleResizing(task.taskId)).thenReturn(false)

        resizeListener.onAnimationEnd(task.taskId)

        verify(decoration).relayout(eq(task), any(), anyOrNull())
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_WINDOW_DECOR_RELAYOUT_DURING_TOGGLE_RESIZE)
    fun testOnTaskInfoChanged_duringToggleResizing_transitionConsumed_triggersRelayout() {
        val listenerCaptor = argumentCaptor<OnTaskResizeAnimationListener>()
        shellInit.init()
        verify(mockDesktopTasksController)
            .setOnTaskResizeAnimationListener(listenerCaptor.capture())
        val resizeListener = listenerCaptor.firstValue

        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)

        onTaskOpening(task, taskSurface)
        assertTrue(windowDecorByTaskIdSpy.contains(task.taskId))

        whenever(mockDesktopTasksController.isToggleResizing(task.taskId)).thenReturn(true)

        desktopModeWindowDecorViewModel.onTaskInfoChanged(task)

        verify(decoration, never()).relayout(any(), any(), any())
        verify(decoration).updateTaskInfo(task)

        whenever(mockDesktopTasksController.isToggleResizing(task.taskId)).thenReturn(false)

        resizeListener.onTransitionConsumed(task.taskId)

        verify(decoration).relayout(eq(task), any(), anyOrNull())
    }

    @Test
    @DisableFlags(Flags.FLAG_DEFER_WINDOW_DECOR_RELAYOUT_DURING_TOGGLE_RESIZE)
    fun testOnTaskInfoChanged_duringToggleResizing_flagDisabled_doesNotDeferRelayout() {
        val listenerCaptor = argumentCaptor<OnTaskResizeAnimationListener>()
        shellInit.init()
        verify(mockDesktopTasksController)
            .setOnTaskResizeAnimationListener(listenerCaptor.capture())

        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)

        onTaskOpening(task, taskSurface)
        assertTrue(windowDecorByTaskIdSpy.contains(task.taskId))

        whenever(mockDesktopTasksController.isToggleResizing(task.taskId)).thenReturn(true)

        desktopModeWindowDecorViewModel.onTaskInfoChanged(task)

        verify(decoration).relayout(eq(task), any(), anyOrNull())
        verify(decoration, never()).updateTaskInfo(task)
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_WINDOW_DECOR_RELAYOUT_DURING_TOGGLE_RESIZE)
    fun testOnTaskInfoChanged_flagEnabled_notToggleResizing_doesNotDeferRelayout() {
        shellInit.init()
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)

        onTaskOpening(task, taskSurface)
        assertTrue(windowDecorByTaskIdSpy.contains(task.taskId))

        whenever(mockDesktopTasksController.isToggleResizing(task.taskId)).thenReturn(false)

        desktopModeWindowDecorViewModel.onTaskInfoChanged(task)

        verify(decoration).relayout(eq(task), any(), anyOrNull())
        verify(decoration, never()).updateTaskInfo(task)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_BUG_FIXES_FOR_SECONDARY_DISPLAY)
    fun testGestureExclusionChanged_updatesDecorations() {
        val captor = argumentCaptor<ISystemGestureExclusionListener>()
        verify(mockWindowManager)
            .registerSystemGestureExclusionListener(captor.capture(), eq(DEFAULT_DISPLAY))
        val task =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                displayId = DEFAULT_DISPLAY,
            )
        val task2 =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                displayId = DEFAULT_DISPLAY,
            )
        val newRegion = Region.obtain().apply { set(Rect(0, 0, 1600, 80)) }

        captor.firstValue.onSystemGestureExclusionChanged(DEFAULT_DISPLAY, newRegion, newRegion)
        testShellExecutor.flushAll()

        verify(task).onExclusionRegionChanged(newRegion)
        verify(task2).onExclusionRegionChanged(newRegion)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_BUG_FIXES_FOR_SECONDARY_DISPLAY)
    fun testGestureExclusionChanged_updatesDecorations_onlyOnItsDisplayId() {
        val gestureExclusionCaptor = argumentCaptor<ISystemGestureExclusionListener>()
        val displayListenerCaptor = argumentCaptor<DisplayController.OnDisplaysChangedListener>()
        verify(mockDisplayController, times(2))
            .addDisplayWindowListener(displayListenerCaptor.capture())
        val gestureTrackerListener =
            displayListenerCaptor.allValues.first { it is WindowDecorationGestureExclusionTracker }
        gestureTrackerListener.onDisplayAdded(DEFAULT_DISPLAY)
        gestureTrackerListener.onDisplayAdded(SECOND_DISPLAY)
        verify(mockWindowManager)
            .registerSystemGestureExclusionListener(
                gestureExclusionCaptor.capture(),
                eq(DEFAULT_DISPLAY),
            )
        verify(mockWindowManager)
            .registerSystemGestureExclusionListener(
                gestureExclusionCaptor.capture(),
                eq(SECOND_DISPLAY),
            )
        val task =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                displayId = DEFAULT_DISPLAY,
            )
        val task2 =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                displayId = SECOND_DISPLAY,
            )
        val newRegion = Region.obtain().apply { set(Rect(0, 0, 1600, 80)) }

        gestureExclusionCaptor.firstValue.onSystemGestureExclusionChanged(
            SECOND_DISPLAY,
            newRegion,
            newRegion,
        )
        testShellExecutor.flushAll()

        verify(task, never()).onExclusionRegionChanged(newRegion)
        verify(task2).onExclusionRegionChanged(newRegion)
    }

    @Test
    @DisableFlags(
        Flags.FLAG_ENABLE_BUG_FIXES_FOR_SECONDARY_DISPLAY,
        Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS,
    )
    fun testGestureExclusionChanged_otherDisplay_skipsDecorationUpdate() {
        val captor = argumentCaptor<ISystemGestureExclusionListener>()
        verify(mockWindowManager)
            .registerSystemGestureExclusionListener(captor.capture(), eq(DEFAULT_DISPLAY))
        val task =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                displayId = DEFAULT_DISPLAY,
            )
        val task2 = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM, displayId = 2)
        val newRegion = Region.obtain().apply { set(Rect(0, 0, 1600, 80)) }

        captor.firstValue.onSystemGestureExclusionChanged(DEFAULT_DISPLAY, newRegion, newRegion)
        testShellExecutor.flushAll()

        verify(task).onExclusionRegionChanged(newRegion)
        verify(task2, never()).onExclusionRegionChanged(newRegion)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun testOnTaskOpening_startingAppBubbleTask_skipsWindowDecorationCreation() {
        val taskInfo = createTask(windowingMode = WINDOWING_MODE_MULTI_WINDOW)
        bubbleHelper.stub { on { isAppBubbleTask(taskInfo) } doReturn true }

        val isWindowDecorCreated =
            desktopModeWindowDecorViewModel.onTaskOpening(
                taskInfo,
                SurfaceControl(), /* taskSurface */
                StubTransaction(), /* startT */
                StubTransaction(), /* finishT */
            )

        assertThat(isWindowDecorCreated).isFalse()
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun testOnTaskOpening_expandedBubbleTask_skipsWindowDecorationCreation() {
        val taskInfo =
            createTask(windowingMode = WINDOWING_MODE_MULTI_WINDOW).apply {
                // Bubble task is launched with ActivityOptions#setTaskAlwaysOnTop
                // in BubbleTaskViewListener#onInitialized.
                configuration.windowConfiguration.setAlwaysOnTop(true)
            }
        bubbleController.stub { on { hasStableBubbleForTask(taskInfo.taskId) } doReturn true }

        val isWindowDecorCreated =
            desktopModeWindowDecorViewModel.onTaskOpening(
                taskInfo,
                SurfaceControl(), /* taskSurface */
                StubTransaction(), /* startT */
                StubTransaction(), /* finishT */
            )

        assertThat(isWindowDecorCreated).isFalse()
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun testOnTaskChanging_collapsedBubbleTask_skipsWindowDecorationCreation() {
        val taskInfo = createTask(windowingMode = WINDOWING_MODE_MULTI_WINDOW)
        bubbleController.stub { on { hasStableBubbleForTask(taskInfo.taskId) } doReturn true }

        desktopModeWindowDecorViewModel.onTaskChanging(
            taskInfo,
            SurfaceControl(), /* taskSurface */
            StubTransaction(), /* startT */
            StubTransaction(), /* finishT */
        )

        assertThat(windowDecorByTaskIdSpy.contains(taskInfo.taskId)).isFalse()
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun testOnTaskChanging_convertTaskToBubble_destroysWindowDecoration() {
        val taskInfo = createTask(windowingMode = WINDOWING_MODE_MULTI_WINDOW)
        bubbleController.stub { on { hasStableBubbleForTask(taskInfo.taskId) } doReturn true }
        val mockDecoration = mock<WindowDecorationWrapper>()
        windowDecorByTaskIdSpy.put(taskInfo.taskId, mockDecoration)

        desktopModeWindowDecorViewModel.onTaskChanging(
            taskInfo,
            SurfaceControl(), /* taskSurface */
            StubTransaction(), /* startT */
            StubTransaction(), /* finishT */
        )

        verify(mockDecoration).close()
    }

    @Test
    fun testOnFreeformWindowDragEnd_toDesktopModeDisplay_updateBounds() {
        val gestureInterceptorCaptor = argumentCaptor<WindowDecorLinearLayout.GestureInterceptor>()
        val decor =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                gestureInterceptor = gestureInterceptorCaptor,
            )

        val touchListener = gestureInterceptorCaptor.firstValue
        if (touchListener is DesktopModeTouchEventListener) {
            val taskInfo = decor.taskInfo
            shellDesktopState.overrideWindowDropTargetEligibility[DEFAULT_DISPLAY] = true
            shellDesktopState.overrideWindowDropTargetEligibility[SECOND_DISPLAY] = true
            val mockInputToken = mock<IBinder>()
            val mockViewRootImpl = mock<ViewRootImpl> { on { inputToken } doReturn mockInputToken }
            val view = mock<View> { on { getViewRootImpl() } doReturn mockViewRootImpl }
            mockTaskPositioner.stub {
                on { onDragPositioningStart(any(), any(), any(), any(), any()) } doReturn
                    INITIAL_BOUNDS
                on { onDragPositioningMove(any(), any(), any()) } doReturn
                    DragPositioningCallback.OnDragPositioningResult(BOUNDS_AFTER_FIRST_MOVE)
                on { onDragPositioningEnd(any(), any(), any()) } doReturn
                    BOUNDS_ON_DRAG_END_DESKTOP_ACCEPTED
            }
            mockDesktopTasksController.stub {
                on {
                    onDragPositioningEnd(any(), any(), any(), any(), any(), any(), any())
                } doReturn false
            }

            touchListener.handleMotionEvent(
                view,
                MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 0f, 0f, 0).apply {
                    displayId = DEFAULT_DISPLAY
                },
            )
            // ACTION_MOVE on desktop-mode display
            touchListener.handleMotionEvent(
                view,
                MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_MOVE, 10f, 10f, 0).apply {
                    displayId = SECOND_DISPLAY
                },
            )

            // Verify point icon does not change and bounds changes
            verify(mockInputManager, never()).setPointerIcon(any(), any(), any(), any(), any())
            verify(mockDesktopTasksController)
                .onDragPositioningMove(
                    eq(taskInfo),
                    any<SurfaceControl>(),
                    eq(SECOND_DISPLAY),
                    eq(10f),
                    eq(10f),
                    eq(BOUNDS_AFTER_FIRST_MOVE),
                )

            // ACTION_UP on desktop-mode display
            touchListener.handleMotionEvent(
                view,
                MotionEvent.obtain(0L, 2L, MotionEvent.ACTION_UP, 20f, 20f, 0).apply {
                    displayId = SECOND_DISPLAY
                },
            )

            // Verify point icon does not change and bounds changes
            verify(mockInputManager, never()).setPointerIcon(any(), any(), any(), any(), any())
            verify(mockDesktopTasksController)
                .onDragPositioningEnd(
                    eq(taskInfo),
                    any<SurfaceControl>(),
                    eq(PointF(20f, 20f)),
                    eq(BOUNDS_ON_DRAG_END_DESKTOP_ACCEPTED),
                    any<Rect>(),
                    any<Rect>(),
                    any<MotionEvent>(),
                )
            verify(mockMultiDisplayDragMoveIndicatorController, never()).onDragEnd(any(), any())
        } else {
            fail("touchListener was not a DesktopModeTouchEventListener as expected.")
        }
    }

    @Test
    fun nullDecor_shouldNotInitializeTiling() {
        mockDesktopRepository.stub { on { getLeftTiledTask(1) } doReturn 1 }
        mockDesktopRepository.stub { on { getRightTiledTask(2) } doReturn 2 }
        windowDecorByTaskIdSpy.stub { on { get(1) } doReturn null }
        windowDecorByTaskIdSpy.stub { on { get(2) } doReturn null }
        mockTilingWindowDecoration.stub { on { tilingDeskActive(any()) } doReturn false }

        desktopModeWindowDecorViewModel.onDeskActivated(1, 2)

        verify(mockTilingWindowDecoration, never())
            .snapToHalfScreen(
                taskInfo = any(),
                windowDecoration = any(),
                position = any(),
                currentBounds = any(),
                destinationDisplayId = any(),
                destinationBounds = any(),
                onAnimationStart = anyOrNull(),
            )
    }

    @Test
    fun nonNullDecor_shouldInitializeTiling() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)
        onTaskOpening(task, taskSurface)
        mockDesktopRepository.stub { on { getLeftTiledTask(1) } doReturn task.taskId }
        mockDesktopRepository.stub { on { getRightTiledTask(1) } doReturn task.taskId }
        mockTilingWindowDecoration.stub { on { tilingDeskActive(any()) } doReturn false }
        windowDecorByTaskIdSpy.stub { on { get(task.taskId) } doReturn decoration }
        decoration.stub { on { taskInfo } doReturn task }

        desktopModeWindowDecorViewModel.onDeskActivated(1, 2)

        verify(mockTilingWindowDecoration, times(2))
            .snapToHalfScreen(
                taskInfo = any(),
                windowDecoration = any(),
                position = any(),
                currentBounds = any(),
                destinationDisplayId = any(),
                destinationBounds = any(),
                onAnimationStart = anyOrNull(),
            )
    }

    @Test
    fun testOnFreeformWindowDragMove_toNonDesktopModeDisplay_setsNoDropIcon() {
        val gestureInterceptorCaptor = argumentCaptor<WindowDecorLinearLayout.GestureInterceptor>()
        val decor =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FREEFORM,
                gestureInterceptor = gestureInterceptorCaptor,
            )

        val touchListener = gestureInterceptorCaptor.firstValue
        if (touchListener is DesktopModeTouchEventListener) {
            val taskInfo = decor.taskInfo
            shellDesktopState.overrideWindowDropTargetEligibility[DEFAULT_DISPLAY] = true
            shellDesktopState.overrideWindowDropTargetEligibility[SECOND_DISPLAY] = false
            val mockInputToken = mock<IBinder>()
            val mockViewRootImpl = mock<ViewRootImpl> { on { inputToken } doReturn mockInputToken }
            val view = mock<View> { on { getViewRootImpl() } doReturn mockViewRootImpl }
            mockTaskPositioner.stub {
                on { onDragPositioningStart(any(), any(), any(), any(), any()) } doReturn
                    INITIAL_BOUNDS
                on { onDragPositioningMove(any(), any(), any()) } doReturn
                    DragPositioningCallback.OnDragPositioningResult(BOUNDS_AFTER_FIRST_MOVE)
                on { onDragPositioningEnd(any(), any(), any()) } doReturn
                    BOUNDS_IGNORED_ON_NON_DESKTOP
            }
            mockDesktopTasksController.stub {
                on {
                    onDragPositioningEnd(any(), any(), any(), any(), any(), any(), any())
                } doReturn true
            }

            touchListener.handleMotionEvent(
                view,
                MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 0f, 0f, 0).apply {
                    displayId = DEFAULT_DISPLAY
                },
            )
            // ACTION_MOVE on desktop-mode display
            touchListener.handleMotionEvent(
                view,
                MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_MOVE, 10f, 10f, 0).apply {
                    displayId = DEFAULT_DISPLAY
                },
            )

            // Verify point icon does not change and bounds changes
            verify(mockInputManager, never()).setPointerIcon(any(), any(), any(), any(), any())
            verify(mockDesktopTasksController)
                .onDragPositioningMove(
                    eq(taskInfo),
                    any(),
                    eq(DEFAULT_DISPLAY),
                    eq(10f),
                    eq(10f),
                    eq(BOUNDS_AFTER_FIRST_MOVE),
                )

            // ACTION_MOVE to non-desktop-mode display
            touchListener.handleMotionEvent(
                view,
                MotionEvent.obtain(0L, 2L, MotionEvent.ACTION_MOVE, 20f, 20f, 0).apply {
                    displayId = SECOND_DISPLAY
                },
            )

            // Verify point icon changes and bounds stays the same
            verify(mockInputManager)
                .setPointerIcon(
                    argThat { icon -> icon.type == PointerIcon.TYPE_NO_DROP },
                    eq(SECOND_DISPLAY),
                    any(),
                    eq(0),
                    eq(mockInputToken),
                )
            verify(mockDesktopTasksController)
                .onDragPositioningMove(
                    eq(taskInfo),
                    any(),
                    eq(SECOND_DISPLAY),
                    eq(20f),
                    eq(20f),
                    eq(BOUNDS_AFTER_FIRST_MOVE),
                )

            // ACTION_UP on non-desktop-mode display
            touchListener.handleMotionEvent(
                view,
                MotionEvent.obtain(0L, 2L, MotionEvent.ACTION_UP, 30f, 30f, 0).apply {
                    displayId = SECOND_DISPLAY
                },
            )

            // Verify point icon changes and bounds resets to initial bounds
            verify(mockInputManager)
                .setPointerIcon(
                    argThat { icon -> icon.type == PointerIcon.TYPE_ARROW },
                    eq(SECOND_DISPLAY),
                    any(),
                    eq(0),
                    eq(mockInputToken),
                )
            verify(mockDesktopTasksController)
                .onDragPositioningEnd(
                    eq(taskInfo),
                    any<SurfaceControl>(),
                    eq(PointF(30f, 30f)),
                    eq(BOUNDS_IGNORED_ON_NON_DESKTOP),
                    any<Rect>(),
                    any<Rect>(),
                    any<MotionEvent>(),
                )
            verify(mockMultiDisplayDragMoveIndicatorController)
                .onDragEnd(eq(taskInfo.taskId), any())
        } else {
            fail("touchListener was not a DesktopModeTouchEventListener as expected.")
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_NO_DROP_CURSOR_ON_FULLSCREEN_CAPTION_DRAG)
    fun testFullscreenCaptionHeaderDrag_setsNoDropCursorIcon_andResetsOnUp() {
        val gestureInterceptorCaptor = argumentCaptor<WindowDecorLinearLayout.GestureInterceptor>()
        val decor =
            createOpenTaskDecoration(
                windowingMode = WINDOWING_MODE_FULLSCREEN,
                gestureInterceptor = gestureInterceptorCaptor,
            )
        whenever(decor.isFullscreenHeader).thenReturn(true)

        val touchListener = gestureInterceptorCaptor.firstValue
        assertIs<DesktopModeTouchEventListener>(touchListener)
        val mockInputToken = mock<IBinder>()
        val mockViewRootImpl = mock<ViewRootImpl> { on { inputToken } doReturn mockInputToken }
        val fullscreenHeaderView =
            mock<WindowDecorLinearLayout> { on { getViewRootImpl() } doReturn mockViewRootImpl }

        touchListener.handleMotionEvent(
            fullscreenHeaderView,
            MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 0f, 0f, 0).apply {
                displayId = DEFAULT_DISPLAY
            },
        )

        touchListener.handleMotionEvent(
            fullscreenHeaderView,
            MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_MOVE, 10f, 10f, 0).apply {
                displayId = DEFAULT_DISPLAY
            },
        )

        // Verify pointer icon set to TYPE_NO_DROP
        verify(mockInputManager)
            .setPointerIcon(
                argThat { icon -> icon.type == PointerIcon.TYPE_NO_DROP },
                eq(DEFAULT_DISPLAY),
                any(),
                eq(0),
                eq(mockInputToken),
            )

        touchListener.handleMotionEvent(
            fullscreenHeaderView,
            MotionEvent.obtain(0L, 2L, MotionEvent.ACTION_UP, 10f, 10f, 0).apply {
                displayId = DEFAULT_DISPLAY
            },
        )

        // Verify pointer icon reset to TYPE_ARROW
        verify(mockInputManager)
            .setPointerIcon(
                argThat { icon -> icon.type == PointerIcon.TYPE_ARROW },
                eq(DEFAULT_DISPLAY),
                any(),
                eq(0),
                eq(mockInputToken),
            )
    }

    @Test
    fun testOnTaskResizeAnimationEnd_requestsMaximizeButtonFocus() {
        // Capture the listener set on DesktopTasksController during initialization.
        val listenerCaptor = argumentCaptor<OnTaskResizeAnimationListener>()
        shellInit.init()
        verify(mockDesktopTasksController)
            .setOnTaskResizeAnimationListener(listenerCaptor.capture())
        val listener = listenerCaptor.firstValue

        // Create a task with a window decoration.
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskInfo = decor.taskInfo

        // Simulate the end of a resize animation for the task.
        listener.onAnimationEnd(taskInfo.taskId)

        // Verify that a request to focus the maximize button is made on the decoration.
        // This is important for accessibility services like Talkback.
        verify(decor).requestFocusMaximizeButton()
    }

    @Test
    fun onManageWindows_snapshotListOnlyIncludesMatchingPackages() {
        val mockManageWindowsMenuController = mock<ManageWindowsMenuController>()
        // Create a task that resolved to the given package
        val baseIntent1 =
            Intent().apply {
                component =
                    ComponentName(
                        "WindowDecorationTests",
                        "com.android.wm.shell.windowdecor.DesktopModeWindowDecorViewModelTests",
                    )
            }
        val callingDecor =
            createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM).apply {
                // Base intent must be set for task info as well since package name for calling task
                // is queried from task info.
                taskInfo.baseIntent = baseIntent1
                whenever(this.manageWindowsMenuController)
                    .thenReturn(mockManageWindowsMenuController)
            }
        val callingTask =
            RecentTaskInfo().apply {
                taskId = callingDecor.taskInfo.taskId
                baseIntent = baseIntent1
            }
        val additionalDecor1 = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        val additionalTask1 =
            RecentTaskInfo().apply {
                taskId = additionalDecor1.taskInfo.taskId
                baseIntent = baseIntent1
            }
        // Create a task that does not resolve to the same package
        val baseIntent2 =
            Intent().apply {
                component =
                    ComponentName(
                        "OtherPackage",
                        "com.android.wm.shell.windowdecor.DesktopModeWindowDecorViewModelTests",
                    )
            }
        val additionalDecor2 = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        val additionalTask2 =
            RecentTaskInfo().apply {
                taskId = additionalDecor2.taskInfo.taskId
                baseIntent = baseIntent2
            }

        // Assert that only tasks with the same package are added
        whenever(mockActivityTaskManager.getRecentTasks(any(), any(), any()))
            .thenReturn(listOf(callingTask, additionalTask1, additionalTask2))
        val snapshotCaptor = argumentCaptor<ArrayList<Pair<Int, TaskSnapshot>>>()
        createDefaultWindowActions().onManageWindows(callingDecor.taskInfo.taskId)
        bgExecutor.flushAll()
        testShellExecutor.flushAll()
        verify(mockManageWindowsMenuController).createManageWindowsMenu(snapshotCaptor.capture())
        // Snapshot list should include calling task and additionalTask1
        assertThat(snapshotCaptor.firstValue.size).isEqualTo(2)
    }

    @Test
    fun testOnManageWindows_nullDecoration_doesNotExecuteOnBgThread() {
        val windowDecorationActions = createDefaultWindowActions()
        val nonExistentTaskId = 999

        windowDecorationActions.onManageWindows(nonExistentTaskId)

        verify(mockActivityTaskManager, never()).getRecentTasks(any(), any(), any())
    }

    @Test
    fun testOnManageWindows_nullTaskInfoOnBgThread_doesNotGetTaskSnapshots() {
        val mockManageWindowsMenuController = mock<ManageWindowsMenuController>()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskId = decor.taskInfo.taskId
        whenever(decor.manageWindowsMenuController).thenReturn(mockManageWindowsMenuController)

        // Simulate taskInfo becoming null before background execution
        whenever(decor.taskInfo).thenReturn(null)

        createDefaultWindowActions().onManageWindows(taskId)
        bgExecutor.flushAll()
        testShellExecutor.flushAll()

        verify(mockActivityTaskManager, never()).getRecentTasks(any(), any(), any())
        verify(mockManageWindowsMenuController, never()).createManageWindowsMenu(any())
    }

    @Test
    fun testMoveTaskToFrontViaWindowDecorationActions() {
        val windowDecorationActions = createDefaultWindowActions()
        val decor = createOpenTaskDecoration(windowingMode = WINDOWING_MODE_FREEFORM)

        whenever(mockFocusTransitionObserver.hasGlobalFocus(decor.taskInfo)).thenReturn(false)
        whenever(mockPinnedLayerController.isPinned(decor.taskInfo.taskId)).thenReturn(false)

        windowDecorationActions.onCaptionViewReceivedInteraction(decor.taskInfo)

        verify(mockDesktopTasksController).moveTaskToFront(decor.taskInfo)
    }

    @Test
    fun testOnOpenPinnedSettings_startsSettingsActivity() {
        val windowDecorationActions = createDefaultWindowActions()
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val packageName = "com.test.package"
        task.baseActivity = ComponentName(packageName, "TestActivity")
        task.baseIntent = Intent().setComponent(task.baseActivity)
        val decor = createOpenTaskDecoration(task)

        windowDecorationActions.onOpenPinnedSettings(task.taskId)

        verify(spyContext)
            .startActivityAsUser(
                argThat { intent ->
                    intent.action == android.provider.Settings.ACTION_PICTURE_IN_PICTURE_SETTINGS &&
                        intent.data == Uri.fromParts("package", packageName, null) &&
                        (intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0
                },
                eq(mockUserHandle),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS)
    fun testOnTaskOpening_convertTaskToBubble_destroysWindowDecoration() {
        val taskInfo = createTask(windowingMode = WINDOWING_MODE_MULTI_WINDOW)
        bubbleController.stub { on { hasStableBubbleForTask(taskInfo.taskId) } doReturn true }
        val mockDecoration = mock<WindowDecorationWrapper>()
        windowDecorByTaskIdSpy.put(taskInfo.taskId, mockDecoration)

        desktopModeWindowDecorViewModel.onTaskOpening(
            taskInfo,
            SurfaceControl(), /* taskSurface */
            StubTransaction(), /* startT */
            StubTransaction(), /* finishT */
        )

        verify(mockDecoration).close()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun testCommitsCornerRadiusOnLaunches() {
        val secondaryDisplay = createVirtualDisplay() ?: return
        val secondaryDisplayId = secondaryDisplay.display.displayId
        val task =
            createTask(displayId = secondaryDisplayId, windowingMode = WINDOWING_MODE_FREEFORM)
        val windowDecor = setUpMockDecorationForTask(task)

        val startT = StubTransaction()
        desktopModeWindowDecorViewModel.onTaskOpening(
            task,
            SurfaceControl(),
            startT,
            StubTransaction(),
        )
        verify(windowDecor).commitTaskCornerRadius(t = startT, onlyCommitWhenChanged = false)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_VEIL_LESS_WINDOW_MAXIMIZATION_FOR_LISTED_APPS)
    fun testOnAnimationStart_isVeiledResizeDisabled_doesNotShowResizeVeil() {
        val listenerCaptor = argumentCaptor<OnTaskResizeAnimationListener>()
        shellInit.init()
        verify(mockDesktopTasksController)
            .setOnTaskResizeAnimationListener(listenerCaptor.capture())
        val resizeListener = listenerCaptor.firstValue

        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)
        onTaskOpening(task, taskSurface)

        val tx = mock<SurfaceControl.Transaction>()
        val bounds = Rect(0, 0, 100, 100)
        desktopConfig.isVeiledResizeEnabled = false
        val change = TransitionInfo.Change(task.token, taskSurface)
        change.taskInfo = task
        change.setSnapshot(SurfaceControl(), 0f)
        change.startAbsBounds.set(0, 0, 100, 100)
        change.endAbsBounds.set(0, 0, 200, 200)

        resizeListener.onAnimationStart(change, tx, bounds)
        verify(decoration, never()).showResizeVeil(any(), any())
        verify(decoration).setAnimatingTaskResizeOrReposition(true)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_VEIL_LESS_WINDOW_MAXIMIZATION_FOR_LISTED_APPS)
    fun testOnAnimationStart_isVeiledResizeDisabled_noSnapshot_showsResizeVeil() {
        val listenerCaptor = argumentCaptor<OnTaskResizeAnimationListener>()
        shellInit.init()
        verify(mockDesktopTasksController)
            .setOnTaskResizeAnimationListener(listenerCaptor.capture())
        val resizeListener = listenerCaptor.firstValue

        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)
        onTaskOpening(task, taskSurface)

        val tx = mock<SurfaceControl.Transaction>()
        val bounds = Rect(0, 0, 100, 100)
        desktopConfig.isVeiledResizeEnabled = false
        val change = TransitionInfo.Change(task.token, taskSurface)
        change.taskInfo = task
        change.startAbsBounds.set(0, 0, 100, 100)
        change.endAbsBounds.set(0, 0, 200, 200)

        resizeListener.onAnimationStart(change, tx, bounds)
        verify(decoration).showResizeVeil(tx, bounds)
        verify(decoration).setAnimatingTaskResizeOrReposition(true)
    }

    @Test
    fun testOnAnimationStart_isVeiledResizeEnabled_showsResizeVeil() {
        val listenerCaptor = argumentCaptor<OnTaskResizeAnimationListener>()
        shellInit.init()
        verify(mockDesktopTasksController)
            .setOnTaskResizeAnimationListener(listenerCaptor.capture())
        val resizeListener = listenerCaptor.firstValue

        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)
        onTaskOpening(task, taskSurface)

        val tx = mock<SurfaceControl.Transaction>()
        val bounds = Rect(0, 0, 100, 100)
        val change = TransitionInfo.Change(task.token, taskSurface)
        change.taskInfo = task
        change.startAbsBounds.set(0, 0, 100, 100)
        change.endAbsBounds.set(0, 0, 200, 200)

        resizeListener.onAnimationStart(change, tx, bounds)
        verify(decoration).showResizeVeil(tx, bounds)
        verify(decoration).setAnimatingTaskResizeOrReposition(true)
    }

    @Test
    fun testOnAnimationStart_repositionOnly_doesNotShowResizeVeil() {
        val listenerCaptor = argumentCaptor<OnTaskResizeAnimationListener>()
        shellInit.init()
        verify(mockDesktopTasksController)
            .setOnTaskResizeAnimationListener(listenerCaptor.capture())
        val resizeListener = listenerCaptor.firstValue

        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)
        onTaskOpening(task, taskSurface)

        val tx = mock<SurfaceControl.Transaction>()
        val bounds = Rect(0, 0, 100, 100)
        desktopConfig.isVeiledResizeEnabled = false
        val change = TransitionInfo.Change(task.token, taskSurface)
        change.taskInfo = task
        // Position change, same size
        change.startAbsBounds.set(0, 0, 100, 100)
        change.endAbsBounds.set(100, 0, 200, 100)

        resizeListener.onAnimationStart(change, tx, bounds)
        verify(decoration, never()).showResizeVeil(any(), any())
        verify(decoration).setAnimatingTaskResizeOrReposition(true)
    }

    @Test
    fun testOnAnimationStart_repositionOnly_isVeiledResizeEnabled_showsResizeVeil() {
        val listenerCaptor = argumentCaptor<OnTaskResizeAnimationListener>()
        shellInit.init()
        verify(mockDesktopTasksController)
            .setOnTaskResizeAnimationListener(listenerCaptor.capture())
        val resizeListener = listenerCaptor.firstValue

        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)
        onTaskOpening(task, taskSurface)

        val tx = mock<SurfaceControl.Transaction>()
        val bounds = Rect(0, 0, 100, 100)
        desktopConfig.isVeiledResizeEnabled = true
        val change = TransitionInfo.Change(task.token, taskSurface)
        change.taskInfo = task
        // Position change, same size
        change.startAbsBounds.set(0, 0, 100, 100)
        change.endAbsBounds.set(100, 0, 200, 100)

        resizeListener.onAnimationStart(change, tx, bounds)
        verify(decoration).showResizeVeil(tx, bounds)
        verify(decoration).setAnimatingTaskResizeOrReposition(true)
    }

    @Test
    fun testOnBoundsChange_updatesResizeVeil() {
        val listenerCaptor = argumentCaptor<OnTaskResizeAnimationListener>()
        shellInit.init()
        verify(mockDesktopTasksController)
            .setOnTaskResizeAnimationListener(listenerCaptor.capture())
        val resizeListener = listenerCaptor.firstValue

        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)
        onTaskOpening(task, taskSurface)

        val tx = mock<SurfaceControl.Transaction>()
        val bounds = Rect(0, 0, 100, 100)
        val change = TransitionInfo.Change(task.token, taskSurface)
        change.taskInfo = task

        resizeListener.onAnimationStart(change, tx, bounds)
        resizeListener.onBoundsChange(task.taskId, tx, bounds)

        verify(decoration).updateResizeVeil(tx, bounds)
    }

    @Test
    fun testOnAnimationEnd_hidesResizeVeil() {
        val listenerCaptor = argumentCaptor<OnTaskResizeAnimationListener>()
        shellInit.init()
        verify(mockDesktopTasksController)
            .setOnTaskResizeAnimationListener(listenerCaptor.capture())
        val resizeListener = listenerCaptor.firstValue

        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val taskSurface = SurfaceControl()
        val decoration = setUpMockDecorationForTask(task)
        onTaskOpening(task, taskSurface)
        val tx = mock<SurfaceControl.Transaction>()
        val bounds = Rect(0, 0, 100, 100)
        val change = TransitionInfo.Change(task.token, taskSurface)
        change.taskInfo = task

        resizeListener.onAnimationStart(change, tx, bounds)
        resizeListener.onAnimationEnd(task.taskId)

        verify(decoration).hideResizeVeil()
        verify(decoration).setAnimatingTaskResizeOrReposition(false)
    }

    @Test
    fun testConstructor_registersStatusBarHoverListener() {
        verify(mockShellController).addStatusBarHoverListener(desktopModeWindowDecorViewModel)
    }

    @Test
    fun testDestroy_unregistersStatusBarHoverListener() {
        desktopModeWindowDecorViewModel.destroy()
        verify(mockShellController).removeStatusBarHoverListener(desktopModeWindowDecorViewModel)
    }

    private fun createOpenTaskDecoration(
        @WindowingMode windowingMode: Int,
        taskSurface: SurfaceControl = SurfaceControl(),
        requestingImmersive: Boolean = false,
        displayId: Int = DEFAULT_DISPLAY,
        onCaptionButtonClickListener: KArgumentCaptor<View.OnClickListener> = argumentCaptor(),
        gestureInterceptor: KArgumentCaptor<WindowDecorLinearLayout.GestureInterceptor> =
            argumentCaptor(),
    ): WindowDecorationWrapper {
        val task =
            createTask(
                windowingMode = windowingMode,
                displayId = displayId,
                requestingImmersive = requestingImmersive,
            )
        val decor = createOpenTaskDecoration(task, taskSurface)
        verify(decor)
            .setCaptionListeners(
                onCaptionButtonClickListener.capture(),
                gestureInterceptor.capture(),
                any(),
                any(),
            )
        return decor
    }

    private fun createOpenTaskDecoration(
        task: RunningTaskInfo,
        taskSurface: SurfaceControl = SurfaceControl(),
    ): WindowDecorationWrapper {
        val decor = setUpMockDecorationForTask(task)
        onTaskOpening(decor.taskInfo, taskSurface)
        doReturn(taskSurface).whenever(decor).taskSurface
        return decor
    }

    private fun setUpMockDecorationsForTasks(vararg tasks: RunningTaskInfo) {
        tasks.forEach { setUpMockDecorationForTask(it) }
    }

    private fun createDefaultWindowActions() =
        DefaultWindowDecorationActions(
            desktopModeWindowDecorViewModel,
            mockDesktopTasksController,
            mContext,
            mock<DesktopModeUiEventLogger>(),
            mockCompatUIHandler,
        )

    private fun createVirtualDisplay(): VirtualDisplay? {
        val surfaceView = SurfaceView(mContext)
        val dm = mContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        return dm.createVirtualDisplay(
            "testEventReceiversOnMultipleDisplays",
            /*width=*/ 400,
            /*height=*/ 400,
            /*densityDpi=*/ 320,
            surfaceView.holder.surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
        )
    }

    private fun createMotionEvent(
        action: Int,
        x: Float = 0f,
        y: Float = 0f,
        source: Int = InputDevice.SOURCE_TOUCHSCREEN,
        classification: Int = MotionEvent.CLASSIFICATION_NONE,
    ): MotionEvent {
        val pointerProperties =
            arrayOf(
                MotionEvent.PointerProperties().apply {
                    this.id = 0
                    this.toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            )
        val pointerCoords =
            arrayOf(
                MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = y
                }
            )
        val ev =
            MotionEvent.obtain(
                /* downTime= */ SystemClock.uptimeMillis(),
                /* eventTime= */ SystemClock.uptimeMillis(),
                action,
                /* pointerCount= */ 1,
                pointerProperties,
                pointerCoords,
                /* metaState= */ 0,
                /* buttonState= */ 0,
                /* xPrecision= */ 0f,
                /* yPrecision= */ 0f,
                /* deviceId= */ 0,
                /* edgeFlags= */ 0,
                source,
                /* displayId= */ 0,
                /* flags= */ 0,
                classification,
            )!!
        return ev
    }

    @Test
    fun testOnFocusedTaskChanged_notFocusedGlobally_cancelsDrag() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val decoration = setUpMockDecorationForTask(task)
        windowDecorByTaskIdSpy.put(task.taskId, decoration)

        desktopModeWindowDecorViewModel.onFocusedTaskChanged(
            task,
            false /* isFocusedOnDisplay */,
            false, /* isFocusedGlobally */
        )

        verify(decoration).cancelDrag()
    }

    @Test
    fun testOnFocusedTaskChanged_focusedGlobally_doesNotCancelDrag() {
        val task = createTask(windowingMode = WINDOWING_MODE_FREEFORM)
        val decoration = setUpMockDecorationForTask(task)
        windowDecorByTaskIdSpy.put(task.taskId, decoration)

        desktopModeWindowDecorViewModel.onFocusedTaskChanged(
            task,
            true /* isFocusedOnDisplay */,
            true, /* isFocusedGlobally */
        )

        verify(decoration, never()).cancelDrag()
    }

    @Test
    fun splitScreenListener_onSplitBoundsChangeFinished_relayoutsDecorations() {
        val listenerCaptor = argumentCaptor<SplitScreen.SplitScreenListener>()
        verify(mockSplitScreenController).registerSplitScreenListener(listenerCaptor.capture())
        val splitScreenListener = listenerCaptor.firstValue

        val task = createTask(windowingMode = WINDOWING_MODE_MULTI_WINDOW)
        val decor = createOpenTaskDecoration(task)
        whenever(mockSplitScreenController.isTaskInAppHandleImmersiveSplitScreen(task.taskId))
            .thenReturn(true)

        splitScreenListener.onSplitBoundsChangeFinished(
            BOUNDS_AFTER_FIRST_MOVE,
            BOUNDS_AFTER_FIRST_MOVE,
            BOUNDS_AFTER_FIRST_MOVE,
            true,
        )

        verify(decor).relayout(any(), any(), anyOrNull())
    }

    @Test
    fun splitScreenListener_onSplitBoundsChanging_relayoutsDecorationsOnStateChange() {
        val listenerCaptor = argumentCaptor<SplitScreen.SplitScreenListener>()
        verify(mockSplitScreenController).registerSplitScreenListener(listenerCaptor.capture())
        val splitScreenListener = listenerCaptor.firstValue

        val task = createTask(windowingMode = WINDOWING_MODE_MULTI_WINDOW)
        val decor = createOpenTaskDecoration(task)
        whenever(mockSplitScreenController.isTaskInAppHandleImmersiveSplitScreen(task.taskId))
            .thenReturn(true)
        whenever(mockSplitScreenController.isDividerMoving).thenReturn(true)

        // Divider starts moving -> relayout called
        splitScreenListener.onSplitBoundsChanging()
        verify(decor, times(1)).relayout(any(), any(), anyOrNull())

        // Subsequent onSplitBoundsChanging while divider is still moving -> no duplicate relayout
        splitScreenListener.onSplitBoundsChanging()
        verify(decor, times(1)).relayout(any(), any(), anyOrNull())

        // Divider stops moving via onSplitBoundsChangeFinished -> relayout called again
        whenever(mockSplitScreenController.isDividerMoving).thenReturn(false)
        splitScreenListener.onSplitBoundsChangeFinished(
            BOUNDS_AFTER_FIRST_MOVE,
            BOUNDS_AFTER_FIRST_MOVE,
            BOUNDS_AFTER_FIRST_MOVE,
            true,
        )
        verify(decor, times(2)).relayout(any(), any(), anyOrNull())
    }

    @Test
    fun splitScreenListener_onSplitBoundsChangeFinished_whenBoundsUnchanged_relayoutsDecorations() {
        val listenerCaptor = argumentCaptor<SplitScreen.SplitScreenListener>()
        verify(mockSplitScreenController).registerSplitScreenListener(listenerCaptor.capture())
        val splitScreenListener = listenerCaptor.firstValue

        val task = createTask(windowingMode = WINDOWING_MODE_MULTI_WINDOW)
        val decor = createOpenTaskDecoration(task)
        whenever(mockSplitScreenController.isTaskInAppHandleImmersiveSplitScreen(task.taskId))
            .thenReturn(true)
        whenever(mockSplitScreenController.isDividerMoving).thenReturn(true)

        // Divider starts moving -> relayout called
        splitScreenListener.onSplitBoundsChanging()
        verify(decor, times(1)).relayout(any(), any(), anyOrNull())

        // Simulate divider drag ending at the original position (changed = false)
        whenever(mockSplitScreenController.isDividerMoving).thenReturn(false)
        splitScreenListener.onSplitBoundsChangeFinished(
            BOUNDS_AFTER_FIRST_MOVE,
            BOUNDS_AFTER_FIRST_MOVE,
            BOUNDS_AFTER_FIRST_MOVE,
            /* changed= */ false,
        )

        verify(decor, times(2)).relayout(any(), any(), anyOrNull())
    }

    private companion object {
        const val SECOND_DISPLAY = 2
        private val BOUNDS_AFTER_FIRST_MOVE = Rect(10, 10, 110, 110)
        private val BOUNDS_IGNORED_ON_NON_DESKTOP = Rect(20, 20, 120, 120)
        private val BOUNDS_ON_DRAG_END_DESKTOP_ACCEPTED = Rect(50, 50, 150, 150)
    }
}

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

package com.android.wm.shell.windowdecor.caption.fullscreenheader

import android.app.ActivityManager.RunningTaskInfo
import android.app.AppCompatTaskInfo
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
import com.android.wm.shell.shared.desktopmode.DesktopModeTransitionSource
import com.android.wm.shell.transition.FocusTransitionObserver
import com.android.wm.shell.windowdecor.WindowDecorLinearLayout
import com.android.wm.shell.windowdecor.WindowDecorationActions
import com.android.wm.shell.windowdecor.caption.util.HeaderDimensions
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.DrawableInsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [FullscreenHeaderViewHolder].
 *
 * Build/Install/Run: atest WMShellUnitTests:FullscreenHeaderViewHolderTest
 */
@SmallTest
@TestableLooper.RunWithLooper
@RunWith(AndroidTestingRunner::class)
class FullscreenHeaderViewHolderTest : ShellTestCase() {

    private val mockWindowDecorationActions = mock<WindowDecorationActions>()
    private val mockGestureInterceptor = mock<WindowDecorLinearLayout.GestureInterceptor>()
    private val mockOnLongClickListener = mock<View.OnLongClickListener>()
    private val mockOnGenericMotionListener = mock<View.OnGenericMotionListener>()
    private val mockOnExitFullscreenHoverAnimationFinishedListener = mock<() -> Unit>()
    private val mockDesktopModeUiEventLogger = mock<DesktopModeUiEventLogger>()
    private val mockHeaderDimensions = mock<HeaderDimensions>()
    private val mockFocusTransitionObserver = mock<FocusTransitionObserver>()
    private val mockTaskInfo = mock<RunningTaskInfo>()
    private val mockAppCompatTaskInfo = mock<AppCompatTaskInfo>()
    private val decorThemeUtilFactory = DecorThemeUtil.Factory()

    @Before
    fun setup() {
        val emptyInsets = DrawableInsets(0)
        whenever(mockHeaderDimensions.windowControlButtonSize).thenReturn(10)
        whenever(mockHeaderDimensions.windowControlButtonPadding).thenReturn(0)
        whenever(mockHeaderDimensions.appChipBackgroundInsets).thenReturn(emptyInsets)
        whenever(mockHeaderDimensions.windowControlButtonBackgroundInsets).thenReturn(emptyInsets)
        whenever(mockHeaderDimensions.windowControlButtonCornerRadius).thenReturn(0)

        mockTaskInfo.taskId = 1
        mockTaskInfo.appCompatTaskInfo = mockAppCompatTaskInfo
    }

    @Test
    fun captionHandle_performA11yActionExitFullscreen_sendsFullscreenHeaderSource() {
        val viewHolder = createViewHolder()

        viewHolder.bindData(
            FullscreenHeaderViewHolder.HeaderData(
                taskInfo = mockTaskInfo,
                hasGlobalFocus = true,
                enableMaximizeLongClick = true,
                isCaptionVisible = true,
            )
        )

        val captionHandle = viewHolder.rootView.requireViewById<View>(R.id.caption_handle)

        // Trigger the accessibility action
        captionHandle.performAccessibilityAction(R.id.action_exit_fullscreen, null)

        // Verify the transition source is FULLSCREEN_HEADER
        verify(mockWindowDecorationActions)
            .onToDesktop(mockTaskInfo.taskId, DesktopModeTransitionSource.FULLSCREEN_HEADER)
    }

    @Test
    fun onHoverChanged_triggersOnCaptionHoveredChanged() {
        val viewHolder = createViewHolder()
        viewHolder.bindData(
            FullscreenHeaderViewHolder.HeaderData(
                taskInfo = mockTaskInfo,
                hasGlobalFocus = true,
                enableMaximizeLongClick = true,
                isCaptionVisible = true,
            )
        )

        val hoverEnterEvent =
            MotionEvent.obtain(
                    0L, /* downTime */
                    0L, /* eventTime */
                    MotionEvent.ACTION_HOVER_ENTER,
                    0f, /* x */
                    0f, /* y */
                    0, /* metaState */
                )
                .apply { source = InputDevice.SOURCE_MOUSE }
        viewHolder.rootView.dispatchGenericMotionEvent(hoverEnterEvent)

        verify(mockWindowDecorationActions).onCaptionHoveredChanged(mockTaskInfo.taskId)
        hoverEnterEvent.recycle()
    }

    @Test
    fun rootView_isClickable() {
        val viewHolder = createViewHolder()
        viewHolder.bindData(
            FullscreenHeaderViewHolder.HeaderData(
                taskInfo = mockTaskInfo,
                hasGlobalFocus = true,
                enableMaximizeLongClick = true,
                isCaptionVisible = true,
            )
        )

        assertTrue(viewHolder.rootView.isClickable)
        assertEquals(
            View.IMPORTANT_FOR_ACCESSIBILITY_NO,
            viewHolder.rootView.importantForAccessibility,
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HIDE_MINIMIZE_BUTTON_IN_FULLSCREEN)
    fun minimizeButton_flagEnabled_isGoneAndDoesNotTriggerMinimize() {
        val viewHolder = createViewHolder()
        viewHolder.bindData(
            FullscreenHeaderViewHolder.HeaderData(
                taskInfo = mockTaskInfo,
                hasGlobalFocus = true,
                enableMaximizeLongClick = true,
                isCaptionVisible = true,
            )
        )

        val minimizeWindowButton = viewHolder.rootView.requireViewById<View>(R.id.minimize_window)

        // Verify it is GONE
        assertEquals(View.GONE, minimizeWindowButton.visibility)

        // Try to click it (even though it's gone, to verify listener is not registered or doesn't
        // trigger)
        minimizeWindowButton.performClick()

        // Verify onMinimize is NOT called
        verify(mockWindowDecorationActions, never()).onMinimize(any())
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_HIDE_MINIMIZE_BUTTON_IN_FULLSCREEN)
    fun minimizeButton_flagDisabled_isVisibleAndTriggersMinimize() {
        val viewHolder = createViewHolder()
        viewHolder.bindData(
            FullscreenHeaderViewHolder.HeaderData(
                taskInfo = mockTaskInfo,
                hasGlobalFocus = true,
                enableMaximizeLongClick = true,
                isCaptionVisible = true,
            )
        )

        val minimizeWindowButton = viewHolder.rootView.requireViewById<View>(R.id.minimize_window)

        // Verify it is VISIBLE
        assertEquals(View.VISIBLE, minimizeWindowButton.visibility)

        // Perform click
        minimizeWindowButton.performClick()

        // Verify onMinimize IS called
        verify(mockWindowDecorationActions).onMinimize(mockTaskInfo)
    }

    private fun createViewHolder() =
        FullscreenHeaderViewHolder(
            context = mContext,
            windowDecorationActions = mockWindowDecorationActions,
            gestureInterceptor = mockGestureInterceptor,
            onLongClickListener = mockOnLongClickListener,
            onCaptionGenericMotionListener = mockOnGenericMotionListener,
            onExitFullscreenHoverAnimationFinishedListener =
                mockOnExitFullscreenHoverAnimationFinishedListener,
            desktopModeUiEventLogger = mockDesktopModeUiEventLogger,
            dimensions = mockHeaderDimensions,
            focusTransitionObserver = mockFocusTransitionObserver,
            decorThemeUtilFactory = decorThemeUtilFactory,
        )
}

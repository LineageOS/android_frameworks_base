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

package com.android.wm.shell.windowdecor

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.windowdecor.LayoutMenu.LayoutMenuView
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

/**
 * Tests for [LayoutMenu].
 *
 * Build/Install/Run: atest WMShellUnitTests:LayoutMenuTests
 */
@SmallTest
@TestableLooper.RunWithLooper
@RunWith(AndroidTestingRunner::class)
class LayoutMenuTests : ShellTestCase() {
    private val mockWindowDecorationActions = mock<WindowDecorationActions>()
    private val mockDesktopModeUiEventLogger = mock<DesktopModeUiEventLogger>()
    private val mockSplitScreenController = mock<SplitScreenController>()
    private val mockBubbleFeatureConfig = mock<BubbleFeatureConfig>()

    private val decorThemeUtilFactory = DecorThemeUtil.Factory()

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONSOLIDATED_WINDOW_OPTIONS)
    fun testLayoutMenuView_allOptionsHidden_hidesContainer() {
        val layoutMenuView =
            LayoutMenuView(
                context = mContext,
                windowDecorationActions = mockWindowDecorationActions,
                desktopModeUiEventLogger = mockDesktopModeUiEventLogger,
                sizeToggleDirection = LayoutMenuView.SizeToggleDirection.MAXIMIZE,
                immersiveConfig = LayoutMenuView.ImmersiveConfig.Hidden,
                showSnapOptions = false,
                showSizeToggleOption = false,
                splitScreenController = mockSplitScreenController,
                decorThemeUtilFactory = decorThemeUtilFactory,
                bubbleFeatureConfig = mockBubbleFeatureConfig,
            )

        val container = layoutMenuView.rootView.findViewById<View>(R.id.container)
        assertThat(container.visibility).isEqualTo(View.GONE)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONSOLIDATED_WINDOW_OPTIONS)
    fun testLayoutMenuView_someOptionsVisible_showsContainer() {
        val layoutMenuView =
            LayoutMenuView(
                context = mContext,
                windowDecorationActions = mockWindowDecorationActions,
                desktopModeUiEventLogger = mockDesktopModeUiEventLogger,
                sizeToggleDirection = LayoutMenuView.SizeToggleDirection.MAXIMIZE,
                immersiveConfig =
                    LayoutMenuView.ImmersiveConfig.Visible(
                        LayoutMenuView.ImmersiveToggleDirection.ENTER
                    ),
                showSnapOptions = true,
                showSizeToggleOption = true,
                splitScreenController = mockSplitScreenController,
                decorThemeUtilFactory = decorThemeUtilFactory,
                bubbleFeatureConfig = mockBubbleFeatureConfig,
            )

        val container = layoutMenuView.rootView.findViewById<View>(R.id.container)
        assertThat(container.visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONSOLIDATED_WINDOW_OPTIONS)
    fun testRequestAccessibilityFocus_immersiveVisible_focusesImmersiveButton() {
        val layoutMenuView =
            LayoutMenuView(
                context = mContext,
                windowDecorationActions = mockWindowDecorationActions,
                desktopModeUiEventLogger = mockDesktopModeUiEventLogger,
                sizeToggleDirection = LayoutMenuView.SizeToggleDirection.MAXIMIZE,
                immersiveConfig =
                    LayoutMenuView.ImmersiveConfig.Visible(
                        LayoutMenuView.ImmersiveToggleDirection.ENTER
                    ),
                showSnapOptions = false,
                showSizeToggleOption = false,
                splitScreenController = mockSplitScreenController,
                decorThemeUtilFactory = decorThemeUtilFactory,
                bubbleFeatureConfig = mockBubbleFeatureConfig,
            )

        val immersiveButton =
            layoutMenuView.rootView.findViewById<View>(R.id.layout_menu_immersive_toggle_button)

        var actionCalled = false
        immersiveButton.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun performAccessibilityAction(
                    host: View,
                    action: Int,
                    args: Bundle?,
                ): Boolean {
                    if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) {
                        actionCalled = true
                    }
                    return super.performAccessibilityAction(host, action, args)
                }
            }

        layoutMenuView.requestAccessibilityFocus()

        assertThat(actionCalled).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONSOLIDATED_WINDOW_OPTIONS)
    fun testRequestAccessibilityFocus_onlyWindowingPillVisible_focusesFirstEnabledButton() {
        val layoutMenuView =
            LayoutMenuView(
                context = mContext,
                windowDecorationActions = mockWindowDecorationActions,
                desktopModeUiEventLogger = mockDesktopModeUiEventLogger,
                sizeToggleDirection = LayoutMenuView.SizeToggleDirection.MAXIMIZE,
                immersiveConfig = LayoutMenuView.ImmersiveConfig.Hidden,
                showSnapOptions = false,
                showSizeToggleOption = false,
                splitScreenController = mockSplitScreenController,
                decorThemeUtilFactory = decorThemeUtilFactory,
                bubbleFeatureConfig = mockBubbleFeatureConfig,
            )

        val taskInfo =
            RunningTaskInfo().apply {
                taskId = 1
                displayId = 0
                // Make it fullscreen so fullscreen button is disabled, and next one (split) is
                // focused
                configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
            }
        layoutMenuView.bind(taskInfo)

        val windowingPill =
            layoutMenuView.rootView.findViewById<WindowingPillView>(R.id.windowing_pill)
        val splitscreenButton = windowingPill.findViewById<View>(R.id.split_screen_button)

        var actionCalled = false
        splitscreenButton.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun performAccessibilityAction(
                    host: View,
                    action: Int,
                    args: Bundle?,
                ): Boolean {
                    if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) {
                        actionCalled = true
                    }
                    return super.performAccessibilityAction(host, action, args)
                }
            }

        layoutMenuView.requestAccessibilityFocus()

        assertThat(actionCalled).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONSOLIDATED_WINDOW_OPTIONS)
    fun testLayoutMenuView_buttonsAreFocusable() {
        val layoutMenuView =
            LayoutMenuView(
                context = mContext,
                windowDecorationActions = mockWindowDecorationActions,
                desktopModeUiEventLogger = mockDesktopModeUiEventLogger,
                sizeToggleDirection = LayoutMenuView.SizeToggleDirection.MAXIMIZE,
                immersiveConfig =
                    LayoutMenuView.ImmersiveConfig.Visible(
                        LayoutMenuView.ImmersiveToggleDirection.ENTER
                    ),
                showSnapOptions = true,
                showSizeToggleOption = true,
                splitScreenController = mockSplitScreenController,
                decorThemeUtilFactory = decorThemeUtilFactory,
                bubbleFeatureConfig = mockBubbleFeatureConfig,
            )

        val sizeButton =
            layoutMenuView.rootView.findViewById<View>(R.id.layout_menu_size_toggle_button)
        val immersiveButton =
            layoutMenuView.rootView.findViewById<View>(R.id.layout_menu_immersive_toggle_button)
        val snapLeftButton =
            layoutMenuView.rootView.findViewById<View>(R.id.layout_menu_snap_left_button)
        val snapRightButton =
            layoutMenuView.rootView.findViewById<View>(R.id.layout_menu_snap_right_button)

        assertThat(sizeButton.isFocusable).isTrue()
        assertThat(immersiveButton.isFocusable).isTrue()
        assertThat(snapLeftButton.isFocusable).isTrue()
        assertThat(snapRightButton.isFocusable).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONSOLIDATED_WINDOW_OPTIONS)
    fun testLayoutMenuView_bind_updatesSnapButtonBackgrounds() {
        val layoutMenuView =
            LayoutMenuView(
                context = mContext,
                windowDecorationActions = mockWindowDecorationActions,
                desktopModeUiEventLogger = mockDesktopModeUiEventLogger,
                sizeToggleDirection = LayoutMenuView.SizeToggleDirection.MAXIMIZE,
                immersiveConfig = LayoutMenuView.ImmersiveConfig.Hidden,
                showSnapOptions = true,
                showSizeToggleOption = true,
                splitScreenController = mockSplitScreenController,
                decorThemeUtilFactory = decorThemeUtilFactory,
                bubbleFeatureConfig = mockBubbleFeatureConfig,
            )

        val taskInfo =
            RunningTaskInfo().apply {
                taskId = 1
                displayId = 0
                configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
            }
        layoutMenuView.bind(taskInfo)

        val snapLeftButton =
            layoutMenuView.rootView.findViewById<View>(R.id.layout_menu_snap_left_button)
        val snapRightButton =
            layoutMenuView.rootView.findViewById<View>(R.id.layout_menu_snap_right_button)

        // Verify that the backgrounds are StateListDrawable to ensure focus rings are supported
        assertThat(snapLeftButton.background).isInstanceOf(StateListDrawable::class.java)
        assertThat(snapRightButton.background).isInstanceOf(StateListDrawable::class.java)
    }
}

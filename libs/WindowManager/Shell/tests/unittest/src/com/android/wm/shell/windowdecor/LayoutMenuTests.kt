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

import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.View
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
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
                menuPadding = 0,
                splitScreenController = mockSplitScreenController,
                decorThemeUtilFactory = decorThemeUtilFactory,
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
                menuPadding = 0,
                splitScreenController = mockSplitScreenController,
                decorThemeUtilFactory = decorThemeUtilFactory,
            )

        val container = layoutMenuView.rootView.findViewById<View>(R.id.container)
        assertThat(container.visibility).isEqualTo(View.VISIBLE)
    }
}

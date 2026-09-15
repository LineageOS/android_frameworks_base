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

import android.testing.AndroidTestingRunner
import android.view.Display.DEFAULT_DISPLAY
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.shared.ShellSharedConstants.SMALL_TABLET_MAX_EDGE_DP
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.kotlin.whenever

/**
 * Tests for [DesktopModeVisualIndicator.useSmallTabletRegions], which decides whether a drag uses
 * the small tablet or the large tablet drop target regions.
 *
 * Usage: atest WMShellUnitTests:DesktopModeVisualIndicatorRegionSelectionTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class DesktopModeVisualIndicatorRegionSelectionTest : ShellTestCase() {

    @Mock private lateinit var displayController: DisplayController
    @Mock private lateinit var displayLayout: DisplayLayout

    @Before
    fun setUp() {
        whenever(displayController.getDisplayLayout(anyInt())).thenReturn(displayLayout)
        whenever(displayController.getDisplay(anyInt())).thenReturn(context.display)
    }

    @Test
    fun useSmallTabletRegions_appHandleNotOverridden_returnsFalse() {
        val desktopState = desktopState(showAppHandle = false, desktopSupported = true)

        assertFalse(useSmallTabletRegions(desktopState))
    }

    @Test
    fun useSmallTabletRegions_appHandleNotOverriddenAndDesktopUnsupported_returnsFalse() {
        // The app handle check takes precedence over the desktop support check: with no app handle
        // there is no app handle drag, so the small tablet regions are irrelevant.
        val desktopState = desktopState(showAppHandle = false, desktopSupported = false)

        assertFalse(useSmallTabletRegions(desktopState))
    }

    @Test
    fun useSmallTabletRegions_smallTablet_returnsTrue() {
        val desktopState = desktopState(showAppHandle = true, desktopSupported = true)
        setMaxEdgeDp(SMALL_TABLET_MAX_EDGE_DP - 10F)

        assertTrue(useSmallTabletRegions(desktopState))
    }

    @Test
    fun useSmallTabletRegions_largeTablet_returnsFalse() {
        val desktopState = desktopState(showAppHandle = true, desktopSupported = true)
        setMaxEdgeDp(SMALL_TABLET_MAX_EDGE_DP + 10F)

        assertFalse(useSmallTabletRegions(desktopState))
    }

    @Test
    fun useSmallTabletRegions_largeTabletButDesktopUnsupportedOnDisplay_returnsTrue() {
        // Regression test for b/561460601: a display large enough for the large tablet regions but
        // that cannot host a desk must still use the small tablet regions. The large tablet regions
        // default to a TO_DESKTOP drop target, which would start a drag to desktop transition that
        // can never be finished, wedging the transition queue.
        val desktopState = desktopState(showAppHandle = true, desktopSupported = false)
        setMaxEdgeDp(SMALL_TABLET_MAX_EDGE_DP + 10F)

        assertTrue(useSmallTabletRegions(desktopState))
    }

    @Test
    fun useSmallTabletRegions_smallTabletAndDesktopUnsupportedOnDisplay_returnsTrue() {
        val desktopState = desktopState(showAppHandle = true, desktopSupported = false)
        setMaxEdgeDp(SMALL_TABLET_MAX_EDGE_DP - 10F)

        assertTrue(useSmallTabletRegions(desktopState))
    }

    @Test
    fun useSmallTabletRegions_desktopUnsupportedOnThisDisplayOnly_returnsTrue() {
        // Desktop support is evaluated per display, not globally.
        val desktopState =
            desktopState(showAppHandle = true, desktopSupported = true).apply {
                overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = false
            }
        setMaxEdgeDp(SMALL_TABLET_MAX_EDGE_DP + 10F)

        assertTrue(useSmallTabletRegions(desktopState))
    }

    private fun desktopState(showAppHandle: Boolean, desktopSupported: Boolean) =
        FakeDesktopState().apply {
            overridesShowAppHandle = showAppHandle
            canEnterDesktopMode = desktopSupported
        }

    private fun setMaxEdgeDp(maxEdgeDp: Float) {
        whenever(displayLayout.pxToDp(context.display.maximumSizeDimension)).thenReturn(maxEdgeDp)
    }

    private fun useSmallTabletRegions(desktopState: FakeDesktopState) =
        DesktopModeVisualIndicator.useSmallTabletRegions(
            desktopState,
            displayController,
            DEFAULT_DISPLAY,
        )
}

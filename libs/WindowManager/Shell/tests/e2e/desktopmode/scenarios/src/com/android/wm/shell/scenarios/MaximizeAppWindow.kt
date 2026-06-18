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

package com.android.wm.shell.scenarios

import android.app.Instrumentation
import android.graphics.Rect
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.WithDesktopTest
import android.tools.Rotation
import android.tools.helpers.WindowUtils
import android.tools.traces.parsers.WindowManagerStateHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper.MaximizeDesktopAppTrigger
import com.android.server.wm.flicker.helpers.NonResizeableAppHelper
import com.android.server.wm.flicker.helpers.SimpleAppHelper
import com.android.window.flags.Flags
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.math.max
import kotlin.math.min
import org.junit.After
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

@WithDesktopTest
@Ignore("Test Base Class")
@EnableFlags(Flags.FLAG_ENABLE_MAXIMIZE_NON_RESIZABLE_IN_PLACE)
abstract class MaximizeAppWindow(
    private val rotation: Rotation = Rotation.ROTATION_0,
    private val isResizable: Boolean = true,
    private val trigger: MaximizeDesktopAppTrigger = MaximizeDesktopAppTrigger.LAYOUT_MENU,
) : TestScenarioBase(rotation) {
    companion object {
        private const val POSITION_TOLERANCE = 5
    }

    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val device = UiDevice.getInstance(instrumentation)
    val testApp =
        if (isResizable) {
            DesktopModeAppHelper(SimpleAppHelper(instrumentation))
        } else {
            DesktopModeAppHelper(NonResizeableAppHelper(instrumentation))
        }

    @Before
    fun setup() {
        testApp.enterDesktopMode(wmHelper, device)
    }

    @Test
    open fun maximizeAppWindow() {
        val initialBounds = wmHelper.getWindowRegion(testApp).bounds
        val stableBounds = WindowUtils.getInsetDisplayBounds(WindowUtils.displayRotation)
        testApp.toggleDesktopAppMaximizeState(wmHelper, device, trigger)
        val maximizedBounds = wmHelper.getWindowRegion(testApp).bounds

        if (isResizable) {
            assertBoundsWithTolerance(stableBounds, maximizedBounds)
        } else {
            assertMaximizedInPlace(initialBounds, maximizedBounds, stableBounds)
        }
    }

    fun assertMaximizedInPlace(initialBounds: Rect, maximizedBounds: Rect, stableBounds: Rect) {
        // verify that at least one dimension matches the parent
        val fillHeight = maximizedBounds.height() == stableBounds.height()
        val fillWidth = maximizedBounds.width() == stableBounds.width()
        assertWithMessage("At least one dimension should match the parent")
            .that(fillWidth || fillHeight)
            .isTrue()

        // verify it is maximized in place
        val expectedLeft = initialBounds.centerX() - maximizedBounds.width() / 2
        val expectedTop = initialBounds.centerY() - maximizedBounds.height() / 2
        val expectedRect =
            Rect(
                expectedLeft,
                expectedTop,
                expectedLeft + maximizedBounds.width(),
                expectedTop + maximizedBounds.height(),
            )
        expectedRect.offset(max(stableBounds.left - expectedRect.left, 0), 0)
        expectedRect.offset(min(stableBounds.right - expectedRect.right, 0), 0)
        expectedRect.offset(0, max(stableBounds.top - expectedRect.top, 0))
        expectedRect.offset(0, min(stableBounds.bottom - expectedRect.bottom, 0))
        assertBoundsWithTolerance(expectedRect, maximizedBounds)
    }

    private fun assertBoundsWithTolerance(
        expectedBounds: Rect,
        actualBounds: Rect,
        tolerance: Int = POSITION_TOLERANCE,
    ) {
        assertThat(actualBounds.width()).isEqualTo(expectedBounds.width())
        assertThat(actualBounds.height()).isEqualTo(expectedBounds.height())
        assertThat(actualBounds.left).isWithin(tolerance).of(expectedBounds.left)
        assertThat(actualBounds.top).isWithin(tolerance).of(expectedBounds.top)
    }

    @After
    fun teardown() {
        testApp.exit(wmHelper)
    }
}

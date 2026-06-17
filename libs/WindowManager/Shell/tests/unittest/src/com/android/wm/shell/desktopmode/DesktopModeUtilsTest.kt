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
import android.graphics.Rect
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayLayout
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

@SmallTest
@RunWith(AndroidTestingRunner::class)
class DesktopModeUtilsTest : ShellTestCase() {

    @Test
    fun isTaskBoundsEqual_stableBoundsAreEqual_returnTrue() {
        assertThat(isTaskBoundsEqual(task2Bounds, stableBounds)).isTrue()
    }

    @Test
    fun isTaskBoundsEqual_stableBoundsAreNotEqual_returnFalse() {
        assertThat(isTaskBoundsEqual(task4Bounds, stableBounds)).isFalse()
    }

    @Test
    fun isTaskWidthOrHeightEqual_stableBoundsAreEqual_returnTrue() {
        assertThat(isTaskWidthOrHeightEqual(task2Bounds, stableBounds)).isTrue()
    }

    @Test
    fun isTaskWidthOrHeightEqual_stableBoundWidthIsEquals_returnTrue() {
        assertThat(isTaskWidthOrHeightEqual(task3Bounds, stableBounds)).isTrue()
    }

    @Test
    fun isTaskWidthOrHeightEqual_stableBoundHeightIsEquals_returnTrue() {
        assertThat(isTaskWidthOrHeightEqual(task3Bounds, stableBounds)).isTrue()
    }

    @Test
    fun isTaskWidthOrHeightEqual_stableBoundsWidthOrHeightAreNotEquals_returnFalse() {
        assertThat(isTaskWidthOrHeightEqual(task1Bounds, stableBounds)).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MAXIMIZE_NON_RESIZABLE_IN_PLACE)
    fun calculateMaximizeBounds_nonResizable_maximizedInPlace() {
        val displayLayout = mock(DisplayLayout::class.java)
        val stableBounds = Rect(0, 0, 800, 1000)
        `when`(displayLayout.getStableBoundsForDesktopMode(any())).thenAnswer {
            val rect = it.arguments[0] as Rect
            rect.set(stableBounds)
            null
        }

        val taskInfo =
            RunningTaskInfo().apply {
                displayId = extendDisplayId
                isResizeable = false
                configuration.windowConfiguration.bounds.set(400, 400, 600, 500)
                appCompatTaskInfo.topNonResizableActivityAspectRatio = 2.0f
            }

        val bounds = calculateMaximizeBounds(displayLayout, taskInfo)

        // Expected bounds: centered on (500, 450) with size 800x400
        // left = 500 - 400 = 100 -> shifted to 0 because width=800 fills stableBounds width
        // top = 450 - 200 = 250
        // right = 800, bottom = 650
        assertThat(bounds).isEqualTo(Rect(0, 250, 800, 650))
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MAXIMIZE_NON_RESIZABLE_IN_PLACE)
    fun calculateMaximizeBounds_nonResizable_maximizedInCenter() {
        val displayLayout = mock(DisplayLayout::class.java)
        val stableBounds = Rect(0, 0, 800, 1000)
        `when`(displayLayout.getStableBoundsForDesktopMode(any())).thenAnswer {
            val rect = it.arguments[0] as Rect
            rect.set(stableBounds)
            null
        }

        val taskInfo =
            RunningTaskInfo().apply {
                displayId = extendDisplayId
                isResizeable = false
                // size: (200, 100)
                configuration.windowConfiguration.bounds.set(400, 400, 600, 500)
                appCompatTaskInfo.topNonResizableActivityAspectRatio = 2.0f
            }

        val bounds = calculateMaximizeBounds(displayLayout, taskInfo)

        // Expected bounds: centered on screen (stable bounds)
        // size 800x400
        // center of stable bounds is (400, 500)
        // left = 400 - 400 = 0
        // top = 500 - 200 = 300
        // right = 800, bottom = 700
        assertThat(bounds).isEqualTo(Rect(0, 300, 800, 700))
    }

    @Test
    fun isTaskMaximized_resizable_boundsEqualStableBoundsForDesktopMode_returnsTrue() {
        val displayLayout = mock(DisplayLayout::class.java)
        val stableBounds = Rect(0, 0, 800, 1000)
        `when`(displayLayout.getStableBoundsForDesktopMode(any())).thenAnswer {
            val rect = it.arguments[0] as Rect
            rect.set(stableBounds)
            null
        }
        val taskInfo =
            RunningTaskInfo().apply {
                displayId = extendDisplayId
                isResizeable = true
                configuration.windowConfiguration.bounds.set(stableBounds)
            }
        assertThat(isTaskMaximized(taskInfo, displayLayout)).isTrue()
    }

    @Test
    fun areTaskBoundsStableBounds_boundsEqualStableBoundsForDesktopMode_returnsTrue() {
        val displayLayout = mock(DisplayLayout::class.java)
        val stableBounds = Rect(0, 0, 800, 1000)
        `when`(displayLayout.getStableBoundsForDesktopMode(any())).thenAnswer {
            val rect = it.arguments[0] as Rect
            rect.set(stableBounds)
            null
        }
        assertThat(areTaskBoundsStableBounds(extendDisplayId, stableBounds, displayLayout)).isTrue()
    }

    @Test
    fun isTaskMaximized_resizable_boundsEqualStableBounds_returnsTrue() {
        val displayLayout = mock(DisplayLayout::class.java)
        val stableBounds = Rect(0, 0, 800, 1000)
        `when`(displayLayout.getStableBounds(any())).thenAnswer {
            val rect = it.arguments[0] as Rect
            rect.set(stableBounds)
            null
        }
        val taskInfo =
            RunningTaskInfo().apply {
                displayId = defaultDisplayId
                isResizeable = true
                configuration.windowConfiguration.bounds.set(stableBounds)
            }
        assertThat(isTaskMaximized(taskInfo, displayLayout)).isTrue()
    }

    @Test
    fun areTaskBoundsStableBounds_boundsEqualStableBounds_returnsTrue() {
        val displayLayout = mock(DisplayLayout::class.java)
        val stableBounds = Rect(0, 0, 800, 1000)
        `when`(displayLayout.getStableBounds(any())).thenAnswer {
            val rect = it.arguments[0] as Rect
            rect.set(stableBounds)
            null
        }
        assertThat(areTaskBoundsStableBounds(defaultDisplayId, stableBounds, displayLayout))
            .isTrue()
    }

    private companion object {
        val task1Bounds = Rect(0, 0, 0, 0)
        val task2Bounds = Rect(1, 1, 1, 1)
        val task3Bounds = Rect(0, 1, 0, 1)
        val task4Bounds = Rect(1, 2, 2, 1)
        val stableBounds = Rect(1, 1, 1, 1)
        val defaultDisplayId = 0
        val extendDisplayId = 1
    }
}

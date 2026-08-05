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
import android.app.IActivityTaskManager
import android.app.compat.CompatChanges
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Rect
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import androidx.test.filters.SmallTest
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.android.modules.utils.testing.ExtendedMockitoRule
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

@SmallTest
@RunWith(AndroidTestingRunner::class)
class DesktopModeUtilsTest : ShellTestCase() {

    @JvmField
    @Rule
    val extendedMockitoRule =
        ExtendedMockitoRule.Builder(this)
            .mockStatic(CompatChanges::class.java)
            .build()!!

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

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_VEIL_LESS_WINDOW_MAXIMIZATION_FOR_LISTED_APPS)
    fun isVeilLessResizeAnimationEnabled_flagDisabled_returnsFalse() {
        val context = mock(Context::class.java)
        val taskInfo = RunningTaskInfo()
        val desktopConfig = mock(DesktopConfig::class.java)
        assertThat(isVeilLessResizeAnimationEnabled(context, taskInfo, desktopConfig)).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_VEIL_LESS_WINDOW_MAXIMIZATION_FOR_LISTED_APPS)
    fun isVeilLessResizeAnimationEnabled_flagEnabled_veiledResizeDisabled_returnsTrue() {
        val context = mock(Context::class.java)
        val taskInfo = RunningTaskInfo()
        val desktopConfig = mock(DesktopConfig::class.java)
        `when`(desktopConfig.isVeiledResizeEnabled).thenReturn(false)
        assertThat(isVeilLessResizeAnimationEnabled(context, taskInfo, desktopConfig)).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_VEIL_LESS_WINDOW_MAXIMIZATION_FOR_LISTED_APPS)
    @DisableFlags(Flags.FLAG_ENABLE_FLUID_RESIZING_FOR_LISTED_APPS)
    fun isVeilLessResizeAnimationEnabled_veiledResizeEnabled_fluidResizingFlagDisabled_returnsFalse() {
        val context = mock(Context::class.java)
        val taskInfo = RunningTaskInfo()
        val desktopConfig = mock(DesktopConfig::class.java)
        `when`(desktopConfig.isVeiledResizeEnabled).thenReturn(true)
        assertThat(isVeilLessResizeAnimationEnabled(context, taskInfo, desktopConfig)).isFalse()
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_VEIL_LESS_WINDOW_MAXIMIZATION_FOR_LISTED_APPS,
        Flags.FLAG_ENABLE_FLUID_RESIZING_FOR_LISTED_APPS,
    )
    fun isVeilLessResizeAnimationEnabled_fluidResizingFlagEnabled_compatChangeDisabled_returnsFalse() {
        val context = mock(Context::class.java)
        val taskInfo =
            RunningTaskInfo().apply {
                realActivity = ComponentName("pkg", "act")
                baseIntent = Intent().apply { component = ComponentName("pkg", "act") }
                userId = 10
            }
        val desktopConfig = mock(DesktopConfig::class.java)
        `when`(desktopConfig.isVeiledResizeEnabled).thenReturn(true)

        ExtendedMockito.doReturn(false).`when` {
            CompatChanges.isChangeEnabled(anyLong(), anyString(), any(UserHandle::class.java))
        }

        assertThat(isVeilLessResizeAnimationEnabled(context, taskInfo, desktopConfig)).isFalse()
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_VEIL_LESS_WINDOW_MAXIMIZATION_FOR_LISTED_APPS,
        Flags.FLAG_ENABLE_FLUID_RESIZING_FOR_LISTED_APPS,
    )
    fun isVeilLessResizeAnimationEnabled_compatChangeEnabled_returnsTrue() {
        val context = mock(Context::class.java)
        val taskInfo =
            RunningTaskInfo().apply {
                realActivity = ComponentName("pkg", "act")
                baseIntent = Intent().apply { component = ComponentName("pkg", "act") }
                userId = 10
            }
        val desktopConfig = mock(DesktopConfig::class.java)
        `when`(desktopConfig.isVeiledResizeEnabled).thenReturn(true)

        ExtendedMockito.doReturn(true).`when` {
            CompatChanges.isChangeEnabled(anyLong(), anyString(), any(UserHandle::class.java))
        }

        assertThat(isVeilLessResizeAnimationEnabled(context, taskInfo, desktopConfig)).isTrue()
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_VEIL_LESS_WINDOW_MAXIMIZATION_FOR_LISTED_APPS,
        Flags.FLAG_ENABLE_FLUID_RESIZING_FOR_LISTED_APPS,
    )
    fun isVeilLessResizeAnimationEnabled_packageNameNull_returnsFalse() {
        val context = mock(Context::class.java)
        // A TaskInfo without realActivity or baseIntent will yield a null package name
        val taskInfo = RunningTaskInfo()
        val desktopConfig = mock(DesktopConfig::class.java)
        `when`(desktopConfig.isVeiledResizeEnabled).thenReturn(true)

        // Verifies that if the package name cannot be resolved, the function safely returns false
        assertThat(isVeilLessResizeAnimationEnabled(context, taskInfo, desktopConfig)).isFalse()
    }

    @Test
    @DisableFlags(Flags.FLAG_REMEMBERED_BOUNDS_TRAMPOLINE_CROSS_PACKAGES_BUGFIX)
    fun resolvePackageNameForRememberedBounds_flagDisabled_returnsOriginalPackageName() {
        val originalPackageName = "com.test.trampoline"
        val destinationPackageName = "com.test.destination"
        val task =
            RunningTaskInfo().apply {
                realActivity = ComponentName(originalPackageName, "component.name")
            }
        val activityTaskManager = mock(IActivityTaskManager::class.java)
        `when`(activityTaskManager.getDestinationPackage(originalPackageName))
            .thenReturn(destinationPackageName)

        val result = task.resolvePackageNameForRememberedBounds(mContext, activityTaskManager)

        assertThat(result).isEqualTo(originalPackageName)
    }

    @Test
    @EnableFlags(Flags.FLAG_REMEMBERED_BOUNDS_TRAMPOLINE_CROSS_PACKAGES_BUGFIX)
    fun resolvePackageNameForRememberedBounds_trampolinePackage_resolvesToDestination() {
        val originalPackageName = "com.test.trampoline"
        val destinationPackageName = "com.test.destination"
        val task =
            RunningTaskInfo().apply {
                realActivity = ComponentName(originalPackageName, "component.name")
            }
        val activityTaskManager = mock(IActivityTaskManager::class.java)
        `when`(activityTaskManager.getDestinationPackage(originalPackageName))
            .thenReturn(destinationPackageName)
        val packageManager = mock(PackageManager::class.java)
        mContext.setMockPackageManager(packageManager)
        `when`(packageManager.queryIntentActivitiesAsUser(any(), anyInt(), anyInt()))
            .thenReturn(emptyList())

        val result = task.resolvePackageNameForRememberedBounds(mContext, activityTaskManager)

        assertThat(result).isEqualTo(destinationPackageName)
    }

    @Test
    @EnableFlags(Flags.FLAG_REMEMBERED_BOUNDS_TRAMPOLINE_CROSS_PACKAGES_BUGFIX)
    fun resolvePackageNameForRememberedBounds_trampolinePackage_browserApp_doesNotResolve() {
        val originalPackageName = "com.test.trampoline"
        val destinationPackageName = "com.test.destination"
        val task =
            RunningTaskInfo().apply {
                realActivity = ComponentName(originalPackageName, "component.name")
            }
        val activityTaskManager = mock(IActivityTaskManager::class.java)
        `when`(activityTaskManager.getDestinationPackage(originalPackageName))
            .thenReturn(destinationPackageName)
        val packageManager = mock(PackageManager::class.java)
        mContext.setMockPackageManager(packageManager)
        val resolveInfo =
            ResolveInfo().apply {
                activityInfo = ActivityInfo()
                handleAllWebDataURI = true
            }
        `when`(packageManager.queryIntentActivitiesAsUser(any(), anyInt(), anyInt()))
            .thenReturn(listOf(resolveInfo))

        val result = task.resolvePackageNameForRememberedBounds(mContext, activityTaskManager)

        assertThat(result).isEqualTo(originalPackageName)
    }
}

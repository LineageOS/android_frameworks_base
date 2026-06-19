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

package com.android.wm.shell.desktopmode.animation

import android.content.Context
import android.content.res.Resources
import android.testing.AndroidTestingRunner
import android.view.Display
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.shared.R
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.clearInvocations
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Tests for [DesktopModeAnimationConfig]. */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class DesktopModeAnimationConfigTest : ShellTestCase() {

    private val mockDisplayController = mock<DisplayController>()
    private val mockContext = mock<Context>()
    private val mockResources = mock<Resources>()

    private val mockDisplay = mock<Display>()
    private val mockDisplayContext = mock<Context>()
    private val mockDisplayResources = mock<Resources>()

    private lateinit var config: DesktopModeAnimationConfig

    private val displayListenerCaptor =
        argumentCaptor<DisplayController.OnDisplaysChangedListener>()

    @Before
    fun setUp() {
        whenever(mockContext.resources).thenReturn(mockResources)
        whenever(mockResources.getInteger(anyInt())).thenReturn(DEFAULT_DISPLAY_DURATION)
        whenever(mockResources.getFloat(anyInt())).thenReturn(DEFAULT_SWAP_POINT)

        whenever(mockDisplayController.getDisplay(SECONDARY_DISPLAY_ID)).thenReturn(mockDisplay)
        whenever(mockContext.createDisplayContext(mockDisplay)).thenReturn(mockDisplayContext)
        whenever(mockDisplayContext.resources).thenReturn(mockDisplayResources)
        whenever(mockDisplayResources.getInteger(anyInt())).thenReturn(SECONDARY_DISPLAY_DURATION)
        whenever(mockDisplayResources.getFloat(anyInt())).thenReturn(SECONDARY_DISPLAY_SWAP_POINT)

        config = DesktopModeAnimationConfig(mockContext, mockDisplayController)

        verify(mockDisplayController).addDisplayWindowListener(displayListenerCaptor.capture())
    }

    @Test
    fun getToggleResizeDuration_readsFromResources() {
        mContext
            .getOrCreateTestableResources()
            .addOverride(
                R.integer.desktop_mode_toggle_resize_duration_ms,
                TOGGLE_RESIZE_DURATION_OVERRIDE,
            )
        val testConfig = DesktopModeAnimationConfig(mContext, mockDisplayController)
        assertThat(testConfig.getToggleResizeDuration())
            .isEqualTo(TOGGLE_RESIZE_DURATION_OVERRIDE.toLong())
    }

    @Test
    fun getToDesktopDuration_readsFromResources() {
        mContext
            .getOrCreateTestableResources()
            .addOverride(R.integer.to_desktop_animation_duration_ms, TO_DESKTOP_DURATION_OVERRIDE)
        val testConfig = DesktopModeAnimationConfig(mContext, mockDisplayController)
        assertThat(testConfig.getToDesktopDuration())
            .isEqualTo(TO_DESKTOP_DURATION_OVERRIDE.toLong())
    }

    @Test
    fun getToFullscreenDuration_readsFromResources() {
        mContext
            .getOrCreateTestableResources()
            .addOverride(
                R.integer.to_fullscreen_animation_duration_ms,
                TO_FULLSCREEN_DURATION_OVERRIDE,
            )
        val testConfig = DesktopModeAnimationConfig(mContext, mockDisplayController)
        assertThat(testConfig.getToFullscreenDuration())
            .isEqualTo(TO_FULLSCREEN_DURATION_OVERRIDE.toLong())
    }

    @Test
    fun getMinimizeWindowDuration_readsFromResources() {
        mContext
            .getOrCreateTestableResources()
            .addOverride(
                R.integer.desktop_mode_default_minimize_duration_ms,
                MINIMIZE_WINDOW_DURATION_OVERRIDE,
            )
        val testConfig = DesktopModeAnimationConfig(mContext, mockDisplayController)
        assertThat(testConfig.getMinimizeWindowDuration())
            .isEqualTo(MINIMIZE_WINDOW_DURATION_OVERRIDE.toLong())
    }

    @Test
    fun getMinimizeWindowTaskbarOffsetDp_readsFromResources() {
        mContext
            .getOrCreateTestableResources()
            .addOverride(
                R.integer.desktop_mode_default_minimize_offset_dp,
                MINIMIZE_WINDOW_TASKBAR_OFFSET_OVERRIDE,
            )
        val testConfig = DesktopModeAnimationConfig(mContext, mockDisplayController)
        assertThat(testConfig.getMinimizeWindowTaskbarOffsetDp())
            .isEqualTo(MINIMIZE_WINDOW_TASKBAR_OFFSET_OVERRIDE.toLong())
    }

    @Test
    fun getResizeAnimationScaleUpSwapPoint_readsFromResources() {
        mContext
            .getOrCreateTestableResources()
            .addOverride(
                R.dimen.desktop_mode_resize_animation_scale_up_swap_point,
                SCALE_UP_SWAP_POINT_OVERRIDE,
            )
        val testConfig = DesktopModeAnimationConfig(mContext, mockDisplayController)
        assertThat(testConfig.getResizeAnimationScaleUpSwapPoint())
            .isEqualTo(SCALE_UP_SWAP_POINT_OVERRIDE)
    }

    @Test
    fun getResizeAnimationScaleDownSwapPoint_readsFromResources() {
        mContext
            .getOrCreateTestableResources()
            .addOverride(
                R.dimen.desktop_mode_resize_animation_scale_down_swap_point,
                SCALE_DOWN_SWAP_POINT_OVERRIDE,
            )
        val testConfig = DesktopModeAnimationConfig(mContext, mockDisplayController)
        assertThat(testConfig.getResizeAnimationScaleDownSwapPoint())
            .isEqualTo(SCALE_DOWN_SWAP_POINT_OVERRIDE)
    }

    @Test
    fun properties_areCached() {
        // Access methods multiple times for default display
        config.getToggleResizeDuration()
        config.getToggleResizeDuration()

        config.getToDesktopDuration()
        config.getToDesktopDuration()

        config.getToFullscreenDuration()
        config.getToFullscreenDuration()

        config.getMinimizeWindowDuration()
        config.getMinimizeWindowDuration()

        config.getMinimizeWindowTaskbarOffsetDp()
        config.getMinimizeWindowTaskbarOffsetDp()

        config.getResizeAnimationScaleUpSwapPoint()
        config.getResizeAnimationScaleUpSwapPoint()

        config.getResizeAnimationScaleDownSwapPoint()
        config.getResizeAnimationScaleDownSwapPoint()

        // Verify each resource was fetched only once
        verify(mockResources, times(1)).getInteger(R.integer.desktop_mode_toggle_resize_duration_ms)
        verify(mockResources, times(1)).getInteger(R.integer.to_desktop_animation_duration_ms)
        verify(mockResources, times(1)).getInteger(R.integer.to_fullscreen_animation_duration_ms)
        verify(mockResources, times(1))
            .getInteger(R.integer.desktop_mode_default_minimize_duration_ms)
        verify(mockResources, times(1))
            .getInteger(R.integer.desktop_mode_default_minimize_offset_dp)
        verify(mockResources, times(1))
            .getFloat(R.dimen.desktop_mode_resize_animation_scale_up_swap_point)
        verify(mockResources, times(1))
            .getFloat(R.dimen.desktop_mode_resize_animation_scale_down_swap_point)
    }

    @Test
    fun properties_areCachedPerDisplay() {
        // Access properties for default display
        assertThat(config.getToggleResizeDuration()).isEqualTo(DEFAULT_DISPLAY_DURATION.toLong())

        // Access properties for display 2
        assertThat(config.getToggleResizeDuration(SECONDARY_DISPLAY_ID))
            .isEqualTo(SECONDARY_DISPLAY_DURATION.toLong())

        // Access again to verify caching
        config.getToggleResizeDuration(SECONDARY_DISPLAY_ID)

        // Verify global resources called once
        verify(mockResources, times(1)).getInteger(R.integer.desktop_mode_toggle_resize_duration_ms)
        // Verify display 2 resources called once
        verify(mockDisplayResources, times(1))
            .getInteger(R.integer.desktop_mode_toggle_resize_duration_ms)
    }

    @Test
    fun onDisplayRemoved_clearsCache() {
        // Access properties for display 2 to cache it
        config.getToggleResizeDuration(SECONDARY_DISPLAY_ID)

        // Clear invocations to easily count again
        clearInvocations(mockDisplayResources)

        // Simulate display removed
        displayListenerCaptor.lastValue.onDisplayRemoved(SECONDARY_DISPLAY_ID)

        // Access properties again for display 2
        config.getToggleResizeDuration(SECONDARY_DISPLAY_ID)

        // Verify resources were fetched a second time because the cache was cleared
        verify(mockDisplayResources, times(1))
            .getInteger(R.integer.desktop_mode_toggle_resize_duration_ms)
    }

    private companion object {
        const val DEFAULT_DISPLAY_DURATION = 100
        const val SECONDARY_DISPLAY_ID = 2
        const val SECONDARY_DISPLAY_DURATION = 200
        const val TOGGLE_RESIZE_DURATION_OVERRIDE = 123
        const val TO_DESKTOP_DURATION_OVERRIDE = 456
        const val TO_FULLSCREEN_DURATION_OVERRIDE = 789
        const val MINIMIZE_WINDOW_DURATION_OVERRIDE = 357
        const val MINIMIZE_WINDOW_TASKBAR_OFFSET_OVERRIDE = 100
        const val DEFAULT_SWAP_POINT = 0.3f
        const val SECONDARY_DISPLAY_SWAP_POINT = 0.7f
        const val SCALE_UP_SWAP_POINT_OVERRIDE = 0.45f
        const val SCALE_DOWN_SWAP_POINT_OVERRIDE = 0.55f
    }
}

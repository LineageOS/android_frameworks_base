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
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.shared.R
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Tests for [DesktopModeAnimationConfig]. */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class DesktopModeAnimationConfigTest : ShellTestCase() {

    private lateinit var config: DesktopModeAnimationConfig

    @Before
    fun setUp() {
        config = DesktopModeAnimationConfig(mContext)
    }

    @Test
    fun getToggleResizeDuration_readsFromResources() {
        mContext
            .getOrCreateTestableResources()
            .addOverride(R.integer.desktop_mode_toggle_resize_duration_ms, 100)
        assertThat(config.toggleResizeDuration).isEqualTo(100L)
    }

    @Test
    fun getToDesktopDuration_readsFromResources() {
        mContext
            .getOrCreateTestableResources()
            .addOverride(R.integer.to_desktop_animation_duration_ms, 200)
        assertThat(config.toDesktopDuration).isEqualTo(200L)
    }

    @Test
    fun getToFullscreenDuration_readsFromResources() {
        mContext
            .getOrCreateTestableResources()
            .addOverride(R.integer.to_fullscreen_animation_duration_ms, 300)
        assertThat(config.toFullscreenDuration).isEqualTo(300L)
    }

    @Test
    fun durations_areLazy() {
        val mockContext = mock<Context>()
        val mockResources = mock<Resources>()
        whenever(mockContext.resources).thenReturn(mockResources)
        whenever(mockResources.getInteger(anyInt())).thenReturn(100)

        val testConfig = DesktopModeAnimationConfig(mockContext)

        // Access properties multiple times
        testConfig.toggleResizeDuration
        testConfig.toggleResizeDuration

        testConfig.toDesktopDuration
        testConfig.toDesktopDuration

        testConfig.toFullscreenDuration
        testConfig.toFullscreenDuration

        // Verify each resource was fetched only once
        verify(mockResources, times(1)).getInteger(R.integer.desktop_mode_toggle_resize_duration_ms)
        verify(mockResources, times(1)).getInteger(R.integer.to_desktop_animation_duration_ms)
        verify(mockResources, times(1)).getInteger(R.integer.to_fullscreen_animation_duration_ms)
    }
}

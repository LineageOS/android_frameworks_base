/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.layout.ui.viewmodel

import android.content.res.Configuration
import android.graphics.Rect
import android.view.Display
import android.view.DisplayCutout
import android.view.DisplayCutout.BOUNDS_POSITION_LEFT
import android.view.DisplayCutout.BOUNDS_POSITION_RIGHT
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.statusbar.layout.statusBarContentInsetsProvider
import com.android.systemui.statusbar.policy.configurationController
import com.android.systemui.statusbar.policy.fake
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.mock
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
@SmallTest
class StatusBarContentInsetsViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val configuration = Configuration()

    private val Kosmos.underTest by Kosmos.Fixture {
        statusBarContentInsetsViewModel.apply { this.activateIn(testScope) }
    }

    @Before
    fun setUp() {
        kosmos.configurationController.fake.notifyLayoutDirectionChanged(isRtl = false)
    }

    @Test
    fun contentInsets_onMaxBoundsChanged_emitsNewValue() = kosmos.runTest {
        configuration.windowConfiguration.setMaxBounds(Rect(0, 0, 1000, 1000))

        statusBarContentInsetsProvider.start()

        val startingValue = underTest.contentInsets

        // WHEN the content insets change:
        configuration.windowConfiguration.setMaxBounds(Rect(0, 0, 2000, 2000))

        configurationController.onConfigurationChanged(configuration)
        val displayCutout = DisplayCutout.fromBoundingRect(0, 0, 100, 100, BOUNDS_POSITION_LEFT)
        val mockDisplay =
            mock<Display>().apply {
                whenever(this.cutout).thenReturn(displayCutout)
                whenever(this.rotation).thenReturn(Surface.ROTATION_90)
            }
        context.display = mockDisplay

        configurationController.fake.notifyLayoutDirectionChanged(isRtl = true)
        configurationController.fake.notifyDensityOrFontScaleChanged()

        // THEN it has the new bounds
        assertThat(underTest.contentInsets).isNotEqualTo(startingValue)
    }

    @Test
    fun contentInsets_onDensityOrFontScaleChanged_emitsLastBounds() = kosmos.runTest {
        configuration.densityDpi = 12
        statusBarContentInsetsProvider.start()

        val startingValue = underTest.contentInsets

        // WHEN a change happens but it doesn't affect content insets
        configuration.densityDpi = 20
        configurationController.onConfigurationChanged(configuration)
        configurationController.fake.notifyDensityOrFontScaleChanged()

        // THEN it still has the last bounds
        assertThat(underTest.contentInsets).isEqualTo(startingValue)
    }

    @Test
    fun contentInsets_onWindowInsetsChanged_refetched() = kosmos.runTest {
        configuration.windowConfiguration.setMaxBounds(Rect(0, 0, 2000, 2000))
        configurationController.onConfigurationChanged(configuration)
        val displayCutout = DisplayCutout.fromBoundingRect(0, 0, 100, 100, BOUNDS_POSITION_LEFT)
        val mockDisplay =
            mock<Display>().apply {
                whenever(this.cutout).thenReturn(displayCutout)
                whenever(this.rotation).thenReturn(Surface.ROTATION_90)
            }
        context.display = mockDisplay

        statusBarContentInsetsProvider.start()
        val startingValue = underTest.contentInsets

        // WHEN there's a 90 -> 270 rotation (which won't invoke the listener)
        val displayCutout270 =
            DisplayCutout.fromBoundingRect(1900, 0, 2000, 100, BOUNDS_POSITION_RIGHT)
        whenever(mockDisplay.cutout).thenReturn(displayCutout270)
        whenever(mockDisplay.rotation).thenReturn(Surface.ROTATION_270)
        configurationController.onConfigurationChanged(configuration)

        // WHEN `onWindowInsetsChanged` is invoked
        underTest.onWindowInsetsChanged()

        // THEN it has the new bounds
        assertThat(underTest.contentInsets).isNotEqualTo(startingValue)
    }
}

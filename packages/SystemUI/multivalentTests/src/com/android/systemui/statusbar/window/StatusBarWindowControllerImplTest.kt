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
package com.android.systemui.statusbar.window

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.Display
import android.view.WindowManager
import android.view.fakeWindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.fragments.fragmentService
import com.android.systemui.statusbar.policy.mockStatusBarConfigurationController
import com.android.systemui.testKosmos
import com.android.systemui.unfold.fakeUnfoldTransitionProgressProvider
import com.android.systemui.unfold.unfoldTransitionProgressProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class StatusBarWindowControllerImplTest : SysuiTestCase() {

    private val kosmos =
        testKosmos().also {
            it.statusBarWindowViewInflater = it.fakeStatusBarWindowViewInflater
            it.unfoldTransitionProgressProvider = it.fakeUnfoldTransitionProgressProvider
        }

    private val fakeExecutor = kosmos.fakeExecutor
    private val fakeWindowManager = kosmos.fakeWindowManager
    private val mockFragmentService = kosmos.fragmentService
    private val fakeStatusBarWindowViewInflater = kosmos.fakeStatusBarWindowViewInflater
    private val statusBarConfigurationController = kosmos.mockStatusBarConfigurationController

    @Test
    fun attach_setsConfigControllerOnWindowView() {
        val underTest = kosmos.statusBarWindowControllerImpl
        val windowView = fakeStatusBarWindowViewInflater.inflatedMockViews.first()

        underTest.attach()

        verify(windowView).setStatusBarConfigurationController(statusBarConfigurationController)
    }

    @Test
    fun stop_doesNotRemoveFragment() {
        val underTest = kosmos.statusBarWindowControllerImpl
        val windowView = fakeStatusBarWindowViewInflater.inflatedMockViews.first()

        underTest.stop()
        fakeExecutor.runAllReady()

        verify(mockFragmentService, never()).removeAndDestroy(windowView)
    }

    @Test
    fun stop_removesWindowViewFromWindowManager() {
        val underTest = kosmos.statusBarWindowControllerImpl

        underTest.attach()
        underTest.stop()

        assertThat(fakeWindowManager.addedViews).isEmpty()
    }

    @Test
    fun attach_windowViewAddedToWindowManager() {
        val underTest = kosmos.statusBarWindowControllerImpl
        val windowView = fakeStatusBarWindowViewInflater.inflatedMockViews.first()

        underTest.attach()

        assertThat(fakeWindowManager.addedViews.keys).containsExactly(windowView)
    }

    @Test
    fun attachThenStops_registersAndUnregistersConfigControllerListener() {
        val underTest = kosmos.statusBarWindowControllerImpl
        underTest.attach()

        verify(statusBarConfigurationController).addCallback(any())

        underTest.stop()

        verify(statusBarConfigurationController).removeCallback(any())
    }

    @Test
    fun attach_defaultDisplay_attachedWindowHasDefaultTitle() {
        kosmos.statusBarWindowControllerImplDisplayId = Display.DEFAULT_DISPLAY
        val underTest = kosmos.statusBarWindowControllerImpl
        val windowView = fakeStatusBarWindowViewInflater.inflatedMockViews.first()

        underTest.attach()

        val windowParams = fakeWindowManager.addedViews[windowView]!!
        assertThat(windowParams.title).isEqualTo("StatusBar")
    }

    @Test
    fun attach_nonDefaultDisplay_attachedWindowHasTitleWithDisplayId() {
        kosmos.statusBarWindowControllerImplDisplayId = 123
        val underTest = kosmos.statusBarWindowControllerImpl
        val windowView = fakeStatusBarWindowViewInflater.inflatedMockViews.first()

        underTest.attach()

        val windowParams = fakeWindowManager.addedViews[windowView]!!
        assertThat(windowParams.title).isEqualTo("StatusBar(displayId=123)")
    }

    @Test
    fun attach_hasLowPriorityRenderingHint() {
        val underTest = kosmos.statusBarWindowControllerImpl
        val windowView = fakeStatusBarWindowViewInflater.inflatedMockViews.first()

        underTest.attach()

        val windowParams = fakeWindowManager.addedViews[windowView]!!
        assertThat(
                windowParams.renderingHints and
                    WindowManager.LayoutParams.RENDERING_HINT_LOW_PRIORITY
            )
            .isNotEqualTo(0)
    }

    @Test
    fun stop_removesUnfoldProgressProviderCallback() {
        val underTest = kosmos.statusBarWindowControllerImpl
        val unfoldProgressProvider = kosmos.fakeUnfoldTransitionProgressProvider

        underTest.attach()
        assertThat(unfoldProgressProvider.listeners).hasSize(1)

        underTest.stop()
        assertThat(unfoldProgressProvider.listeners).isEmpty()
    }

    @Test
    @EnableFlags(android.view.flags.Flags.FLAG_ENABLE_GLOBAL_KEYBOARD_WINDOW_NAVIGATION)
    fun attach_flagEnabled_windowIsFocusable() {
        val underTest = kosmos.statusBarWindowControllerImpl
        val windowView = fakeStatusBarWindowViewInflater.inflatedMockViews.first()

        underTest.attach()

        val windowParams = fakeWindowManager.addedViews[windowView]!!
        assertThat(windowParams.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            .isEqualTo(0)
    }

    @Test
    @EnableFlags(android.view.flags.Flags.FLAG_ENABLE_GLOBAL_KEYBOARD_WINDOW_NAVIGATION)
    fun attach_flagEnabled_setsSkipAutoAndTouchFocusFeatures() {
        val underTest = kosmos.statusBarWindowControllerImpl
        val windowView = fakeStatusBarWindowViewInflater.inflatedMockViews.first()

        underTest.attach()

        val windowParams = fakeWindowManager.addedViews[windowView]!!
        assertThat(
                windowParams.inputFeatures and
                    WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_DURING_SEARCH
            )
            .isNotEqualTo(0)
        assertThat(
                windowParams.inputFeatures and
                    WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_ON_TOUCH
            )
            .isNotEqualTo(0)
        assertThat(windowParams.flags and WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
            .isNotEqualTo(0)
    }

    @Test
    @EnableFlags(android.view.flags.Flags.FLAG_ENABLE_GLOBAL_KEYBOARD_WINDOW_NAVIGATION)
    fun attach_flagEnabled_hasNotTouchModalFlag() {
        val underTest = kosmos.statusBarWindowControllerImpl
        val windowView = fakeStatusBarWindowViewInflater.inflatedMockViews.first()

        underTest.attach()

        val windowParams = fakeWindowManager.addedViews[windowView]!!
        assertThat(windowParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
            .isNotEqualTo(0)
    }

    @Test
    @DisableFlags(android.view.flags.Flags.FLAG_ENABLE_GLOBAL_KEYBOARD_WINDOW_NAVIGATION)
    fun attach_flagDisabled_windowIsNotFocusable() {
        val underTest = kosmos.statusBarWindowControllerImpl
        val windowView = fakeStatusBarWindowViewInflater.inflatedMockViews.first()

        underTest.attach()

        val windowParams = fakeWindowManager.addedViews[windowView]!!
        assertThat(windowParams.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            .isNotEqualTo(0)
    }
}

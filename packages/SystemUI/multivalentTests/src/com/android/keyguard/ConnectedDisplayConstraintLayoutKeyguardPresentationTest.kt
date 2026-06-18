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
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.keyguard

import android.hardware.display.DisplayManagerGlobal
import android.testing.TestableLooper.RunWithLooper
import android.view.Display
import android.view.DisplayAdjustments
import android.view.DisplayInfo
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyevent.domain.interactor.SysUIKeyEventHandler
import com.android.systemui.plugins.keyguard.ui.clocks.ClockAnimations
import com.android.systemui.plugins.keyguard.ui.clocks.ClockController
import com.android.systemui.plugins.keyguard.ui.clocks.ClockFaceController
import com.android.systemui.plugins.keyguard.ui.clocks.ClockFaceEvents
import com.android.systemui.plugins.keyguard.ui.clocks.ClockFaceLayout
import com.android.systemui.shared.clocks.ClockRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.junit.MockitoJUnit
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper(setAsMainLooper = true)
class ConnectedDisplayConstraintLayoutKeyguardPresentationTest : SysuiTestCase() {
    @get:Rule val mockito = MockitoJUnit.rule()

    @Mock private lateinit var clockRegistry: ClockRegistry
    @Mock private lateinit var clockEventController: ClockEventController
    @Mock private lateinit var sysuiKeyEventHandler: SysUIKeyEventHandler
    @Mock private lateinit var clockController: ClockController
    @Mock private lateinit var clockFaceController: ClockFaceController
    @Mock private lateinit var clockFaceEvents: ClockFaceEvents
    @Mock private lateinit var clockAnimations: ClockAnimations
    @Mock private lateinit var clockFaceLayout: ClockFaceLayout

    private lateinit var display: Display
    private lateinit var presentation: ConnectedDisplayConstraintLayoutKeyguardPresentation

    @Before
    fun setUp() {
        // Create a secondary display
        display =
            Display(
                DisplayManagerGlobal.getInstance(),
                Display.DEFAULT_DISPLAY + 1,
                DisplayInfo(),
                DisplayAdjustments.DEFAULT_DISPLAY_ADJUSTMENTS,
            )

        // Mock clock components
        whenever(clockRegistry.createCurrentClock(any())).thenReturn(clockController)
        whenever(clockController.largeClock).thenReturn(clockFaceController)
        whenever(clockFaceController.events).thenReturn(clockFaceEvents)
        whenever(clockFaceController.animations).thenReturn(clockAnimations)
        whenever(clockFaceController.layout).thenReturn(clockFaceLayout)
        whenever(clockFaceLayout.views).thenReturn(emptyList())

        // Initialize the presentation instance
        presentation =
            ConnectedDisplayConstraintLayoutKeyguardPresentation(
                display,
                mContext,
                clockRegistry,
                clockEventController,
                sysuiKeyEventHandler,
            )
    }

    @Test
    fun testDispatchKeyEvent_delegatesToSysuiKeyEventHandler() {
        val event = mock(KeyEvent::class.java)
        whenever(sysuiKeyEventHandler.dispatchKeyEvent(event)).thenReturn(true)

        val result = presentation.dispatchKeyEvent(event)

        // Verify that key events are delegated to SysUIKeyEventHandler
        assertThat(result).isTrue()
        verify(sysuiKeyEventHandler).dispatchKeyEvent(event)
    }

    @Test
    fun testOnCreate_addsWindowFlags() {
        // Trigger the onCreate() lifecycle method
        presentation.create()

        // Check if the correct window flags are set
        val flags = presentation.window?.attributes?.flags ?: 0
        assertThat(flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).isNotEqualTo(0)
        assertThat(flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER).isNotEqualTo(0)
    }

    @Test
    fun testOnCreate_setsFullscreen() {
        // Trigger the onCreate() lifecycle method
        presentation.create()

        // Verify fullscreen and navigation bar settings
        val window = presentation.window ?: error("no window")
        val decorView = window.decorView

        // Verify that the layout draws underneath the system bars
        assertThat(decorView.systemUiVisibility)
            .isEqualTo(
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
        assertThat(window.attributes.fitInsetsTypes).isEqualTo(0)
        assertThat(window.isNavigationBarContrastEnforced).isFalse()
        assertThat(window.navigationBarColor).isEqualTo(android.graphics.Color.TRANSPARENT)
    }

    @Test
    fun testOnCreate_initializesClockAndAddsViews() {
        // Mock a clock face view to be returned by the layout
        val fakeClockView = View(mContext).apply { id = View.generateViewId() }
        whenever(clockFaceLayout.views).thenReturn(listOf(fakeClockView))

        // Trigger the onCreate() lifecycle method
        presentation.create()

        // Verify the clock components were properly initialized
        verify(clockEventController).clock = clockController
        verify(clockEventController).setLargeClockDisplayId(display.displayId)
        verify(clockFaceEvents).onSecondaryDisplayChanged(true)
        verify(clockFaceLayout).applyExternalDisplayPresentationConstraints(any())

        val contentView = presentation.findViewById<ViewGroup>(android.R.id.content)
        val constraintLayout = contentView.getChildAt(0) as ConstraintLayout

        // Verify the fake clock view was added to the constraint layout
        assertThat(constraintLayout.findViewById<View>(fakeClockView.id)).isEqualTo(fakeClockView)
    }

    @Test
    fun testOnAttachedToWindow_registersClockListeners() {
        // Mock the disposable handle returned by bind()
        val disposableHandle = mock(kotlinx.coroutines.DisposableHandle::class.java)
        whenever(clockEventController.bind(any())).thenReturn(disposableHandle)

        // Trigger the attach lifecycle methods
        presentation.create()
        presentation.onAttachedToWindow()

        // Verify that listeners are registered and animations are started
        verify(clockRegistry).registerClockChangeListener(any())
        verify(clockEventController).registerListeners()
        verify(clockEventController).bind(any())
        verify(clockAnimations).enter()
    }

    @Test
    fun testOnDetachedFromWindow_unregistersClockListeners() {
        // Mock the disposable handle returned by bind()
        val disposableHandle = mock(kotlinx.coroutines.DisposableHandle::class.java)
        whenever(clockEventController.bind(any())).thenReturn(disposableHandle)

        // Trigger the full attach and detach lifecycle
        presentation.create()
        presentation.onAttachedToWindow()
        presentation.onDetachedFromWindow()

        // Verify that cleanup is properly performed to avoid leaks
        verify(clockEventController).unregisterListeners()
        verify(disposableHandle).dispose()
        verify(clockRegistry).unregisterClockChangeListener(any())
    }
}

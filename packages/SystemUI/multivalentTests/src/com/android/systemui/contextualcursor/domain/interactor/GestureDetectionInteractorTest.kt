/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.android.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.contextualcursor.domain.interactor

import android.content.Context
import android.content.res.Resources
import android.graphics.Rect
import android.platform.test.annotations.EnableFlags
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowMetrics
import android.view.layoutInflater
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.hardware.input.Flags.FLAG_ENABLE_CONTEXTUAL_CURSOR_DESKTOP_ENTRYPOINTS
import com.android.systemui.SysuiTestCase
import com.android.systemui.cursorposition.data.model.CursorPosition
import com.android.systemui.cursorposition.domain.data.repository.multiDisplayCursorPositionRepository
import com.android.systemui.cursorposition.domain.interactor.multiDisplayCursorPositionInteractor
import com.android.systemui.display.data.repository.fakeDisplayWindowPropertiesRepository
import com.android.systemui.display.domain.interactor.displayWindowPropertiesInteractor
import com.android.systemui.display.shared.model.DisplayWindowProperties
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.shared.settings.data.repository.secureSettingsRepository
import com.android.systemui.testKosmos
import com.android.systemui.util.fakeDeviceConfigProxy
import com.android.systemui.util.time.fakeSystemClock
import com.google.android.systemui.contextualcursor.data.repository.gestureDetectionRepository
import kotlin.test.Test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [GestureDetectionInteractor].
 *
 * NOTE: These tests verify the interactor's harness logic (cooldowns, ignore periods, listener
 * management, and coordinate reporting) using a mock detector. They do NOT test the actual gesture
 * detection algorithms, which are covered by detector-specific tests.
 */
@SmallTest
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@EnableFlags(FLAG_ENABLE_CONTEXTUAL_CURSOR_DESKTOP_ENTRYPOINTS)
class GestureDetectionInteractorTest : SysuiTestCase() {
    @get:Rule val mockitoRule: MockitoRule = MockitoJUnit.rule()
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private val cursorPositionRepository = kosmos.multiDisplayCursorPositionRepository
    private val cursorPositionInteractor = kosmos.multiDisplayCursorPositionInteractor
    private val displayRepository = kosmos.fakeDisplayWindowPropertiesRepository
    private val displayInteractor = kosmos.displayWindowPropertiesInteractor
    private val systemClock = kosmos.fakeSystemClock
    private val deviceConfigProxy = kosmos.fakeDeviceConfigProxy
    private val windowManager: WindowManager = mock<WindowManager>()
    private val repository = kosmos.gestureDetectionRepository
    @Mock lateinit var mockListener: GestureDetectionInteractor.OnShakeGestureListener
    private val mockDetector = mock<GestureDetectionInteractor.Detector>()

    private val Kosmos.underTest by
        Kosmos.Fixture {
            GestureDetectionInteractor(
                cursorPositionInteractor,
                displayInteractor,
                systemClock,
                backgroundScope,
                repository,
                secureSettingsRepository,
            )
        }

    @Before
    fun setup() {
        whenever(windowManager.currentWindowMetrics).thenReturn(metrics)
        displayRepository.insert(createDisplayWindowProperties())

        // Inject mock detector
        kosmos.underTest.detector = mockDetector

        // Default to never triggering
        whenever(mockDetector.addSample(any(), any(), any(), any())).thenReturn(false)
    }

    // Test Pattern: Initial state, no samples added.
    // Expected Behaviour: No gesture detected.
    @Test
    fun isShakeGestureDetected_initialStateIsFalse() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)
            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    // Test Pattern: Custom zig-zag ending at specific position.
    // Expected Behaviour: Gesture detected at the exact same position.
    @Test
    fun isShakeGestureDetected_reportsCorrectPosition() = kosmos.runTest {
        underTest.addShakeGestureListener(mockListener)

        // Make detector return true on the second sample
        whenever(mockDetector.addSample(any(), any(), any(), any()))
            .thenReturn(false)
            .thenReturn(true)

        newCursorPosition(10f, 10f)
        newCursorPosition(20f, 30f) // This one should trigger

        verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), eq(20f), eq(30f))
    }

    // Test Pattern: Simple trigger on secondary display.
    // Expected Behaviour: Gesture detected with secondary display ID.
    @Test
    fun isShakeGestureDetected_secondaryDisplay_reportsSecondaryDisplayId() = kosmos.runTest {
        val secondaryDisplayId = 1
        displayRepository.insert(createDisplayWindowProperties(secondaryDisplayId))
        underTest.addShakeGestureListener(mockListener)

        whenever(mockDetector.addSample(any(), any(), any(), any())).thenReturn(true)

        newCursorPosition(0f, 0f, displayId = secondaryDisplayId)

        verify(mockListener).onShakeGestureDetected(eq(secondaryDisplayId), any(), any())
    }

    // Once a trigger is detected, there is a cooldown before detection starts again.
    // Test Pattern: Valid shake, followed by short wait, followed by valid shake.
    // Expected Behaviour: First shake triggers, second ignored (cooldown), third triggers.
    @Test
    fun isShakeGestureDetected_cooldownPeriod_preventsImmediateReshake() = kosmos.runTest {
        underTest.addShakeGestureListener(mockListener)

        // Assume detector behaviour is correct, so we can test the harness cooldown handling.
        // During cooldown (flag is true), mock returns false, otherwise true.
        whenever(mockDetector.addSample(any(), any(), any(), eq(false))).thenReturn(true)
        whenever(mockDetector.addSample(any(), any(), any(), eq(true))).thenReturn(false)

        // First trigger
        newCursorPosition(0f, 0f)
        verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), any(), any())
        clearInvocations(mockListener)

        // Advance time less than cooldown (default 1000ms)
        systemClock.advanceTime(500)

        // Second attempt - should be ignored by cooldown in Interactor
        newCursorPosition(10f, 10f)
        verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())

        // Advance time past cooldown
        systemClock.advanceTime(600) // Total 1100 > 1000

        // Third attempt - should be detected
        newCursorPosition(20f, 20f)
        verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), any(), any())
    }

    // After a long idle period, initial movement should be ignored for WINDOW_SIZE_MS.
    // Test Pattern: Long idle, then valid shake within ignore window.
    // Expected Behaviour: Shake within ignore window ignored.
    @Test
    fun isShakeGestureDetected_afterLongIdle_ignoresInitialMovement() = kosmos.runTest {
        underTest.addShakeGestureListener(mockListener)

        whenever(mockDetector.addSample(any(), any(), any(), any())).thenReturn(true)

        // Make an initial move to establish lastPositionTime
        newCursorPosition(0f, 0f)
        verify(mockListener)
            .onShakeGestureDetected(
                any(),
                any(),
                any(),
            ) // Should trigger initially as not suppressed
        clearInvocations(mockListener)

        // Wait for more than IDLE_THRESHOLD_MS (default usually 60s, using 70s here)
        systemClock.advanceTime(70_000L)

        // First point after idle. This sets the ignore interval.
        // UnderTest should ignore this point.
        newCursorPosition(10f, 10f)
        verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())

        // Movement within ignore window (e.g. 100ms later)
        systemClock.advanceTime(100)
        newCursorPosition(20f, 20f)
        verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())

        // Movement after ignore window (advance past ignore duration)
        systemClock.advanceTime(2000) // Ensure we are well past the ignore window
        newCursorPosition(30f, 30f)
        verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), any(), any())
    }

    // Test Pattern: Shake while dragging (ACTION_MOVE after BUTTON_PRESS).
    // Expected Behaviour: No gesture detected.
    @Test
    fun isShakeGestureDetected_duringDrag_isFalse() = kosmos.runTest {
        underTest.addShakeGestureListener(mockListener)

        whenever(mockDetector.addSample(any(), any(), any(), any())).thenReturn(true)

        // ACTION_BUTTON_PRESS
        newCursorPosition(0f, 0f, action = MotionEvent.ACTION_BUTTON_PRESS)
        verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())

        // ACTION_MOVE (drag) shaking
        newCursorPosition(10f, 10f, action = MotionEvent.ACTION_MOVE)
        verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
    }

    // Test Pattern: Button release, then valid shake within ignore window.
    // Expected Behaviour: Shake within ignore window ignored.
    @Test
    fun isShakeGestureDetected_afterButtonRelease_ignoresInitialMovement() = kosmos.runTest {
        underTest.addShakeGestureListener(mockListener)

        whenever(mockDetector.addSample(any(), any(), any(), any())).thenReturn(true)

        // ACTION_BUTTON_RELEASE
        newCursorPosition(0f, 0f, action = MotionEvent.ACTION_BUTTON_RELEASE)
        verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())

        // Movement within ignore window (e.g. 100ms later)
        systemClock.advanceTime(100)
        newCursorPosition(10f, 10f)
        verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())

        // Movement after ignore window (e.g. 500ms later)
        systemClock.advanceTime(500)
        newCursorPosition(20f, 20f)
        verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), any(), any())
    }

    private fun createDisplayWindowProperties(
        displayId: Int = Display.DEFAULT_DISPLAY
    ): DisplayWindowProperties {
        val mockContext = mock<Context>()
        val resources = mock<Resources>()
        val displayMetrics = android.util.DisplayMetrics().apply { density = 2f }
        whenever(mockContext.resources).thenReturn(resources)
        whenever(resources.displayMetrics).thenReturn(displayMetrics)

        return DisplayWindowProperties(
            displayId,
            WindowManager.LayoutParams.TYPE_BASE_APPLICATION,
            mockContext,
            windowManager,
            kosmos.layoutInflater,
        )
    }

    private fun newCursorPosition(
        x: Float,
        y: Float,
        displayId: Int = Display.DEFAULT_DISPLAY,
        action: Int = MotionEvent.ACTION_HOVER_MOVE,
        source: Int = InputDevice.SOURCE_UNKNOWN,
    ) {
        cursorPositionRepository.addCursorPosition(
            CursorPosition(x, y, displayId, source = source, action = action)
        )
    }

    companion object {
        private val metrics = WindowMetrics(Rect(0, 0, 2560, 1600), mock<WindowInsets>(), 2f)
    }
}

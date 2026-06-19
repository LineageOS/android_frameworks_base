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

package com.android.systemui.contextualcursor.domain.interactor

import android.content.Context
import android.content.res.Resources
import android.graphics.Rect
import android.platform.test.annotations.EnableFlags
import android.provider.DeviceConfig
import android.provider.Settings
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
import com.android.internal.config.sysui.SystemUiDeviceConfigFlags
import com.android.systemui.SysuiTestCase
import com.android.systemui.concurrency.fakeExecutor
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
import com.android.systemui.shared.settings.data.repository.fakeSecureSettingsRepository
import com.android.systemui.shared.settings.data.repository.secureSettingsRepository
import com.android.systemui.testKosmos
import com.android.systemui.util.fakeDeviceConfigProxy
import com.android.systemui.util.time.fakeSystemClock
import com.google.android.systemui.contextualcursor.data.repository.gestureDetectionRepository
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    }

    // Tests for processNewPosition - Cached Kinematics

    // Kinematics: simple case with 2 points.
    @Test
    fun processNewPosition_secondPointKinematicsCalculated() =
        kosmos.runTest {
            val density = underTest.getDisplayDensity(Display.DEFAULT_DISPLAY)
            val pos1 = CursorPosition(0f, 0f, 0)
            val time1 = 100L
            val tp1 = underTest.processNewPosition(pos1, time1, null)

            val pos2 = CursorPosition(30f, 40f, 0)
            val time2 = 110L
            val tp2 = underTest.processNewPosition(pos2, time2, tp1)

            assertEquals(pos2, tp2.pos)
            assertEquals(time2, tp2.timestamp)
            assertEquals(30f / density, tp2.dx, 0.001f)
            assertEquals(40f / density, tp2.dy, 0.001f)
            assertEquals(10L, tp2.dt)
            assertEquals(50f / density, tp2.dMag, 0.001f) // hypot(30, 40) / density
            assertEquals((30f / 10L) / density, tp2.vx, 0.001f) // (30 / 10) / density
            assertEquals((40f / 10L) / density, tp2.vy, 0.001f) // (40 / 10) / density
            assertEquals((50f / 10L) / density, tp2.vMag, 0.001f) // (50 / 10) / density
            assertFalse(
                tp2.isSharpTurn
            ) // Cannot be a sharp turn with only two points (one segment)
        }

    // Kinematics: 3 points, 1 sharp turn
    @Test
    fun processNewPosition_sharpTurnDetected() =
        kosmos.runTest {
            // P0 at (0,0) T=100
            val tp0 = underTest.processNewPosition(CursorPosition(0f, 0f, 0), 100L, null)
            // P1 at (100,0) T=110 -> vx=10, vy=0
            val tp1 = underTest.processNewPosition(CursorPosition(100f, 0f, 0), 110L, tp0)
            // P2 at (100,100) T=120 -> vx=0, vy=10  (90 degree turn)
            val tp2 = underTest.processNewPosition(CursorPosition(100f, 100f, 0), 120L, tp1)
            assertFalse(tp2.isSharpTurn) // Cos is 0, not <= -0.1

            // P3 at (0,100) T=130 -> vx=-10, vy=0 (90 degree turn)
            val tp3 = underTest.processNewPosition(CursorPosition(0f, 100f, 0), 130L, tp2)
            assertFalse(tp3.isSharpTurn)

            // P1 at (100,0) T=110
            // P2 at (0,0) T=120 -> vx=-10, vy=0 (180 degree turn from tp1's segment)
            val tp2Reverse = underTest.processNewPosition(CursorPosition(0f, 0f, 0), 120L, tp1)
            assertTrue(tp2Reverse.isSharpTurn) // Cos should be -1
        }

    // Kinematics: 3 points, not a turn.
    @Test
    fun processNewPosition_notSharpTurn_angleTooSmall() =
        kosmos.runTest {
            val tp0 = underTest.processNewPosition(CursorPosition(0f, 0f, 0), 100L, null)
            val tp1 = underTest.processNewPosition(CursorPosition(100f, 0f, 0), 110L, tp0) // vx=10
            // Slight angle change
            val tp2 =
                underTest.processNewPosition(CursorPosition(200f, 10f, 0), 120L, tp1) // vx=10, vy=1

            assertFalse(tp2.isSharpTurn) // Cosine will be close to 1
        }

    // Negative case: initial state.
    @Test
    fun isShakeGestureDetected_initialStateIsFalse() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)
            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    // Negative case: still cursor.
    @Test
    fun isShakeGestureDetected_standingStill() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)
            simulateCursorMovement(pointsStill)
            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    // Negative case: small movements.
    @Test
    fun isShakeGestureDetected_smallMovements_remainsFalse() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)
            simulateCursorMovement(pointsSmall)
            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    // Positive case: simple shaking pattern.
    @Test
    fun isShakeGestureDetected_validShake_becomesTrue() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)
            simulateCursorMovement(pointsSimple)
            verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), any(), any())
        }

    // Positive case: pencil scribble pattern.
    @Test
    fun isShakeGestureDetected_twistMotion_becomesTrue() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)

            // Configure parameters for scribble pattern to be detected as a gesture
            deviceConfigProxy.setProperty(
                DeviceConfig.NAMESPACE_SYSTEMUI,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_PATH_LENGTH_DIP,
                "50",
                /* makeDefault= */ false,
            )
            fakeExecutor.runAllReady()

            simulateCursorMovement(pointsScribble)
            verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), any(), any())
        }

    @Test
    fun isShakeGestureDetected_reportsCorrectPosition() =
        kosmos.runTest {
            kosmos.fakeSecureSettingsRepository.setInt(Settings.Secure.CONTEXTUAL_CURSOR_SPEED, 2)
            underTest.addShakeGestureListener(mockListener)
            val x = 10f
            val y = 20f
            val points =
                listOf(
                    Pair(0f, 0f), // T=0
                    Pair(100f, 100f), // T=150
                    Pair(0f, 0f), // T=300, Turn 1. Freq = 1/300 = 0.0033 < 0.005.
                    Pair(100f, 100f), // T=450, Turn 2. Freq = 2/450 = 0.0044 < 0.005.
                    Pair(x, y), // T=600, Turn 3. Freq = 3/600 = 0.005. Trigger!
                )

            simulateCursorMovement(points, timeStepMs = 150)

            verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), eq(x), eq(y))
        }

    @Test
    fun isShakeGestureDetected_secondaryDisplay_reportsSecondaryDisplayId() =
        kosmos.runTest {
            val secondaryDisplayId = 1
            displayRepository.insert(createDisplayWindowProperties(secondaryDisplayId))
            underTest.addShakeGestureListener(mockListener)

            simulateCursorMovement(pointsSimple, displayId = secondaryDisplayId)

            verify(mockListener).onShakeGestureDetected(eq(secondaryDisplayId), any(), any())
        }

    // Negative case: pattern similar to positive simple shaking case, except it's too slow.
    @Test
    fun isShakeGestureDetected_shakeTooLong_remainsFalse() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)
            simulateCursorMovement(pointsSimple, timeStepMs = 300)
            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    // Once a trigger is detected, there is a cooldown before detection starts again.
    @Test
    fun isShakeGestureDetected_cooldownPeriod_preventsImmediateReshake() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)

            // First shake: Should be detected
            simulateCursorMovement(pointsSimple)

            verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), any(), any())
            clearInvocations(mockListener)

            // Make a non-shake move
            systemClock.advanceTime(10)
            newCursorPosition(200f, 200f)

            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())

            // Second shake: Advance time by less than COOLDOWN_MS, shake not detected.
            systemClock.advanceTime(underTest.getCooldownParameter() / 2)
            simulateCursorMovement(pointsSimple)

            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())

            // Third shake attempt: Should be detected as cooldown has passed
            systemClock.advanceTime(underTest.getCooldownParameter() * 2)
            simulateCursorMovement(pointsSimple)

            verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), any(), any())
        }

    // After a long idle period, initial movement should be ignored for WINDOW_SIZE_MS.
    @Test
    fun isShakeGestureDetected_afterLongIdle_ignoresInitialMovement() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)

            // Initial movement
            simulateCursorMovement(pointsSmall)

            // Wait for more than IDLE_THRESHOLD_MS
            systemClock.advanceTime(70_000L)

            // First point after idle at T=70000. This should trigger ignore window until 70000 +
            // 400.
            newCursorPosition(0f, 0f)

            // Movement within ignore window (400ms)
            systemClock.advanceTime(100)
            // This shake happens within [70100, 70160], which is < 70400
            simulateCursorMovement(pointsSimple)

            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())

            // Movement after ignore window
            systemClock.advanceTime(
                underTest.getIdleIgnoreForwardParameter() + 100
            ) // Now T = 70160 + 10 + 2100 = 72270 > 72000
            simulateCursorMovement(pointsSimple)

            verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), any(), any())
        }

    @Test
    fun isShakeGestureDetected_duringDrag_isFalse() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)

            // ACTION_BUTTON_PRESS
            newCursorPosition(0f, 0f, action = MotionEvent.ACTION_BUTTON_PRESS)

            // ACTION_MOVE (drag) shaking
            simulateCursorMovement(pointsSimple, action = MotionEvent.ACTION_MOVE)

            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    @Test
    fun isShakeGestureDetected_afterButtonRelease_ignoresInitialMovement() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)

            // ACTION_BUTTON_RELEASE
            newCursorPosition(0f, 0f, action = MotionEvent.ACTION_BUTTON_RELEASE)

            // Movement within 300ms
            systemClock.advanceTime(100)
            simulateCursorMovement(pointsSimple)

            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())

            // Movement after 300ms
            systemClock.advanceTime(300)
            simulateCursorMovement(pointsSimple)

            verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), any(), any())
        }

    @Test
    fun deviceConfig_windowSizeMs_affectsDetection() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)

            // Reduce window size so pointsSimple cannot accumulate enough movement history.
            deviceConfigProxy.setProperty(
                DeviceConfig.NAMESPACE_SYSTEMUI,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_WINDOW_SIZE_MS,
                "20",
                /* makeDefault= */ false,
            )
            fakeExecutor.runAllReady()
            assertThat(repository.parameters.v2.level1.windowSizeMs).isEqualTo(20)

            // Default sensitivity is level_1.
            assertThat(underTest.currentLevelV2Parameters())
                .isEqualTo(repository.parameters.v2.level1)

            simulateCursorMovement(pointsSimple)
            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    @Test
    fun deviceConfig_maxTurnCosine_affectsDetection() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)

            // Set max turn angle cos to an unachievable value to prevent sharp turns.
            deviceConfigProxy.setProperty(
                DeviceConfig.NAMESPACE_SYSTEMUI,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MAX_TURN_COSINE,
                "-1.1",
                /* makeDefault= */ false,
            )
            fakeExecutor.runAllReady()
            assertThat(repository.parameters.v2.level1.maxTurnCosine).isEqualTo(-1.1f)

            // Default sensitivity is level_1.
            assertThat(underTest.currentLevelV2Parameters())
                .isEqualTo(repository.parameters.v2.level1)

            simulateCursorMovement(pointsSimple)
            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    @Test
    fun deviceConfig_minTurnCount_affectsDetection() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)

            // Change the required turn count such that the test data should no longer pass.
            deviceConfigProxy.setProperty(
                DeviceConfig.NAMESPACE_SYSTEMUI,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_TURN_COUNT,
                "6",
                /* makeDefault= */ false,
            )
            fakeExecutor.runAllReady()
            assertThat(repository.parameters.v2.level1.minTurnCount).isEqualTo(6)

            // Default sensitivity is level_1.
            assertThat(underTest.currentLevelV2Parameters())
                .isEqualTo(repository.parameters.v2.level1)

            // Verify that the test data doesn't pass with the new thresholds.
            simulateCursorMovement(pointsSimple)
            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    @Test
    fun deviceConfig_minPathLengthDip_affectsDetection() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)

            // Reduce sensitivity by increasing required path length above what pointsSimple
            // provides.
            deviceConfigProxy.setProperty(
                DeviceConfig.NAMESPACE_SYSTEMUI,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_PATH_LENGTH_DIP,
                "1000",
                /* makeDefault= */ false,
            )
            fakeExecutor.runAllReady()
            assertThat(repository.parameters.v2.level1.minPathLengthDip).isEqualTo(1000)

            // Default sensitivity is level_1.
            assertThat(underTest.currentLevelV2Parameters())
                .isEqualTo(repository.parameters.v2.level1)

            simulateCursorMovement(pointsSimple)
            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    @Test
    fun isShakeGestureDetected_mouseGain_affectsDetection() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)

            // Calculate the actual path length of pointsSimple in DIP for the current display.
            val density = underTest.getDisplayDensity(Display.DEFAULT_DISPLAY)
            val pathLengthDip = (6 * kotlin.math.hypot(30f, 30f) / density).toInt()

            // Set threshold such that it passes for touchpad but fails for mouse (threshold + 20).
            val threshold = pathLengthDip - 10
            deviceConfigProxy.setProperty(
                DeviceConfig.NAMESPACE_SYSTEMUI,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_PATH_LENGTH_DIP,
                threshold.toString(),
                /* makeDefault= */ false,
            )
            fakeExecutor.runAllReady()
            assertThat(repository.parameters.v2.level1.minPathLengthDip).isEqualTo(threshold)

            // Default sensitivity is level_1.
            assertThat(underTest.currentLevelV2Parameters())
                .isEqualTo(repository.parameters.v2.level1)

            // 1. Test with SOURCE_TOUCHPAD
            // Threshold = threshold. Path length >= threshold. Should trigger.
            // Note: The first point of a new source is dropped as it clears the window.
            // We prepend an extra point to ensure the full shake pattern is included.
            simulateCursorMovement(
                listOf(Pair(0f, 0f)) + pointsSimple,
                source = InputDevice.SOURCE_TOUCHPAD,
            )
            verify(mockListener).onShakeGestureDetected(eq(Display.DEFAULT_DISPLAY), any(), any())

            // Reset listener and wait for cooldown
            clearInvocations(mockListener)
            systemClock.advanceTime(underTest.getCooldownParameter() + 1)

            // 2. Test with SOURCE_MOUSE
            // Threshold = threshold + 20. Path length < threshold + 20. Should NOT trigger.
            simulateCursorMovement(
                listOf(Pair(0f, 0f)) + pointsSimple,
                source = InputDevice.SOURCE_MOUSE,
            )
            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    @Test
    fun isShakeGestureDetected_tremor_rejected() =
        kosmos.runTest {
            // Set sensitivity to Level 2 so we can test on it.
            kosmos.fakeSecureSettingsRepository.setInt(Settings.Secure.CONTEXTUAL_CURSOR_SPEED, 2)
            underTest.addShakeGestureListener(mockListener)

            // Isolation: set other thresholds low so they don't cause rejection.
            deviceConfigProxy.setProperty(
                DeviceConfig.NAMESPACE_SYSTEMUI,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_PATH_LENGTH_DIP,
                "1",
                /* makeDefault= */ false,
            )
            deviceConfigProxy.setProperty(
                DeviceConfig.NAMESPACE_SYSTEMUI,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_PEAK_SPEED_DIPMS,
                "0.01",
                /* makeDefault= */ false,
            )
            // Explicitly set min turn segment length to 1.0 DIP.
            deviceConfigProxy.setProperty(
                DeviceConfig.NAMESPACE_SYSTEMUI,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MIN_TURN_SEGMENT_LENGTH_DIP,
                "1.0",
                /* makeDefault= */ false,
            )
            fakeExecutor.runAllReady()

            // Small tremor: 0.4px displacement.
            // density = 2.0.
            // segmentLengthDip = hypot(0.4, 0.4) / 2.0 = 0.565 / 2.0 = 0.282dip.
            // Threshold = 1.0dip. Rejected!
            val tremorPoints =
                listOf(
                    Pair(0f, 0f),
                    Pair(0.4f, 0.4f),
                    Pair(0f, 0f),
                    Pair(0.4f, 0.4f),
                    Pair(0f, 0f),
                    Pair(0.4f, 0.4f),
                    Pair(0f, 0f),
                )

            simulateCursorMovement(tremorPoints)

            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    @Test
    fun deviceConfig_minPeakSpeedDipms_affectsDetection() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)

            // Reduce sensitivity by increasing required peak speed above what pointsSimple
            // provides.
            deviceConfigProxy.setProperty(
                DeviceConfig.NAMESPACE_SYSTEMUI,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_1_MIN_PEAK_SPEED_DIPMS,
                "50.0",
                /* makeDefault= */ false,
            )
            fakeExecutor.runAllReady()
            assertThat(repository.parameters.v2.level1.minPeakSpeedDipms).isEqualTo(50.0f)

            // Default sensitivity is level_1.
            assertThat(underTest.currentLevelV2Parameters())
                .isEqualTo(repository.parameters.v2.level1)

            simulateCursorMovement(pointsSimple)
            verify(mockListener, never()).onShakeGestureDetected(any(), any(), any())
        }

    @Test
    fun sensitivitySetting_updatesCurrentLevelV2Parameters() =
        kosmos.runTest {
            // Default speed is 1 (level 1)
            assertThat(underTest.currentLevelV2Parameters())
                .isEqualTo(repository.parameters.v2.level1)

            // Set speed to 2
            kosmos.fakeSecureSettingsRepository.setInt(Settings.Secure.CONTEXTUAL_CURSOR_SPEED, 2)
            assertThat(underTest.currentLevelV2Parameters())
                .isEqualTo(repository.parameters.v2.level2)

            // Set speed to 3
            kosmos.fakeSecureSettingsRepository.setInt(Settings.Secure.CONTEXTUAL_CURSOR_SPEED, 3)
            assertThat(underTest.currentLevelV2Parameters())
                .isEqualTo(repository.parameters.v2.level3)

            // Set speed to 0
            kosmos.fakeSecureSettingsRepository.setInt(Settings.Secure.CONTEXTUAL_CURSOR_SPEED, 0)
            assertThat(underTest.currentLevelV2Parameters())
                .isEqualTo(repository.parameters.v2.level0)

            // Set speed to an invalid value, should default to level 1
            kosmos.fakeSecureSettingsRepository.setInt(Settings.Secure.CONTEXTUAL_CURSOR_SPEED, -1)
            assertThat(underTest.currentLevelV2Parameters())
                .isEqualTo(repository.parameters.v2.level1)
            kosmos.fakeSecureSettingsRepository.setInt(Settings.Secure.CONTEXTUAL_CURSOR_SPEED, 4)
            assertThat(underTest.currentLevelV2Parameters())
                .isEqualTo(repository.parameters.v2.level1)
        }

    @Test
    fun deviceConfig_mouseParameters_updatesRepository() =
        kosmos.runTest {
            underTest.addShakeGestureListener(mockListener)

            deviceConfigProxy.setProperty(
                DeviceConfig.NAMESPACE_SYSTEMUI,
                SystemUiDeviceConfigFlags.CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_WINDOW_SIZE_MS,
                "500",
                /* makeDefault= */ false,
            )
            deviceConfigProxy.setProperty(
                DeviceConfig.NAMESPACE_SYSTEMUI,
                SystemUiDeviceConfigFlags
                    .CONTEXTUAL_CURSOR_GESTURE_V2_LEVEL_2_MOUSE_MIN_PATH_LENGTH_DIP,
                "90",
                /* makeDefault= */ false,
            )
            fakeExecutor.runAllReady()

            assertThat(repository.parameters.v2.level2_mouse.windowSizeMs).isEqualTo(500)
            assertThat(repository.parameters.v2.level2_mouse.minPathLengthDip).isEqualTo(90)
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

    fun simulateCursorMovement(
        points: List<Pair<Float, Float>>,
        timeStepMs: Long = 10,
        displayId: Int = Display.DEFAULT_DISPLAY,
        action: Int = MotionEvent.ACTION_HOVER_MOVE,
        source: Int = InputDevice.SOURCE_UNKNOWN,
    ) {
        points.forEach { point ->
            newCursorPosition(point.first, point.second, displayId, action, source)
            systemClock.advanceTime(timeStepMs)
        }
    }

    // Cursor standing still.
    // This case should not actually generate any cursor events, but we test it here to ensure that
    // this pattern does not break the detection.
    val pointsStill = listOf(Pair(10f, 10f), Pair(10f, 10f), Pair(10f, 10f))

    // Cursor moves in very small displacements.
    val pointsSmall = listOf(Pair(0f, 0f), Pair(5f, 5f), Pair(10f, 10f))

    // Simple shake pattern.
    val pointsSimple =
        listOf(
            Pair(0f, 0f), // T=0
            Pair(30f, 30f), // T=10, DeltaX=30
            Pair(0f, 0f), // T=20, DeltaX=-30, Change=1
            Pair(30f, 30f), // T=30, DeltaX=30, Change=2
            Pair(0f, 0f), // T=40, DeltaX=-30, Change=3
            Pair(30f, 30f), // T=50, DeltaX=30, Change=4
            Pair(0f, 0f), // T=60, DeltaX=-30, Change=5
        )

    // Pencil scribble motion.
    val pointsScribble =
        listOf(
            Pair(10f, 45f),
            Pair(30f, 60f),
            Pair(50f, 70f),
            Pair(35f, 50f),
            Pair(30f, 40f),
            Pair(50f, 55f),
            Pair(40f, 35f),
            Pair(60f, 45f),
            Pair(50f, 30f),
        )

    companion object {
        private val metrics = WindowMetrics(Rect(0, 0, 2560, 1600), mock<WindowInsets>(), 2f)
    }
}

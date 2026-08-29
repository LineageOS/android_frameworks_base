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

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.cursorposition.data.model.CursorPosition
import com.android.systemui.testKosmos
import com.google.android.systemui.contextualcursor.data.repository.gestureDetectionRepository
import kotlin.test.Test
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class GestureDetectionStateTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val repository = kosmos.gestureDetectionRepository

    // Default sensitivity level 2 for testing edge cases
    private val sensitivityFlow = MutableStateFlow(2)

    private lateinit var detector: GestureDetectionState

    @Before
    fun setup() {
        detector = GestureDetectionState(repository, sensitivityFlow)
    }

    // --- Common Test Cases ---

    @Test
    fun standing_still() {
        val testCase = GestureDetectionTestUtils.commonTestCaseStill
        detector.reset()
        val triggered = GestureDetectionTestUtils.simulateMovementOnDetector(detector, testCase)
        assertFalse("Expected NEGATIVE: Standing still", triggered)
    }

    @Test
    fun small_movements() {
        val testCase = GestureDetectionTestUtils.commonTestCaseSmall
        detector.reset()
        val triggered = GestureDetectionTestUtils.simulateMovementOnDetector(detector, testCase)
        assertFalse("Expected NEGATIVE: Small movements", triggered)
    }

    @Test
    fun high_freq_sine() {
        val testCase = GestureDetectionTestUtils.commonTestCaseFastSineX
        detector.reset()
        val triggered = GestureDetectionTestUtils.simulateMovementOnDetector(detector, testCase)
        assertTrue("Expected POSITIVE: High frequency sine", triggered)
    }

    @Test
    fun med_freq_sine_large_amp() {
        // Same as commonTestCaseMediumSineX but with higher amplitude (200f instead of 100f)
        val points =
            GestureDetectionTestUtils.generateSineWave(
                amplitude = 200f,
                frequency = 6.0,
                durationMs = 1800,
                timeStepMs = 15,
            )
        detector.reset()
        val triggered =
            GestureDetectionTestUtils.simulateMovementOnDetector(
                detector,
                points,
                timeStepMs = 15L,
                density = 2.0f,
            )
        assertTrue(
            "Expected POSITIVE: Medium frequency sine on single axis with large amplitude",
            triggered,
        )
    }

    @Test
    fun slow_back_and_forth() {
        val testCase = GestureDetectionTestUtils.commonTestCaseSlowBackAndForth
        detector.reset()
        val triggered = GestureDetectionTestUtils.simulateMovementOnDetector(detector, testCase)
        assertFalse("Expected NEGATIVE: Slow back and forth", triggered)
    }

    // --- Frequency Tests ---

    @Test
    fun v3_just_right() {
        // 6Hz is well within valid range (45ms < half_period < 500ms)
        // High amplitude to ensure it triggers.
        val points =
            GestureDetectionTestUtils.generateSineWaveDiagonal(
                amplitude = 200f,
                frequency = 6.0,
                durationMs = 2000,
                timeStepMs = 15,
            )
        detector.reset()
        val triggered =
            GestureDetectionTestUtils.simulateMovementOnDetector(
                detector,
                points,
                timeStepMs = 15L,
                density = 2.0f,
            )
        assertTrue("Expected POSITIVE: Medium frequency (6Hz) with high amplitude", triggered)
    }

    @Test
    fun v3_too_slow() {
        // 0.5Hz -> half period = 1000ms. Should be rejected by exponential decay timescale.
        val points =
            GestureDetectionTestUtils.generateSineWaveDiagonal(
                amplitude = 200f,
                frequency = 0.5,
                durationMs = 4000,
                timeStepMs = 15,
            )
        detector.reset()
        val triggered =
            GestureDetectionTestUtils.simulateMovementOnDetector(
                detector,
                points,
                timeStepMs = 15L,
                density = 2.0f,
            )
        assertFalse("TN must-not-trigger: Too slow frequency (0.5Hz) should be rejected", triggered)
    }

    // Test Pattern: Slow wiggle (half period > 142.8ms).
    // Expected Behaviour: No trigger.
    @Test
    fun addSample_slowWiggle_returnsFalse() {
        // Half period too long > 142.8ms
        // Say 180ms (12 intervals of 15ms)
        val points = mutableListOf<Pair<Float, Float>>()
        val amplitude = 50f
        val stepsPerHalfPeriod = 12

        for (period in 0 until 4) {
            for (step in 0 until stepsPerHalfPeriod) {
                points.add(Pair(step * (amplitude / stepsPerHalfPeriod), 0f))
            }
            for (step in 0 until stepsPerHalfPeriod) {
                points.add(Pair(amplitude - step * (amplitude / stepsPerHalfPeriod), 0f))
            }
        }

        assertFalse(
            GestureDetectionTestUtils.simulateMovementOnDetector(
                detector,
                points,
                timeStepMs = 15L,
                density = 2.0f,
            )
        )
    }

    @org.junit.Test
    fun straight_line_motion_doesNotTrigger() {
        detector.reset()
        // Fast move across the screen in a straight line (500 DIPs)
        val points = mutableListOf<Pair<Float, Float>>()
        for (i in 0..20) {
            points.add(Pair(i * 25f, 100f))
        }
        val triggered =
            GestureDetectionTestUtils.simulateMovementOnDetector(
                detector,
                points,
                timeStepMs = 15L,
                density = 1.0f,
            )
        assertFalse("Expected NEGATIVE: Straight line motion should not trigger", triggered)
        org.junit.Assert.assertEquals(
            "Straight line should accumulate ~0 degrees",
            0f,
            detector.smoothedAngle,
            1.0f,
        )
    }

    // --- V4 Turning Angle Tests ---

    @org.junit.Test
    fun addSample_sharp180DegreeTurn_accumulatesTurningAngle() {
        val density = 1.0f
        detector.reset()

        // P0: Start at (0, 0) at t=0
        detector.addSample(CursorPosition(0f, 0f, 0), 0L, density)
        // P1: Move to (100, 0) at t=15ms (travels 100 DIPs > 20 DIP min length scale)
        detector.addSample(CursorPosition(100f, 0f, 0), 15L, density)
        org.junit.Assert.assertEquals(
            0f,
            detector.smoothedAngle,
            0.01f,
        ) // Need at least 2 segments for an angle

        // P2: Reverse back to (0, 0) at t=30ms (180-degree turn)
        detector.addSample(CursorPosition(0f, 0f, 0), 30L, density)

        // Expected angle is ~180 degrees (with a tiny fraction decayed over 15ms)
        assertTrue(
            "Expected ~180 degrees accumulated, was ${detector.smoothedAngle}",
            detector.smoothedAngle > 170.0f && detector.smoothedAngle <= 180.0f,
        )
    }

    @org.junit.Test
    fun addSample_rightAngleTurn_accumulates90Degrees() {
        val density = 1.0f
        detector.reset()

        // P0: Start at (0, 0) at t=0
        detector.addSample(CursorPosition(0f, 0f, 0), 0L, density)
        // P1: Move right to (100, 0) at t=15ms
        detector.addSample(CursorPosition(100f, 0f, 0), 15L, density)
        // P2: Turn down to (100, 100) at t=30ms (90-degree turn)
        detector.addSample(CursorPosition(100f, 100f, 0), 30L, density)

        // Expected angle is ~90 degrees (with slight decay over 15ms)
        assertTrue(
            "Expected ~90 degrees accumulated, was ${detector.smoothedAngle}",
            detector.smoothedAngle > 80.0f && detector.smoothedAngle <= 90.0f,
        )
    }

    @org.junit.Test
    fun addSample_belowMinLengthScale_doesNotFormWaypoints() {
        val density = 1.0f
        detector.reset()

        // Send micro-movements of 5 DIPs (well below Level 2 min length scale of 25 DIPs)
        detector.addSample(CursorPosition(0f, 0f, 0), 0L, density)
        detector.addSample(CursorPosition(5f, 0f, 0), 10L, density)
        detector.addSample(CursorPosition(0f, 0f, 0), 20L, density)
        detector.addSample(CursorPosition(5f, 0f, 0), 30L, density)

        assertFalse("Should not have formed second waypoint", detector.hasWaypointPrev2)
        org.junit.Assert.assertEquals("Angle should remain 0", 0f, detector.smoothedAngle, 0.001f)
    }

    @org.junit.Test
    fun addSample_idleGapAbove100ms_marksWaypointStale() {
        val density = 1.0f
        detector.reset()

        // P0: Start at (0, 0) at t=0
        detector.addSample(CursorPosition(0f, 0f, 0), 0L, density)
        // P1: Move to (100, 0) at t=20ms (forms valid first segment)
        detector.addSample(CursorPosition(100f, 0f, 0), 20L, density)
        assertTrue(detector.hasWaypointPrev1)

        // Idle pause: user stops moving for 200ms (> 100ms IDLE_THRESHOLD_MS)
        // P2: Move back to (0, 0) at t=250ms
        detector.addSample(CursorPosition(0f, 0f, 0), 250L, density)

        // Because the gap was 230ms (>100ms), waypoint was stale and should NOT compute turn angle
        org.junit.Assert.assertEquals(
            "Stale movement after pause should not accumulate angle",
            0f,
            detector.smoothedAngle,
            0.001f,
        )
    }

    @org.junit.Test
    fun addSample_inCooldownState_returnsFalseAndDoesNotTrigger() {
        val density = 1.0f
        detector.reset()

        // Create enough 180-degree swings to exceed the threshold (> 900 deg)
        var x = 0f
        var t = 0L
        var triggered = false

        for (i in 0..10) {
            x = if (i % 2 == 0) 0f else 100f
            t += 20L
            if (detector.addSample(CursorPosition(x, 0f, 0), t, density, inCooldownState = true)) {
                triggered = true
            }
        }

        assertFalse("Must strictly return false while inCooldownState = true", triggered)
    }

    @org.junit.Test
    fun addSample_exponentialDecay_reducesAccumulatedAngle() {
        val density = 1.0f
        detector.reset()

        // Create a 180-degree turn at t=0..30ms
        detector.addSample(CursorPosition(0f, 0f, 0), 0L, density)
        detector.addSample(CursorPosition(100f, 0f, 0), 15L, density)
        detector.addSample(CursorPosition(0f, 0f, 0), 30L, density)

        val initialAngle = detector.smoothedAngle
        assertTrue("Initial angle should be ~180", initialAngle > 170f)

        // Advance time by 770ms (timescaleMs for Level 2) with stationary position
        detector.addSample(CursorPosition(0f, 0f, 0), 800L, density)

        // After 1 time constant (770ms), score should decay to approximately initialAngle * exp(-1)
        // (~36.8%)
        val expectedDecayedAngle = initialAngle * kotlin.math.exp(-1.0f)
        org.junit.Assert.assertEquals(
            "Angle should decay exponentially according to timescale",
            expectedDecayedAngle,
            detector.smoothedAngle,
            2.0f,
        )
    }

    @org.junit.Test
    fun reset_clearsAllState() {
        val density = 1.0f
        // Add movement to build state
        detector.addSample(CursorPosition(0f, 0f, 0), 0L, density)
        detector.addSample(CursorPosition(100f, 0f, 0), 15L, density)
        detector.addSample(CursorPosition(0f, 0f, 0), 30L, density)
        assertTrue(detector.smoothedAngle > 0f)
        assertTrue(detector.hasWaypointPrev1)
        assertTrue(detector.hasWaypointPrev2)

        // Reset
        detector.reset()

        org.junit.Assert.assertEquals(0f, detector.smoothedAngle, 0.001f)
        assertFalse(detector.hasWaypointPrev1)
        assertFalse(detector.hasWaypointPrev2)
        org.junit.Assert.assertEquals(-1L, detector.lastSampleTimeMs)
    }

    // --- Edge Cases ---

    // Test Pattern: Incomplete / Partial Wiggle Sweep (Edge Case).
    // Expected Behaviour: Does not trigger (True Negative).
    @org.junit.Test
    fun testEdgeCase_incomplete_10() {
        // Tester's Expected Outcome: NEGATIVE (No Wiggle)
        // Detector Result: FALSE, meaning this is a TN (true negative).

        val triggered =
            GestureDetectionTestUtils.simulateMovementOnDetector(
                detector,
                GestureDetectionEdgeCaseData.case_incomplete_10,
            )
        org.junit.Assert.assertFalse(
            "Expected NEGATIVE, got POSITIVE: case incomplete-10",
            triggered,
        )
    }

    // Test Pattern: Too small micro-movement (Edge Case).
    // Expected Behaviour: Does NOT trigger (True Negative).
    @org.junit.Test
    fun testEdgeCase_0607_too_small_1() {
        // Tester's Expected Outcome: NEGATIVE (Not Wiggle)
        // Detector Result: FALSE, meaning this is a TN (true negative).

        val triggered =
            GestureDetectionTestUtils.simulateMovementOnDetector(
                detector,
                GestureDetectionEdgeCaseData.case_0607_too_small_1,
            )
        org.junit.Assert.assertFalse(
            "Expected NEGATIVE, got POSITIVE: case 0607-too-small-1",
            triggered,
        )
    }

    // Test Pattern: Wiggling while Moving Cursor (Edge Case).
    // Expected Behaviour: Does not trigger (False Negative) according to reference table.
    @org.junit.Test
    fun testEdgeCase_moving_3() {
        // Tester's Expected Outcome: POSITIVE (Wiggle)
        // This case was previously an FN (false negative), but improvements/tweaks to the
        // detector have rescued it, so we now expect it to trigger (True).

        val triggered =
            GestureDetectionTestUtils.simulateMovementOnDetector(
                detector,
                GestureDetectionEdgeCaseData.case_moving_3,
            )
        org.junit.Assert.assertTrue("FN case rescued: moving-3", triggered)
    }

    // --- Linearity and Geometric Tests ---

    @org.junit.Test
    fun testComputeLinearity_outputRangeAndLogic() {
        detector.reset()
        val random = kotlin.random.Random(42) // Fixed seed for deterministic test failures

        // We are interested in checking the range only [0,1] for arbitrary inputs
        for (i in 0 until 1000) {
            // Randomly test both full budget and under-budget cases
            val count = random.nextInt(0, GestureDetectionState.PCA_WINDOW_SIZE + 1)
            detector.pcaCount = count

            // Fill buffer with random displacements (positive and negative)
            for (j in 0 until GestureDetectionState.PCA_WINDOW_SIZE) {
                detector.pcaDisplacementX[j] = random.nextFloat() * 200f - 100f
                detector.pcaDisplacementY[j] = random.nextFloat() * 200f - 100f
            }

            val linearity = detector.computeLinearity()

            assertTrue(
                "Linearity should be >= 0, but was $linearity in iteration $i",
                linearity >= 0f,
            )
            assertTrue(
                "Linearity should be <= 1, but was $linearity in iteration $i",
                linearity <= 1f,
            )
            assertFalse("Linearity should not be NaN", linearity.isNaN())
        }
    }

    @org.junit.Test
    fun testCircularGesture_isRejected() {
        detector.reset()
        // Generate a circular path with large enough steps to trigger waypoints
        val points = mutableListOf<Pair<Float, Float>>()
        val radius = 150f
        val steps = 12 // 30 degree steps -> step length approx 77 DIPs > 25

        // Start at (radius, 0)
        for (i in 0..steps * 3) { // Do three full laps
            val angleRad = Math.toRadians((i * 30).toDouble())
            val x = (radius * kotlin.math.cos(angleRad)).toFloat()
            val y = (radius * kotlin.math.sin(angleRad)).toFloat()
            points.add(Pair(x, y))
        }

        // Use standard time step and density
        val triggered =
            GestureDetectionTestUtils.simulateMovementOnDetector(
                detector,
                points,
                timeStepMs = 20L, // Safe time step
                density = 1.0f,
            )

        assertFalse(
            "Expected NEGATIVE: Circular gesture should be rejected by linearity penalty",
            triggered,
        )
    }
}

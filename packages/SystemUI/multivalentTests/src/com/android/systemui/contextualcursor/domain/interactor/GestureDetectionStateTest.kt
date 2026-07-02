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
        assertFalse("Expected NEGATIVE: High frequency sine", triggered)
    }

    @Test
    fun med_freq_sine() {
        val testCase = GestureDetectionTestUtils.commonTestCaseMediumSineX
        detector.reset()
        val triggered = GestureDetectionTestUtils.simulateMovementOnDetector(detector, testCase)
        assertFalse("Expected NEGATIVE: Medium frequency sine insufficient amplitude", triggered)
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

    // --- V3 Specific Frequency Tests ---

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
    fun v3_too_fast() {
        // 15Hz -> half period = 33.3ms < 45ms. Should be rejected by frequency gate.
        val points =
            GestureDetectionTestUtils.generateSineWaveDiagonal(
                amplitude = 200f,
                frequency = 15.0,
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
        assertFalse("Expected NEGATIVE: Too fast frequency (15Hz) should be rejected", triggered)
    }

    @Test
    fun v3_too_slow() {
        // 0.5Hz -> half period = 1000ms > 500ms. Should be rejected by frequency gate.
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

    // --- White Box Tests ---

    // Test Pattern: Two points separated by 10ms.
    // Expected Behaviour: EMA correctly blends positions.
    @org.junit.Test
    fun addSample_appliesEmaCorrectly() {
        val density = 1.0f
        // Initial sample (Initializes budget and EMA, but no evaluation yet)
        detector.addSample(CursorPosition(100f, 100f, 0), 0L, density)
        assertTrue(detector.emaInitialized)
        org.junit.Assert.assertEquals(100f, detector.emaLastX, 0.001f)
        org.junit.Assert.assertEquals(100f, detector.emaLastY, 0.001f)

        // Second sample after 17ms (enough to trigger EVAL_INTERVAL_MS = 16.67ms)
        // Interpolation will be 100% at this tick.
        // EMA_TAU_MS = 10.0f
        // alpha = 1 - exp(-16.666/10) = 1 - exp(-1.666) = 0.811
        // New X = (1 - 0.811) * 100 + 0.811 * 200 = 18.9 + 162.2 = 181.1
        detector.addSample(CursorPosition(200f, 200f, 0), 17L, density)
        org.junit.Assert.assertEquals(
            181.1f,
            detector.emaLastX,
            0.5f,
        ) // Relax tolerance due to float arithmetic
        org.junit.Assert.assertEquals(181.1f, detector.emaLastY, 0.5f)
    }

    @org.junit.Test
    fun addSample_syntheticClock_burstProcessing() {
        val density = 1.0f
        detector.reset()
        // Initial sample
        detector.addSample(CursorPosition(0f, 0f, 0), 0L, density)
        // Second sample with large delay (50ms)
        // EVAL_INTERVAL_MS = 16.67f
        // Budget = 50ms
        // Tick 1 at 16ms
        // Tick 2 at 32ms
        // Budget remains 16.66ms < 16.67ms
        detector.addSample(CursorPosition(100f, 100f, 0), 50L, density)
        // We expect 2 synthetic ticks to have been executed.
        // pcaWindow should have 2 elements.
        org.junit.Assert.assertEquals(2, detector.pcaWindow.size)
    }

    @org.junit.Test
    fun addSample_syntheticClock_fastBursts() {
        val density = 1.0f
        detector.reset()
        // Initial sample
        detector.addSample(CursorPosition(0f, 0f, 0), 0L, density)
        // Samples arriving faster than EVAL_INTERVAL_MS (16.67ms)
        detector.addSample(CursorPosition(10f, 10f, 0), 5L, density) // dt=5, budget=5. No tick.
        org.junit.Assert.assertEquals(0, detector.pcaWindow.size)
        detector.addSample(CursorPosition(20f, 20f, 0), 10L, density) // dt=5, budget=10. No tick.
        org.junit.Assert.assertEquals(0, detector.pcaWindow.size)
        detector.addSample(CursorPosition(30f, 30f, 0), 15L, density) // dt=5, budget=15. No tick.
        org.junit.Assert.assertEquals(0, detector.pcaWindow.size)
        detector.addSample(CursorPosition(40f, 40f, 0), 20L, density) // dt=5, budget=20. Tick!
        // Budget 20 >= 16.67. One tick executed.
        // Budget becomes 3.33.
        org.junit.Assert.assertEquals(1, detector.pcaWindow.size)
    }

    @org.junit.Test
    fun addSample_syntheticClock_interpolation() {
        val density = 1.0f
        detector.reset()
        // Initial sample
        detector.addSample(CursorPosition(0f, 0f, 0), 0L, density)
        // Second sample with large delay (50ms) to trigger multiple ticks
        detector.addSample(CursorPosition(100f, 100f, 0), 50L, density)
        // Tick 1 at 16ms. Interpolation t = 16/50 = 0.32
        // InterpPos = (32, 32)
        // Tick 2 at 32ms. Interpolation t = 32/50 = 0.64
        // InterpPos = (64, 64)
        // We can check the values in pcaWindow.
        // Note: They are filtered by EMA, so they won't be exactly 32 or 64.
        // But we can check they are increasing and between 0 and 100.
        val p1 = detector.pcaWindow[0]
        val p2 = detector.pcaWindow[1]
        assertTrue(p1.x > 0f && p1.x < 100f)
        assertTrue(p1.y > 0f && p1.y < 100f)
        assertTrue(p2.x > p1.x && p2.x < 100f)
        assertTrue(p2.y > p1.y && p2.y < 100f)
    }

    @org.junit.Test
    fun addSample_inCooldownState_skipsHeavyMathButKeepsWarm() {
        val density = 1.0f
        detector.reset()
        // Initial sample (Initializes budget and EMA, but not lastEvalTimeMs yet)
        detector.addSample(CursorPosition(0f, 0f, 0), 0L, density)
        // Second sample at 16.67ms to trigger first evaluateSample and initialize lastEvalTimeMs
        detector.addSample(CursorPosition(10f, 10f, 0), 17L, density)
        // Manually set bucket score to verify it drains but doesn't payout
        detector.bucketScore = 50.0f
        // Send a sample with inCooldownState = true
        // EVAL_INTERVAL_MS = 16.67f. Send at 34ms to trigger one tick.
        val triggered =
            detector.addSample(CursorPosition(100f, 100f, 0), 34L, density, inCooldownState = true)

        // Should NOT trigger
        assertFalse(triggered)
        // Buffer should still be updated (warm)
        // 1 priming + 1 cooldown = 2 samples total in window now
        org.junit.Assert.assertEquals(2, detector.pcaWindow.size)
        // Bucket score should have drained slightly, but definitely not spiked up
        // With inCooldownState = true, heavy math is skipped so no payout is added.
        assertTrue(
            "Bucket score should drain or stay same, but was ${detector.bucketScore}",
            detector.bucketScore < 50.0f,
        )
    }

    // Test Pattern: Stationary cursor after custom score injection.
    // Expected Behaviour: Score decays towards zero.
    @org.junit.Test
    fun addSample_leakyBucketDecay() {
        val density = 1.0f
        // Boot the detector
        detector.addSample(CursorPosition(100f, 100f, 0), 0L, density)
        detector.addSample(CursorPosition(100f, 100f, 0), 15L, density)

        // Manually set score and streak
        detector.bucketScore = 50.0f
        detector.currentNonContributingStreak = 0

        // Advance time without movement to trigger decay.
        // Streak acceleration will kick in, causing fast decay.
        for (i in 2..28) {
            detector.addSample(CursorPosition(100f, 100f, 0), i * 15L, density)
        }

        // Score should decay to a small value.
        org.junit.Assert.assertTrue(
            "Score should decay to a small value",
            detector.bucketScore < 1.0f,
        )
    }

    @org.junit.Test
    fun addSample_incrementalPcaMatchesManual() {
        val density = 1.0f
        detector.reset()

        // Generate some synthetic movement
        val points =
            GestureDetectionTestUtils.generateSineWaveDiagonal(
                amplitude = 100f,
                frequency = 5.0,
                durationMs = 1000,
                timeStepMs = 15,
            )

        // Simulate movement and check invariants after each sample
        var timestamp = 0L
        for (p in points) {
            detector.addSample(CursorPosition(p.first, p.second, 0), timestamp, density)
            timestamp += 15L

            // Skip checking until we have at least one element
            if (detector.pcaWindow.isEmpty()) continue

            // Manual calculation
            var manualSumX = 0.0
            var manualSumY = 0.0
            var manualSumXX = 0.0
            var manualSumYY = 0.0
            var manualSumXY = 0.0

            for (point in detector.pcaWindow) {
                val x = point.x.toDouble()
                val y = point.y.toDouble()
                manualSumX += x
                manualSumY += y
                manualSumXX += x * x
                manualSumYY += y * y
                manualSumXY += x * y
            }

            // Assert match
            val delta = 0.001 // Small tolerance for floating point
            org.junit.Assert.assertEquals("SumX mismatch", manualSumX, detector.pcaSumX, delta)
            org.junit.Assert.assertEquals("SumY mismatch", manualSumY, detector.pcaSumY, delta)
            org.junit.Assert.assertEquals("SumXX mismatch", manualSumXX, detector.pcaSumXX, delta)
            org.junit.Assert.assertEquals("SumYY mismatch", manualSumYY, detector.pcaSumYY, delta)
            org.junit.Assert.assertEquals("SumXY mismatch", manualSumXY, detector.pcaSumXY, delta)
        }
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
        // We expect the detector's to be FALSE, meaning this is an FN (false negative) that we
        // recognize as an acceptable limitation of this detector.
        // If improvements to the detector rescue this FN then change the assertion to True.

        val triggered =
            GestureDetectionTestUtils.simulateMovementOnDetector(
                detector,
                GestureDetectionEdgeCaseData.case_moving_3,
            )
        org.junit.Assert.assertFalse("FN case rescued: moving-3", triggered)
    }
}

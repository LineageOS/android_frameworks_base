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
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.testKosmos
import com.google.android.systemui.contextualcursor.data.repository.gestureDetectionRepository
import kotlin.test.Test
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.runner.RunWith

/**
 * Performance benchmarks and regression tests for Gesture Detectors.
 *
 * ## Measured Timings (Steady-State @ 15ms interval)
 * | Algorithm      | Steady-State Avg Step Time | Peak Step Time | Algorithmic Latency |
 * |----------------|----------------------------|----------------|---------------------|
 * | **State (V4)** | ~55 ns                     | ~0.01 ms       | ~345 ms             |
 *
 * Note: Peak times are maximum observed wall-clock time for a single step. Algorithmic latency is
 * simulated time to trigger on a standard fast shake.
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class GestureDetectionPerformanceTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val repository = kosmos.gestureDetectionRepository
    private val sensitivityFlow = MutableStateFlow(2)

    private lateinit var stateDetector: GestureDetectionState

    @Before
    fun setup() {
        stateDetector = GestureDetectionState(repository, sensitivityFlow)
    }

    private data class BenchmarkStats(val avgNs: Long, val peakNs: Long)

    @Test
    fun benchmark_stepExecution() {
        val testCase = GestureDetectionTestUtils.commonTestCaseFastSineX
        println("=== Step Execution Benchmarks ===")

        val stateStats =
            benchmarkStepExecution(stateDetector, testCase.points, "State (V4)", testCase.density)

        // Loose regression assertions to catch catastrophic degradation.
        // Wall-clock time can vary; thresholds are set with high margins.

        // State (V4)
        org.junit.Assert.assertTrue(
            "V4 Average exceeds safety limit",
            stateStats.avgNs < 100_000,
        ) // < 100µs
        org.junit.Assert.assertTrue(
            "V4 Peak exceeds safety limit",
            stateStats.peakNs < 10_000_000,
        ) // < 10ms
    }

    @Test
    fun measure_algorithmicLatency() {
        val testCase = GestureDetectionTestUtils.commonTestCaseFastSineX
        println("=== Algorithmic Latency ===")

        measureAlgorithmicLatency(stateDetector, testCase.points, "State (V4)", testCase.density)
    }

    private fun benchmarkStepExecution(
        detector: GestureDetectionInteractor.Detector,
        points: List<TimedPoint>,
        name: String,
        density: Float,
    ): BenchmarkStats {
        // 1. Warmup loop (JVM JIT optimizations)
        repeat(1000) {
            detector.reset()
            points.forEach {
                detector.addSample(CursorPosition(it.x, it.y, 0), it.timestampMs, density)
            }
        }

        // 2. Benchmark loop
        val iterations = 1000
        var totalNanoTime = 0L
        var totalSamples = 0
        var peakNanoTime = 0L

        // We want to measure steady state. Let's define warm-up samples per iteration.
        val steadyStateThreshold = 100

        repeat(iterations) {
            detector.reset()
            points.forEachIndexed { index, point ->
                val pos = CursorPosition(point.x, point.y, 0)

                val start = System.nanoTime()
                detector.addSample(pos, point.timestampMs, density)
                val stepNanoTime = System.nanoTime() - start

                // Only accumulate stats if we are in steady state
                if (index >= steadyStateThreshold) {
                    totalNanoTime += stepNanoTime
                    totalSamples++
                    peakNanoTime = kotlin.math.max(peakNanoTime, stepNanoTime)
                }
            }
        }

        val avgNsPerStep = if (totalSamples > 0) totalNanoTime / totalSamples else 0L
        println("[$name] Steady-State Average Step Time: $avgNsPerStep ns")
        println("[$name] Peak Step Time: $peakNanoTime ns")

        return BenchmarkStats(avgNsPerStep, peakNanoTime)
    }

    private fun measureAlgorithmicLatency(
        detector: GestureDetectionInteractor.Detector,
        points: List<TimedPoint>,
        name: String,
        density: Float,
    ) {
        detector.reset()
        var triggerTime = -1L

        points.forEach { point ->
            val pos = CursorPosition(point.x, point.y, 0)
            if (detector.addSample(pos, point.timestampMs, density) && triggerTime < 0) {
                triggerTime = point.timestampMs
            }
        }

        if (triggerTime >= 0) {
            println("[$name] Algorithmic Latency: $triggerTime ms (Simulated Time to Trigger)")
        } else {
            println("[$name] Did not trigger!")
        }
    }
}

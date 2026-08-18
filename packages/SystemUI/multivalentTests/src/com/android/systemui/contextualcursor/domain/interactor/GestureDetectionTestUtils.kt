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

import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import com.android.systemui.cursorposition.data.model.CursorPosition

data class TimedPoint(val x: Float, val y: Float, val timestampMs: Long)

data class TestCase(
    val name: String,
    val points: List<TimedPoint>,
    val expectedTrigger: Boolean,
    val description: String = "",
    val density: Float = 1.0f,
) {
    companion object {
        // Secondary constructor/invoke for synthetic generation with constant time steps
        operator fun invoke(
            name: String,
            points: List<Pair<Float, Float>>,
            timeStepMs: Long = 10L,
            expectedTrigger: Boolean,
            description: String = "",
            density: Float = 1.0f,
        ) =
            TestCase(
                name = name,
                points =
                    points.mapIndexed { index, point ->
                        TimedPoint(point.first, point.second, index * timeStepMs)
                    },
                expectedTrigger = expectedTrigger,
                description = description,
                density = density,
            )
    }
}

object GestureDetectionTestUtils {

    /**
     * Simulates motion using a unified [TestCase]. Extracts density, points, and timeline steps
     * from the test.
     */
    fun simulateMovementOnDetector(
        detector: GestureDetectionInteractor.Detector,
        testCase: TestCase,
        displayId: Int = Display.DEFAULT_DISPLAY,
        action: Int = MotionEvent.ACTION_HOVER_MOVE,
        source: Int = InputDevice.SOURCE_UNKNOWN,
        debug: Boolean = false,
    ): Boolean {
        return simulateMovementOnDetector(
            detector,
            testCase.points,
            testCase.density,
            displayId,
            action,
            source,
            debug,
        )
    }

    /**
     * Simulates motion from a list of raw Coordinate pairs. Injects synthetic regular time steps
     * (T=0, T+timeStep, T+2*timeStep...).
     */
    fun simulateMovementOnDetector(
        detector: GestureDetectionInteractor.Detector,
        points: List<Pair<Float, Float>>,
        timeStepMs: Long = 10L,
        density: Float = 1.0f,
        displayId: Int = Display.DEFAULT_DISPLAY,
        action: Int = MotionEvent.ACTION_HOVER_MOVE,
        source: Int = InputDevice.SOURCE_UNKNOWN,
        debug: Boolean = false,
    ): Boolean {
        val timedPoints = points.mapIndexed { index, point ->
            TimedPoint(point.first, point.second, index * timeStepMs)
        }
        return simulateMovementOnDetector(
            detector,
            timedPoints,
            density,
            displayId,
            action,
            source,
            debug,
        )
    }

    /** Simulates motion from explicit [TimedPoint] bursts. */
    fun simulateMovementOnDetector(
        detector: GestureDetectionInteractor.Detector,
        points: List<TimedPoint>,
        density: Float = 1.0f,
        displayId: Int = Display.DEFAULT_DISPLAY,
        action: Int = MotionEvent.ACTION_HOVER_MOVE,
        source: Int = InputDevice.SOURCE_UNKNOWN,
        debug: Boolean = false,
    ): Boolean {
        var triggered = false
        points.forEachIndexed { index, point ->
            val pos = CursorPosition(point.x, point.y, displayId, source = source, action = action)
            val res = detector.addSample(pos, point.timestampMs, density)
            if (res) {
                triggered = true
            }
            if (debug) {
                val stateStr =
                    if (detector is GestureDetectionState)
                        ", smoothedAngle=${detector.smoothedAngle}"
                    else ""
                println(
                    "Sample $index: pos=(${point.x}, ${point.y}), time=${point.timestampMs}, res=$res$stateStr"
                )
            }
        }
        return triggered
    }

    /**
     * Generates a 1D Synthetic Sine Wave trajectory purely along standard **X-axis** ($Y=0$).
     * Evaluates basic frequency locks and geometric amplitude gates.
     */
    fun generateSineWave(
        amplitude: Float,
        frequency: Double,
        durationMs: Long,
        timeStepMs: Long,
    ): List<Pair<Float, Float>> {
        val points = mutableListOf<Pair<Float, Float>>()
        val steps = (durationMs / timeStepMs).toInt()
        for (i in 0 until steps) {
            val tSec = (i * timeStepMs) / 1000.0
            val x = amplitude * kotlin.math.sin(2.0 * Math.PI * frequency * tSec).toFloat()
            points.add(Pair(x, 0f))
        }
        return points
    }

    /**
     * Generates a 2D Synthetic Sine Wave trajectory projected along a custom vector (defined by
     * `angleDegrees`). Ensures Detector pipeline handles 2D spatial rotation invariant verdicts
     * correctly.
     */
    fun generateSineWaveDiagonal(
        amplitude: Float,
        frequency: Double,
        durationMs: Long,
        timeStepMs: Long,
        angleDegrees: Double = 45.0,
    ): List<Pair<Float, Float>> {
        val points = mutableListOf<Pair<Float, Float>>()
        val steps = (durationMs / timeStepMs).toInt()
        val angleRad = Math.toRadians(angleDegrees)
        for (i in 0 until steps) {
            val tSec = (i * timeStepMs) / 1000.0
            val s = amplitude * kotlin.math.sin(2.0 * Math.PI * frequency * tSec).toFloat()
            val x = s * kotlin.math.cos(angleRad).toFloat()
            val y = s * kotlin.math.sin(angleRad).toFloat()
            points.add(Pair(x, y))
        }
        return points
    }

    // --- Common Test Cases ---

    val commonTestCaseStill =
        TestCase(
            name = "Standing Still",
            points = listOf(Pair(10f, 10f), Pair(10f, 10f), Pair(10f, 10f)),
            expectedTrigger = false,
            description = "Cursor standing still",
        )

    val commonTestCaseSmall =
        TestCase(
            name = "Small Movements",
            points = listOf(Pair(0f, 0f), Pair(5f, 5f), Pair(10f, 10f)),
            expectedTrigger = false,
            description = "Cursor moves in very small displacements",
        )

    val commonTestCaseFastSineX =
        TestCase(
            name = "Fast Sine X",
            points =
                generateSineWave(
                    amplitude = 80f,
                    frequency = 9.0,
                    durationMs = 4000,
                    timeStepMs = 15,
                ),
            timeStepMs = 15L,
            expectedTrigger = false,
            description = "9Hz sine wave shake along X-axis. Marginal amplitude in DIPs.",
            density = 2.0f,
        )

    val commonTestCaseMediumSineX =
        TestCase(
            name = "Medium Sine X",
            points =
                generateSineWave(
                    amplitude = 100f,
                    frequency = 6.0,
                    durationMs = 1800,
                    timeStepMs = 15,
                ),
            timeStepMs = 15L,
            expectedTrigger = false,
            description = "6Hz sine wave wiggle along X-axis. Marginal amplitude in DIPs.",
            density = 2.0f,
        )

    val commonTestCaseSlowBackAndForth =
        TestCase(
            name = "Slow Back And Forth",
            points =
                listOf(
                    Pair(0f, 0f),
                    Pair(20f, 20f),
                    Pair(40f, 40f),
                    Pair(60f, 60f),
                    Pair(80f, 80f),
                    Pair(60f, 60f),
                    Pair(40f, 40f),
                    Pair(20f, 20f),
                    Pair(0f, 0f),
                    Pair(-20f, -20f),
                    Pair(-40f, -40f),
                    Pair(-60f, -60f),
                    Pair(-80f, -80f),
                    Pair(-60f, -60f),
                    Pair(-40f, -40f),
                    Pair(-20f, -20f),
                    Pair(0f, 0f),
                    Pair(20f, 20f),
                    Pair(40f, 40f),
                    Pair(60f, 60f),
                    Pair(80f, 80f),
                    Pair(60f, 60f),
                    Pair(40f, 40f),
                    Pair(20f, 20f),
                    Pair(0f, 0f),
                    Pair(-20f, -20f),
                    Pair(-40f, -40f),
                    Pair(-60f, -60f),
                    Pair(-80f, -80f),
                ),
            timeStepMs = 300L,
            expectedTrigger = false,
            description = "Slow zig-zag back and forth movement",
        )
}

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

import android.view.InputDevice
import com.android.internal.annotations.VisibleForTesting
import com.android.systemui.contextualcursor.data.repository.GestureDetectionRepository
import com.android.systemui.cursorposition.data.model.CursorPosition
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlinx.coroutines.flow.StateFlow

/**
 * GestureDetectionState (V4)
 *
 * A lightweight gesture detector that identifies mouse/touchpad wiggles by accumulating smoothed
 * turning angles over a spatial waypoint trajectory. For each incoming mouse position sufficiently
 * far from previous positions, its turning angle (with respect to the line defined by the previous
 * two mouse positions) is accumulated.
 */
class GestureDetectionState(
    private val repository: GestureDetectionRepository,
    private val sensitivity: StateFlow<Int>,
) : GestureDetectionInteractor.Detector {

    // Second most recent previous waypoint
    @VisibleForTesting var waypointPrev2X = 0.0f
    @VisibleForTesting var waypointPrev2Y = 0.0f
    @VisibleForTesting var hasWaypointPrev2 = false

    // Most recent previous waypoint
    @VisibleForTesting var waypointPrev1X = 0.0f
    @VisibleForTesting var waypointPrev1Y = 0.0f
    @VisibleForTesting var waypointPrev1TimeMs = 0L
    @VisibleForTesting var hasWaypointPrev1 = false

    // Smoothed accumulated turning angle in degrees
    @VisibleForTesting var smoothedAngle = 0.0f
    @VisibleForTesting var lastSampleTimeMs = -1L

    // PCA buffer for displacements between coarse waypoints (not raw points).
    @VisibleForTesting internal val pcaDisplacementX = FloatArray(PCA_WINDOW_SIZE)
    @VisibleForTesting internal val pcaDisplacementY = FloatArray(PCA_WINDOW_SIZE)
    @VisibleForTesting internal var pcaIndex = 0
    @VisibleForTesting internal var pcaCount = 0

    private data class StateParameters(
        val thresholdAngleDeg: Float,
        val minLengthScaleDip: Float,
        val timescaleMs: Float,
    ) {
        val minLengthScaleDipSquared: Float = minLengthScaleDip * minLengthScaleDip
    }

    private fun getCurrentParameters(source: Int): StateParameters {
        return when (source) {
            InputDevice.SOURCE_TOUCHPAD ->
                when (sensitivity.value) {
                    0 -> LEVEL_0_TOUCHPAD
                    1 -> LEVEL_1_TOUCHPAD
                    2 -> LEVEL_2_TOUCHPAD
                    3 -> LEVEL_3_TOUCHPAD
                    else -> LEVEL_2_TOUCHPAD
                }
            else ->
                when (sensitivity.value) {
                    0 -> LEVEL_0_MOUSE
                    1 -> LEVEL_1_MOUSE
                    2 -> LEVEL_2_MOUSE
                    3 -> LEVEL_3_MOUSE
                    else -> LEVEL_2_MOUSE
                }
        }
    }

    private fun angleBetweenVectors(uX: Float, uY: Float, vX: Float, vY: Float): Float {
        val cross = uX * vY - uY * vX
        val dot = uX * vX + uY * vY
        return abs(atan2(cross, dot)) * DEGREES_PER_RADIAN
    }

    /**
     * Computes linearity using PCA over the recent history of coarse waypoint displacements. This
     * helps identify circular/curved motion (low linearity) vs straight zigzag motion (high
     * linearity). Note: PCA is performed over coarse waypoints, not raw high-rate points.
     */
    @VisibleForTesting
    internal fun computeLinearity(): Float {
        // Require full budget of N waypoints before applying penalty
        if (pcaCount < PCA_WINDOW_SIZE) return 1.0f

        var sumX = 0.0
        var sumY = 0.0
        var sumXX = 0.0
        var sumYY = 0.0
        var sumXY = 0.0

        for (i in 0 until PCA_WINDOW_SIZE) {
            val x = pcaDisplacementX[i].toDouble()
            val y = pcaDisplacementY[i].toDouble()
            sumX += x
            sumY += y
            sumXX += x * x
            sumYY += y * y
            sumXY += x * y
        }

        val n = PCA_WINDOW_SIZE.toDouble()
        val mx = sumX / n
        val my = sumY / n

        val covXX = ((sumXX / n) - mx * mx).toFloat()
        val covYY = ((sumYY / n) - my * my).toFloat()
        val covXY = ((sumXY / n) - mx * my).toFloat()

        val diff = covXX - covYY
        val eigenDiff = kotlin.math.sqrt(diff * diff + 4.0f * covXY * covXY)
        val trace = covXX + covYY

        return if (trace > 1e-6f) (eigenDiff / trace) else 0.0f
    }

    override fun addSample(
        pos: CursorPosition,
        timestamp: Long,
        density: Float,
        inCooldownState: Boolean,
    ): Boolean {
        if (inCooldownState) {
            reset()
            return false
        }

        val params = getCurrentParameters(pos.source)

        // 1. Convert screen coordinates to Density-Independent Pixels (DIPs)
        val dipX = pos.x / density
        val dipY = pos.y / density

        // 2. Continuous Exponential Decay of existing accumulated angle
        if (lastSampleTimeMs >= 0L) {
            val dt = timestamp - lastSampleTimeMs
            if (dt > 0L && smoothedAngle > 0.0f) {
                smoothedAngle *= exp(-dt.toFloat() / params.timescaleMs)
            }
        }
        lastSampleTimeMs = timestamp

        // 3. Waypoint Spatial Striding & Turning Angle Calculation
        if (!hasWaypointPrev1) {
            waypointPrev1X = dipX
            waypointPrev1Y = dipY
            waypointPrev1TimeMs = timestamp
            hasWaypointPrev1 = true
        } else {
            val dX = dipX - waypointPrev1X
            val dY = dipY - waypointPrev1Y
            val distanceSquared = dX * dX + dY * dY
            if (distanceSquared >= params.minLengthScaleDipSquared) {
                val dtWaypoint = timestamp - waypointPrev1TimeMs
                val isStale = dtWaypoint > IDLE_THRESHOLD_MS

                // Update PCA window with coarse displacement (between waypoints)
                if (!isStale) {
                    pcaDisplacementX[pcaIndex] = dX
                    pcaDisplacementY[pcaIndex] = dY
                    pcaIndex = (pcaIndex + 1) % PCA_WINDOW_SIZE
                    if (pcaCount < PCA_WINDOW_SIZE) pcaCount++
                } else {
                    // Stale waypoint chain; clear PCA history
                    pcaIndex = 0
                    pcaCount = 0
                }

                val linearityMultiplier = computeLinearity()

                if (!isStale && hasWaypointPrev2) {
                    // Vector u = P_prev1 - P_prev2
                    val uX = waypointPrev1X - waypointPrev2X
                    val uY = waypointPrev1Y - waypointPrev2Y
                    // Vector v = P_current - P_prev1
                    val vX = dX
                    val vY = dY

                    val turnAngle = angleBetweenVectors(uX, uY, vX, vY)
                    smoothedAngle += turnAngle * linearityMultiplier
                }

                if (isStale) {
                    hasWaypointPrev2 = false
                } else {
                    waypointPrev2X = waypointPrev1X
                    waypointPrev2Y = waypointPrev1Y
                    hasWaypointPrev2 = true
                }

                waypointPrev1X = dipX
                waypointPrev1Y = dipY
                waypointPrev1TimeMs = timestamp
            }
        }

        // 4. Trigger Check
        if (smoothedAngle >= params.thresholdAngleDeg) {
            reset()
            return true
        }

        return false
    }

    override fun reset() {
        waypointPrev2X = 0.0f
        waypointPrev2Y = 0.0f
        hasWaypointPrev2 = false
        waypointPrev1X = 0.0f
        waypointPrev1Y = 0.0f
        waypointPrev1TimeMs = 0L
        hasWaypointPrev1 = false
        smoothedAngle = 0.0f
        lastSampleTimeMs = -1L
        pcaIndex = 0
        pcaCount = 0
    }

    companion object {
        private const val DEGREES_PER_RADIAN = 180.0f / 3.141592653589793f
        private const val IDLE_THRESHOLD_MS = 100L
        @VisibleForTesting
        internal const val PCA_WINDOW_SIZE = 6 // Linear gate budget (number of coarse waypoints)

        // Sensitivity Levels - Mouse
        private val LEVEL_0_MOUSE =
            StateParameters(
                thresholdAngleDeg = 996.0f,
                minLengthScaleDip = 57.0f,
                timescaleMs = 500.0f,
            )
        private val LEVEL_1_MOUSE =
            StateParameters(
                thresholdAngleDeg = 900.0f,
                minLengthScaleDip = 39.0f,
                timescaleMs = 660.0f,
            )
        private val LEVEL_2_MOUSE =
            StateParameters(
                thresholdAngleDeg = 730.0f,
                minLengthScaleDip = 22.0f,
                timescaleMs = 770.0f,
            )
        private val LEVEL_3_MOUSE =
            StateParameters(
                thresholdAngleDeg = 650.0f,
                minLengthScaleDip = 15.0f,
                timescaleMs = 850.0f,
            )

        // Sensitivity Levels - Touchpad / Trackpad
        private val LEVEL_0_TOUCHPAD =
            StateParameters(
                thresholdAngleDeg = 996.0f,
                minLengthScaleDip = 50.0f,
                timescaleMs = 600.0f,
            )
        private val LEVEL_1_TOUCHPAD =
            StateParameters(
                thresholdAngleDeg = 900.0f,
                minLengthScaleDip = 32.0f,
                timescaleMs = 760.0f,
            )
        private val LEVEL_2_TOUCHPAD =
            StateParameters(
                thresholdAngleDeg = 730.0f,
                minLengthScaleDip = 15.0f,
                timescaleMs = 870.0f,
            )
        private val LEVEL_3_TOUCHPAD =
            StateParameters(
                thresholdAngleDeg = 650.0f,
                minLengthScaleDip = 8.0f,
                timescaleMs = 950.0f,
            )
    }
}

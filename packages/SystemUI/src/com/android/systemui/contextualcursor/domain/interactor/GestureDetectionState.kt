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
import kotlinx.coroutines.flow.StateFlow

/**
 * GestureDetectionState (Leaky Bucket Signal Accumulator)
 *
 * Architecture Overview: This detector uses a DSP-inspired Leaky Bucket approach.
 * 1) Clocked DSP Pipeline: Steps at regular, fixed intervals (e.g., 15ms), preprocessing cursor
 *    data with continuous-time filters (e.g. EMA smoothing).
 * 2) Local PCA Axis Projection: Projects the 2D cursor path onto a 1D axis derived from the
 *    Principal Component Analysis (PCA) of a small, recent sliding window of positions (e.g., last
 *    20 intervals).
 * 3) Gated Zero-Crossings: Detects reversals (zero-crossings) along this 1D axis to identify
 *    discrete back-and-forth "swings."
 * 4) Kinematic Guards: Filters payouts through Linearity (ensuring path is collinear, not circular)
 *    and Frequency guards (ensuring cadence matches human wiggling).
 * 5) Leaky Bucket Integration: Valid swings yield a score "payout" (proportional to mean
 *    displacement) into a bucket that continuously drains exponentially over time.
 * 6) Accelerated Drainage: Speedily dumps score during non-contributing streaks (pauses or
 *    hesitations) to instantly "forget" non-wiggle motion and prevent false positives.
 * 7) Trigger: Fires the gesture event the moment the accumulated bucket score reaches the capacity
 *    threshold.
 */
class GestureDetectionState(
    private val repository: GestureDetectionRepository,
    private val sensitivity: StateFlow<Int>,
) : GestureDetectionInteractor.Detector {
    // Simple 2D point representation for internal calculations.
    data class Point(val x: Float, val y: Float)

    // --- State Variables ---

    // EMA (Exponential Moving Average) State:
    // - Low-pass filter to smooth erratic asynchronous cursor samples and reduce micro-jitter.
    @VisibleForTesting var emaInitialized = false
    // Memoized smoothed X coordinate (in DIPs).
    @VisibleForTesting var emaLastX = 0.0f
    // Memoized smoothed Y coordinate (in DIPs).
    @VisibleForTesting var emaLastY = 0.0f

    // Leaky Bucket State:
    // - Aggregates detection payouts toward the capacity threshold.
    // - Drains continuously with fast-decay penalties.
    // Accumulated bucket volume (total detection score).
    var bucketScore = 0.0f
    // Effective number of paying intervals still inside bucket. Decays proportionally with score.
    var bucketPayoutCount = 0.0f
    // Combined X vector components of contribute payouts. Used for direction stability.
    var bucketVectorX = 0.0f
    // Combined Y vector components of contribute payouts. Used for direction stability.
    var bucketVectorY = 0.0f
    // Tracks intervals without a valid payout. Used to accelerate drainage upon stagnation.
    var currentNonContributingStreak = 0

    // Budget State:
    // - Controls regular evaluation ticks. Detector runs at every synchronous tick rather than on
    //   asynchronous event updates.
    // - Unused milliseconds accumulating toward the next synthetic tick.
    private var dspBudgetMs = 0.0f
    // Absolute timestamp reference of the trailing synthetic heartbeat checkpoint.
    private var lastDspTickMs = 0L
    // Memorized raw async positional anchor X used for synthetic pipeline progression calculus.
    private var lastAsyncDipX = 0.0f
    // Memorized raw async positional anchor Y used for synthetic pipeline progression calculus.
    private var lastAsyncDipY = 0.0f

    // PCA Sliding Window:
    // - Spatial history of the latets cursor traversal path over a relatively short period
    //   (measured in number of evaluation ticks).
    // - Used to compute eigenvector projection.
    @VisibleForTesting val pcaWindow = ArrayDeque<Point>()

    // Running sums maintaining the statistics of the sliding window.
    // Used to incrementally update the mean and covariance for PCA as samples are added/removed.
    @VisibleForTesting var pcaSumX = 0.0
    @VisibleForTesting var pcaSumY = 0.0
    @VisibleForTesting var pcaSumXX = 0.0
    @VisibleForTesting var pcaSumYY = 0.0
    @VisibleForTesting var pcaSumXY = 0.0

    // Zero Crossing & AUC Tracking:
    // - Metrics evaluating swing cycles and spatial features.
    // Timestamp of the last zero-crossing detection. Used in guarding pipeline frequency.
    @VisibleForTesting var lastZCrossMs = -1L
    // Cumulative geometric dispersion across current sweep.
    @VisibleForTesting var sumAbsZ = 0.0f
    // Synthetic budget ticks elapsed within active reversal gate.
    // Used to calculate harmonic mean displacement.
    @VisibleForTesting var swingIntervals = 0

    // Timings.
    // Last synchronous synthetic evaluation tick.
    @VisibleForTesting var lastEvalTimeMs = -1L
    // Last asynchronous cursor event.
    @VisibleForTesting var lastAsyncTimeMs = -1L

    // Processes a new cursor position sample, handling asynchronous input and uniform time-step
    // evaluation.
    override fun addSample(
        pos: CursorPosition,
        timestamp: Long,
        density: Float,
        inCooldownState: Boolean,
    ): Boolean {
        if (lastDspTickMs == 0L) {
            lastDspTickMs = timestamp
        }

        // Calculate the elapsed time since the last sample and convert coordinate to DIPs.
        val prevAsyncTimeMs = lastAsyncTimeMs
        val dt = if (prevAsyncTimeMs >= 0L) timestamp - prevAsyncTimeMs else 0L
        val dipX = pos.x / density
        val dipY = pos.y / density

        // Reset state upon prolonged gaps to discard stale inputs, or initialize on start.
        if (dt > MAX_DSP_GAP_MS || prevAsyncTimeMs < 0L) {
            if (dt > MAX_DSP_GAP_MS) {
                reset()
            }
            dspBudgetMs = 0.0f
            lastDspTickMs = timestamp
            lastAsyncDipX = dipX
            lastAsyncDipY = dipY
            applyEma(dipX, dipY, EVAL_INTERVAL_MS) // Initialize EMA
        } else {
            // Accumulate time budget for uniform DSP processing.
            dspBudgetMs += dt.toFloat()
        }

        var triggered = false

        // Run evaluations at fixed clock intervals.
        // If input lagged and sent a burst, this loop catches up by processing multiple steps.
        while (dspBudgetMs >= EVAL_INTERVAL_MS) {
            val syntheticTick = lastDspTickMs + EVAL_INTERVAL_MS.toLong()

            // Interpolation Step:
            // Interpolate to find where the cursor is at this exact synthetic clock tick.
            // This prevents artificial geometric stutter when hardware lags or sends bursts.
            val t =
                if (dt > 0L) (syntheticTick - prevAsyncTimeMs).toFloat() / dt.toFloat() else 1.0f
            val clampedT = t.coerceIn(0.0f, 1.0f)
            val interpX = (1.0f - clampedT) * lastAsyncDipX + clampedT * dipX
            val interpY = (1.0f - clampedT) * lastAsyncDipY + clampedT * dipY

            // Trajectory Smoothing Step:
            // A cursor path might have jagged deviations from sensor noise. Interpolation does not
            // change this. EMA acts as a low-pass filter to smooth out this micro-noise, ensuring
            // the PCA analyzes clean collinear vectors.
            applyEma(interpX, interpY, EVAL_INTERVAL_MS)

            // Execute geometric feature evaluations (PCA, etc.) on regularized samples (post-EMA).
            if (evaluateSample(pos.source, syntheticTick, inCooldownState)) {
                triggered = true
            }
            dspBudgetMs -= EVAL_INTERVAL_MS
            lastDspTickMs = syntheticTick
        }

        lastAsyncTimeMs = timestamp
        lastAsyncDipX = dipX
        lastAsyncDipY = dipY

        return triggered
    }

    // Threshold parameters for a specific sensitivity level.
    private data class StateParameters(
        val scoreThreshold: Float, // Score needed to trigger gesture.
        val maxPayoutCap: Float, // Maximum score contributed by a single interval.
        val decayMs: Float, // Time constant for score decay in the leaky bucket.
        val minLinearity: Float, // Minimum linearity score (via PCA) to consider a swing valid.
        val minMeanZ: Float, // Minimum mean Z to pay out to bucket.
        val minStability: Float, // Minimum stability (vector / scalar) to trigger.
        val minPayouts: Float, // Minimum payout count to trigger.
        val maxHalfPeriodMs: Float, // Maximum half period in ms for frequency guard.
    )

    private fun getCurrentParameters(inputDevice: Int): StateParameters {
        return when (inputDevice) {
            InputDevice.SOURCE_MOUSE ->
                when (sensitivity.value) {
                    0 -> LEVEL_0_MOUSE
                    1 -> LEVEL_1_MOUSE
                    2 -> LEVEL_2_MOUSE
                    3 -> LEVEL_3_MOUSE
                    else -> LEVEL_1_MOUSE
                }
            else -> // Touchpad/Trackpad
            when (sensitivity.value) {
                    0 -> LEVEL_0_TOUCHPAD
                    1 -> LEVEL_1_TOUCHPAD
                    2 -> LEVEL_2_TOUCHPAD
                    3 -> LEVEL_3_TOUCHPAD
                    else -> LEVEL_1_TOUCHPAD
                }
        }
    }

    // Core detection logic evaluating a single regularized sample.
    // Positions are already converted to DIPs and EMA-smoothed.
    private fun evaluateSample(source: Int, timestamp: Long, inCooldownState: Boolean): Boolean {
        val params = getCurrentParameters(source)

        // 1. Timing: Measure time elapsed since last evaluation for integration/decay.
        val timeSinceLastEval =
            if (lastEvalTimeMs >= 0L) {
                (timestamp - lastEvalTimeMs).toFloat()
            } else {
                0.0f
            }

        // 3. Use EMA smoothed position directly.
        val evalX = emaLastX
        val evalY = emaLastY

        // 4. Sliding Window for PCA: Maintain a fixed-size window of recent intervals.
        // Incremental accumulation for O(1) covariance computation.
        // We maintain running sums of components, squares, and products to avoid O(N) looping on
        // every sample.
        val newPoint = Point(evalX, evalY)
        pcaWindow.add(newPoint)
        pcaSumX += newPoint.x.toDouble()
        pcaSumY += newPoint.y.toDouble()
        pcaSumXX += (newPoint.x * newPoint.x).toDouble()
        pcaSumYY += (newPoint.y * newPoint.y).toDouble()
        pcaSumXY += (newPoint.x * newPoint.y).toDouble()

        if (pcaWindow.size > PCA_WINDOW_INTERVALS) {
            val removedPoint = pcaWindow.removeFirst()
            pcaSumX -= removedPoint.x.toDouble()
            pcaSumY -= removedPoint.y.toDouble()
            pcaSumXX -= (removedPoint.x * removedPoint.x).toDouble()
            pcaSumYY -= (removedPoint.y * removedPoint.y).toDouble()
            pcaSumXY -= (removedPoint.x * removedPoint.y).toDouble()
        }

        // 5. Boot Step: Initialize last eval state on first sample.
        if (lastEvalTimeMs < 0) {
            lastEvalTimeMs = timestamp
            return false
        }

        // 6. Leaky Bucket Drain: Apply exponential score decay over time.
        // If consecutive evaluation ticks pass without payout (e.g. cursor is held
        // stationary or flowing in one direction), accelerate bucket drainage rapidly.
        // Note: This means we prefer fast/tight oscillations. During very Large/Slow swings,
        // this streak builds up during "cruise phases", evaporating the score.
        var currentDecayMs = params.decayMs
        if (currentNonContributingStreak > STREAK_ACCEL_THRESHOLD) {
            currentDecayMs /= (STREAK_DECAY_FACTOR * currentNonContributingStreak)
        }
        val scoreAlpha = kotlin.math.exp(-timeSinceLastEval / currentDecayMs)
        bucketScore *= scoreAlpha
        bucketVectorX *= scoreAlpha
        bucketVectorY *= scoreAlpha
        bucketPayoutCount *= scoreAlpha

        // Update State for next cycle.
        lastEvalTimeMs = timestamp

        // Cooldown Computation Saving.
        // If we are in cooldown mode, skip unnecessary computations (PCA, Covariance, Projections).
        // Geometric history (pcaWindow) and Bucket Level (Leaky Bucket Drain) are kept alive above.
        if (inCooldownState) {
            return false
        }

        // 7. PCA & Linearity Gate: Analyze spatial geometry of the window.
        var cyclePayout = 0.0f
        var zCrossed = false
        var zCurr = 0.0f
        var zPrev = 0.0f
        var linearity = 0.0f
        var vX = 1.0f
        var vY = 0.0f

        if (pcaWindow.size >= PCA_WINDOW_INTERVALS) {
            val nPts = pcaWindow.size.toDouble()

            // Calculate mean positions (Centering)
            val mx = pcaSumX / nPts
            val my = pcaSumY / nPts

            // Covariance Matrix Computation using incremental sums.
            // Formula: E[X^2] - E[X]^2 for population variance/covariance.
            var covXX = ((pcaSumXX / nPts) - mx * mx).toFloat()
            var covYY = ((pcaSumYY / nPts) - my * my).toFloat()
            var covXY = ((pcaSumXY / nPts) - mx * my).toFloat()

            // Eigenvalue Decomposition to find Linearity.
            val diffXXYY = covXX - covYY
            val eigenDiff = kotlin.math.sqrt(diffXXYY * diffXXYY + 4.0f * covXY * covXY)
            val trace = covXX + covYY
            linearity = if (trace > 1e-6f) (eigenDiff / trace) else 0.0f

            // Derive the principal eigenvector components from the covariance matrix.
            if (covXY != 0.0f || covXX < covYY) {
                // Unnormalized eigenvector components
                val uX = covXY
                val uY = (covYY - covXX + eigenDiff) / 2.0f
                // Length for normalization
                val len = kotlin.math.sqrt(uX * uX + uY * uY)
                // Normalized eigenvector (unit vector)
                vX = uX / len
                vY = uY / len
            } else {
                // covXY == 0 && covXX >= covYY means principal axis is X
                vX = 1.0f
                vY = 0.0f
            }

            val mxFloat = mx.toFloat()
            val myFloat = my.toFloat()

            // Projection: Project 2D coordinates onto the 1D principal axis.
            zCurr = (pcaWindow.last().x - mxFloat) * vX + (pcaWindow.last().y - myFloat) * vY
            zPrev =
                (pcaWindow[pcaWindow.size - 2].x - mxFloat) * vX +
                    (pcaWindow[pcaWindow.size - 2].y - myFloat) * vY

            // Zero-Crossing Detection: Check if movement switched direction along the principal
            // axis.
            zCrossed = zCurr * zPrev < 0.0f

            if (zCrossed) {
                // Average Amplitude of current swing.
                val meanZ = if (swingIntervals > 0) sumAbsZ / swingIntervals else 0.0f

                // Frequency Guard: Check if interval between zero crossings is within bounds.
                var freqValid = true
                if (lastZCrossMs > 0L) {
                    val halfPeriod = timestamp - lastZCrossMs
                    freqValid = halfPeriod.toFloat() in MIN_HALF_PERIOD_MS..params.maxHalfPeriodMs
                }

                lastZCrossMs = timestamp

                // Linearity Penalty: Only pay out if gesture is sufficiently linear.
                val linWeight = if (linearity >= params.minLinearity) 1.0f else 0.0f

                // Calculate Bucket Payout.
                if (freqValid && meanZ >= params.minMeanZ) {
                    cyclePayout = kotlin.math.min(meanZ, params.maxPayoutCap) * linWeight
                }

                // Reset AUC (Area Under Curve) tracking for next swing.
                sumAbsZ = kotlin.math.abs(zCurr)
                swingIntervals = 1
            } else {
                // No zero crossing yet: Accumulate Area under Curve for integration.
                sumAbsZ += kotlin.math.abs(zCurr)
                swingIntervals++
            }
        }

        // 8. Accumulate Score: Fill leaky bucket on valid crossings.
        // If the crossing did not pass the conditions above then payout is still 0.
        if (zCrossed) {
            bucketScore += cyclePayout
            if (cyclePayout > 0.0f) {
                // Double angle identities: cos(2*phi) = vX^2 - vY^2, sin(2*phi) = 2*vX*vY
                bucketVectorX += cyclePayout * (vX * vX - vY * vY)
                bucketVectorY += cyclePayout * (2.0f * vX * vY)
                bucketPayoutCount += 1.0f
            }
        }

        // 9. Reset the non-contributing streak if this interval contributed to the score.
        if (cyclePayout > 0.0f) {
            currentNonContributingStreak = 0
        } else {
            currentNonContributingStreak++
        }

        // 10. Check Trigger: If bucket full, trigger detection and reset.
        var triggered = false
        var stability = 1.0f
        if (bucketScore > 1e-6f) {
            stability =
                kotlin.math.sqrt(bucketVectorX * bucketVectorX + bucketVectorY * bucketVectorY) /
                    bucketScore
        }

        if (bucketScore >= params.scoreThreshold) {
            if (stability >= params.minStability && bucketPayoutCount >= params.minPayouts) {
                bucketScore = 0.0f // Reset bucket on trigger
                bucketVectorX = 0.0f
                bucketVectorY = 0.0f
                bucketPayoutCount = 0.0f
                triggered = true
            }
        }

        return triggered
    }

    // Applies Exponential Moving Average (EMA) filter to smooth input coordinates.
    private fun applyEma(x: Float, y: Float, dtMs: Float) {
        // Initialize EMA state on first call.
        if (!emaInitialized) {
            emaLastX = x
            emaLastY = y
            emaInitialized = true
            return
        }

        if (dtMs <= 0.0f) return

        // Calculate time-dependent alpha for smoothing.
        val alpha = 1.0f - kotlin.math.exp(-dtMs / EMA_TAU_MS)
        val clampedAlpha = alpha.coerceIn(0.0f, 1.0f)

        // Blend previous state with new input.
        val filteredX = (1.0f - clampedAlpha) * emaLastX + clampedAlpha * x
        val filteredY = (1.0f - clampedAlpha) * emaLastY + clampedAlpha * y

        emaLastX = filteredX
        emaLastY = filteredY
    }

    override fun reset() {
        emaInitialized = false
        emaLastX = 0.0f
        emaLastY = 0.0f
        bucketScore = 0.0f
        bucketVectorX = 0.0f
        bucketVectorY = 0.0f
        bucketPayoutCount = 0.0f
        currentNonContributingStreak = 0
        pcaWindow.clear()
        pcaSumX = 0.0
        pcaSumY = 0.0
        pcaSumXX = 0.0
        pcaSumYY = 0.0
        pcaSumXY = 0.0
        lastZCrossMs = -1L
        sumAbsZ = 0.0f
        swingIntervals = 0
        lastEvalTimeMs = -1L
        lastAsyncTimeMs = -1L
        lastAsyncDipX = 0.0f
        lastAsyncDipY = 0.0f
        dspBudgetMs = 0.0f
        lastDspTickMs = 0L
    }

    companion object {
        private const val TAG = "CtxCursorGestureState"

        // Harness/Timing
        private const val EVAL_INTERVAL_MS = 16.67f
        private const val MAX_DSP_GAP_MS = 100L

        // Frequency Gates (Period in ms)
        private const val MIN_HALF_PERIOD_MS = 45.0f

        // EMA Filter
        private const val EMA_TAU_MS = 10.0f

        // Fixed Parameters
        private const val STREAK_DECAY_FACTOR = 1.30f
        private const val STREAK_ACCEL_THRESHOLD = 1
        private const val PCA_WINDOW_INTERVALS = 20

        // Default Parameter Constants (Fixed across levels if not overridden)
        private const val DECAY_MS_TOUCHPAD = 800.0f
        private const val MIN_MEAN_Z_TOUCHPAD = 60.0f

        private const val DECAY_MS_MOUSE = 800.0f
        private const val MIN_MEAN_Z_MOUSE = 60.0f

        // Sensitivity Levels - Touchpad
        // Mapping: L0=Low, L1=Medium, L2=High, L3=Very High
        private val LEVEL_0_TOUCHPAD =
            StateParameters(
                scoreThreshold = 102.5f,
                maxPayoutCap = 35.0f,
                decayMs = DECAY_MS_TOUCHPAD,
                minLinearity = 0.89f,
                minMeanZ = MIN_MEAN_Z_TOUCHPAD,
                minStability = 0.8f,
                minPayouts = 3.0f,
                maxHalfPeriodMs = 600.0f,
            )
        private val LEVEL_1_TOUCHPAD =
            StateParameters(
                scoreThreshold = 80.0f,
                maxPayoutCap = 40.0f,
                decayMs = DECAY_MS_TOUCHPAD,
                minLinearity = 0.85f,
                minMeanZ = MIN_MEAN_Z_TOUCHPAD,
                minStability = 0.8f,
                minPayouts = 2.0f,
                maxHalfPeriodMs = 700.0f,
            )
        private val LEVEL_2_TOUCHPAD =
            StateParameters(
                scoreThreshold = 72.5f,
                maxPayoutCap = 45.0f,
                decayMs = DECAY_MS_TOUCHPAD,
                minLinearity = 0.82f,
                minMeanZ = MIN_MEAN_Z_TOUCHPAD,
                minStability = 0.8f,
                minPayouts = 2.0f,
                maxHalfPeriodMs = 800.0f,
            )
        private val LEVEL_3_TOUCHPAD =
            StateParameters(
                scoreThreshold = 65.0f,
                maxPayoutCap = 50.0f,
                decayMs = DECAY_MS_TOUCHPAD,
                minLinearity = 0.79f,
                minMeanZ = MIN_MEAN_Z_TOUCHPAD,
                minStability = 0.8f,
                minPayouts = 1.5f,
                maxHalfPeriodMs = 900.0f,
            )

        // Sensitivity Levels - Mouse
        // Mapping: L0=Low, L1=Medium, L2=High, L3=High (Sneaky duplication)
        private val LEVEL_0_MOUSE =
            StateParameters(
                scoreThreshold = 110.0f,
                maxPayoutCap = 35.0f,
                decayMs = DECAY_MS_MOUSE,
                minLinearity = 0.89f,
                minMeanZ = MIN_MEAN_Z_MOUSE,
                minStability = 0.8f,
                minPayouts = 3.0f,
                maxHalfPeriodMs = 600.0f,
            )
        private val LEVEL_1_MOUSE =
            StateParameters(
                scoreThreshold = 80.0f,
                maxPayoutCap = 40.0f,
                decayMs = DECAY_MS_MOUSE,
                minLinearity = 0.85f,
                minMeanZ = MIN_MEAN_Z_MOUSE,
                minStability = 0.8f,
                minPayouts = 2.0f,
                maxHalfPeriodMs = 700.0f,
            )
        private val LEVEL_2_MOUSE =
            StateParameters(
                scoreThreshold = 72.5f,
                maxPayoutCap = 45.0f,
                decayMs = DECAY_MS_MOUSE,
                minLinearity = 0.82f,
                minMeanZ = MIN_MEAN_Z_MOUSE,
                minStability = 0.8f,
                minPayouts = 2.0f,
                maxHalfPeriodMs = 800.0f,
            )
        private val LEVEL_3_MOUSE =
            StateParameters(
                scoreThreshold = 72.5f, // Duplicate of Level 2
                maxPayoutCap = 45.0f,
                decayMs = DECAY_MS_MOUSE,
                minLinearity = 0.82f,
                minMeanZ = MIN_MEAN_Z_MOUSE,
                minStability = 0.8f,
                minPayouts = 2.0f,
                maxHalfPeriodMs = 800.0f,
            )
    }
}

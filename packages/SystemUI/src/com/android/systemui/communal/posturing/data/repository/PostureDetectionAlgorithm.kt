/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.communal.posturing.data.repository

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager
import android.util.MathUtils
import com.android.app.tracing.TraceStateLogger
import com.android.app.tracing.coroutines.TrackTracer
import com.android.systemui.communal.posturing.data.model.DeviceAngle
import com.android.systemui.communal.posturing.data.model.PositionState
import com.android.systemui.communal.posturing.shared.model.ConfidenceLevel
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.log.dagger.PostureDetectionLog
import javax.inject.Inject
import javax.inject.Named
import kotlin.math.abs
import kotlin.math.cos
import kotlin.time.Duration

data class PostureConfig(
    val useSlidingWindowRemoval: Boolean,
    val sampleWindowDuration: Duration,
    val samplingPeriod: Duration,
    val flatAngleThreshold: Int,
    val uprightAngleThreshold: Int,
)

private data class PostureEvaluation(
    val isPostured: Boolean,
    val mayBePostured: Boolean,
    val stationaryConfidence: ConfidenceLevel,
    val posturedConfidence: ConfidenceLevel = ConfidenceLevel.Unknown,
    val orientation: OrientationState,
)

/**
 * Algorithm to determine if the device is "postured" (stationary and upright) from accelerometer
 * sensor events.
 *
 * The algorithm works by analyzing a stream of accelerometer events over a sliding window to
 * determine two key states: whether the device is stationary and whether it is in an upright
 * orientation. A device is considered "postured" only if it is both stationary and upright.
 *
 * ### How it works:
 * 1. **Data Collection:**
 *     - The algorithm collects accelerometer samples in a sliding window of
 *       [PostureConfig.sampleWindowDuration].
 *     - It requires a minimum number of samples ([MIN_SAMPLES]) within this window to ensure the
 *       data is reliable.
 * 2. **Stationary Detection (`computeStationaryConfidence`):**
 *     - The first step is to determine if the device is moving. This is done by calculating the
 *       variance of the accelerometer readings on each axis (x, y, z) over the collected samples.
 *     - A low variance indicates that the device is likely stationary. The total variance is
 *       compared against predefined thresholds to determine a confidence level. If the variance is
 *       high, the device is considered not stationary, and the algorithm concludes that it cannot
 *       be postured.
 *     - This step also computes the average acceleration vector, which, for a stationary device,
 *       primarily represents the direction and magnitude of Earth's gravity.
 * 3. **Posture Detection (`computeIsPostured`):**
 *     - This step is only performed if the device is determined to be stationary.
 *     - It uses the average acceleration (gravity) vector to determine the device's specific
 *       orientation by calling `computeOrientation`.
 *     - `computeOrientation` identifies which axis (X, Y, or Z) has the dominant acceleration
 *       component to determine if the device is face up/down, or resting on one of its edges.
 *     - `computeIsPostured` then checks if the orientation is one of the desired postured states:
 *       resting on its bottom, left, or right edge.
 *     - The final postured confidence is then set based on this check. If the device is in a
 *       postured orientation, the confidence level mirrors the stationary confidence. Otherwise, it
 *       is negative.
 *
 * ### Output:
 * The algorithm produces a [PositionState], which encapsulates the confidence levels for both the
 * stationary and upright states.
 */
class PostureDetectionAlgorithm
@Inject
constructor(val config: PostureConfig, @PostureDetectionLog private val logBuffer: LogBuffer) {

    private val logger = Logger(logBuffer, TAG)

    private val tracer = TrackTracer(TAG, trackGroup = TRACK_GROUP_NAME)
    private val stationaryStateLogger = createTraceStateLogger("stationary")
    private val posturedStateLogger = createTraceStateLogger("postured")
    private val orientationStateLogger = createTraceStateLogger("orientation")

    // Capacity is double the expected number of samples to provide a buffer.
    private val samples =
        AccelSampleBuffer(
            capacity = (config.sampleWindowDuration / config.samplingPeriod).toInt() * 2
        )

    // Reused vectors to avoid allocation in hot path
    private val sum = AccelVector.zero()
    private val sumOfSquares = AccelVector.zero()
    private val temp = AccelVector.zero()
    private val avg = AccelVector.zero()
    private val variance = AccelVector.zero()
    private val latestAvg = AccelVector.zero()
    private val latestVariance = AccelVector.zero()

    private var prevLogInfo: PositionStateLogInfo? = null
    private var previousIsPostured: Boolean = false

    // Cosine of the angle threshold for flatness detection.
    private val flatAngleThresholdCos = config.flatAngleThreshold.cosine()

    // Minimum gravity on the Z-axis for flatness detection.
    private val flatGravityMin = GRAVITY * flatAngleThresholdCos

    // Maximum gravity on the Z-axis for flatness detection.
    private val flatGravityMax = GRAVITY * (1 + GRAVITY_HW_TOLERANCE)

    // Cosine of the angle threshold for upright detection.
    private val uprightAngleThresholdCos = config.uprightAngleThreshold.cosine()

    // Minimum gravity on the Y-axis for upright detection.
    private val uprightThresholdMin = GRAVITY * uprightAngleThresholdCos

    /**
     * Processes a new sensor event and returns the updated [PositionState] if a new state can be
     * determined.
     *
     * @param event The [SensorEvent] from the accelerometer.
     * @return A new [PositionState] or `null` if there is not enough data to make a determination.
     */
    fun onSensorChanged(event: SensorEvent?): PositionState? =
        tracer.traceSyncAndAsync({
            "onSensorChanged event=(${event?.x}, ${event?.y}, ${event?.z})"
        }) {
            if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return@traceSyncAndAsync null

            updateSamples(event)

            // We need a minimum number of samples to get an accurate reading.
            if (samples.size < MIN_SAMPLES) {
                return@traceSyncAndAsync null
            }

            val evaluation =
                if (config.useSlidingWindowRemoval) {
                    evaluateModernPosture()
                } else {
                    val stationaryConfidence =
                        computeStationaryConfidence(
                            samples,
                            count = samples.size,
                            outAvg = avg,
                            outVariance = variance,
                        )
                    evaluateLegacyPosture(stationaryConfidence)
                }

            val angle = DeviceAngle(calculateTiltAngle(avg.z))
            val positionState =
                PositionState(
                    isPostured = evaluation.isPostured,
                    mayBePostured = evaluation.mayBePostured,
                    angle = angle,
                    stationary = evaluation.stationaryConfidence,
                    postured = evaluation.posturedConfidence,
                )

            val logInfo = PositionStateLogInfo(positionState, evaluation.orientation)
            if (logInfo.isRelativelyDifferentFrom(prevLogInfo)) {
                stationaryStateLogger.log(evaluation.stationaryConfidence.toLogString())
                posturedStateLogger.log(evaluation.posturedConfidence.toLogString())
                orientationStateLogger.log(evaluation.orientation.name)

                logger.d({
                    if (config.useSlidingWindowRemoval) {
                        "isPostured=$bool1 mayBePostured=$bool2 angle=$int3 numSamples=$int2 $str3"
                    } else {
                        "stationary=$str1 postured=$str2 orientation=${OrientationState.entries[int1]} " +
                            "angle=$int3 numSamples=$int2 $str3"
                    }
                }) {
                    bool1 = logInfo.positionState.isPostured
                    bool2 = logInfo.positionState.mayBePostured
                    str1 = logInfo.positionState.stationary.toLogString()
                    str2 = logInfo.positionState.postured.toLogString()
                    // Storing avg and variance in one string since we're running out of slots
                    str3 = "avg=$avg variance=$variance"
                    int1 = logInfo.orientation.ordinal
                    int2 = samples.size
                    int3 = positionState.angle.degrees
                }
            }
            prevLogInfo = logInfo
            previousIsPostured = positionState.isPostured

            positionState
        }

    private fun evaluateModernPosture(): PostureEvaluation {
        // Calculate latest confidence values using the last LATEST_SAMPLES_COUNT items of the
        // samples
        val latestStationaryConfidence =
            computeStationaryConfidence(
                samples,
                count = LATEST_SAMPLES_COUNT,
                outAvg = latestAvg,
                outVariance = latestVariance,
            )

        val latestOrientation =
            if (latestStationaryConfidence.meetsThreshold(wasStationary = false)) {
                computeOrientation(latestAvg)
            } else {
                // Short-circuit: if the device is currently moving in the short window,
                // it won't be considered stationary/postured in either window.
                return PostureEvaluation(
                    isPostured = false,
                    mayBePostured = false,
                    stationaryConfidence = latestStationaryConfidence,
                    orientation = OrientationState.NONE,
                )
            }

        val mayBePostured = latestOrientation.isPosturedOrientation()

        val fullWindowSampleCount = (config.sampleWindowDuration / config.samplingPeriod).toInt()
        if (samples.size < fullWindowSampleCount) {
            return PostureEvaluation(
                isPostured = false,
                mayBePostured = mayBePostured,
                stationaryConfidence = latestStationaryConfidence,
                orientation = latestOrientation,
            )
        }

        val fullStationaryConfidence =
            computeStationaryConfidence(
                samples,
                count = samples.size,
                outAvg = avg,
                outVariance = variance,
            )

        val isPostured =
            if (fullStationaryConfidence.meetsThreshold(wasStationary = previousIsPostured)) {
                computeOrientation(avg).isPosturedOrientation()
            } else {
                false
            }

        return PostureEvaluation(
            isPostured = isPostured,
            mayBePostured = mayBePostured && !isPostured,
            stationaryConfidence = fullStationaryConfidence,
            orientation = if (isPostured) computeOrientation(avg) else latestOrientation,
        )
    }

    private fun evaluateLegacyPosture(stationaryConfidence: ConfidenceLevel): PostureEvaluation {
        var orientation = OrientationState.NONE
        val posturedConfidence =
            if (stationaryConfidence is ConfidenceLevel.Positive) {
                orientation = computeOrientation(avg)
                if (orientation.isPosturedOrientation()) {
                    ConfidenceLevel.Positive(stationaryConfidence.confidence)
                } else {
                    ConfidenceLevel.Negative(stationaryConfidence.confidence)
                }
            } else {
                ConfidenceLevel.Negative(1.0f)
            }

        return PostureEvaluation(
            isPostured = false,
            mayBePostured = false,
            stationaryConfidence = stationaryConfidence,
            posturedConfidence = posturedConfidence,
            orientation = orientation,
        )
    }

    /** Resets the internal state of the algorithm. */
    fun reset() {
        prevLogInfo = null
        previousIsPostured = false
        samples.clear()
    }

    private fun createTraceStateLogger(name: String) =
        TraceStateLogger(tracer.trackName + "#" + name, logOnlyIfDifferent = true)

    /**
     * Updates the internal list of accelerometer samples with the new sensor event.
     *
     * This method adds the latest accelerometer reading to the [samples] queue and removes any
     * samples that fall outside the [SAMPLE_WINDOW_DURATION]. This maintains a sliding window of
     * recent sensor data for analysis.
     *
     * @param event The [SensorEvent] containing the new accelerometer data.
     */
    private fun updateSamples(event: SensorEvent) {
        val now = event.timestamp
        samples.add(now, event.x, event.y, event.z)

        // Remove old samples that are outside the sliding window.
        while (
            samples.isNotEmpty() &&
                (now - samples.firstTimestamp() > config.sampleWindowDuration.inWholeNanoseconds)
        ) {
            samples.removeFirst()
        }
    }

    /**
     * Computes the confidence that the device is stationary.
     *
     * This function analyzes the variance of accelerometer readings over a window of samples. A
     * stationary device will have a constant acceleration vector (due to gravity), resulting in
     * very low variance. A moving or shaking device will exhibit high variance.
     *
     * The process is as follows:
     * 1. Calculate the mean and variance of the acceleration for each axis (x, y, z) across all
     *    samples.
     * 2. The total variance is compared against a series of thresholds:
     *     - If the variance on any single axis or the total variance is above
     *       [STATIONARY_ACCEL_VARIANCE_TH], the device is considered not stationary.
     *     - If the total variance is below [STATIONARY_ACCEL_VARIANCE_TH_HIGH_CONF], the device is
     *       considered stationary with high confidence.
     *     - If the total variance is below [STATIONARY_ACCEL_VARIANCE_TH_MED_CONF], the device is
     *       considered stationary with medium confidence.
     *     - Otherwise, it's considered stationary with low confidence.
     *
     * @param samples A list of [AccelSample] collected over a time window.
     * @param count The number of recent samples to evaluate.
     * @param outAvg The vector where the average acceleration is written.
     * @param outVariance The vector where the acceleration variance is written.
     * @return The stationary [ConfidenceLevel].
     */
    private fun computeStationaryConfidence(
        samples: AccelSampleBuffer,
        count: Int,
        outAvg: AccelVector,
        outVariance: AccelVector,
    ): ConfidenceLevel =
        tracer.traceSyncAndAsync({ "computeStationaryConfidence count=$count" }) {
            val actualCount = count.coerceAtMost(samples.size)

            sum.set(0f, 0f, 0f)
            sumOfSquares.set(0f, 0f, 0f)

            val action: (Float, Float, Float) -> Unit = { x, y, z ->
                temp.set(x, y, z)
                sum += temp
                sumOfSquares.addSquare(temp)
            }
            if (actualCount < samples.size) {
                samples.forEachRecent(actualCount, action)
            } else {
                samples.forEach(action)
            }

            outAvg.set(sum.x, sum.y, sum.z)
            outAvg /= actualCount

            outVariance.set(sumOfSquares.x, sumOfSquares.y, sumOfSquares.z)
            outVariance /= actualCount

            temp.set(outAvg.x, outAvg.y, outAvg.z)
            temp.componentwiseProductAssign(outAvg)
            outVariance -= temp

            val totalVariance = outVariance.sum()

            if (
                outVariance.anyComponentGreaterThan(STATIONARY_ACCEL_VARIANCE_TH) ||
                    totalVariance > STATIONARY_ACCEL_VARIANCE_TH
            ) {
                ConfidenceLevel.Negative(1.0f)
            } else if (totalVariance < STATIONARY_ACCEL_VARIANCE_TH_HIGH_CONF) {
                ConfidenceLevel.Positive(1.0f)
            } else {
                // Linearly interpolate confidence between high confidence and negative
                // thresholds.
                val confidence =
                    MathUtils.lerpInv(
                        STATIONARY_ACCEL_VARIANCE_TH,
                        STATIONARY_ACCEL_VARIANCE_TH_HIGH_CONF,
                        totalVariance,
                    )
                ConfidenceLevel.Positive(confidence)
            }
        }

    private fun calculateTiltAngle(zAcceleration: Float): Int {
        val normalizedZ = (zAcceleration / GRAVITY).toDouble().coerceIn(-1.0, 1.0)
        val angleRadians = Math.acos(normalizedZ)
        return Math.toDegrees(angleRadians).toInt()
    }

    // Computes the orientation of the device based on the average acceleration vector.
    private fun computeOrientation(avg: AccelVector): OrientationState {
        val absX = abs(avg.x)
        val absY = abs(avg.y)
        val absZ = abs(avg.z)

        // If the device is within a certain range of gravity along the Z-axis, it is considered
        // face up or face down.
        if (absZ > flatGravityMin && absZ < flatGravityMax) {
            return if (avg.z > 0) OrientationState.FACE_UP else OrientationState.FACE_DOWN
        }

        // If the device is generally face down, it cannot be postured
        if (avg.z < 0) {
            return OrientationState.NONE
        }

        // If the device is not face up or face down, it is considered postured if it is resting
        // on one of its edges.
        return if (absX < 1.0f && absY > uprightThresholdMin) {
            if (avg.y > 0) OrientationState.POSTURED_BOTTOM_EDGE
            else OrientationState.POSTURED_TOP_EDGE
        } else if (absY < 1.0f && absX > uprightThresholdMin) {
            if (avg.x > 0) OrientationState.POSTURED_LEFT_EDGE
            else OrientationState.POSTURED_RIGHT_EDGE
        } else {
            OrientationState.NONE
        }
    }

    companion object {
        private const val TAG = "PostureDetectionAlgorithm"
        private const val TRACK_GROUP_NAME = "posturing"

        const val POSTURE_DETECTION_FLAT_ANGLE_TH = "posture_detection_flat_angle_th"

        const val POSTURE_DETECTION_UPRIGHT_ANGLE_TH = "posture_detection_upright_angle_th"

        /**
         * The confidence threshold required to enter a stationary / orientation state. If the
         * confidence is greater than this, we may enter a postured state.
         */
        const val ENTER_CONFIDENCE_THRESHOLD = 0.8f

        /**
         * The confidence threshold required to exit a stationary / orientation state. If the
         * confidence is less than this, we may exit the postured state.
         */
        const val EXIT_CONFIDENCE_THRESHOLD = 0.5f

        /** Minimum number of samples required within the window to make a determination. */
        private const val MIN_SAMPLES = 10

        /** Number of latest samples to evaluate for early warning / maybe postured detection. */
        private const val LATEST_SAMPLES_COUNT = 5

        /**
         * Variance threshold for stationary detection. If the variance of acceleration exceeds
         * this, the device is considered to be moving. Based on `kStationaryAccelVarianceTh` in
         * `position_detector.h`.
         */
        private const val STATIONARY_ACCEL_VARIANCE_TH = 1.0f

        /** Variance threshold for high-confidence stationary state. */
        private const val STATIONARY_ACCEL_VARIANCE_TH_HIGH_CONF = 0.01f

        /** Approximate magnitude of Earth's gravity in m/s^2. */
        private const val GRAVITY = SensorManager.STANDARD_GRAVITY

        /** Tolerance for gravity values when judging flatness. */
        private const val GRAVITY_HW_TOLERANCE = 0.1f

        /** Minimum change in angle (degrees) required to log a new entry. */
        const val ANGLE_CHANGE_LOG_THRESHOLD = 5
    }
}

/**
 * A an inline class that wraps a [FloatArray] of size 3 to represent a 3D vector. This is used to
 * avoid allocating new objects in performance-critical code.
 */
@JvmInline
private value class AccelVector(private val values: FloatArray) {
    /** The x component of the vector. */
    var x: Float
        get() = values[0]
        set(value) {
            values[0] = value
        }

    /** The y component of the vector. */
    var y: Float
        get() = values[1]
        set(value) {
            values[1] = value
        }

    /** The z component of the vector. */
    var z: Float
        get() = values[2]
        set(value) {
            values[2] = value
        }

    /** The sum of the components of the vector. */
    fun sum(): Float = x + y + z

    /** Sets the components of the vector. */
    fun set(x: Float, y: Float, z: Float) {
        this.x = x
        this.y = y
        this.z = z
    }

    /** Adds another vector to this vector. */
    operator fun plusAssign(other: AccelVector) {
        x += other.x
        y += other.y
        z += other.z
    }

    /** Subtracts another vector from this vector. */
    operator fun minusAssign(other: AccelVector) {
        x -= other.x
        y -= other.y
        z -= other.z
    }

    /** Divides this vector by a scalar. */
    operator fun divAssign(scalar: Int) {
        x /= scalar
        y /= scalar
        z /= scalar
    }

    /** Performs a component-wise multiplication of this vector with another vector. */
    fun componentwiseProductAssign(other: AccelVector) {
        x *= other.x
        y *= other.y
        z *= other.z
    }

    /** Adds the square of another vector to this vector. */
    fun addSquare(other: AccelVector) {
        x += other.x * other.x
        y += other.y * other.y
        z += other.z * other.z
    }

    /** Returns a copy of this vector. */
    fun copy() = AccelVector(values.clone())

    /** Returns true if any component is greater than [threshold]. */
    fun anyComponentGreaterThan(threshold: Float): Boolean {
        return x > threshold || y > threshold || z > threshold
    }

    override fun toString(): String {
        return "($x, $y, $z)"
    }

    companion object {
        /** Returns a new vector with all components set to zero. */
        fun zero() = AccelVector(floatArrayOf(0f, 0f, 0f))
    }
}

/**
 * A ring buffer implementation for storing accelerometer samples using primitive arrays. This
 * prevents boxing overhead and object allocation during the hot path of sensor updates.
 */
private class AccelSampleBuffer(private val capacity: Int) {
    private val timestamps = LongArray(capacity)
    private val xValues = FloatArray(capacity)
    private val yValues = FloatArray(capacity)
    private val zValues = FloatArray(capacity)

    var size = 0
        private set

    private var head = 0

    fun add(timestamp: Long, x: Float, y: Float, z: Float) {
        if (size == capacity) {
            // Buffer full, overwrite oldest (head) and advance head
            head = (head + 1) % capacity
            size--
        }

        val tail = (head + size) % capacity
        timestamps[tail] = timestamp
        xValues[tail] = x
        yValues[tail] = y
        zValues[tail] = z
        size++
    }

    fun removeFirst() {
        if (size > 0) {
            head = (head + 1) % capacity
            size--
        }
    }

    fun firstTimestamp(): Long {
        return if (size > 0) timestamps[head] else 0L
    }

    fun clear() {
        size = 0
        head = 0
    }

    fun isNotEmpty() = size > 0

    inline fun forEach(action: (x: Float, y: Float, z: Float) -> Unit) {
        var current = head
        for (i in 0 until size) {
            action(xValues[current], yValues[current], zValues[current])
            current++
            if (current == capacity) {
                current = 0
            }
        }
    }

    inline fun forEachRecent(count: Int, action: (x: Float, y: Float, z: Float) -> Unit) {
        val n = count.coerceAtMost(size)
        var current = (head + size - n) % capacity
        if (current < 0) current += capacity
        for (i in 0 until n) {
            action(xValues[current], yValues[current], zValues[current])
            current++
            if (current == capacity) {
                current = 0
            }
        }
    }
}

/**
 * Contains logging information related to the device's position.
 *
 * @property orientation The orientation of the device.
 */
private data class PositionStateLogInfo(
    val positionState: PositionState,
    val orientation: OrientationState,
)

/** Represents the physical orientation of the device. */
private enum class OrientationState {
    /** The orientation could not be determined. */
    NONE,
    /** The device is lying flat on its back, screen facing up. */
    FACE_UP,
    /** The device is lying flat on its screen, screen facing down. */
    FACE_DOWN,
    /** The device is postured on its bottom edge. */
    POSTURED_BOTTOM_EDGE,
    /** The device is postured on its left edge. */
    POSTURED_LEFT_EDGE,
    /** The device is postured on its right edge. */
    POSTURED_RIGHT_EDGE,
    /** The device is postured on its top edge. */
    POSTURED_TOP_EDGE;

    fun isPosturedOrientation(): Boolean =
        when (this) {
            POSTURED_BOTTOM_EDGE,
            POSTURED_LEFT_EDGE,
            POSTURED_RIGHT_EDGE -> true
            else -> false
        }
}

/** Returns true if the state has changed enough to warrant logging a new entry. */
private fun PositionState.isRelativelyDifferentFrom(other: PositionState): Boolean {
    return isPostured != other.isPostured ||
        mayBePostured != other.mayBePostured ||
        stationary.isRelativelyDifferentFrom(other.stationary) ||
        postured.isRelativelyDifferentFrom(other.postured) ||
        angle.isRelativelyDifferentFrom(other.angle)
}

/** Returns true if the angle has changed enough to warrant logging a new entry. */
private fun DeviceAngle.isRelativelyDifferentFrom(other: DeviceAngle): Boolean {
    if (this.isValid != other.isValid) return true
    if (!this.isValid) return false
    return abs(this.degrees - other.degrees) >= PostureDetectionAlgorithm.ANGLE_CHANGE_LOG_THRESHOLD
}

/** Returns true if the confidence level is meaningfully different from [other]. */
private fun ConfidenceLevel.isRelativelyDifferentFrom(other: ConfidenceLevel): Boolean {
    return this is ConfidenceLevel.Positive != other is ConfidenceLevel.Positive ||
        abs(confidence - other.confidence) > 0.01f
}

/** Returns true if the stationary confidence level meets the enter/exit threshold */
private fun ConfidenceLevel.meetsThreshold(wasStationary: Boolean): Boolean {
    if (this !is ConfidenceLevel.Positive) return false
    val threshold =
        if (wasStationary) {
            PostureDetectionAlgorithm.EXIT_CONFIDENCE_THRESHOLD
        } else {
            PostureDetectionAlgorithm.ENTER_CONFIDENCE_THRESHOLD
        }
    return this.confidence >= threshold
}

/** Returns true if the debug info is meaningfully different from [other]. */
private fun PositionStateLogInfo.isRelativelyDifferentFrom(other: PositionStateLogInfo?): Boolean {
    return other == null ||
        orientation != other.orientation ||
        positionState.isRelativelyDifferentFrom(other.positionState)
}

/** Returns a simplified string representation of the confidence level for logging. */
private fun ConfidenceLevel.toLogString(): String {
    return "${this is ConfidenceLevel.Positive}($confidence)"
}

private val SensorEvent.x: Float
    get() = values[0]

private val SensorEvent.y: Float
    get() = values[1]

private val SensorEvent.z: Float
    get() = values[2]

private fun Int.cosine(): Float = cos(MathUtils.radians(this.toFloat()))

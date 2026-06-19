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

import android.provider.Settings
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import androidx.annotation.VisibleForTesting
import com.android.hardware.input.Flags.enableContextualCursorDesktopEntrypoints
import com.android.systemui.contextualcursor.data.model.GestureDetectionParameters
import com.android.systemui.contextualcursor.data.repository.GestureDetectionRepository
import com.android.systemui.cursorposition.data.model.CursorPosition
import com.android.systemui.cursorposition.domain.interactor.MultiDisplayCursorPositionInteractor
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.domain.interactor.DisplayWindowPropertiesInteractor
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import com.android.systemui.util.time.SystemClock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class GestureDetectionInteractor
@Inject
constructor(
    private val cursorInteractor: MultiDisplayCursorPositionInteractor,
    private val displayWindowPropertiesInteractor: DisplayWindowPropertiesInteractor,
    private val systemClock: SystemClock,
    @param:Background private val backgroundScope: CoroutineScope,
    private val repository: GestureDetectionRepository,
    secureSettingsRepository: SecureSettingsRepository,
) {
    // The detection algorithms currently implemented in this module.
    enum class DetectionVersion {
        // V2 detector: combination of binary checks on geometric thresholds.
        V2
    }

    // The interface that consumers of the wiggle gesture must provide to receive notifications.
    interface OnShakeGestureListener {
        /** Notifies that a shake gesture has been detected. */
        fun onShakeGestureDetected(displayId: Int, x: Float, y: Float)
    }

    // Listeners to notify once a gesture is detected.
    private val listeners = ConcurrentHashMap.newKeySet<OnShakeGestureListener>()

    // The background job continuously running wiggle detection on cursor positions.
    private var detectionJob: Job? = null

    // The sensitivity setting currently selected by the user.
    private val sensitivity =
        secureSettingsRepository
            .intSetting(Settings.Secure.CONTEXTUAL_CURSOR_SPEED, 1)
            .stateIn(scope = backgroundScope, started = SharingStarted.Eagerly, initialValue = 1)

    // Add a new listener to be notified when a wiggle is detected. If detection is not already
    // running then this action will start a new detection job.
    fun addShakeGestureListener(listener: OnShakeGestureListener) {
        val wasEmpty = listeners.isEmpty()
        listeners.add(listener)
        if (wasEmpty) {
            startDetection()
        }
    }

    // Remove the given listener. If there is no listeners after this, we stop the detection job.
    fun removeShakeGestureListener(listener: OnShakeGestureListener) {
        listeners.remove(listener)
        if (listeners.isEmpty()) stopDetection()
    }

    // Notify current listeners that a wiggle event has been detected at the given location.
    private fun notifyListeners(displayId: Int, x: Float, y: Float) {
        listeners.forEach { it.onShakeGestureDetected(displayId, x, y) }
    }

    // Stop the background detection job.
    private fun stopDetection() {
        detectionJob?.cancel()
        detectionJob = null
    }

    // Start the detection job in the background.
    private fun startDetection() {
        // If the gesture is disabled system-wide then do not start the detection.
        if (!enableContextualCursorDesktopEntrypoints()) {
            return
        }

        // If the detection is already running then do not start another.
        if (detectionJob != null) {
            Log.w(TAG, "startDetection is called when the detection is running.")
            return
        }

        detectionJob =
            backgroundScope.launch {
                launch { repository.syncWithDeviceConfig() }

                cursorInteractor.cursorPositions
                    .filterNotNull()
                    // When a new cursor position update arrives, tag it with the current time.
                    .map { pos: CursorPosition ->
                        TimedPosition(pos, systemClock.currentTimeMillis())
                    }
                    // Construct a sliding window with the new cursor position.
                    .scan(DetectionState()) { state, newTimedPosRaw ->
                        val currentTime = newTimedPosRaw.timestamp
                        val action = newTimedPosRaw.pos.action
                        val source = newTimedPosRaw.pos.source
                        val displayId = newTimedPosRaw.pos.displayId

                        // Clamp the window size to a hard limit to constrain memory usage.
                        val clampedWindowSizeMs =
                            min(getWindowSizeParameter(source), MAX_WINDOW_SIZE_MS)

                        // ignore_until is the timestamp when detection should start again.
                        var newIgnoreUntil = state.ignoreUntil

                        // Whether this cursor position is the first one after an IDLE period.
                        // If at least X milliseconds have elapsed between the last time we received
                        // a cursor update and now, then this position is considered the first after
                        // an IDLE.
                        val isIdleLongEnough =
                            state.lastPositionTime != 0L &&
                                currentTime - state.lastPositionTime >= getIdleThresholdParameter()

                        // If this position is the first after an IDLE state, then ignore the next
                        // window of events.
                        if (isIdleLongEnough) {
                            newIgnoreUntil =
                                max(newIgnoreUntil, currentTime + getIdleIgnoreForwardParameter())
                        }

                        // If this position is in conjunction with a click action release, then
                        // ignore the next 'post_click_ignore' milliseconds of events.
                        if (action == MotionEvent.ACTION_BUTTON_RELEASE) {
                            newIgnoreUntil =
                                max(newIgnoreUntil, currentTime + getPostClickIgnoreParameter())
                        }

                        // Calculate kinematics relative to the previous position.
                        val lastTimedPos = state.window.lastOrNull()
                        val newTimedPos =
                            processNewPosition(newTimedPosRaw.pos, currentTime, lastTimedPos)

                        // Update the sliding window and detection state.
                        val newWindow =
                            if (
                                CLICK_OR_DRAG_ACTIONS.contains(action) ||
                                    (currentTime < newIgnoreUntil)
                            ) {
                                // Clear the window. Return an empty window if:
                                // - The new cursor sample is from a click / drag action.
                                // - We are inside a time period where we should ignore samples.
                                emptyList()
                            } else if (
                                (source != state.lastPointingDevice) ||
                                    (displayId != state.lastDisplayId)
                            ) {
                                // Clear the window. Return a window with only the new sample if:
                                // - The new cursor sample is from a different pointing device.
                                // - The new cursor sample is from a different display.
                                listOf(newTimedPos)
                            } else {
                                // Otherwise, update the window: add the new sample and drop old
                                // ones.
                                (state.window.filter {
                                    currentTime - it.timestamp <= clampedWindowSizeMs
                                } + newTimedPos)
                            }

                        // Yield the updated detection state.
                        DetectionState(
                            lastPositionTime = currentTime,
                            ignoreUntil = newIgnoreUntil,
                            window = newWindow,
                            lastPointingDevice = source,
                            lastDisplayId = displayId,
                        )
                    }
                    // Detect whether a shaking event occurred in the window.
                    .map { state ->
                        val positions = state.window
                        if (isCursorShaking(positions, DetectionVersion.V2)) {
                            positions.last().pos
                        } else {
                            null
                        }
                    }
                    // De-duplicate states.
                    .distinctUntilChanged()
                    // Skip the state change if a cooldown is still in effect after the last shake,
                    // otherwise notify listeners.
                    .scan(CooldownState(0L, false)) { state, lastPosition ->
                        val currentTime = systemClock.currentTimeMillis()
                        if (
                            lastPosition != null &&
                                currentTime - state.lastShakeTime >= getCooldownParameter()
                        ) {
                            CooldownState(currentTime, true, lastPosition)
                        } else {
                            CooldownState(state.lastShakeTime, false, state.lastPosition)
                        }
                    }
                    .filter { it.isShaking }
                    .collect { state ->
                        state.lastPosition?.let { notifyListeners(it.displayId, it.x, it.y) }
                    }
            }
    }

    // Compute and cache geometry / kinematic values for the new cursor position relative to the
    // previous one in the window.
    fun processNewPosition(
        newCursorPos: CursorPosition,
        newTimestamp: Long,
        lastTimedPos: TimedPosition?,
    ): TimedPosition {
        // If there is no previous position in the window then there are no geometry to compute.
        if (lastTimedPos == null) {
            return TimedPosition(newCursorPos, newTimestamp)
        }

        // Use the current display density to convert pixels to DIP.
        val density = getDisplayDensity(newCursorPos.displayId)

        // The time difference between this position and the previous one in the window.
        val dt = newTimestamp - lastTimedPos.timestamp

        // The 2D segment between this position and the previous one.
        val (dx, dy, segmentLength) = computeDisplacement(newCursorPos, lastTimedPos, density)

        // The 2D velocity vector between this position and the previous one.
        val (vx, vy, vMag) = computeVelocity(dx, dy, dt)

        // The turn characteristics between 3 points: (previous-1, previous, this).
        // Computed from velocity vectors cached in the structure of the previous point and the
        // velocity vectors computed for this point.
        val isSharpTurn =
            computeTurnCharacteristics(
                vx,
                vy,
                vMag,
                segmentLength,
                dt,
                newCursorPos.source,
                lastTimedPos,
            )

        return TimedPosition(
            newCursorPos,
            newTimestamp,
            dx,
            dy,
            dt,
            segmentLength,
            vx,
            vy,
            vMag,
            isSharpTurn,
        )
    }

    // Compute the 2D displacement between 2 cursor positions.
    // We compute the displacement values in raw pixels first and then convert them to DIP
    // (device independent pixels).
    private fun computeDisplacement(
        newCursorPos: CursorPosition,
        lastTimedPos: TimedPosition,
        density: Float,
    ): Triple<Float, Float, Float> {
        val dx = (newCursorPos.x - lastTimedPos.pos.x) / density
        val dy = (newCursorPos.y - lastTimedPos.pos.y) / density
        val segmentLength = hypot(dx, dy)
        return Triple(dx, dy, segmentLength)
    }

    // Compute the instantaneous velocity vectors between 2 cursor positions, given the
    // displacements in DIP and time difference in milliseconds.
    private fun computeVelocity(dx: Float, dy: Float, dt: Long): Triple<Float, Float, Float> {
        var vx = 0.0f
        var vy = 0.0f
        var vMag = 0.0f
        if (dt > 0) {
            vx = dx / dt
            vy = dy / dt
            vMag = hypot(vx, vy)
        }
        return Triple(vx, vy, vMag)
    }

    // Compute the diagonal of the bounding box around the given points. Return the length of the
    // diagonal in DIP.
    // This is optionally used to bound the gesture to a local 2D area, and can be used on either
    // the full window or just the valid turning points (those where isSharpTurn equals true).
    private fun computeBoundingBoxDiagonal(positions: List<TimedPosition>, density: Float): Float {
        if (positions.isEmpty()) return 0f
        var minX = Float.MAX_VALUE
        var maxX = Float.MIN_VALUE
        var minY = Float.MAX_VALUE
        var maxY = Float.MIN_VALUE
        for (tp in positions) {
            val p = tp.pos
            if (p.x < minX) minX = p.x else if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y else if (p.y > maxY) maxY = p.y
        }
        return hypot(maxX - minX, maxY - minY) / density
    }

    // Compute the characteristics of a turn.
    // A turn is formed by 3 consecutive points: {p-2, p-1, p}. We compute the geometry of the
    // turn and decide whether the turn qualifies as a valid sharp turn.
    private fun computeTurnCharacteristics(
        vx: Float,
        vy: Float,
        vMag: Float,
        dMag: Float,
        dt: Long,
        inputDevice: Int,
        lastTimedPos: TimedPosition,
    ): Boolean {
        if (lastTimedPos.dt > 0L && dt > 0L) {
            val v0x = lastTimedPos.vx
            val v0y = lastTimedPos.vy
            val v0Mag = lastTimedPos.vMag
            val v1x = vx
            val v1y = vy
            val v1Mag = vMag

            val dot = v0x * v1x + v0y * v1y
            val magProduct = v0Mag * v1Mag

            if (magProduct > 0.0f) {
                // Use the dot product between the 2 velocity vectors to measure the angle of the
                // turn as a cosine value.
                // The cosine must be below a threshold because we want to accept very sharp
                // direction changes (close to 180 degrees reversals), and reject smooth drift.
                val cos = dot / magProduct
                val conditionAngle = cos <= getTurnCosParameter(inputDevice)
                if (!conditionAngle) return false

                // Use the min of the 2 vector magnitudes as the speed of the turn.
                // The speed of the turn must be above a threshold because we want to accept moving
                // wiggles and reject static stop-and-turn movements.
                // Note that this threshold is not the same as the peak speed over the window.
                val speed = min(v0Mag, v1Mag)
                val conditionTurnSpeed = speed >= getTurnSpeedParameter(inputDevice)
                if (!conditionTurnSpeed) return false

                // The segment lengths of each side of the turn must be above a threshold because
                // we want to reject small jitters such as those from hand tremors.
                val segmentLength0 = lastTimedPos.dMag
                val segmentLength1 = dMag
                val segmentThreshold = getTurnSegmentLengthParameter(inputDevice)
                val conditionSegmentLength =
                    (segmentLength0 >= segmentThreshold && segmentLength1 >= segmentThreshold)
                if (!conditionSegmentLength) return false

                return true // All validations passed
            }
        }
        return false // Bypassed checks default to false
    }

    @VisibleForTesting
    fun getDisplayDensity(displayId: Int): Float {
        // We use the current window density to translate thresholds from DIP to PX. If the cursor
        // movement spans multiple densities then we use the last value.
        return displayWindowPropertiesInteractor
            .getForBaseApplication(displayId)
            ?.context
            ?.resources
            ?.displayMetrics
            ?.density ?: 1f
    }

    /**
     * Computes the kinematic feature "g_path_length". This feature measures how well a cursor path
     * fits the definition of "a long but localized gesture." A path is long but localized if the
     * cursor traveled a relatively long distance compared to the size of the 2D bounding box around
     * it. In other words, the cursor moved a long distance but was not displaced very much from the
     * beginning of the path.
     *
     * Returns:
     * - The raw score for the feature: the difference between the path length and the specified
     *   minimum path length. If the box diagonal is specified, then it contributes to the score by
     *   penalizing large bounding boxes.
     */
    private fun computeFeaturePathLength(
        positions: List<TimedPosition>,
        minPathLengthDip: Int,
        maxBoundingBoxDip: Int?,
        density: Float,
    ): Float {
        // Sum up the distances between points in the window, cached in the positions themselves.
        var pathLengthDip = 0f
        for (i in 1 until positions.size) {
            pathLengthDip += positions[i].dMag
        }

        var score = 0.0f
        if (maxBoundingBoxDip != null) {
            // Calculate the diagonal of the bounding box around the path in this window.
            val boxDiagDip = computeBoundingBoxDiagonal(positions, density)

            // Reward the normalized path length for exceeding the min required length.
            // The path length is normalized with respect to its bounding box.
            score = pathLengthDip - boxDiagDip - minPathLengthDip

            // Penalize the score if the bounding box diagonal for exceeding the max threshold.
            if (boxDiagDip > maxBoundingBoxDip) {
                score -= BOUNDING_BOX_PENALTY * (boxDiagDip - maxBoundingBoxDip)
            }
        } else {
            score = pathLengthDip - minPathLengthDip
        }

        return score
    }

    /**
     * Computes the kinematic feature "g_peak_speed". This feature measures the margin by which the
     * max instantaneous speed observed in the window exceeds the threshold.
     *
     * Returns a pair of:
     * - The difference between the peak speed and the minimum required peak speed.
     */
    private fun computeFeaturePeakSpeed(
        positions: List<TimedPosition>,
        minPeakSpeedDipMs: Float,
    ): Float {
        // Get the max instantaneous speed in this window.
        val peakSpeed = if (positions.isEmpty()) 0.0f else positions.maxOf { it.vMag }

        // Margin difference above the minimum required peak speed.
        val diff = peakSpeed - minPeakSpeedDipMs

        return diff
    }

    /**
     * Computes the kinematic feature "g_sharp_turn". This feature measures how well the window
     * satisfies the requirement of "having many sharp & quick turns". A turn is sharp & quick if if
     * it meets certain conditions about turn characteristics. The window is scored on how frequent
     * such turns occur and how strong they are.
     *
     * Returns a score:
     * - If the turn frequency requirement is specified, the score is the difference between the
     *   actual frequency and the requirement. If the count is specified instead, the score is the
     *   difference between the actual number of sharp turns and the requirement. If neither is
     *   specified, then the requirement can't be satisfied and we return a negative score.
     */
    private fun computeFeatureSharpTurns(
        positions: List<TimedPosition>,
        minSharpTurnCount: Int?,
        minSharpTurnFrequency: Float?,
    ): Float {
        // Count sharp turns that occurred entirely in the window, i.e. both ends of the turn must
        // be in the window.
        // Note that p_i.isSharpTurn is determined by comparing two segments:
        // (p_{i-2} to p_{i-1}) and (p_{i-i} to p_i)
        // So we must drop the first 2 points when checking this flag.
        var sharpTurnCount = 0
        for (i in 2 until positions.size) {
            sharpTurnCount += if (positions[i].isSharpTurn) 1 else 0
        }

        if (minSharpTurnCount != null) {
            return (sharpTurnCount - minSharpTurnCount).toFloat()
        } else if (minSharpTurnFrequency != null) {
            val windowDuration = positions.last().timestamp - positions.first().timestamp
            val actualFrequency =
                if (windowDuration > 0) sharpTurnCount.toFloat() / windowDuration else 0f
            return actualFrequency - minSharpTurnFrequency
        } else {
            return -1f
        }
    }

    // Given a window of cursor positions with timestamps, determine whether a
    // shake-to-trigger event occurred within the window.
    private fun isCursorShaking(
        positions: List<TimedPosition>,
        detectionVersion: DetectionVersion = DetectionVersion.V2,
    ): Boolean {
        return when (detectionVersion) {
            DetectionVersion.V2 -> detectionV2(positions)
        }
    }

    private fun detectionV2(positions: List<TimedPosition>): Boolean {
        // detectionV2 requires there to be at least 2 samples in the window.
        // Additionally, we may choose to require a higher sample count as an optimization.
        if (positions.size < max(2, MIN_SAMPLE_COUNT_IN_WINDOW)) return false
        val inputDevice = positions.last().pos.source

        // Compute and score the Speed feature as pass / fail.
        // Check this feature first as it's the cheapest and can be used as an early gate.
        val diffSpeed = computeFeaturePeakSpeed(positions, getPeakSpeedParameter(inputDevice))
        val conditionSpeed = diffSpeed >= 0
        if (!conditionSpeed) return false

        // Use the pixels to DIP conversion ratio for the current display.
        val density = getDisplayDensity(positions.last().pos.displayId)

        // Compute and score the Length feature as pass / fail.
        val diffPath =
            computeFeaturePathLength(positions, getPathLengthParameter(inputDevice), null, density)
        val conditionPath = diffPath >= 0
        if (!conditionPath) return false

        // Compute and score the Turn feature as pass / fail.
        val diffTurn = computeFeatureSharpTurns(positions, getTurnCountParameter(inputDevice), null)
        val conditionTurn = diffTurn >= 0
        if (!conditionTurn) return false

        // If (and ONLY IF) the flag for logging feedback is enabled AND an event was detected,
        // then we log the cursor positions in this window to the system log for feedback
        // collection. The feedback flag is set to false by default, and we will only enable it
        // for specific cases.
        if (getLoggingForFeedbackParameter()) {
            val logString =
                positions.joinToString(separator = " ") {
                    "(${it.pos.x},${it.pos.y},${it.timestamp},source=${it.pos.source},display=${it.pos.displayId})"
                }
            Log.i(TAG, "Window Positions on Trigger: $logString")
        }
        return true
    }

    @VisibleForTesting
    fun getCurrentParametersForDevice(
        inputDevice: Int
    ): GestureDetectionParameters.V2LevelParameters =
        when (inputDevice) {
            InputDevice.SOURCE_MOUSE ->
                when (sensitivity.value) {
                    0 -> repository.parameters.v2.level0_mouse
                    1 -> repository.parameters.v2.level1_mouse
                    2 -> repository.parameters.v2.level2_mouse
                    3 -> repository.parameters.v2.level3_mouse
                    else -> repository.parameters.v2.level1_mouse
                }
            else ->
                when (sensitivity.value) {
                    0 -> repository.parameters.v2.level0
                    1 -> repository.parameters.v2.level1
                    2 -> repository.parameters.v2.level2
                    3 -> repository.parameters.v2.level3
                    else -> repository.parameters.v2.level1
                }
        }

    fun getLoggingForFeedbackParameter(): Boolean = repository.parameters.loggingForFeedback

    fun getCooldownParameter(): Long = repository.parameters.cooldownMs

    fun getPostClickIgnoreParameter(): Long = repository.parameters.postClickIgnoreMs

    fun getIdleThresholdParameter(): Long = repository.parameters.idleThresholdMs

    fun getIdleIgnoreForwardParameter(): Long = repository.parameters.idleIgnoreForwardMs

    fun getWindowSizeParameter(inputDevice: Int): Int =
        getCurrentParametersForDevice(inputDevice).windowSizeMs

    fun getPathLengthParameter(inputDevice: Int): Int =
        getCurrentParametersForDevice(inputDevice).minPathLengthDip

    fun getPeakSpeedParameter(inputDevice: Int): Float =
        getCurrentParametersForDevice(inputDevice).minPeakSpeedDipms

    fun getTurnCountParameter(inputDevice: Int): Int =
        getCurrentParametersForDevice(inputDevice).minTurnCount

    fun getTurnCosParameter(inputDevice: Int): Float =
        getCurrentParametersForDevice(inputDevice).maxTurnCosine

    fun getTurnSpeedParameter(inputDevice: Int): Float =
        getCurrentParametersForDevice(inputDevice).minTurnSpeedDipms

    fun getTurnSegmentLengthParameter(inputDevice: Int): Float =
        getCurrentParametersForDevice(inputDevice).minTurnSegmentLengthDip

    data class TimedPosition(
        // Cursor position with timestamp for when we queried the position from the repository.
        // The cursor positions are in raw pixels.
        val pos: CursorPosition,
        val timestamp: Long,

        // Cached intermediate kinematics relative to the previous cursor position in the list.
        // The kinematics are in device-independent pixels.
        val dx: Float = 0.0f, // Distance from previous point, x-component.
        val dy: Float = 0.0f, // Distance from previous point, y-component.
        val dt: Long = 0L, // Timelapse from previous point.
        val dMag: Float = 0.0f, // Distance (segment length) from previous point.
        val vx: Float = 0.0f, // Velocity vector from previous point to here, x-component.
        val vy: Float = 0.0f, // Velocity vector from previous point to here, y-component.
        val vMag: Float = 0.0f, // Magnitude of velocity vector from previous point to here.
        val isSharpTurn: Boolean = false, // Whether this point is the end of a sharp turn.
    )

    private data class DetectionState(
        val lastPositionTime: Long = 0L,
        val ignoreUntil: Long = 0L,

        // The current sliding window of cursor samples.
        val window: List<TimedPosition> = emptyList(),

        // The pointing device that produced the current positions in the window.
        val lastPointingDevice: Int = InputDevice.SOURCE_UNKNOWN,

        // The display ID that the current positions in the window are in.
        val lastDisplayId: Int = 0,
    )

    private data class CooldownState(
        val lastShakeTime: Long,
        val isShaking: Boolean,
        val lastPosition: CursorPosition? = null,
    )

    companion object {
        // Maximum cap on windowSizeMs to avoid overconsumption of memory.
        private const val MAX_WINDOW_SIZE_MS = 10_000

        // Maximum length of the diagonal of the bounding box around a cursor path.
        // It can be used to optionally penalize large cursor paths.
        private const val MAX_BOUNDING_BOX_DIAG_DIP = 350

        // Minimum number of samples in the window before detection is run.
        private const val MIN_SAMPLE_COUNT_IN_WINDOW = 3

        // A multiplicative factor to control how severely to penalize large cursor paths.
        private const val BOUNDING_BOX_PENALTY = 4.0f

        // The gain added to the minium path length threshold in DIP if using a mouse.
        private const val INPUT_GAIN_PATH_LENGTH_MOUSE = 20

        private const val TAG = "CtxCursorGesture"

        private val CLICK_OR_DRAG_ACTIONS =
            setOf(
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_BUTTON_PRESS,
                MotionEvent.ACTION_BUTTON_RELEASE,
            )
    }
}

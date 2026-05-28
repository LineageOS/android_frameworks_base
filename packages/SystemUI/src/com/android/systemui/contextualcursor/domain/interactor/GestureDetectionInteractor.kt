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
    private val secureSettingsRepository: SecureSettingsRepository,
) {
    enum class DetectionVersion {
        // V2 detector consist of if-then-else checks on hard thresholds.
        V2
        // TODO b/511878622 Add V3 detector.
        // V3 detector assigns scores to features and outputs an overall confidence score.
    }

    interface OnShakeGestureListener {
        /** Notifies that a shake gesture has been detected. */
        fun onShakeGestureDetected(displayId: Int, x: Float, y: Float)
    }

    private val listeners = ConcurrentHashMap.newKeySet<OnShakeGestureListener>()
    private var detectionJob: Job? = null

    private val sensitivity =
        secureSettingsRepository
            .intSetting(Settings.Secure.CONTEXTUAL_CURSOR_SPEED, 2)
            .stateIn(scope = backgroundScope, started = SharingStarted.Eagerly, initialValue = 2)

    fun addShakeGestureListener(listener: OnShakeGestureListener) {
        val wasEmpty = listeners.isEmpty()
        listeners.add(listener)
        if (wasEmpty) {
            startDetection()
        }
    }

    fun removeShakeGestureListener(listener: OnShakeGestureListener) {
        listeners.remove(listener)
        if (listeners.isEmpty()) stopDetection()
    }

    private fun startDetection() {
        if (!enableContextualCursorDesktopEntrypoints()) {
            return
        }

        if (detectionJob != null) {
            Log.w(TAG, "startDetection is called when the detection is running.")
            return
        }

        detectionJob =
            backgroundScope.launch {
                launch { repository.syncWithDeviceConfig() }

                cursorInteractor.cursorPositions
                    .filterNotNull()
                    .map { pos: CursorPosition ->
                        TimedPosition(pos, systemClock.currentTimeMillis())
                    }
                    // Construct a sliding window with the new position.
                    .scan(DetectionState()) { state, newTimedPosRaw ->
                        val currentTime = newTimedPosRaw.timestamp
                        val action = newTimedPosRaw.pos.action
                        val source = newTimedPosRaw.pos.source
                        val displayId = newTimedPosRaw.pos.displayId

                        val clampedWindowSizeMs =
                            min(currentLevelV2Parameters().windowSizeMs, MAX_WINDOW_SIZE_MS)

                        val isIdleLongEnough =
                            state.lastPositionTime != 0L &&
                                currentTime - state.lastPositionTime >= IDLE_THRESHOLD_MS

                        var newIgnoreUntil = state.ignoreUntil
                        if (isIdleLongEnough) {
                            newIgnoreUntil = max(newIgnoreUntil, currentTime + clampedWindowSizeMs)
                        }
                        if (action == MotionEvent.ACTION_BUTTON_RELEASE) {
                            newIgnoreUntil = max(newIgnoreUntil, currentTime + POST_CLICK_IGNORE_MS)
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
                            lastPosition != null && currentTime - state.lastShakeTime >= COOLDOWN_MS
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

    private fun stopDetection() {
        detectionJob?.cancel()
        detectionJob = null
    }

    private fun notifyListeners(displayId: Int, x: Float, y: Float) {
        listeners.forEach { it.onShakeGestureDetected(displayId, x, y) }
    }

    /** Pre-compute the kinematic effect of adding a new position to a window. */
    fun processNewPosition(
        newCursorPos: CursorPosition,
        newTimestamp: Long,
        lastTimedPos: TimedPosition?,
    ): TimedPosition {
        // If there is no previous point then use default values.
        if (lastTimedPos == null) {
            return TimedPosition(newCursorPos, newTimestamp)
        }

        // Use the pixels to DIP conversion ratio for the current display.
        val ratioPxToDp = getPxDipRatioForDisplay(newCursorPos.displayId)

        // Compute the raw kinematic values of position when it's added to the window.
        val dt = newTimestamp - lastTimedPos.timestamp
        val (dx, dy, segmentLength) = computeDisplacement(newCursorPos, lastTimedPos, ratioPxToDp)
        val (vx, vy, vMag) = computeVelocity(dx, dy, dt)
        val isSharpTurn = computeTurnCharacteristics(vx, vy, vMag, lastTimedPos, dt)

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

    /** Compute the displacement between two cursor positions in DIP. */
    private fun computeDisplacement(
        newCursorPos: CursorPosition,
        lastTimedPos: TimedPosition,
        ratioPxToDp: Float,
    ): Triple<Float, Float, Float> {
        val dx = (newCursorPos.x - lastTimedPos.pos.x) / ratioPxToDp
        val dy = (newCursorPos.y - lastTimedPos.pos.y) / ratioPxToDp
        val segmentLength = hypot(dx, dy)
        return Triple(dx, dy, segmentLength)
    }

    /** Compute the instantaneous velocity between 2 positions. */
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

    /** Compute the diagonal of the bounding box around a cursor path. */
    private fun computeBoundingBoxDiagonal(
        positions: List<TimedPosition>,
        ratioPxToDp: Float,
    ): Float {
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
        return hypot(maxX - minX, maxY - minY) / ratioPxToDp
    }

    /**
     * Compute the characteristics of a turn: how sharp and how fast it is. These characteristics
     * are used to assign a score to the turn for how close it is to an ideal turn in a wiggle
     * gesture.
     */
    private fun computeTurnCharacteristics(
        vx: Float,
        vy: Float,
        vMag: Float,
        lastTimedPos: TimedPosition,
        dt: Long,
    ): Boolean {
        var isSharpTurn = false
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
                // Use cos between the 2 vectors to measure the angle of the turn.
                val cos = dot / magProduct
                val parameters = currentLevelV2Parameters()
                val conditionAngle = cos <= parameters.maxTurnCosine

                // Use the min of the 2 vector magnitudes as the speed of the turn.
                // This speed threshold is not the same as the peak speed threshold over the window.
                val speed = min(v0Mag, v1Mag)
                val conditionTurnSpeed = speed >= MIN_TURN_SPEED_DIP_MS
                isSharpTurn = conditionAngle && conditionTurnSpeed
            }
        }
        return isSharpTurn
    }

    fun getPxDipRatioForDisplay(displayId: Int): Float {
        // We use the current window density to translate thresholds from DIP to PX. If the cursor
        // movement spans multiple densities then we use the last value.
        return displayWindowPropertiesInteractor
            .getForBaseApplication(displayId)
            ?.context
            ?.resources
            ?.displayMetrics
            ?.density
            ?.let { d -> 1 / d } ?: 1f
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
        ratioPxToDp: Float,
    ): Float {
        // Sum up the distances between points in the window, cached in the positions themselves.
        var pathLengthDip = 0f
        for (i in 1 until positions.size) {
            pathLengthDip += positions[i].dMag
        }

        var score = 0.0f
        if (maxBoundingBoxDip != null) {
            // Calculate the diagonal of the bounding box around the path in this window.
            val boxDiagDip = computeBoundingBoxDiagonal(positions, ratioPxToDp)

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
        val parameters = currentLevelV2Parameters()

        // detectionV2 requires there to be at least 2 samples in the window.
        // Additionally, we may choose to require a higher sample count as an optimization.
        if (positions.size < max(2, MIN_SAMPLE_COUNT_IN_WINDOW)) return false

        // Compute and score the Speed feature as pass / fail.
        // Check this feature first as it's the cheapest and can be used as an early gate.
        val diffSpeed = computeFeaturePeakSpeed(positions, parameters.minPeakSpeedDipms)
        val conditionSpeed = diffSpeed >= 0
        if (!conditionSpeed) return false

        // Use the pixels to DIP conversion ratio for the current display.
        val ratioPxToDp = getPxDipRatioForDisplay(positions.last().pos.displayId)

        // Compute and score the Length feature as pass / fail.
        val diffPath =
            computeFeaturePathLength(
                positions,
                getAdjustedLengthParameterForDevice(
                    positions.last().pos.source,
                    parameters.minPathLengthDip,
                ),
                null,
                ratioPxToDp,
            )
        val conditionPath = diffPath >= 0
        if (!conditionPath) return false

        // Compute and score the Turn feature as pass / fail.
        val diffTurn = computeFeatureSharpTurns(positions, parameters.minTurnCount, null)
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
    fun currentLevelV2Parameters(): GestureDetectionParameters.V2LevelParameters =
        when (sensitivity.value) {
            0 -> repository.parameters.v2.level0
            1 -> repository.parameters.v2.level1
            2 -> repository.parameters.v2.level2
            3 -> repository.parameters.v2.level3
            else -> repository.parameters.v2.level2
        }

    fun getLoggingForFeedbackParameter(): Boolean = repository.parameters.loggingForFeedback

    /** Adjust a length threshold parameter in DIP for the given pointing device. */
    fun getAdjustedLengthParameterForDevice(cursorPositionSource: Int, length: Int): Int {
        // If the pointing device is a mouse, then increase the threshold by a fixed gain.
        // Currently, the only parameter we change to adapt to different pointing devices is the
        // path length threshold. This is intentional as the effect of the pointing device on the
        // other parameters is not yet clear.
        val gain =
            if (cursorPositionSource == InputDevice.SOURCE_MOUSE) INPUT_GAIN_PATH_LENGTH_MOUSE
            else 0
        return length + gain
    }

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

    // TODO b/484184229 - Create flags for trigger parameters.
    companion object {
        // Cooldown between the last positive trigger event and next detection cycle.
        const val COOLDOWN_MS = 1000L

        // Idle threshold after which the first movement window is ignored.
        private const val IDLE_THRESHOLD_MS = 60_000L

        // Ignore window after a click release.
        private const val POST_CLICK_IGNORE_MS = 300L

        // Maximum cap on windowSizeMs to avoid overconsumption of memory.
        private const val MAX_WINDOW_SIZE_MS = 10_000

        // Maximum length of the diagonal of the bounding box around a cursor path.
        // It can be used to optionally penalize large cursor paths.
        private const val MAX_BOUNDING_BOX_DIAG_DIP = 350

        // Minimum number of samples in the window before detection is run.
        private const val MIN_SAMPLE_COUNT_IN_WINDOW = 3

        // Minimum speed when turning to be considered a sharp turn.
        // Set this to be very low as we want to accept slow turns but not complete stops.
        private const val MIN_TURN_SPEED_DIP_MS = 0.005f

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

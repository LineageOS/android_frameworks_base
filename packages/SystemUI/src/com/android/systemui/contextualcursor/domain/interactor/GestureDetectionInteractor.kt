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

import android.util.Log
import android.view.MotionEvent
import com.android.hardware.input.Flags.enableContextualCursorDesktopEntrypoints
import com.android.systemui.contextualcursor.data.repository.GestureDetectionRepository
import com.android.systemui.cursorposition.data.model.CursorPosition
import com.android.systemui.cursorposition.domain.interactor.MultiDisplayCursorPositionInteractor
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.domain.interactor.DisplayWindowPropertiesInteractor
import com.android.systemui.util.time.SystemClock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.time.TimeSource
import kotlin.time.measureTimedValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.launch

class GestureDetectionInteractor
@Inject
constructor(
    private val cursorInteractor: MultiDisplayCursorPositionInteractor,
    private val displayWindowPropertiesInteractor: DisplayWindowPropertiesInteractor,
    private val systemClock: SystemClock,
    @param:Background private val backgroundScope: CoroutineScope,
    private val repository: GestureDetectionRepository,
) {
    interface OnShakeGestureListener {
        /** Notifies that a shake gesture has been detected. */
        fun onShakeGestureDetected(displayId: Int, x: Float, y: Float)
    }

    private val listeners = ConcurrentHashMap.newKeySet<OnShakeGestureListener>()
    private var detectionJob: Job? = null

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
        if (DEBUG) Log.d(TAG, "Starting detection")

        if (!enableContextualCursorDesktopEntrypoints()) {
            return
        }

        if (detectionJob != null) {
            Log.w(TAG, "startDetection is called when the detection is running.")
            return
        }

        val timeSource = TimeSource.Monotonic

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
                        val (newState, duration) =
                            timeSource.measureTimedValue {
                                val currentTime = newTimedPosRaw.timestamp
                                val action = newTimedPosRaw.pos.action
                                val clampedWindowSizeMs =
                                    min(currentLevelV2Parameters().windowSizeMs, MAX_WINDOW_SIZE_MS)

                                val isIdleLongEnough =
                                    state.lastPositionTime != 0L &&
                                        currentTime - state.lastPositionTime >= IDLE_THRESHOLD_MS

                                var newIgnoreUntil = state.ignoreUntil
                                if (isIdleLongEnough) {
                                    newIgnoreUntil =
                                        max(newIgnoreUntil, currentTime + clampedWindowSizeMs)
                                }
                                if (action == MotionEvent.ACTION_BUTTON_RELEASE) {
                                    newIgnoreUntil =
                                        max(newIgnoreUntil, currentTime + POST_CLICK_IGNORE_MS)
                                }

                                // Calculate kinematics relative to the previous position.
                                val lastTimedPos = state.recentPositions.lastOrNull()
                                val newTimedPos =
                                    processNewPosition(
                                        newTimedPosRaw.pos,
                                        currentTime,
                                        lastTimedPos,
                                    )

                                val newRecentPositions =
                                    if (
                                        CLICK_OR_DRAG_ACTIONS.contains(action) ||
                                            currentTime < newIgnoreUntil
                                    ) {
                                        emptyList()
                                    } else {
                                        (state.recentPositions.filter {
                                            currentTime - it.timestamp <= clampedWindowSizeMs
                                        } + newTimedPos)
                                    }

                                DetectionState(
                                    lastPositionTime = currentTime,
                                    ignoreUntil = newIgnoreUntil,
                                    recentPositions = newRecentPositions,
                                )
                            }
                        if (DEBUG) Log.d(TAG, "Latency: window construction time: $duration")
                        newState
                    }
                    // Detect whether a shaking event occurred in the window.
                    .map { state ->
                        val (lastPosition, duration) =
                            timeSource.measureTimedValue {
                                val positions = state.recentPositions
                                if (isCursorShaking(positions)) positions.last().pos else null
                            }
                        if (DEBUG) Log.d(TAG, "Latency: detection time: $duration")
                        lastPosition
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

    // Compute kinematics between a new position and the previous one.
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
        if (DEBUG) Log.d(TAG, "px_to_dip_ratio $ratioPxToDp")

        // Compute distances for this segment (p_{i-1} to p_i).
        val dx = (newCursorPos.x - lastTimedPos.pos.x) / ratioPxToDp
        val dy = (newCursorPos.y - lastTimedPos.pos.y) / ratioPxToDp
        val dt = newTimestamp - lastTimedPos.timestamp
        val segmentLength = hypot(dx, dy)

        // Compute velocity for this segment (p_{i-1} to p_i).
        var vx = 0.0f
        var vy = 0.0f
        var vMag = 0.0f
        if (dt > 0) {
            vx = dx / dt
            vy = dy / dt
            vMag = hypot(vx, vy)
        }

        // If the previous segment (p_{i-2} to p_{i-1}) is non-zero then check whether there is a
        // sharp turn by comparing this section (p_{i-1} to p_i) with it.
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
                val conditionAngle = cos <= currentLevelV2Parameters().maxTurnCosine

                // Use the min of the 2 vector magnitudes as the speed of the turn.
                val speed = min(v0Mag, v1Mag)
                val conditionTurnSpeed = speed >= MIN_TURN_SPEED_DIP_MS
                isSharpTurn = conditionAngle && conditionTurnSpeed

                if (DEBUG) {
                    Log.d(
                        TAG,
                        "v0: ($v0x, $v0y), v1: ($v1x, $v1y), cos: $cos, speed: $speed, isSharp: $isSharpTurn",
                    )
                }
            }
        }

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

    // TODO b/484184229 - Improve trigger detection.
    // Given a window of cursor positions with timestamps, determine whether a
    // shake-to-trigger event occurred within the window.
    // See go/al-gpointer-wiggle-impl for the trigger conditions.
    private fun isCursorShaking(positions: List<TimedPosition>): Boolean {
        if (DEBUG) Log.d(TAG, "Window Start")
        if (DEBUG) Log.d(TAG, "Positions: $positions")

        // isCursorShaking requires there to be at least 2 samples in the window.
        // Additionally, we may choose to require a higher sample count as an optimization.
        if (positions.size < max(2, MIN_SAMPLE_COUNT_IN_WINDOW)) return false

        // Sum up the total path length using the pre-computed segment lengths.
        // Skip the first element because we only want segments formed by window members.
        val totalPathLength = positions.drop(1).sumOf { it.dMag.toDouble() }.toFloat()
        val conditionPath = totalPathLength >= MIN_PATH_LENGTH_DIP

        if (DEBUG) Log.d(TAG, "Path length: $totalPathLength, condition: $conditionPath")
        if (!conditionPath) return false

        // Find the peak instantaneous speed.
        val peakSpeed = positions.maxOf { it.vMag }
        val conditionSpeed = peakSpeed >= MIN_PEAK_SPEED_DIP_MS

        if (DEBUG) Log.d(TAG, "Peak speed: $peakSpeed, condition: $conditionSpeed")
        if (!conditionSpeed) return false

        // Count sharp turns that occurred entirely in the window, i.e. both ends of the turn must
        // be in the window.
        // Note that p_i.isSharpTurn is determined by comparing two segments:
        // (p_{i-2} to p_{i-1}) and (p_{i-i} to p_i)
        // So we must drop the first 2 points when checking this flag.
        val sharpTurnCount = positions.drop(2).count { it.isSharpTurn }
        val conditionTurn = sharpTurnCount >= currentLevelV2Parameters().minTurnCount

        if (DEBUG) Log.d(TAG, "Turn counts: $sharpTurnCount, condition: $conditionTurn")
        if (!conditionTurn) return false

        if (DEBUG) Log.d(TAG, "Shake condition: positive")
        return true
    }

    // TODO: b/511877695 - Read the current sensitivity setting value.
    private fun currentLevelV2Parameters() = repository.parameters.v2.level2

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
        val recentPositions: List<TimedPosition> = emptyList(),
    )

    private data class CooldownState(
        val lastShakeTime: Long,
        val isShaking: Boolean,
        val lastPosition: CursorPosition? = null,
    )

    // TODO b/484184229 - Create flags for trigger parameters.
    companion object {
        private const val MIN_SAMPLE_COUNT_IN_WINDOW = 3

        // Minium value for the peak speed over the window, in density independent units / ms.
        private const val MIN_PEAK_SPEED_DIP_MS = 0.2f

        // Total cursor path length traversed over the time window, in density independent units.
        private const val MIN_PATH_LENGTH_DIP = 40

        // Minimum speed when turning to be considered a sharp turn.
        private const val MIN_TURN_SPEED_DIP_MS = MIN_PEAK_SPEED_DIP_MS

        // Cooldown between the last positive trigger event and next detection cycle.
        const val COOLDOWN_MS = 1000L

        // Idle threshold after which the first movement window is ignored.
        private const val IDLE_THRESHOLD_MS = 60_000L

        // Ignore window after a click release.
        private const val POST_CLICK_IGNORE_MS = 300L

        // Maximum cap on windowSizeMs to avoid overconsumption of memory.
        private const val MAX_WINDOW_SIZE_MS = 10_000

        // Ensure log strings are only computed in debug.
        private const val DEBUG = false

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

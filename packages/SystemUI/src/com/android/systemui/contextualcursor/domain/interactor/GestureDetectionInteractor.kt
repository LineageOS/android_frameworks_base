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
) {
    interface OnShakeGestureListener {
        /** Notifies that a shake gesture has been detected. */
        fun onShakeGestureDetected(displayId: Int)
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
        if (DEBUG) Log.d(TAG, "Window size: $WINDOW_SIZE_MS")
        if (DEBUG) Log.d(TAG, "Num reverses: $MIN_SHARP_TURN_COUNT")
        if (DEBUG) Log.d(TAG, "Turn angle cos: $MAX_TURN_ANGLE_COS")
        if (DEBUG) Log.d(TAG, "Path length: $MIN_PATH_LENGTH_DP")
        if (DEBUG) Log.d(TAG, "Speed: $MIN_AVERAGE_SPEED_PXMS")

        if (!enableContextualCursorDesktopEntrypoints()) {
            return
        }

        if (detectionJob != null) {
            Log.w(TAG, "startDetection is called when the detection is running.")
            return
        }

        detectionJob =
            backgroundScope.launch {
                cursorInteractor.cursorPositions
                    .filterNotNull()
                    .map { pos: CursorPosition ->
                        TimedPosition(pos, systemClock.currentTimeMillis())
                    }
                    .scan(DetectionState()) { state, newTimedPos ->
                        val currentTime = newTimedPos.timestamp
                        val action = newTimedPos.pos.action

                        val isIdleLongEnough =
                            state.lastPositionTime != 0L &&
                                currentTime - state.lastPositionTime >= IDLE_THRESHOLD_MS

                        var newIgnoreUntil = state.ignoreUntil
                        if (isIdleLongEnough) {
                            newIgnoreUntil = max(newIgnoreUntil, currentTime + WINDOW_SIZE_MS)
                        }
                        if (action == MotionEvent.ACTION_BUTTON_RELEASE) {
                            newIgnoreUntil = max(newIgnoreUntil, currentTime + POST_CLICK_IGNORE_MS)
                        }

                        val newRecentPositions =
                            if (
                                CLICK_OR_DRAG_ACTIONS.contains(action) ||
                                    currentTime < newIgnoreUntil
                            ) {
                                emptyList()
                            } else {
                                (state.recentPositions.filter {
                                    currentTime - it.timestamp <= WINDOW_SIZE_MS
                                } + newTimedPos)
                            }

                        DetectionState(
                            lastPositionTime = currentTime,
                            ignoreUntil = newIgnoreUntil,
                            recentPositions = newRecentPositions,
                        )
                    }
                    .map { state ->
                        val positions = state.recentPositions
                        if (isCursorShaking(positions)) positions.last().pos.displayId else null
                    }
                    .distinctUntilChanged()
                    .scan(CooldownState(0L, false)) { state, displayId ->
                        val currentTime = systemClock.currentTimeMillis()
                        if (displayId != null && currentTime - state.lastShakeTime >= COOLDOWN_MS) {
                            CooldownState(currentTime, true, displayId)
                        } else {
                            CooldownState(state.lastShakeTime, false, state.displayId)
                        }
                    }
                    .filter { it.isShaking }
                    .collect { notifyListeners(it.displayId) }
            }
    }

    private fun stopDetection() {
        detectionJob?.cancel()
        detectionJob = null
    }

    private fun notifyListeners(displayId: Int) {
        listeners.forEach { it.onShakeGestureDetected(displayId) }
    }

    // TODO b/484184229 - Improve trigger detection.
    // Given a window of cursor positions with timestamps, determine whether a
    // shake-to-trigger event occurred within the window.
    // See go/al-gpointer-wiggle-impl for the trigger conditions.
    private fun isCursorShaking(positions: List<TimedPosition>): Boolean {
        if (DEBUG) Log.d(TAG, "Window Start")
        if (DEBUG) Log.d(TAG, "Positions: $positions")

        if (positions.size < MIN_SAMPLE_COUNT_IN_WINDOW) return false

        // Find the current window density. If the cursor spans multiple densities then it is the
        // value when this window trigger check is invoked, i.e. the last position.
        val windowProperties =
            displayWindowPropertiesInteractor.getForBaseApplication(positions.last().pos.displayId)
                ?: return false
        val windowDensity = windowProperties.windowManager.currentWindowMetrics.density

        // Input positions: p_i = (x_i, y_i, t_i)
        // Displacements: d_i = p_i - p_{i-1} = (dx_i, dy_i, dt_i)
        val displacements =
            positions.zipWithNext { p0, p1 ->
                Triple(p1.pos.x - p0.pos.x, p1.pos.y - p0.pos.y, p1.timestamp - p0.timestamp)
            }

        // Lengths of each displacement segment: m_i = |(dx_i, dy_i)|
        val magnitudes = displacements.map { d -> hypot(d.first, d.second) }

        // The cursor must have traced out a sufficiently long path.
        // total_path_length = sum(m_i)
        val totalPathLength = magnitudes.sum()
        val minPathLengthPx = MIN_PATH_LENGTH_DP * windowDensity
        val conditionPath = totalPathLength >= minPathLengthPx
        if (DEBUG) Log.d(TAG, "Total path length over window: $totalPathLength")
        if (DEBUG) Log.d(TAG, "Path length condition: $conditionPath")
        if (!conditionPath) return false

        // The average speed over the entire path must be sufficiently fast.
        // average_speed = total_path_length / total_time
        val totalTime = positions.last().timestamp - positions.first().timestamp
        val averageSpeed = totalPathLength / totalTime
        val conditionSpeed = averageSpeed >= MIN_AVERAGE_SPEED_PXMS
        if (DEBUG) Log.d(TAG, "Average speed over window: $averageSpeed")
        if (DEBUG) Log.d(TAG, "Speed condition: $conditionSpeed")
        if (!conditionSpeed) return false

        // Instantaneous velocity vectors: v_i = (dx_i / dt_i, dy_i / dt_i)
        val velocities =
            displacements.mapNotNull { d ->
                val dx = d.first
                val dy = d.second
                val dt = d.third

                if (dt > 0) {
                    Pair(dx / dt, dy / dt)
                } else {
                    null
                }
            }

        // To be considered a sufficiently sharp turn, the turn angle must be
        // below a threshold, and the speed must be sufficiently fast.
        val sharpTurns =
            velocities.zipWithNext { v0, v1 ->
                val v0x = v0.first
                val v0y = v0.second
                val v1x = v1.first
                val v1y = v1.second

                // Turn score between two consecutive velocity vectors is measured
                // by cosine of the angle between them.
                // turn_i = dot_i / (|v_{i-1}| * |v_i|)
                val dot = v0x * v1x + v0y * v1y
                val mag = hypot(v0x, v0y) * hypot(v1x, v1y)

                if (mag == 0f) {
                    // If the cursor came to a brief stop, don't consider this a turn.
                    false
                } else {
                    val cos = dot / mag
                    val conditionAngle = cos <= MAX_TURN_ANGLE_COS

                    // Speed of the turn is the minimum of the two velocity vectors.
                    // speed = min(|v_{i-1}|, |v_i|)
                    val speed = min(hypot(v0x, v0y), hypot(v1x, v1y))
                    val conditionSpeed = speed >= MIN_TURN_SPEED_PXMS

                    if (DEBUG) {
                        Log.d(TAG, "v0: ($v0x, $v0y)")
                        Log.d(TAG, "v1: ($v1x, $v1y)")
                        Log.d(TAG, "turn cos: $cos")
                        Log.d(TAG, "turn speed: $speed")
                        Log.d(TAG, "turn angle condition: $conditionAngle")
                        Log.d(TAG, "turn speed condition: $conditionSpeed")
                    }

                    conditionAngle && conditionSpeed
                }
            }

        // The number of sharp turns must be sufficiently high.
        val conditionTurn = sharpTurns.count { it } >= MIN_SHARP_TURN_COUNT
        if (DEBUG) Log.d(TAG, "Turn classification: $sharpTurns")
        if (DEBUG) Log.d(TAG, "Turn condition: $conditionTurn")
        if (!conditionTurn) return false

        if (DEBUG) Log.d(TAG, "Shake condition: positive")
        return true
    }

    private data class TimedPosition(val pos: CursorPosition, val timestamp: Long)

    private data class DetectionState(
        val lastPositionTime: Long = 0L,
        val ignoreUntil: Long = 0L,
        val recentPositions: List<TimedPosition> = emptyList(),
    )

    private data class CooldownState(
        val lastShakeTime: Long,
        val isShaking: Boolean,
        val displayId: Int = android.view.Display.DEFAULT_DISPLAY,
    )

    // TODO b/484184229 - Create flags for trigger parameters.
    companion object {
        private const val MIN_SAMPLE_COUNT_IN_WINDOW = 3

        // Size of the window in ms.
        private const val WINDOW_SIZE_MS = 600L

        // Average speed over the window.
        private const val MIN_AVERAGE_SPEED_PXMS = 0.1f

        // Total cursor path length traversed over the time window, in density independent units.
        private const val MIN_PATH_LENGTH_DP = 40

        // Min angle to be considered a sharp turn.
        // 1: same direction, 0: right angle, -1: opposite direction
        private const val MAX_TURN_ANGLE_COS = -0.1

        // Minimum speed when turning to be considered a sharp turn.
        private const val MIN_TURN_SPEED_PXMS = MIN_AVERAGE_SPEED_PXMS

        // Number of sufficiently sharp turns.
        private const val MIN_SHARP_TURN_COUNT = 3

        // Cooldown between the last positive trigger event and next detection cycle.
        const val COOLDOWN_MS = 1000L

        // Idle threshold after which the first movement window is ignored.
        private const val IDLE_THRESHOLD_MS = 60_000L

        // Ignore window after a click release.
        private const val POST_CLICK_IGNORE_MS = 300L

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

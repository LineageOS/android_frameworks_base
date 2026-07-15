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
import android.view.MotionEvent
import androidx.annotation.VisibleForTesting
import com.android.hardware.input.Flags.enableContextualCursorDesktopEntrypoints
import com.android.systemui.contextualcursor.data.repository.GestureDetectionRepository
import com.android.systemui.cursorposition.data.model.CursorPosition
import com.android.systemui.cursorposition.domain.interactor.MultiDisplayCursorPositionInteractor
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.domain.interactor.DisplayWindowPropertiesInteractor
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import com.android.systemui.util.time.SystemClock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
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
    // The interface that consumers of the gesture must provide to receive notifications.
    interface OnShakeGestureListener {
        /** Notifies that a shake gesture has been detected. */
        fun onShakeGestureDetected(displayId: Int, x: Float, y: Float)
    }

    // Interface for gesture detector implementations.
    interface Detector {
        /** Process a new cursor position. Returns true if a gesture is detected. */
        fun addSample(
            pos: CursorPosition,
            timestamp: Long,
            density: Float,
            inCooldownState: Boolean = false,
        ): Boolean

        /** Resets the detector state. */
        fun reset()
    }

    // Listeners to notify once a gesture is detected.
    private val listeners = ConcurrentHashMap.newKeySet<OnShakeGestureListener>()

    // The background job continuously running gesture detection on cursor positions.
    private var detectionJob: Job? = null

    // The sensitivity setting currently selected by the user.
    private val sensitivity =
        secureSettingsRepository
            .intSetting(Settings.Secure.CONTEXTUAL_CURSOR_SPEED, 1)
            .stateIn(scope = backgroundScope, started = SharingStarted.Eagerly, initialValue = 1)

    // Detectors are exposed as var and VisibleForTesting to allow injecting mocks in
    // GestureDetectionInteractorTest. This allows testing the interactor's harness logic
    // (cooldowns, ignore periods) independently of the complex gesture detection algorithms.
    @VisibleForTesting var detector: Detector = GestureDetectionState(repository, sensitivity)

    // Add a new listener to be notified when a gesture is detected. If detection is not already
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

    // Notify current listeners that a gesture event has been detected at the given location.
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

        detectionJob = backgroundScope.launch {
            launch { repository.syncWithDeviceConfig() }

            // Process cursor positions to detect shake gestures
            cursorInteractor.cursorPositions
                .filterNotNull()
                // State machine to handle windows, ignore periods, and detector sampling
                .scan(HarnessState()) { state, newPos ->
                    val currentTime = systemClock.currentTimeMillis()
                    val action = newPos.action

                    // Detect if cursor has been idle long enough to trigger a forward-looking
                    // ignore period.
                    val isIdleLongEnough =
                        state.lastPositionTime != 0L &&
                            currentTime - state.lastPositionTime >= getIdleThresholdParameter()

                    var newIgnoreUntil = state.ignoreUntil
                    if (isIdleLongEnough) {
                        newIgnoreUntil =
                            max(newIgnoreUntil, currentTime + getIdleIgnoreForwardParameter())
                    }
                    // Ignore gestures immediately following a click release.
                    if (action == MotionEvent.ACTION_BUTTON_RELEASE) {
                        newIgnoreUntil =
                            max(newIgnoreUntil, currentTime + getPostClickIgnoreParameter())
                    }

                    // Detect if the cursor jumped to a different display. Cross-display
                    // movements
                    // can look like sudden massive mouse jumps and might involve density
                    // changes,
                    // which can trick the detector.
                    val displayChanged =
                        state.lastDisplayId != null && state.lastDisplayId != newPos.displayId
                    val sourceChanged =
                        state.lastSource != null && state.lastSource != newPos.source

                    var triggered = false
                    // Fetch density only on display change or initial load.
                    val density =
                        if (displayChanged || state.lastDensity == null) {
                            getDisplayDensity(newPos.displayId)
                        } else {
                            state.lastDensity
                        }
                    val currentDetector = detector // Use the getter once per event

                    // Check if we are currently sitting in post-trigger cooldown blocking.
                    val inCooldownState = currentTime < state.cooldownUntil

                    // Reset detector during clicks/drags, ignore periods, display changes,
                    // or input device changes to avoid false positives from unnatural jumps
                    // or polluted history.
                    if (
                        CLICK_OR_DRAG_ACTIONS.contains(action) ||
                            (currentTime < newIgnoreUntil) ||
                            displayChanged ||
                            sourceChanged
                    ) {
                        currentDetector.reset()
                    } else {
                        // Forward cooldown status down pipeline; saves compute cycles by
                        // skipping
                        // heavy PCA computations while retaining geometric buffer warm
                        // flushing.
                        triggered =
                            currentDetector.addSample(newPos, currentTime, density, inCooldownState)
                    }

                    // Schedule next available emission milestone if successful traversal
                    // triggered.
                    var newCooldownUntil = state.cooldownUntil
                    if (triggered) {
                        newCooldownUntil = currentTime + getCooldownParameter()
                    }

                    HarnessState(
                        lastPositionTime = currentTime,
                        ignoreUntil = newIgnoreUntil,
                        cooldownUntil = newCooldownUntil,
                        triggeredPosition = if (triggered) newPos else null,
                        lastDisplayId = newPos.displayId,
                        lastDensity = density,
                        lastSource = newPos.source,
                    )
                }
                .map { it.triggeredPosition }
                .filterNotNull()
                .collect { pos ->
                    // Cooldown has already been gated beforehand inside processing stream
                    // invariants.
                    notifyListeners(pos.displayId, pos.x, pos.y)
                }
        }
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

    fun getCooldownParameter(): Long = repository.parameters.cooldownMs

    fun getPostClickIgnoreParameter(): Long = repository.parameters.postClickIgnoreMs

    fun getIdleThresholdParameter(): Long = repository.parameters.idleThresholdMs

    fun getIdleIgnoreForwardParameter(): Long = repository.parameters.idleIgnoreForwardMs

    private data class HarnessState(
        val lastPositionTime: Long = 0L,
        val ignoreUntil: Long = 0L,
        val cooldownUntil: Long = 0L,
        val triggeredPosition: CursorPosition? = null,
        val lastDisplayId: Int? = null,
        val lastDensity: Float? = null,
        val lastSource: Int? = null,
    )

    // CooldownState helper can be removed but keep classes definition to avoid breaking
    // dependencies if external referencing.
    private data class CooldownState(
        val lastShakeTime: Long,
        val isShaking: Boolean,
        val lastPosition: CursorPosition? = null,
    )

    companion object {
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

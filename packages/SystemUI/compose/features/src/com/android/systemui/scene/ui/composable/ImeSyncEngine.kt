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

package com.android.systemui.scene.ui.composable

import android.graphics.Insets
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.util.lerp

private const val TAG = "ImeSyncEngine"

/**
 * Core state machine for synchronizing IME window insets during transitions.
 *
 * @param imeController Platform adapter for controlling window insets, allows for testing.
 * @param progressCalculator Strategy for computing normalized progress fraction [0f, 1f].
 */
class ImeSyncEngine(
    private val imeController: ImeControllerAdapter,
    var progressCalculator: ProgressCalculator,
) : ImeControllerAdapter.ImeControlListener {

    fun interface ProgressCalculator {
        /**
         * Calculates the normalized IME absolute visibility progress fraction (0f = hidden, 1f =
         * shown).
         *
         * @param currentOffset Current element offset.
         * @param targetOffset Target element offset.
         * @return The computed absolute IME visibility progress fraction.
         */
        fun calculateProgress(currentOffset: Offset, targetOffset: Offset): Float
    }

    private val isDebug: Boolean = Log.isLoggable(TAG, Log.DEBUG)

    private inline fun logD(message: () -> String) {
        if (isDebug) {
            Log.d(TAG, message())
        }
    }

    /** Lifecycle states of the IME synchronization state machine. */
    enum class State {
        /** Engine is idle. No window insets animation is currently active. */
        IDLE,

        /**
         * Control of window insets has been requested via [ImeControllerAdapter.requestControl].
         * Awaiting platform callback [onReady].
         */
        REQUESTING_CONTROL,

        /**
         * Window insets controller is ready ([onReady] received). Insets and alpha are actively
         * synchronized on each frame tick via [onProgressUpdate].
         */
        SYNCING,

        /**
         * Transition has completed or target arrived. Awaiting platform cleanup via [onFinished] or
         * completing pending control on [onReady].
         */
        FINISHING,

        /**
         * Window insets control was cancelled by the system or user. Engine resets to [IDLE] on the
         * next lifecycle event or new transition.
         */
        CANCELLED,
    }

    /** Current state of the sync engine. */
    @VisibleForTesting
    var state: State = State.IDLE
        private set

    /** Snapshot of animation state parameters buffered prior to [State.SYNCING]. */
    private data class PendingState(
        val targetImeShown: Boolean = false,
        val fraction: Float = 0f,
        val alpha: Float = 1f,
    )

    private var pendingState: PendingState = PendingState()

    private val insetsInterpolator = CachingInsetsInterpolator()

    private fun updateState(newState: State) {
        if (state != newState) {
            logD { "State changed: $state -> $newState" }
            state = newState
        }
    }

    /**
     * Called when a transition starts or updates its target direction.
     *
     * @param targetShown true if transitioning to show the IME, or false if exiting.
     * @param isImeCurrentlyVisible if the IME is currently physically/logically visible.
     */
    fun onTransitionStarted(targetShown: Boolean, isImeCurrentlyVisible: Boolean) {
        logD {
            "onTransitionStarted: targetShown=$targetShown, " +
                "isImeCurrentlyVisible=$isImeCurrentlyVisible, state=$state"
        }
        when (state) {
            State.FINISHING -> {
                // Cancel previous transition before starting a new one
                imeController.cancel()
                requestControlForTransition(targetShown, isImeCurrentlyVisible)
            }

            State.IDLE,
            State.CANCELLED -> {
                requestControlForTransition(targetShown, isImeCurrentlyVisible)
            }

            State.REQUESTING_CONTROL,
            State.SYNCING -> {
                // Update in case swipe direction reverses while syncing.
                resetPendingState(targetShown)
            }
        }
    }

    private fun requestControlForTransition(targetShown: Boolean, isImeCurrentlyVisible: Boolean) {
        // Guard against re-showing IME if user manually hid it
        if (!targetShown && !isImeCurrentlyVisible) {
            updateState(State.IDLE)
            return
        }

        resetPendingState(targetShown)
        updateState(State.REQUESTING_CONTROL)
        imeController.requestControl(this)
    }

    private fun resetPendingState(targetShown: Boolean) {
        pendingState =
            PendingState(
                targetImeShown = targetShown,
                alpha = 1f,
                // Start at 1f if closing the IME, otherwise start at 0f
                fraction = if (targetShown) 0f else 1f,
            )
    }

    /**
     * Call during a transition to calculate and drive window insets animation.
     *
     * @param currentOffset Current element offset.
     * @param targetOffset Target element offset.
     * @param alpha Current element alpha.
     */
    fun onProgressUpdate(currentOffset: Offset, targetOffset: Offset, alpha: Float) {
        if (!currentOffset.isSpecified || !targetOffset.isSpecified) {
            Log.w(
                TAG,
                "Ignoring transition progress due to unspecified offsets " +
                    "(currentOffset: $currentOffset, targetOffset: $targetOffset)",
            )
            return
        }

        val fraction =
            progressCalculator.calculateProgress(currentOffset, targetOffset).sanitizeFraction()
        val sanitizedAlpha = alpha.sanitizeFraction()
        pendingState = pendingState.copy(fraction = fraction, alpha = sanitizedAlpha)

        logD {
            "onProgressUpdate: fraction=${pendingState.fraction}, " +
                "alpha=${pendingState.alpha}, state=$state"
        }

        if (state == State.SYNCING) {
            applyInsetsAndAlpha(pendingState.fraction, pendingState.alpha)
        }
    }

    override fun onReady(adapter: ImeControllerAdapter) {
        logD { "onReady: state=$state" }
        when (state) {
            State.REQUESTING_CONTROL -> {
                updateState(State.SYNCING)
                applyInsetsAndAlpha(pendingState.fraction, pendingState.alpha)
            }

            State.FINISHING,
            State.IDLE -> {
                // Transition finished before onReady arrived; complete IME control immediately
                imeController.finish(pendingState.targetImeShown)
                updateState(State.IDLE)
            }

            State.CANCELLED -> {
                // System cancelled insets control prior to onReady arrival; cancel controller
                // safely
                imeController.cancel()
                updateState(State.IDLE)
            }

            State.SYNCING -> {
                /* Already active */
            }
        }
    }

    private fun applyInsetsAndAlpha(fraction: Float, alpha: Float) {
        if (!imeController.isReady) {
            return
        }

        val shownInsets = imeController.shownStateInsets
        val hiddenInsets = imeController.hiddenStateInsets

        val interpolatedInsets =
            insetsInterpolator.calculate(
                start = hiddenInsets,
                stop = shownInsets,
                fraction = fraction,
            )

        logD {
            "applyInsetsAndAlpha: shownInsets=$shownInsets, hiddenInsets=$hiddenInsets, " +
                "fraction=$fraction, alpha=$alpha, insets=$interpolatedInsets"
        }

        imeController.setInsetsAndAlpha(interpolatedInsets, alpha, fraction)
    }

    /**
     * Call when a transition finishes or arrives at its final idle state.
     *
     * @param targetShown true if the IME should be shown.
     */
    fun onTransitionFinished(targetShown: Boolean) {
        logD { "onTransitionFinished: targetShown=$targetShown, state=$state" }
        when (state) {
            State.SYNCING -> {
                updateState(State.FINISHING)
                imeController.finish(targetShown)
                updateState(State.IDLE)
            }

            State.REQUESTING_CONTROL -> {
                // onReady hasn't triggered yet, but store whether the IME should be shown
                // or not when it does.
                pendingState = pendingState.copy(targetImeShown = targetShown)
                updateState(State.FINISHING)
            }

            State.CANCELLED -> {
                updateState(State.IDLE)
            }

            State.IDLE,
            State.FINISHING -> {
                // No action needed
            }
        }
    }

    override fun onFinished() {
        logD { "onFinished: state=$state" }
        updateState(State.IDLE)
    }

    override fun onCancelled() {
        logD { "onCancelled: state=$state" }
        updateState(State.CANCELLED)
    }

    /** Cleans up active controllers when node detaches. */
    fun detach() {
        logD { "detach: state=$state" }
        if (state != State.IDLE && state != State.CANCELLED) {
            imeController.cancel()
        }
        updateState(State.IDLE)
    }
}

/** Sanitize float progress and alpha values to valid fraction bounds [0f, 1f] handling NaNs. */
private fun Float.sanitizeFraction(): Float =
    if (isNaN()) {
        0f
    } else {
        coerceIn(0f, 1f)
    }

/**
 * Encapsulates allocation-free linear interpolation of [Insets] across animation frames, reusing
 * cached [Insets] instances when integer pixel values are unchanged to prevent per-frame garbage.
 */
private class CachingInsetsInterpolator {
    private var lastLeft = -1
    private var lastTop = -1
    private var lastRight = -1
    private var lastBottom = -1
    private var cachedInsets: Insets = Insets.NONE

    /**
     * Linearly interpolates [start] and [stop] insets using pre-sanitized [fraction], reusing
     * [cachedInsets] if the computed integer bounds have not changed.
     */
    fun calculate(start: Insets, stop: Insets, fraction: Float): Insets {
        val left = lerp(start.left, stop.left, fraction)
        val top = lerp(start.top, stop.top, fraction)
        val right = lerp(start.right, stop.right, fraction)
        val bottom = lerp(start.bottom, stop.bottom, fraction)

        if (left == lastLeft && top == lastTop && right == lastRight && bottom == lastBottom) {
            return cachedInsets
        }

        lastLeft = left
        lastTop = top
        lastRight = right
        lastBottom = bottom
        cachedInsets = Insets.of(left, top, right, bottom)
        return cachedInsets
    }
}

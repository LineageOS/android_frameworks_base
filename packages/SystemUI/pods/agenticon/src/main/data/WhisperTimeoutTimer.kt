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

package com.android.systemui.agenticon.data

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine

/** Semantic state representing the visibility lifecycle of a whisper. */
enum class WhisperTimerState {
    /** The whisper is active and unsuppressed, meaning it should be shown on screen. */
    ACTIVE_AND_SHOWING,

    /** The whisper is active but currently suppressed (e.g. by privacy chips). */
    ACTIVE_BUT_SUPPRESSED,

    /** No whisper timer is currently active. */
    NONE,
}

/**
 * Manages the timing, suppression tracking, duration extension, and lifecycle completion for agent
 * whisper overlays.
 *
 * Suppression rules:
 * - When a whisper is suppressed, the scene transitions to resting (or icon).
 * - If unsuppressed with less than 1 second remaining from when suppression began, the whisper is
 *   dropped immediately.
 * - If unsuppressed with >= 1 second remaining, duration is extended by the original duration,
 *   capped at a maximum of `originalDuration * 2`.
 * - If suppressed continuously past `originalDuration * 2` or past duration timeout while
 *   suppressed, the whisper expires without being shown.
 */
class WhisperTimeoutTimer(private val timeSource: TimeSource) {
    private data class InternalTimer(
        val startedAt: TimeMark,
        val originalDuration: Duration,
        var currentDuration: Duration = originalDuration,
        var remainingDurationWhenSuppressed: Duration = originalDuration,
        var wasShown: Boolean = false,
        val result: CompletableDeferred<Boolean> = CompletableDeferred(),
    ) {
        val maxDuration: Duration
            get() = originalDuration * 2

        val elapsed: Duration
            get() = startedAt.elapsedNow()

        val remaining: Duration
            get() = currentDuration - elapsed
    }

    private val activeTimer = MutableStateFlow<InternalTimer?>(null)
    private val _timerState = MutableStateFlow(WhisperTimerState.NONE)

    /** Observable flow representing the current semantic display state of the whisper timer. */
    val timerState: StateFlow<WhisperTimerState> = _timerState.asStateFlow()

    /** Whether a whisper timer is currently active. */
    val isActive: Boolean
        get() = activeTimer.value != null

    /**
     * Whether the whisper associated with the currently active timer has been shown at least once.
     */
    val wasWhisperShown: Boolean
        get() = activeTimer.value?.wasShown == true

    /**
     * Starts tracking timer expiration and suppression state flows within the calling coroutine
     * scope.
     */
    suspend fun track(isWhisperSuppressedFlow: Flow<Boolean>) {
        var wasSuppressed = false

        combine(activeTimer, isWhisperSuppressedFlow) { timer, isSuppressed ->
                Pair(timer, isSuppressed)
            }
            .collectLatest { (timer, isSuppressed) ->
                if (timer == null) {
                    _timerState.value = WhisperTimerState.NONE
                    wasSuppressed = isSuppressed
                    return@collectLatest
                }

                if (isSuppressed) {
                    wasSuppressed = true
                    handleSuppressedState(timer)
                } else {
                    val hadBeenSuppressed = wasSuppressed
                    wasSuppressed = false
                    if (hadBeenSuppressed) {
                        handleUnsuppression(timer)
                    } else {
                        handleShowingState(timer)
                    }
                }
                finalizeTimer(timer)
            }
    }

    /**
     * Starts a new timer for a whisper of the given [duration].
     *
     * Completes any existing in-flight timer with its current `wasShown` state and returns a
     * [Deferred] that will resolve with whether this newly started whisper was ever shown.
     */
    fun startTimerForWhisper(duration: Duration): Deferred<Boolean> {
        val oldTimer = activeTimer.value
        val newTimer = InternalTimer(startedAt = timeSource.markNow(), originalDuration = duration)
        activeTimer.value = newTimer
        oldTimer?.let { it.result.complete(it.wasShown) }
        return newTimer.result
    }

    /**
     * Cancels the current timer, resolving its completion result with whether it was shown and
     * resetting the timer state to [WhisperTimerState.NONE].
     */
    fun cancelCurrentTimer() {
        val timer = activeTimer.value
        if (timer != null) {
            activeTimer.value = null
            timer.result.complete(timer.wasShown)
            _timerState.value = WhisperTimerState.NONE
        }
    }

    /**
     * Suspends until the currently active timer finishes, or returns immediately if none is active.
     */
    suspend fun awaitCurrentTimer() {
        activeTimer.value?.result?.await()
    }

    private suspend fun handleSuppressedState(timer: InternalTimer) {
        timer.remainingDurationWhenSuppressed = timer.remaining
        _timerState.value = WhisperTimerState.ACTIVE_BUT_SUPPRESSED
        val timeToWait = minOf(timer.originalDuration, timer.maxDuration - timer.elapsed)
        timeToWait.delay()
    }

    private suspend fun handleUnsuppression(timer: InternalTimer) {
        if (shouldDropOnUnsuppression(timer)) {
            return
        }

        val proposedDuration = timer.elapsed + timer.originalDuration
        timer.currentDuration = minOf(proposedDuration, timer.maxDuration)
        timer.wasShown = true
        _timerState.value = WhisperTimerState.ACTIVE_AND_SHOWING

        timer.remaining.delay()
    }

    private suspend fun handleShowingState(timer: InternalTimer) {
        timer.wasShown = true
        _timerState.value = WhisperTimerState.ACTIVE_AND_SHOWING

        timer.remaining.delay()
    }

    private suspend fun Duration.delay() {
        if (this > Duration.ZERO) {
            delay(this)
        }
    }

    private fun shouldDropOnUnsuppression(timer: InternalTimer): Boolean =
        timer.remainingDurationWhenSuppressed < 1.seconds || timer.elapsed >= timer.maxDuration

    private fun finalizeTimer(timer: InternalTimer) {
        if (activeTimer.value === timer) {
            activeTimer.value = null
            timer.result.complete(timer.wasShown)
            _timerState.value = WhisperTimerState.NONE
        }
    }
}

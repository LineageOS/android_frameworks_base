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

package com.android.systemui.agenticon.domain.interactor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.data.WhisperTimeoutTimer
import com.android.systemui.agenticon.data.WhisperTimerState
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.android.systemui.util.time.timeSource
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class WhisperTimeoutTimerTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val underTest = WhisperTimeoutTimer(timeSource = kosmos.timeSource)

    private val isSuppressedFlow = MutableStateFlow(false)

    @Before
    fun setUp() {
        kosmos.backgroundScope.launch { underTest.track(isSuppressedFlow) }
    }

    @Test
    fun startTimerForWhisper_setsIsActiveToTrue() = kosmos.runTest {
        underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        assertThat(underTest.isActive).isTrue()
        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.ACTIVE_AND_SHOWING)
        assertThat(underTest.wasWhisperShown).isTrue()
    }

    @Test
    fun wasWhisperShown_reflectsWhetherTimerWasEverShown() = kosmos.runTest {
        // Starts suppressed
        isSuppressedFlow.value = true
        underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        assertThat(underTest.wasWhisperShown).isFalse()

        // Becomes unsuppressed -> shown
        isSuppressedFlow.value = false
        runCurrent()

        assertThat(underTest.wasWhisperShown).isTrue()

        // Becomes suppressed again -> remains true
        isSuppressedFlow.value = true
        runCurrent()

        assertThat(underTest.wasWhisperShown).isTrue()
    }

    @Test
    fun timerExpires_returnsWasShownTrueAndSetsStateToNone() = kosmos.runTest {
        val deferred = underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.ACTIVE_AND_SHOWING)

        advanceTimeBy(6.seconds)
        runCurrent()

        assertThat(underTest.isActive).isFalse()
        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.NONE)
        assertThat(deferred.isCompleted).isTrue()
        assertThat(deferred.await()).isTrue()
    }

    @Test
    fun cancelCurrentTimer_wasShowing_completesWithTrue() = kosmos.runTest {
        val deferred = underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        assertThat(underTest.isActive).isTrue()
        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.ACTIVE_AND_SHOWING)

        underTest.cancelCurrentTimer()
        runCurrent()

        assertThat(underTest.isActive).isFalse()
        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.NONE)
        assertThat(deferred.isCompleted).isTrue()
        assertThat(deferred.await()).isTrue()
    }

    @Test
    fun cancelCurrentTimer_suppressed_completesWithFalse() = kosmos.runTest {
        isSuppressedFlow.value = true
        val deferred = underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        assertThat(underTest.isActive).isTrue()
        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.ACTIVE_BUT_SUPPRESSED)

        underTest.cancelCurrentTimer()
        runCurrent()

        assertThat(underTest.isActive).isFalse()
        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.NONE)
        assertThat(deferred.isCompleted).isTrue()
        assertThat(deferred.await()).isFalse()
    }

    @Test
    fun newTimerStarted_completesPreviousTimer() = kosmos.runTest {
        val firstDeferred = underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        val secondDeferred = underTest.startTimerForWhisper(3.seconds)
        runCurrent()

        assertThat(firstDeferred.isCompleted).isTrue()
        assertThat(firstDeferred.await()).isTrue()
        assertThat(secondDeferred.isCompleted).isFalse()
        assertThat(underTest.isActive).isTrue()
    }

    @Test
    fun suppressed_setsStateToActiveButSuppressed() = kosmos.runTest {
        underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        isSuppressedFlow.value = true
        runCurrent()

        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.ACTIVE_BUT_SUPPRESSED)
    }

    @Test
    fun suppressedEntireDuration_returnsWasShownFalse() = kosmos.runTest {
        isSuppressedFlow.value = true
        val deferred = underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.ACTIVE_BUT_SUPPRESSED)

        advanceTimeBy(6.seconds)
        runCurrent()

        assertThat(underTest.isActive).isFalse()
        assertThat(deferred.isCompleted).isTrue()
        assertThat(deferred.await()).isFalse()
    }

    @Test
    fun startsSuppressed_becomesUnsuppressed_returnsWasShownTrue() = kosmos.runTest {
        isSuppressedFlow.value = true
        val deferred = underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.ACTIVE_BUT_SUPPRESSED)

        // 2 seconds in, unsuppress
        advanceTimeBy(2.seconds)
        runCurrent()
        isSuppressedFlow.value = false
        runCurrent()

        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.ACTIVE_AND_SHOWING)

        // Wait until expiration (shows for 5s, total elapsed 7s)
        advanceTimeBy(6.seconds)
        runCurrent()

        assertThat(underTest.isActive).isFalse()
        assertThat(deferred.isCompleted).isTrue()
        assertThat(deferred.await()).isTrue()
    }

    @Test
    fun unsuppressedWithLessThanOneSecondRemaining_dropsWhisperImmediately() = kosmos.runTest {
        val deferred = underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        // Show for 4.2 seconds
        advanceTimeBy(4200.milliseconds)
        runCurrent()

        // Suppress
        isSuppressedFlow.value = true
        runCurrent()
        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.ACTIVE_BUT_SUPPRESSED)

        // Unsuppress at 4.5s (remainingWhenSuppressed = 0.8s < 1s)
        advanceTimeBy(300.milliseconds)
        runCurrent()
        isSuppressedFlow.value = false
        runCurrent()

        assertThat(underTest.isActive).isFalse()
        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.NONE)
        assertThat(deferred.isCompleted).isTrue()
        assertThat(deferred.await()).isTrue()
    }

    @Test
    fun unsuppressedWithExtension_cappedAtMaxDuration() = kosmos.runTest {
        val deferred = underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        // Show for 2 seconds (remainingWhenSuppressed = 3s)
        advanceTimeBy(2.seconds)
        runCurrent()

        // Suppress for 4 seconds (elapsed = 6s)
        isSuppressedFlow.value = true
        runCurrent()
        advanceTimeBy(4.seconds)
        runCurrent()

        // Unsuppress at elapsed = 6s. Extension proposed 6s + 5s = 11s, capped at 10s.
        isSuppressedFlow.value = false
        runCurrent()
        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.ACTIVE_AND_SHOWING)

        // At elapsed = 8s (2s after unsuppression), still active
        advanceTimeBy(2.seconds)
        runCurrent()
        assertThat(underTest.isActive).isTrue()

        // At elapsed = 10.5s (4.5s after unsuppression), expired at maxDuration
        advanceTimeBy(2500.milliseconds)
        runCurrent()
        assertThat(underTest.isActive).isFalse()
        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.NONE)
        assertThat(deferred.isCompleted).isTrue()
        assertThat(deferred.await()).isTrue()
    }

    @Test
    fun suppressedAfterShowing_expiresWhileSuppressed_returnsWasShownTrue() = kosmos.runTest {
        val deferred = underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        advanceTimeBy(1.seconds)
        runCurrent()

        isSuppressedFlow.value = true
        runCurrent()
        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.ACTIVE_BUT_SUPPRESSED)

        advanceTimeBy(6.seconds)
        runCurrent()

        assertThat(underTest.isActive).isFalse()
        assertThat(underTest.timerState.value).isEqualTo(WhisperTimerState.NONE)
        assertThat(deferred.isCompleted).isTrue()
        assertThat(deferred.await()).isTrue()
    }

    @Test
    fun awaitCurrentTimer_waitsForCompletion() = kosmos.runTest {
        underTest.startTimerForWhisper(5.seconds)
        runCurrent()

        var finished = false
        backgroundScope.launch {
            underTest.awaitCurrentTimer()
            finished = true
        }
        runCurrent()
        assertThat(finished).isFalse()

        advanceTimeBy(6.seconds)
        runCurrent()
        assertThat(finished).isTrue()
    }
}

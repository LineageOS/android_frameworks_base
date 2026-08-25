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

package com.android.systemui.agenticon.ui.composable

import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedVectorDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.launch
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconAnimatedVectorDrawableTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private lateinit var fakeAvd: FakeAnimatedVectorDrawable
    private lateinit var underTest: AgentIconAnimatedVectorDrawable

    @Before
    fun setUp() {
        fakeAvd = FakeAnimatedVectorDrawable()
        underTest = AgentIconAnimatedVectorDrawable(fakeAvd)
    }

    private class FakeAnimatedVectorDrawable(private val fakeTotalDuration: Long = 1200L) :
        AnimatedVectorDrawable() {
        var forceAnimationOnUICalled = false
        var isRunningInternal = false
        var startCount = 0
        var stopCount = 0
        val callbacks = mutableListOf<Animatable2.AnimationCallback>()

        override fun getTotalDuration(): Long = fakeTotalDuration

        override fun forceAnimationOnUI() {
            forceAnimationOnUICalled = true
        }

        override fun start() {
            isRunningInternal = true
            startCount++
        }

        override fun stop() {
            isRunningInternal = false
            stopCount++
        }

        override fun isRunning(): Boolean = isRunningInternal

        override fun registerAnimationCallback(callback: Animatable2.AnimationCallback) {
            callbacks.add(callback)
        }

        override fun unregisterAnimationCallback(callback: Animatable2.AnimationCallback): Boolean {
            return callbacks.remove(callback)
        }

        fun triggerAnimationEnd() {
            callbacks.toList().forEach { it.onAnimationEnd(this) }
        }
    }

    @Test
    fun cycleDuration_returnsTotalDuration() {
        assertThat(underTest.cycleDuration).isEqualTo(1200.milliseconds)
    }

    @Test
    fun cycleDuration_fallbackToMaxDurationWhenZeroOrNegative() {
        val zeroDurationFake = FakeAnimatedVectorDrawable(fakeTotalDuration = 0L)
        val zeroDurationAnimatable = AgentIconAnimatedVectorDrawable(zeroDurationFake)

        assertThat(zeroDurationAnimatable.cycleDuration)
            .isEqualTo(AgentIconConfig.Icon.maxSingleLoopAnimationDuration)

        val infiniteDurationFake = FakeAnimatedVectorDrawable(fakeTotalDuration = -1L)
        val infiniteAnimatable = AgentIconAnimatedVectorDrawable(infiniteDurationFake)

        assertThat(infiniteAnimatable.cycleDuration)
            .isEqualTo(AgentIconConfig.Icon.maxSingleLoopAnimationDuration)
    }

    @Test
    fun start_shouldLoopTrue_forcesUiAndStartsAndIsRunningStartCountOne() {
        underTest.start(shouldLoop = true)

        assertThat(fakeAvd.forceAnimationOnUICalled).isTrue()
        assertThat(fakeAvd.isRunning).isTrue()
        assertThat(fakeAvd.startCount).isEqualTo(1)
    }

    @Test
    fun start_shouldLoopFalse_forcesUiAndStartsAndIsRunningStartCountOne() {
        underTest.start(shouldLoop = false)

        assertThat(fakeAvd.forceAnimationOnUICalled).isTrue()
        assertThat(fakeAvd.isRunning).isTrue()
        assertThat(fakeAvd.startCount).isEqualTo(1)
    }

    @Test
    fun stop_stopsPlayback() {
        underTest.start(shouldLoop = true)
        underTest.stop()

        assertThat(fakeAvd.isRunning).isFalse()
        assertThat(fakeAvd.stopCount).isEqualTo(1)
    }

    @Test
    fun jumpToLastFrame_forcesUiStartsAndStops() {
        underTest.jumpToLastFrame()

        assertThat(fakeAvd.forceAnimationOnUICalled).isTrue()
        assertThat(fakeAvd.startCount).isEqualTo(1)
        assertThat(fakeAvd.stopCount).isEqualTo(1)
        assertThat(fakeAvd.isRunning).isFalse()
    }

    @Test
    fun seekToOffset_isSafeNoOp() {
        underTest.seekToOffset(500.milliseconds)
    }

    @Test
    fun playCycle_resumesWhenAnimationEnds() = kosmos.runTest {
        var completed = false
        val job = testScope.launch {
            underTest.playCycle()
            completed = true
        }
        runCurrent()

        assertThat(fakeAvd.callbacks).hasSize(1)
        assertThat(fakeAvd.isRunning).isTrue()
        assertThat(completed).isFalse()

        // Trigger onAnimationEnd callback on fake
        fakeAvd.triggerAnimationEnd()
        runCurrent()
        job.join()

        assertThat(completed).isTrue()
        assertThat(fakeAvd.callbacks).isEmpty()
    }

    @Test
    fun playCycle_whenCancelled_unregistersAnimationCallback() = kosmos.runTest {
        val job = testScope.launch { underTest.playCycle() }
        runCurrent()

        assertThat(fakeAvd.callbacks).hasSize(1)
        assertThat(fakeAvd.isRunning).isTrue()

        job.cancel()
        runCurrent()

        assertThat(fakeAvd.callbacks).isEmpty()
    }

    @Test
    fun playCycle_withOffsetGreaterThanCycleDuration_wrapsAround() = kosmos.runTest {
        // cycleDuration is 1000ms. Offset 2500ms wraps to 500ms, delaying for remaining 500ms.
        var completed = false
        val job = testScope.launch {
            underTest.playCycle(startOffset = 2500.milliseconds)
            completed = true
        }
        runCurrent()
        assertThat(completed).isFalse()
        assertThat(fakeAvd.isRunning).isFalse()

        advanceTimeBy(499.milliseconds)
        runCurrent()
        assertThat(completed).isFalse()

        advanceTimeBy(1.milliseconds)
        runCurrent()
        assertThat(completed).isTrue()
        assertThat(fakeAvd.isRunning).isFalse()
        job.join()
    }
}

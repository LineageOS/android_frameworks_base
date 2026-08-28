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

import android.graphics.drawable.Animatable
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
class AgentIconAnimatableDefaultTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private lateinit var fakeAnimatable: FakeAnimatable
    private lateinit var underTest: AgentIconAnimatableDefault

    @Before
    fun setUp() {
        fakeAnimatable = FakeAnimatable()
        underTest = AgentIconAnimatableDefault(fakeAnimatable)
    }

    private class FakeAnimatable : Animatable {
        var isRunningInternal = false
        var startCount = 0
        var stopCount = 0

        override fun start() {
            isRunningInternal = true
            startCount++
        }

        override fun stop() {
            isRunningInternal = false
            stopCount++
        }

        override fun isRunning(): Boolean = isRunningInternal
    }

    @Test
    fun cycleDuration_returnsMaxAnimationDuration() {
        assertThat(underTest.cycleDuration)
            .isEqualTo(AgentIconConfig.Icon.maxSingleLoopAnimationDuration)
    }

    @Test
    fun start_startsPlayback() {
        underTest.start(shouldLoop = true)

        assertThat(fakeAnimatable.isRunning).isTrue()
        assertThat(fakeAnimatable.startCount).isEqualTo(1)
    }

    @Test
    fun stop_stopsPlayback() {
        underTest.start(shouldLoop = true)
        underTest.stop()

        assertThat(fakeAnimatable.isRunning).isFalse()
        assertThat(fakeAnimatable.stopCount).isEqualTo(1)
    }

    @Test
    fun jumpToLastFrame_startsAndStops() {
        underTest.jumpToLastFrame()

        assertThat(fakeAnimatable.startCount).isEqualTo(1)
        assertThat(fakeAnimatable.stopCount).isEqualTo(1)
        assertThat(fakeAnimatable.isRunning).isFalse()
    }

    @Test
    fun seekToOffset_isSafeNoOp() {
        underTest.seekToOffset(100.milliseconds)
    }

    @Test
    fun playCycle_delaysForMaxDuration() = kosmos.runTest {
        val job = testScope.launch { underTest.playCycle() }
        runCurrent()
        assertThat(fakeAnimatable.isRunning).isTrue()
        assertThat(job.isActive).isTrue()

        advanceTimeBy(AgentIconConfig.Icon.maxSingleLoopAnimationDuration.inWholeMilliseconds - 1)
        runCurrent()
        assertThat(job.isActive).isTrue()

        advanceTimeBy(1)
        runCurrent()
        assertThat(job.isCompleted).isTrue()
    }
}

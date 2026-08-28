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

import android.graphics.drawable.AnimationDrawable
import androidx.core.graphics.drawable.toDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconAnimationDrawableTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private lateinit var drawable: AnimationDrawable
    private lateinit var underTest: AgentIconAnimationDrawable

    @Before
    fun setUp() {
        drawable = createTestAnimationDrawable()
        underTest = AgentIconAnimationDrawable(drawable)
    }

    private fun createTestAnimationDrawable(): AnimationDrawable {
        return AnimationDrawable().apply {
            addFrame(android.graphics.Color.RED.toDrawable(), 100)
            addFrame(android.graphics.Color.GREEN.toDrawable(), 200)
            addFrame(android.graphics.Color.BLUE.toDrawable(), 300)
        }
    }

    @Test
    fun cycleDuration_sumsFrameDurations() {
        assertThat(underTest.cycleDuration).isEqualTo(600.milliseconds)
    }

    @Test
    fun cycleDuration_emptyReturnsZero() {
        val emptyDrawable = AnimationDrawable()
        val emptyAnimatable = AgentIconAnimationDrawable(emptyDrawable)

        assertThat(emptyAnimatable.cycleDuration).isEqualTo(0.milliseconds)
    }

    @Test
    fun start_shouldLoopFalse_setsOneShotTrueAndStarts() {
        underTest.start(shouldLoop = false)

        assertThat(drawable.isOneShot).isTrue()
        assertThat(drawable.isRunning).isTrue()
    }

    @Test
    fun start_shouldLoopTrue_setsOneShotFalseAndStarts() {
        underTest.start(shouldLoop = true)

        assertThat(drawable.isOneShot).isFalse()
        assertThat(drawable.isRunning).isTrue()
    }

    @Test
    fun stop_haltsPlayback() {
        underTest.start(shouldLoop = true)
        underTest.stop()

        assertThat(drawable.isRunning).isFalse()
    }

    @Test
    fun jumpToLastFrame_selectsLastFrameAndStops() {
        underTest.jumpToLastFrame()

        assertThat(drawable.currentIndex).isEqualTo(2)
        assertThat(drawable.isRunning).isFalse()
    }

    @Test
    fun jumpToLastFrame_emptyDrawable_doesNotCrash() {
        val emptyDrawable = AnimationDrawable()
        val emptyAnimatable = AgentIconAnimationDrawable(emptyDrawable)

        emptyAnimatable.jumpToLastFrame()

        assertThat(emptyDrawable.isRunning).isFalse()
    }

    @Test
    fun seekToOffset_selectsCorrespondingFrame() {
        underTest.seekToOffset(50.milliseconds)
        assertThat(drawable.currentIndex).isEqualTo(0)

        underTest.seekToOffset(150.milliseconds)
        assertThat(drawable.currentIndex).isEqualTo(1)

        underTest.seekToOffset(350.milliseconds)
        assertThat(drawable.currentIndex).isEqualTo(2)
    }

    @Test
    fun seekToOffset_wrapsAroundForLargerOffsets() {
        underTest.seekToOffset(650.milliseconds)
        assertThat(drawable.currentIndex).isEqualTo(0)

        underTest.seekToOffset(750.milliseconds)
        assertThat(drawable.currentIndex).isEqualTo(1)

        underTest.seekToOffset(950.milliseconds)
        assertThat(drawable.currentIndex).isEqualTo(2)
    }

    @Test
    fun seekToOffset_zeroDuration_doesNotCrash() {
        val emptyDrawable = AnimationDrawable()
        val emptyAnimatable = AgentIconAnimationDrawable(emptyDrawable)

        emptyAnimatable.seekToOffset(100.milliseconds)
    }

    @Test
    fun playCycle_playsSingleCycleAndSetsOneShotTrue() = kosmos.runTest {
        underTest.playCycle()

        assertThat(drawable.isRunning).isTrue()
        assertThat(drawable.isOneShot).isTrue()
    }

    @Test
    fun playCycle_withStartOffset_seeksToOffset() = kosmos.runTest {
        underTest.playCycle(startOffset = 150.milliseconds)

        assertThat(drawable.currentIndex).isEqualTo(1)
        assertThat(drawable.isRunning).isFalse()
        assertThat(drawable.isOneShot).isFalse()
    }

    @Ignore("TODO(b/553906938): Fix offset greater than cycle duration wrap around.")
    @Test
    fun playCycle_withOffsetGreaterThanCycleDuration_wrapsAround() = kosmos.runTest {
        // cycleDuration is 300ms (3 frames of 100ms). Offset 450ms wraps to 150ms (Frame 1).
        underTest.playCycle(startOffset = 450.milliseconds)

        assertThat(drawable.currentIndex).isEqualTo(1)
        assertThat(drawable.isRunning).isFalse()
        assertThat(drawable.isOneShot).isFalse()
    }
}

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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** [AgentIconAnimatable] implementation for frame-by-frame [AnimationDrawable] instances. */
class AgentIconAnimationDrawable(private val drawable: AnimationDrawable) : AgentIconAnimatable {
    override val cycleDuration: Duration =
        (0 until drawable.numberOfFrames)
            .fold(0L) { sum, index -> sum + drawable.getDuration(index) }
            .milliseconds

    override fun seekToOffset(offset: Duration) {
        if (cycleDuration <= 0.seconds || drawable.numberOfFrames <= 0) return
        val offsetMs = offset.inWholeMilliseconds % cycleDuration.inWholeMilliseconds

        var accumulatedMs = 0L
        var frameIndex = 0
        while (frameIndex < drawable.numberOfFrames) {
            accumulatedMs += drawable.getDuration(frameIndex)
            if (offsetMs < accumulatedMs) {
                drawable.selectDrawable(frameIndex)
                break
            }
            frameIndex++
        }
    }

    override suspend fun playCycle(startOffset: Duration) {
        if (cycleDuration <= 0.seconds) return
        val offsetMs = startOffset.inWholeMilliseconds % cycleDuration.inWholeMilliseconds

        if (offsetMs > 0L) {
            seekToOffset(offsetMs.milliseconds)
            val remainingDuration = cycleDuration - offsetMs.milliseconds
            delay(remainingDuration)
            return
        }

        drawable.isOneShot = true
        drawable.start()
        delay(cycleDuration)
    }

    override fun start(shouldLoop: Boolean) {
        drawable.isOneShot = !shouldLoop
        drawable.start()
    }

    override fun stop() {
        drawable.stop()
    }

    override fun jumpToLastFrame() {
        drawable.stop()
        if (drawable.numberOfFrames > 0) {
            drawable.selectDrawable(drawable.numberOfFrames - 1)
        }
    }
}

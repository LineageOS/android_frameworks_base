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

import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.AnimationDrawable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Common interface to control animation playback and sync across drawables like
 * [AnimatedVectorDrawable] and [AnimationDrawable].
 *
 * Drawables in Android don't share a consistent animation API: [AnimatedVectorDrawable] has
 * animation callbacks, while [AnimationDrawable] runs frame-by-frame without signals. This wrapper
 * unifies them so we can drive playback and loop cycles consistently in Compose.
 *
 * It also helps keep animations in sync across multiple surfaces (e.g. Status Bar, Shade, and
 * Lockscreen). When a new surface mounts midway through an animation, we can seek the new drawable
 * to the current playback position so it doesn't restart from frame 0 or stutter.
 */
interface AgentIconAnimatable {
    /** Duration of a single animation cycle. */
    val cycleDuration: Duration

    /**
     * Seeks the drawable to a specific time offset within its cycle.
     *
     * Useful when a new surface mounts mid-animation so it can match the ongoing frame.
     */
    fun seekToOffset(offset: Duration)

    /**
     * Plays a single cycle and suspends until it finishes.
     *
     * Note: When [startOffset] > 0, we assume another surface is already playing the animation, so
     * we don't restart playback from frame 0. Instead, we seek to the ongoing frame and wait out
     * the rest of the current cycle so subsequent full cycles start in sync from the beginning.
     */
    suspend fun playCycle(startOffset: Duration = 0.seconds)

    /**
     * Starts playback on the UI thread.
     *
     * @param shouldLoop Whether the animation should loop continuously or stop after one cycle.
     */
    fun start(shouldLoop: Boolean)

    /** Stops playback. */
    fun stop()

    /** Stops playback and jumps to the final frame so the icon doesn't reset to the beginning. */
    fun jumpToLastFrame()
}

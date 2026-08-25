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
import android.graphics.drawable.Drawable
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import kotlin.coroutines.resume
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

/** [AgentIconAnimatable] implementation for [AnimatedVectorDrawable] instances. */
class AgentIconAnimatedVectorDrawable(private val drawable: AnimatedVectorDrawable) :
    AgentIconAnimatable {

    /**
     * The intrinsic cycle duration for this [AnimatedVectorDrawable].
     *
     * Note: Android doesn't compute an AnimatedVectorDrawable's total duration until it is actually
     * started on the UI thread, so freshly loaded drawables return 0 ms.
     *
     * We default to [AgentIconConfig.Icon.maxSingleLoopAnimationDuration] (3s) when [totalDuration]
     * is 0 or negative so that
     *
     * - Freshly loaded icons have a non-zero cycle window to begin playing, rather than exiting
     *   early without starting.
     * - Infinite/looping animations in XML (which report -1 ms) have a safe, bounded cycle duration
     *   for syncing across scene transitions (like Shade expansion).
     */
    override val cycleDuration: Duration =
        if (drawable.totalDuration > 0) {
            drawable.totalDuration.milliseconds
        } else {
            AgentIconConfig.Icon.maxSingleLoopAnimationDuration
        }

    override fun seekToOffset(offset: Duration) {
        // Seeking is not natively supported on AnimatedVectorDrawable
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

        drawable.forceAnimationOnUI()
        suspendCancellableCoroutine { continuation ->
            val callback =
                object : Animatable2.AnimationCallback() {
                    override fun onAnimationEnd(drawable: Drawable?) {
                        this@AgentIconAnimatedVectorDrawable.drawable.unregisterAnimationCallback(
                            this
                        )
                        if (continuation.isActive) {
                            continuation.resume(Unit)
                        }
                    }
                }
            drawable.registerAnimationCallback(callback)
            continuation.invokeOnCancellation { drawable.unregisterAnimationCallback(callback) }
            drawable.start()
        }
    }

    override fun start(shouldLoop: Boolean) {
        drawable.forceAnimationOnUI()
        drawable.start()
    }

    override fun stop() {
        drawable.stop()
    }

    override fun jumpToLastFrame() {
        drawable.forceAnimationOnUI()
        drawable.start()
        drawable.stop()
    }
}

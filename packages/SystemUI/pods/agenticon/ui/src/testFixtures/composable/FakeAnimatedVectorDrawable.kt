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

/** A fake [AnimatedVectorDrawable] for testing. */
class FakeAnimatedVectorDrawable(private val fakeTotalDuration: Long = 1200L) :
    AnimatedVectorDrawable() {
    var forceAnimationOnUICalled = false
    var isRunningInternal = false
    var startCount = 0
    var stopCount = 0
    val callbacks = mutableListOf<Animatable2.AnimationCallback>()

    override fun getIntrinsicWidth(): Int = 24

    override fun getIntrinsicHeight(): Int = 24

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

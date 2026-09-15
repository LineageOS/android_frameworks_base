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

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable

/**
 * A test [Drawable] implementing [Animatable] that records whether [start] and [stop] were called.
 */
class TestAnimatableDrawable : Drawable(), Animatable {
    var startCount = 0
        private set

    var stopCount = 0
        private set

    val startCalled: Boolean
        get() = startCount > 0

    val stopCalled: Boolean
        get() = stopCount > 0

    fun reset() {
        startCount = 0
        stopCount = 0
    }

    override fun start() {
        startCount++
    }

    override fun stop() {
        stopCount++
    }

    override fun isRunning(): Boolean = false

    override fun getIntrinsicWidth(): Int = 24

    override fun getIntrinsicHeight(): Int = 24

    override fun draw(canvas: Canvas) {}

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

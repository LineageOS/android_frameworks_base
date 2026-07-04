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

package com.android.systemui.window.logging

import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.log.dagger.WindowBackgroundBlurLog
import com.android.systemui.window.shared.model.BlurEffect
import javax.inject.Inject

@SysUISingleton
class BlurLogger @Inject constructor(@param:WindowBackgroundBlurLog private val buffer: LogBuffer) {
    fun logRequestWindowBackgroundBlur(
        currentScene: SceneKey,
        currentOverlays: Set<OverlayKey>,
        blurEffect: BlurEffect,
        isBlurCurrentlySupported: Boolean,
    ) {
        buffer.log(
            TAG,
            LogLevel.DEBUG,
            {
                str1 = currentScene.toString()
                str2 = currentOverlays.toString()
                double1 = blurEffect.radius.toDouble()
                str3 = blurEffect.scale.toString()
                bool1 = isBlurCurrentlySupported
            },
            {
                "requestWindowBackgroundBlur: scene=$str1, overlays=$str2, " +
                    "blur=(radius=$double1, scale=$str3), supported=$bool1"
            },
        )
    }

    fun logSkipApplyBlur(
        blurEffect: BlurEffect,
        wasUpdateScheduledForThisFrame: Boolean,
        lastScheduledBlurEffect: BlurEffect,
    ) {
        buffer.log(
            TAG,
            LogLevel.DEBUG,
            {
                double1 = blurEffect.radius.toDouble()
                str3 = blurEffect.scale.toString()
                bool1 = wasUpdateScheduledForThisFrame
                str1 = lastScheduledBlurEffect.toString()
            },
            {
                "Skip applying blur (same as last applied): radius=$double1, scale=$str3 " +
                    "(scheduled=$bool1, lastScheduled=$str1)"
            },
        )
    }

    fun logRegisterOnDrawListener() {
        buffer.log(
            TAG,
            LogLevel.DEBUG,
            {},
            { "registerOnDrawListener: registering OnDrawListener to retry blur application" },
        )
    }

    fun logUnregisterOnDrawListener() {
        buffer.log(TAG, LogLevel.DEBUG, {}, { "unregisterOnDrawListener: removing OnDrawListener" })
    }

    fun logRetryBlurAttempt(blurEffect: BlurEffect) {
        buffer.log(
            TAG,
            LogLevel.DEBUG,
            {
                double1 = blurEffect.radius.toDouble()
                str1 = blurEffect.scale.toString()
            },
            { "OnDrawListener trigger: retrying applyBlur with radius=$double1, scale=$str1" },
        )
    }

    fun logSurfaceControlInvalid(blurEffect: BlurEffect) {
        buffer.log(
            TAG,
            LogLevel.DEBUG,
            {
                double1 = blurEffect.radius.toDouble()
                str1 = blurEffect.scale.toString()
            },
            {
                "applyBlur: surfaceControl is invalid, registering onDrawListener and returning early. blurEffect=(radius=$double1, scale=$str1)"
            },
        )
    }

    fun logDetachedFromWindow() {
        buffer.log(
            TAG,
            LogLevel.DEBUG,
            {},
            { "onViewDetachedFromWindow: unregistering OnDrawListener due to detachment" },
        )
    }

    fun logBlurThrottlingApplied(throttled: Boolean) {
        buffer.log(
            TAG,
            LogLevel.DEBUG,
            { bool1 = throttled },
            { "applyBlurThrottling, throttled=$bool1" },
        )
    }

    companion object {
        private const val TAG = "WindowBackgroundBlur"
    }
}

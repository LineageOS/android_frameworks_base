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

package com.android.systemui.auth.biometrics.fingerprint.udfps.controller

import android.graphics.Rect
import android.hardware.fingerprint.FingerprintSensorPropertiesInternal
import android.hardware.fingerprint.IUdfpsOverlayController
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import com.android.systemui.Dumpable
import com.android.systemui.auth.biometrics.fingerprint.udfps.UdfpsDisplayModeProvider
import com.android.systemui.biometrics.shared.model.UdfpsOverlayParams

/**
 * Controller interface for managing under-display fingerprint sensor (UDFPS) overlay and touch
 * events.
 */
interface UdfpsController : Dumpable {
    companion object {
        @JvmField val LONG_PRESS: Int = HapticFeedbackConstants.LONG_PRESS

        // haptic to use for successful device entry
        @JvmField
        val EFFECT_CLICK: VibrationEffect = VibrationEffect.get(VibrationEffect.EFFECT_CLICK)

        // vibration will bypass battery saver mode:
        @JvmField
        val UDFPS_VIBRATION_ATTRIBUTES: VibrationAttributes =
            VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_COMMUNICATION_REQUEST)
                .build()

        @JvmField
        val LOCK_ICON_VIBRATION_ATTRIBUTES: VibrationAttributes =
            VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_TOUCH).build()
    }

    /** Adds a callback to listen to finger Up/Down events. */
    fun addCallback(cb: Callback)

    /** Removes a callback from finger Up/Down events. */
    fun removeCallback(cb: Callback)

    /** Updates the UDFPS overlay parameters with the latest sensor properties and location. */
    fun updateOverlayParams(
        sensorProps: FingerprintSensorPropertiesInternal,
        overlayParams: UdfpsOverlayParams,
    )

    /** Sets the runnable invoked when AuthController needs to update the UDFPS location. */
    fun setAuthControllerUpdateUdfpsLocation(r: Runnable?)

    /** Sets the provider used to toggle the UDFPS display mode (e.g. HBM / refresh rate). */
    fun setUdfpsDisplayMode(udfpsDisplayMode: UdfpsDisplayModeProvider)

    /** Triggers the haptic feedback when UDFPS touch is detected/started. */
    fun playStartHaptic()

    /** Returns true if a finger is currently held down on the UDFPS sensor area. */
    fun isFingerDown(): Boolean

    /**
     * Called when the AOD interrupt (long press or double tap while dozing/AOD) triggers
     * fingerprint scan.
     */
    fun onAodInterrupt(screenX: Int, screenY: Int, major: Float, minor: Float)

    /** Invoked every time a minute is elapsed in doze mode. */
    fun dozeTimeTick()

    /** Callback for fingerUp and fingerDown events. */
    interface Callback {
        /** Called on finger up events (only if finger was previously down). */
        fun onFingerUp() {}

        /** Called on finger down events. */
        fun onFingerDown() {}
    }

    /** Abstract base for IUdfpsOverlayController.Stub used across SystemUI. */
    abstract class UdfpsOverlayController : IUdfpsOverlayController.Stub() {
        abstract val sensorBounds: Rect

        abstract fun debugOnTouch(event: MotionEvent?)

        abstract fun debugOnUiReady(sensorId: Int)

        abstract fun debugBiometricPrompt()

        abstract fun debugSetIgnoreDisplayTouches(ignoreTouch: Boolean)
    }
}

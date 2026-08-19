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

package com.android.systemui.auth.biometrics.fingerprint.udfps.dagger.controller

import android.hardware.fingerprint.FingerprintSensorPropertiesInternal
import com.android.systemui.auth.biometrics.fingerprint.udfps.UdfpsDisplayModeProvider
import com.android.systemui.auth.biometrics.fingerprint.udfps.controller.UdfpsController
import com.android.systemui.biometrics.shared.model.UdfpsOverlayParams
import dagger.Reusable
import java.io.PrintWriter
import javax.inject.Inject

/** Empty stub implementation of [UdfpsController] */
@Reusable
public class UdfpsControllerStub @Inject constructor() : UdfpsController {
    override fun addCallback(cb: UdfpsController.Callback) {}

    override fun removeCallback(cb: UdfpsController.Callback) {}

    override fun updateOverlayParams(
        sensorProps: FingerprintSensorPropertiesInternal,
        overlayParams: UdfpsOverlayParams,
    ) {}

    override fun setAuthControllerUpdateUdfpsLocation(r: Runnable?) {}

    override fun setUdfpsDisplayMode(udfpsDisplayMode: UdfpsDisplayModeProvider) {}

    override fun playStartHaptic() {}

    override fun isFingerDown(): Boolean = false

    override fun onAodInterrupt(screenX: Int, screenY: Int, major: Float, minor: Float) {}

    override fun dozeTimeTick() {}

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.println("StubUdfpsController - no UDFPS on this device")
    }
}

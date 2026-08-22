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

package com.android.systemui.biometrics.prompt.ui

import android.hardware.face.FaceSensorPropertiesInternal
import android.hardware.fingerprint.FingerprintSensorPropertiesInternal
import android.view.WindowManager

/** Interface for managing the Biometric Prompt (AuthControllerUi) UI and lifecycle. */
interface AuthControllerUiManager {
    /** Creates a new biometric session. */
    fun createAuthControllerUi(
        config: AuthControllerUi.Config,
        fpProps: List<FingerprintSensorPropertiesInternal>?,
        faceProps: List<FaceSensorPropertiesInternal>?,
    )

    /** Recreates the view for a configuration change, preserving state. */
    fun onConfigurationChanged(
        config: AuthControllerUi.Config,
        fpProps: List<FingerprintSensorPropertiesInternal>?,
        faceProps: List<FaceSensorPropertiesInternal>?,
    )

    /** Returns the current view instance. */
    fun getAuthControllerUi(): AuthControllerUi?

    /** Shows the current view. */
    fun show(wm: WindowManager)

    /** Dismisses the current view. */
    fun dismiss(animate: Boolean)

    /** Clears the current view and session-specific state. */
    fun reset()

    /** Propagates orientation changes. */
    fun onOrientationChanged()
}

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

/** Fake implementation of [AuthControllerUiManager] for testing. */
class FakeAuthControllerUiManager(private val dialogs: List<AuthControllerUi> = emptyList()) :
    AuthControllerUiManager {
    private var authControllerUi: AuthControllerUi? = null

    override fun createAuthControllerUi(
        config: AuthControllerUi.Config,
        fpProps: List<FingerprintSensorPropertiesInternal>?,
        faceProps: List<FaceSensorPropertiesInternal>?,
    ) {
        updateDialog()
    }

    override fun onConfigurationChanged(
        config: AuthControllerUi.Config,
        fpProps: List<FingerprintSensorPropertiesInternal>?,
        faceProps: List<FaceSensorPropertiesInternal>?,
    ) {
        updateDialog()
    }

    override fun getAuthControllerUi(): AuthControllerUi? {
        return authControllerUi
    }

    override fun show(wm: WindowManager) {
        authControllerUi?.show(wm)
    }

    override fun dismiss(animate: Boolean) {
        authControllerUi?.dismiss(animate)
    }

    override fun reset() {
        authControllerUi = null
    }

    override fun onOrientationChanged() {
        authControllerUi?.onOrientationChanged()
    }

    private fun updateDialog() {
        val currentIndex = if (authControllerUi == null) -1 else dialogs.indexOf(authControllerUi)

        // Get the next dialog in the list, or the first dialog if the current dialog is not found
        // in the list.
        authControllerUi =
            if (currentIndex != -1) {
                dialogs.getOrNull(currentIndex + 1)
            } else {
                dialogs.firstOrNull()
            }
    }
}

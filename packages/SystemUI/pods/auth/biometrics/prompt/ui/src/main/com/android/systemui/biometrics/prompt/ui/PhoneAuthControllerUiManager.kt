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
import android.util.Log
import android.view.WindowManager
import com.android.systemui.biometrics.ui.viewmodel.PromptViewModel
import javax.inject.Inject
import javax.inject.Provider

/**
 * Concrete implementation of AuthControllerUiManager that manages AuthContainerView and its
 * associated PromptViewModel lifecycle.
 */
class PhoneAuthControllerUiManager
@Inject
constructor(
    private val promptViewModelProvider: Provider<PromptViewModel>,
    private val authContainerViewFactory: AuthContainerView.Factory,
) : AuthControllerUiManager {

    private var promptViewModel: PromptViewModel? = null
    private var authControllerUi: AuthControllerUi? = null

    override fun createAuthControllerUi(
        config: AuthControllerUi.Config,
        fpProps: List<FingerprintSensorPropertiesInternal>?,
        faceProps: List<FaceSensorPropertiesInternal>?,
    ) {
        promptViewModelProvider.get().also { vm ->
            promptViewModel = vm
            authControllerUi = authContainerViewFactory.create(config, fpProps, faceProps, vm)
        }
    }

    override fun onConfigurationChanged(
        config: AuthControllerUi.Config,
        fpProps: List<FingerprintSensorPropertiesInternal>?,
        faceProps: List<FaceSensorPropertiesInternal>?,
    ) {
        val promptViewModel = promptViewModel
        if (promptViewModel == null) {
            Log.e(TAG, "PromptViewModel is null during onConfigurationChanged! Recreating.")
            createAuthControllerUi(config, fpProps, faceProps)
            return
        }

        authControllerUi =
            authContainerViewFactory.create(config, fpProps, faceProps, promptViewModel)
    }

    override fun getAuthControllerUi(): AuthControllerUi? {
        return authControllerUi
    }

    override fun show(wm: WindowManager) {
        authControllerUi?.show(wm) ?: Log.e(TAG, "show(): View is null")
    }

    override fun dismiss(animate: Boolean) {
        authControllerUi?.dismiss(animate)
    }

    override fun reset() {
        promptViewModel = null
        authControllerUi = null
    }

    override fun onOrientationChanged() {
        authControllerUi?.onOrientationChanged()
    }

    private companion object {
        const val TAG = "PhoneAuthControllerUiManager"
    }
}

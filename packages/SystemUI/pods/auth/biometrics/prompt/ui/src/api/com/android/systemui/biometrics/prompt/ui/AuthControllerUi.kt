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

import android.content.Context
import android.hardware.biometrics.BiometricAuthenticator.Modality
import android.hardware.biometrics.PromptInfo
import android.view.SurfaceControlViewHost
import android.view.WindowManager
import java.io.PrintWriter

/** Top level container/controller for the BiometricPrompt UI. */
public interface AuthControllerUi {
    // TODO(b/313469218): remove when legacy prompt is replaced
    @Deprecated("Legacy config class")
    class Config {
        @JvmField var mContext: Context? = null
        @JvmField var mCallback: AuthDialogCallback? = null
        @JvmField var mPromptInfo: PromptInfo? = null
        @JvmField var mRequireConfirmation: Boolean = false
        @JvmField var mUserId: Int = 0
        @JvmField var mOpPackageName: String? = null
        @JvmField var mSensorIds: IntArray? = null
        @JvmField var mSkipIntro: Boolean = false
        @JvmField var mOperationId: Long = 0
        @JvmField var mRequestId: Long = -1L
        @JvmField var mSkipAnimation: Boolean = false
        @JvmField var mScaleProvider: ScaleFactorProvider? = null
    }

    /** Notifies the dialog that authentication succeeded. */
    fun onAuthenticationSucceeded(@Modality modality: Int)

    /** Notifies the dialog that authentication failed. */
    fun onAuthenticationFailed(@Modality modality: Int, failureReason: String)

    /** Notifies the dialog of a help message. */
    fun onHelp(@Modality modality: Int, help: String)

    /** Notifies the dialog of an error message. */
    fun onError(@Modality modality: Int, error: String)

    /** Notifies the dialog that the pointer is down. */
    fun onPointerDown()

    /** Notifies the dialog of an orientation change. */
    fun onOrientationChanged()

    /** Animates the dialog to the credential UI. */
    fun animateToCredentialUI(isError: Boolean)

    /** Returns the package name that requested authentication. */
    fun getOpPackageName(): String

    /** Returns the class name if this is a ConfirmDeviceCredentialActivity. */
    fun getClassNameIfItIsConfirmDeviceCredentialActivity(): String?

    /** Returns true if device credentials (PIN/Pattern/Password) are allowed. */
    fun isAllowDeviceCredentials(): Boolean

    /** Returns the request ID. */
    val requestId: Long

    /** Dumps state for debugging. */
    fun dump(pw: PrintWriter, args: Array<String>)

    /** Shows the dialog. */
    fun show(wm: WindowManager)

    /** Dismisses the dialog. */
    fun dismiss(animate: Boolean)

    /**
     * Transitions the prompt from the paused authentication state to the active authentication
     * state.
     */
    fun resumeAuthentication()

    /**
     * Transitions the prompt from the active authentication to state to the collapsed prompt in the
     * paused authentication state.
     */
    fun pauseAuthentication()

    /**
     * Sets whether the prompt should delay authentication when initially launched.
     *
     * @param isDelayed whether the prompt should delay authentication when initially launched
     */
    fun setIsAuthenticationDelayed(isDelayed: Boolean)

    /**
     * Called when the surface package is available.
     *
     * @param surfacePackage surface package provided by the client
     * @param width width of the surface view
     * @param height height of the surface view
     */
    fun onSurfacePackageAvailable(
        surfacePackage: SurfaceControlViewHost.SurfacePackage?,
        width: Int,
        height: Int,
    )

    /**
     * Called when the next translation offset is updated.
     *
     * @param offset the new next translation offset
     */
    fun onNextTranslationOffsetUpdated(offset: Int)
}

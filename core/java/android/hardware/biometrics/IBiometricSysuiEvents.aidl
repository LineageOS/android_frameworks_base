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
package android.hardware.biometrics;

import android.hardware.biometrics.IBiometricSysuiCallback;
import android.hardware.biometrics.PromptInfo;
import android.view.SurfaceControlViewHost.SurfacePackage;

/**
 * Communication channel from system_server (BiometricService) to SysUI (AuthController).
 * @hide
 */
oneway interface IBiometricSysuiEvents {
    // Used to show the authentication dialog (Biometrics, Device Credential).
    void showAuthenticationDialog(in PromptInfo promptInfo, IBiometricSysuiCallback callback,
            in int[] sensorIds, boolean credentialAllowed, boolean requireConfirmation, int userId,
            long operationId, String opPackageName, long requestId);

    // Used to notify the authentication dialog that a biometric has been authenticated.
    void onBiometricAuthenticated(int modality);

    // Used to set a temporary message, e.g. fingerprint not recognized, finger moved too fast, etc.
    void onBiometricHelp(int modality, String message);

    // Used to show an error - the dialog will dismiss after a certain amount of time.
    void onBiometricError(int modality, int error, int vendorCode);

    // Used to hide the authentication dialog, e.g. when the application cancels authentication.
    void hideAuthenticationDialog(long requestId);

    // Used to notify the authentication dialog that a surface package is available.
    void onSurfacePackageAvailable(long requestId, in SurfacePackage surfacePackage, int width, int height);

    // Used to notify the authentication dialog to activate and start biometric auth scanning.
    void resumeAuthentication(long sessionId);

    // Used to notify the authentication dialog to put back in delayed state.
    void pauseAuthentication(long sessionId);

    // Used to notify the authentication dialog to delay authentication.
    void setIsAuthenticationDelayed(long sessionId, boolean isDelayed);

    // Used to notify the authentication dialog that the next translation offset has been updated.
    void onNextTranslationOffsetUpdated(long requestId, int offset);
}

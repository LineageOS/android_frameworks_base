/*
 * Copyright (C) 2018 The Android Open Source Project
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

import android.hardware.biometrics.IBiometricEnabledOnKeyguardCallback;
import android.hardware.biometrics.IBiometricServiceReceiver;
import android.hardware.biometrics.IBiometricAuthenticator;
import android.hardware.biometrics.IIdentityCheckStateListener;
import android.hardware.biometrics.IdentityCheckStatus;
import android.hardware.biometrics.IInvalidationCallback;
import android.hardware.biometrics.ITestSession;
import android.hardware.biometrics.ITestSessionCallback;
import android.hardware.biometrics.PromptInfo;
import android.hardware.biometrics.SensorPropertiesInternal;
import android.os.Bundle;
import android.view.SurfaceControlViewHost.SurfacePackage;
import android.hardware.biometrics.IBiometricSysuiEvents;

/**
 * Communication channel from AuthService to BiometricService.
 * @hide
 */
interface IBiometricService {
    // Creates a test session with the specified sensorId
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    ITestSession createTestSession(int sensorId, ITestSessionCallback callback, String opPackageName);

    //Sets Identity Check status for testing purpose
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void setIdentityCheckTestStatus(in IdentityCheckStatus identityCheckStatus);

    // Retrieve static sensor properties for all biometric sensors
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    List<SensorPropertiesInternal> getSensorProperties(String opPackageName);

    // Requests authentication. The service chooses the appropriate biometric to use, and shows
    // the corresponding BiometricDialog. A requestId is returned that can be used to cancel
    // this operation.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    long authenticate(IBinder token, long operationId, int userId,
            IBiometricServiceReceiver receiver, String opPackageName, in PromptInfo promptInfo);

    // Updates client receiver.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void updateClientReceiver(IBinder token, IBiometricServiceReceiver receiver, long requestId);

    // Gets the request id of the current authentication session.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    long getCurrentAuthenticationRequestId();

    // Cancel authentication for the given requestId.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void cancelAuthentication(IBinder token, String opPackageName, long requestId);

    // Checks if biometrics can be used.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    int canAuthenticate(String opPackageName, int userId, int callingUserId, int authenticators,
            int displayId);

    // Gets the time of last authentication for the given user and authenticators.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    long getLastAuthenticationTime(int userId, int authenticators);

    // Checks if any biometrics are enrolled.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    boolean hasEnrolledBiometrics(int userId, String opPackageName);

    // Registers an authenticator (e.g. face, fingerprint, iris).
    // Id must be unique, whereas strength and modality don't need to be.
    // TODO(b/123321528): Turn strength and modality into enums.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void registerAuthenticator(int id, int modality, int strength,
            IBiometricAuthenticator authenticator);

    // Register callback for when keyguard biometric eligibility changes.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void registerEnabledOnKeyguardCallback(IBiometricEnabledOnKeyguardCallback callback);

    // Register listener for when Identity Check state changes.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void registerIdentityCheckStateListener(IIdentityCheckStateListener listener);

    // Unregister listener for when Identity Check state changes.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void unregisterIdentityCheckStateListener(IIdentityCheckStateListener listener);

    // Notify BiometricService when <Biometric>Service is ready to start the prepared client.
    // Client lifecycle is still managed in <Biometric>Service.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void onReadyForAuthentication(long requestId, int cookie);

    // Requests all BIOMETRIC_STRONG sensors to have their authenticatorId invalidated for the
    // specified user. This happens when enrollments have been added on devices with multiple
    // biometric sensors.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void invalidateAuthenticatorIds(int userId, int fromSensorId, IInvalidationCallback callback);

    // Get a list of AuthenticatorIDs for authenticators which have enrolled templates and meet
    // the requirements for integrating with Keystore. The AuthenticatorID are known in Keystore
    // land as SIDs, and are used during key generation.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    long[] getAuthenticatorIds(int callingUserId);

    // See documentation in BiometricManager.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void resetLockoutTimeBound(IBinder token, String opPackageName, int fromSensorId, int userId,
            in byte[] hardwareAuthToken);

    // See documentation in BiometricManager.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void resetLockout(int userId, in byte[] hardwareAuthToken);

    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    int getCurrentStrength(int sensorId);

    // Returns a bit field of the modality (or modalities) that are will be used for authentication.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    int getCurrentModality(String opPackageName, int userId, int callingUserId, int authenticators,
            int displayId);

    // Returns a bit field of the authentication modalities that are supported by this device.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    int getSupportedModalities(int authenticators);

    // Sets the embedded content for the given requestId.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void setEmbeddedContentState(long requestId, in Bundle state);

    // Gets the embedded content state for the given requestId.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    Bundle getEmbeddedContentState(long requestId);

    // Called once the surface package for the given requestId is available
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void onSurfacePackageAvailable(IBinder token, long requestId, in SurfacePackage surfacePackage,
            int width, int height);

    // Pauses biometric authentication for the given session.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    oneway void pauseAuthentication(long sessionId);

    // Activates delayed/paused biometric authentication for the given session.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    oneway void resumeAuthentication(long sessionId);

    // Sets whether authentication is delayed for the given session.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void setIsAuthenticationDelayed(long sessionId, boolean isDelayed);

    // Updates the next translation offset for the given requestId.
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void updateNextTranslationOffset(long requestId, int offset);

    // Registers the SystemUI events receiver for biometric prompts
    @EnforcePermission("USE_BIOMETRIC_INTERNAL")
    void registerSysuiEvents(IBiometricSysuiEvents sysui);
}

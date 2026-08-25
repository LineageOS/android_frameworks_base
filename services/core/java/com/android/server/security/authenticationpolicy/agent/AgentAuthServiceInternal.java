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

package com.android.server.security.authenticationpolicy.agent;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.UserIdInt;
import android.companion.DeviceId;
import android.security.authenticationpolicy.extensions.CrossDeviceAuthenticationExtensions;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;
import android.security.authenticationpolicy.ICreateCrossDeviceAuthenticationCallback;
import android.security.authenticationpolicy.IParseCrossDeviceAuthenticationCallback;

import java.util.UUID;

/** Internal interface for the AgentAuthService. */
@Hide
public interface AgentAuthServiceInternal {
    /** Creates a cross-device authentication request for the specified user. */
    void createCrossDeviceAuthenticationRequest(
            @UserIdInt int userId,
            @NonNull UUID associationToken,
            @NonNull String requestingPackageName,
            @NonNull ICreateCrossDeviceAuthenticationCallback callback);

    /**
     * Creates a test cross-device authentication request with simulated device properties for
     * the specified user.
     */
    void createTestCrossDeviceAuthenticationRequest(
            @UserIdInt int userId,
            @NonNull CrossDeviceAuthenticationSourceDeviceInfo deviceProps,
            @NonNull DeviceId deviceId,
            boolean shouldSendToRemote,
            @NonNull ICreateCrossDeviceAuthenticationCallback callback);

    /** Parses a cross-device authentication request for the specified user. */
    void parseCrossDeviceAuthenticationRequest(
            @UserIdInt int userId,
            @NonNull byte[] encryptedRequest,
            @NonNull String originatingPackage,
            @NonNull CrossDeviceAuthenticationExtensions extensions,
            @NonNull IParseCrossDeviceAuthenticationCallback callback);
}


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

package com.android.server.security.authenticationpolicy.agent.extensions;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.companion.AssociationInfo;
import android.content.Context;
import android.os.UserHandle;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.security.authenticationpolicy.extensions.CrossDeviceAuthenticationExtensions;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;

import android.util.proto.ProtoOutputStream;

import java.util.Objects;

/**
 * Internal interface for adding additional extension logic for system services using the
 * AuthenticationPolicyManager cross-device authentication framework.
 */
@Hide
public interface ProtectedServiceExtensions {

    /**
     * Called once when the service is initialized in system_server so this extension can perform
     * any necessary setup operations.
     *
     * @param context system_server context
     */
    void onInit(@NonNull Context context);

    /**
     * Evaluates the extension's conditions on the sending device at the time a cross-device
     * authentication request is created and serializes the result into the provided proto stream.
     *
     * <p>This method is called on the originating device when a cross-device authentication
     * request is created via {@link
     * AuthenticationPolicyManager#createCrossDeviceAuthenticationRequest(UUID, Executor,
     * OutcomeReceiver)}.
     *
     * @param proto the {@link ProtoOutputStream} to serialize the evaluation result into
     * @param associationInfo resolved {@link AssociationInfo} of the target (i.e. remote) device
     * @param user the user who created the request
     * @param requestingPackageName the package name of the requesting application
     */
    void evaluate(
            @NonNull ProtoOutputStream proto,
            @NonNull AssociationInfo associationInfo,
            @NonNull UserHandle user,
            @NonNull String requestingPackageName);

    /**
     * Returns whether this extension is required for verification based on the provided {@link
     * CrossDeviceAuthenticationExtensions}.
     *
     * <p>This method is called on the receiving device when a cross-device authentication request
     * is parsed via methods like {@link
     * AuthenticationPolicyManager#parseCrossDeviceAuthenticationRequest(byte[], String, Executor,
     * OutcomeReceiver)}.
     *
     * @param extensions the requested extension requirements
     * @return true if this extension should be verified, false otherwise
     */
    boolean isRequired(@NonNull CrossDeviceAuthenticationExtensions extensions);

    /**
     * Verifies that this extension's preconditions were satisfied on the originating device.
     *
     * <p>This method is called on the receiving device when a cross-device authentication request
     * is parsed via methods like {@link
     * AuthenticationPolicyManager#parseCrossDeviceAuthenticationRequest(byte[], String, Executor,
     * OutcomeReceiver)}.
     *
     * @param payload the deserialized source device payload
     * @throws CrossDeviceAuthenticationException if the extension requirements were not satisfied
     */
    void verify(@NonNull CrossDeviceAuthenticationSourceDeviceInfo payload)
            throws CrossDeviceAuthenticationException;
}

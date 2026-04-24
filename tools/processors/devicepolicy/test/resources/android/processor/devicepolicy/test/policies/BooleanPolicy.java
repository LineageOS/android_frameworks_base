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

package android.app.admin.policies;

import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

import android.app.admin.PolicyIdentifier;
import android.processor.devicepolicy.AllowedDpcTypes;
import android.processor.devicepolicy.AllowedRoles;
import android.processor.devicepolicy.BooleanPolicyDefinition;
import android.processor.devicepolicy.PolicyDefinition;

public final class BooleanPolicy {
    /**
     * Test policy 1
     *
     * <p>Second line
     */
    @BooleanPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                1, // POLICY_SCOPE_USER
                                2 // POLICY_SCOPE_DEVICE
                            },
                            affectedResource = 2, // RESOURCE_DEVICE_PER_USER
                            requiredPermission = "android.permission.MANAGE_POLICY_SIMPLE_BOOLEAN",
                            requiredCrossUserPermission =
                                    "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL",
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)))
    public static final PolicyIdentifier<Boolean> SIMPLE_BOOLEAN_POLICY =
            new PolicyIdentifier<>("SIMPLE_BOOLEAN_POLICY");
}

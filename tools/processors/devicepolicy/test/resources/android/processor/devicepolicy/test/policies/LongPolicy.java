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
import android.processor.devicepolicy.LongPolicyDefinition;
import android.processor.devicepolicy.LongResolutionMechanism;
import android.processor.devicepolicy.PolicyDefinition;

public final class LongPolicy<T> {
    /** Test policy for Long */
    @LongPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                1 // POLICY_SCOPE_USER
                            },
                            affectedResource = 1, // RESOURCE_DEVICE_WIDE
                            // requiredPermission and requiredCrossUserPermission using the default
                            // values.
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            resolutionMechanism = @LongResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Long> SIMPLE_LONG_POLICY =
            new PolicyIdentifier<>("SIMPLE_LONG_POLICY");

    /** Test long policy with min and max values. */
    @LongPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                1 // POLICY_SCOPE_USER
                            },
                            affectedResource = 1, // RESOURCE_DEVICE_WIDE
                            // requiredPermission and requiredCrossUserPermission using the default
                            // values.
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            minValue = 10,
            maxValue = 100,
            resolutionMechanism = @LongResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Long> SIMPLE_LONG_POLICY_WITH_RANGE =
            new PolicyIdentifier<>("SIMPLE_LONG_POLICY_WITH_RANGE");
}

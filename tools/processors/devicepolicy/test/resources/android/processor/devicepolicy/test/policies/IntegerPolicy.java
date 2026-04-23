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

import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED;
import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED_WHEN_AFFILIATED;
import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

import android.annotation.FlaggedApi;
import android.app.admin.PolicyIdentifier;
import android.processor.devicepolicy.AllowedDpcTypes;
import android.processor.devicepolicy.AllowedRoles;
import android.processor.devicepolicy.IntegerPolicyDefinition;
import android.processor.devicepolicy.IntegerResolutionMechanism;
import android.processor.devicepolicy.PolicyDefinition;

public final class IntegerPolicy {
    /** Test policy for Integer */
    @IntegerPolicyDefinition(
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
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> SIMPLE_INTEGER_POLICY =
            new PolicyIdentifier<>("SIMPLE_INTEGER_POLICY");

    /** Test policy with an integer range. */
    @IntegerPolicyDefinition(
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
            minValue = -100,
            maxValue = 100,
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> SIMPLE_INTEGER_POLICY_WITH_RANGE =
            new PolicyIdentifier<>("SIMPLE_INTEGER_POLICY_WITH_RANGE");

    /** Test policy verifying processing of DEFAULT_DEVICE_OWNER allowed. */
    @IntegerPolicyDefinition(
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
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> TEST_DEFAULT_DEVICE_OWNER_ALLOWED =
            new PolicyIdentifier<>("TEST_DEFAULT_DEVICE_OWNER_ALLOWED");

    /** Test policy verifying processing of FINANCED_DEVICE_OWNER allowed. */
    @IntegerPolicyDefinition(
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
                                            financedDeviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> TEST_FINANCED_DEVICE_OWNER_ALLOWED =
            new PolicyIdentifier<>("TEST_FINANCED_DEVICE_OWNER_ALLOWED");

    /** Test policy verifying processing of PROFILE_OWNER_OF_ORGANIZATION_OWNED_DEVICE allowed. */
    @IntegerPolicyDefinition(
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
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer>
            TEST_PROFILE_OWNER_OF_ORGANIZATION_OWNED_DEVICE_ALLOWED =
                    new PolicyIdentifier<>(
                            "TEST_PROFILE_OWNER_OF_ORGANIZATION_OWNED_DEVICE_ALLOWED");

    /** Test policy verifying processing of PROFILE_OWNER_ON_USER0 allowed. */
    @IntegerPolicyDefinition(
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
                                            profileOwnerOnUser0 = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> TEST_PROFILE_OWNER_ON_USER0_ALLOWED =
            new PolicyIdentifier<>("TEST_PROFILE_OWNER_ON_USER0_ALLOWED");

    /** Test policy verifying processing of PROFILE_OWNER allowed. */
    @IntegerPolicyDefinition(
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
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> TEST_PROFILE_OWNER_ALLOWED =
            new PolicyIdentifier<>("TEST_PROFILE_OWNER_ALLOWED");

    /** Test policy verifying processing of PROFILE_OWNER_ON_USER allowed. */
    @IntegerPolicyDefinition(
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
                                            fullUserProfileOwner = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> TEST_PROFILE_OWNER_ON_USER_ALLOWED =
            new PolicyIdentifier<>("TEST_PROFILE_OWNER_ON_USER_ALLOWED");

    /** Test policy verifying processing of ALLOWED_WHEN_AFFILIATED allowed. */
    @IntegerPolicyDefinition(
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
                                            fullUserProfileOwner = ALLOWED_WHEN_AFFILIATED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> TEST_AFFILIATED_PROFILE_OWNER_ON_USER_ALLOWED =
            new PolicyIdentifier<>("TEST_AFFILIATED_PROFILE_OWNER_ON_USER_ALLOWED");

    /** Test policy verifying processing of fullUserProfileOwner DISALLOWED. */
    @IntegerPolicyDefinition(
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
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer>
            TEST_AFFILIATED_PROFILE_OWNER_ON_USER_SAME_AS_UNAFFILIATED_DISALLOWED =
                    new PolicyIdentifier<>(
                            "TEST_AFFILIATED_PROFILE_OWNER_ON_USER_SAME_AS_UNAFFILIATED_DISALLOWED");

    /** Test policy verifying processing of multiple allowed DPC types. */
    @IntegerPolicyDefinition(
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
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED_WHEN_AFFILIATED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> TEST_MULTIPLE_DPC_TYPES_ALLOWED =
            new PolicyIdentifier<>("TEST_MULTIPLE_DPC_TYPES_ALLOWED");

    /** Test policy that is flagged. */
    @FlaggedApi("my.flagged.api")
    @IntegerPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                1 // POLICY_SCOPE_USER
                            },
                            affectedResource = 1, // RESOURCE_DEVICE_WIDE
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> FLAGGED_POLICY =
            new PolicyIdentifier<>("FLAGGED_POLICY");

    /** Test policy verifying processing of DEVICE_CONTROLLER role allowed. */
    @IntegerPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                1 // POLICY_SCOPE_USER
                            },
                            affectedResource = 1, // RESOURCE_DEVICE_WIDE
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> TEST_DEVICE_CONTROLLER_ROLE_ALLOWED =
            new PolicyIdentifier<>("TEST_DEVICE_CONTROLLER_ROLE_ALLOWED");

    /** Test policy verifying processing of DEVICE_CONTROLLER role disallowed explicitly. */
    @IntegerPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                1 // POLICY_SCOPE_USER
                            },
                            affectedResource = 1, // RESOURCE_DEVICE_WIDE
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            resolutionMechanism = @IntegerResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> TEST_DEVICE_CONTROLLER_ROLE_DISALLOWED =
            new PolicyIdentifier<>("TEST_DEVICE_CONTROLLER_ROLE_DISALLOWED");
}

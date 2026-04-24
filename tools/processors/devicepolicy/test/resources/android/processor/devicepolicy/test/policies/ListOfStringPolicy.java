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
import android.processor.devicepolicy.ListOfStringPolicyDefinition;
import android.processor.devicepolicy.ListResolutionMechanism;
import android.processor.devicepolicy.PolicyDefinition;

import java.util.List;

public final class ListOfStringPolicy<T> {
    /** List of string policy */
    @ListOfStringPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                1 // POLICY_SCOPE_USER
                            },
                            affectedResource = 1, // RESOURCE_DEVICE_WIDE
                            // requiredPermission and requiredCrossUserPermission
                            // using the default
                            // values.
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            emptyStringAllowed = true,
            resolutionMechanism = @ListResolutionMechanism(custom = true))
    public static final PolicyIdentifier<List<String>> SIMPLE_STRING_LIST_POLICY =
            new PolicyIdentifier<>("SIMPLE_STRING_LIST_POLICY");

    /** Test policy verifying a string list policy with unprintable characters allowed. */
    @ListOfStringPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                1 // POLICY_SCOPE_USER
                            },
                            affectedResource = 1, // RESOURCE_DEVICE_WIDE
                            // requiredPermission and requiredCrossUserPermission
                            // using the default
                            // values.
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            emptyStringAllowed = true,
            unprintableCharactersAllowed = true,
            resolutionMechanism = @ListResolutionMechanism(custom = true))
    public static final PolicyIdentifier<List<String>>
            SIMPLE_STRING_LIST_POLICY_WITH_UNPRINTABLE_CHARACTERS_ALLOWED =
                    new PolicyIdentifier<>(
                            "SIMPLE_STRING_LIST_POLICY_WITH_UNPRINTABLE_CHARACTERS_ALLOWED");

    /** Test policy verifying a string list policy with max length. */
    @ListOfStringPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                1 // POLICY_SCOPE_USER
                            },
                            affectedResource = 1, // RESOURCE_DEVICE_WIDE
                            // requiredPermission and requiredCrossUserPermission
                            // using the default
                            // values.
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            maxStringLength = 10,
            resolutionMechanism = @ListResolutionMechanism(union = true))
    public static final PolicyIdentifier<List<String>> STRING_LIST_POLICY_WITH_MAX_LENGTH =
            new PolicyIdentifier<>("STRING_LIST_POLICY_WITH_MAX_LENGTH");

    /** Test policy verifying a string list policy with pure whitespace allowed. */
    @ListOfStringPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                1 // POLICY_SCOPE_USER
                            },
                            affectedResource = 1, // RESOURCE_DEVICE_WIDE
                            // requiredPermission and requiredCrossUserPermission
                            // using the default
                            // values.
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            emptyStringAllowed = true,
            pureWhitespaceAllowed = true,
            resolutionMechanism = @ListResolutionMechanism(custom = true))
    public static final PolicyIdentifier<List<String>>
            STRING_LIST_POLICY_WITH_PURE_WHITESPACE_ALLOWED =
                    new PolicyIdentifier<>("STRING_LIST_POLICY_WITH_PURE_WHITESPACE_ALLOWED");
}

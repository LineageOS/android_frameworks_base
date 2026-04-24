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

import android.annotation.IntDef;
import android.app.admin.PolicyIdentifier;
import android.processor.devicepolicy.AllowedDpcTypes;
import android.processor.devicepolicy.AllowedRoles;
import android.processor.devicepolicy.EnumPolicyDefinition;
import android.processor.devicepolicy.EnumResolutionMechanism;
import android.processor.devicepolicy.PolicyDefinition;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

public final class EnumPolicy<T> {
    /** First entry */
    public static final int ENUM_ENTRY_1 = 1;

    /** Second entry */
    public static final int ENUM_ENTRY_2 = 2;

    /** Third entry */
    public static final int ENUM_ENTRY_3 = 3;

    /**
     * Enum for {@link SIMPLE_ENUM_POLICY}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"ENUM_ENTRY_"},
            value = {ENUM_ENTRY_1, ENUM_ENTRY_2, ENUM_ENTRY_3})
    public @interface SimpleEnumPolicyEnum {}

    /** Enum policy */
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                2, // POLICY_SCOPE_DEVICE
                                3 // POLICY_SCOPE_PARENT_USER
                            },
                            affectedResource = 1, // RESOURCE_DEVICE_WIDE
                            requiredPermission = "android.permission.MANAGE_POLICY_SIMPLE_ENUM",
                            requiredCrossUserPermission =
                                    "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS",
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            defaultValue = ENUM_ENTRY_2,
            intDef = SimpleEnumPolicyEnum.class,
            resolutionMechanism = @EnumResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> SIMPLE_ENUM_POLICY =
            new PolicyIdentifier<>("SIMPLE_ENUM_POLICY");

    /** Enum policy with mostRestrictive resolution mechanism. */
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                2, // POLICY_SCOPE_DEVICE
                                3 // POLICY_SCOPE_PARENT_USER
                            },
                            affectedResource = 1, // RESOURCE_DEVICE_WIDE
                            requiredPermission = "android.permission.MANAGE_POLICY_SIMPLE_ENUM",
                            requiredCrossUserPermission =
                                    "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS",
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            defaultValue = ENUM_ENTRY_2,
            intDef = SimpleEnumPolicyEnum.class,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {ENUM_ENTRY_1, ENUM_ENTRY_2, ENUM_ENTRY_3}))
    public static final PolicyIdentifier<Integer> MOST_RESTRICTIVE_ENUM_POLICY =
            new PolicyIdentifier<>("MOST_RESTRICTIVE_ENUM_POLICY");

    /** Enum policy with notCoexistent resolution mechanism. */
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                2, // POLICY_SCOPE_DEVICE
                                3 // POLICY_SCOPE_PARENT_USER
                            },
                            affectedResource = 1, // RESOURCE_DEVICE_WIDE
                            requiredPermission = "android.permission.MANAGE_POLICY_SIMPLE_ENUM",
                            requiredCrossUserPermission =
                                    "android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS",
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = DISALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            defaultValue = ENUM_ENTRY_2,
            intDef = SimpleEnumPolicyEnum.class,
            resolutionMechanism = @EnumResolutionMechanism(notCoexistable = true))
    public static final PolicyIdentifier<Integer> NOT_COEXISTANT_ENUM_POLICY =
            new PolicyIdentifier<>("NOT_COEXISTANT_ENUM_POLICY");
}

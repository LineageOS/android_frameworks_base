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

package android.app.admin.policy;

import static android.Manifest.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_FACTORY_RESET;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_USER;
import static android.app.admin.DevicePolicyManager.RESOURCE_PER_USER;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_DISALLOW_FACTORY_RESET;
import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED;
import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.app.admin.PolicyIdentifier;
import android.app.admin.PolicyIdentifier.SimplePolicyIdentifier;
import android.processor.devicepolicy.AllowedDpcTypes;
import android.processor.devicepolicy.AllowedRoles;
import android.processor.devicepolicy.EnumPolicyDefinition;
import android.processor.devicepolicy.EnumResolutionMechanism;
import android.processor.devicepolicy.PolicyDefinition;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Policies related to security. */
@FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_FACTORY_RESET)
public final class Security {

    private Security() {}

    /** The settings menu of the user has factory reset disabled. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_FACTORY_RESET)
    public static final int FACTORY_RESET_DISALLOWED = 1;

    /** The settings menu of the user has the factory reset option. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_FACTORY_RESET)
    public static final int FACTORY_RESET_ALLOWED = 2;

    /** Possible values {@link #FACTORY_RESET} */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"FACTORY_RESET_"},
            value = {
                FACTORY_RESET_DISALLOWED,
                FACTORY_RESET_ALLOWED,
            })
    public @interface FactoryResetValue {}

    /**
     * Policy that controls if the factory reset option is available in the settings menu. Even if
     * it is disabled factory reset might still be possible through other means.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_FACTORY_RESET)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_DEVICE, POLICY_SCOPE_USER},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_FACTORY_RESET,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            financedDeviceOwner = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            intDef = FactoryResetValue.class,
            defaultValue = FACTORY_RESET_ALLOWED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                FACTORY_RESET_DISALLOWED,
                                FACTORY_RESET_ALLOWED,
                            }))
    public static final PolicyIdentifier<Integer> FACTORY_RESET =
            new SimplePolicyIdentifier<>("FACTORY_RESET");
}

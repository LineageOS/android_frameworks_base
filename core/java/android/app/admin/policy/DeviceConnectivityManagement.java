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
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_PHYSICAL_SIM;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE;
import static android.app.admin.DevicePolicyManager.RESOURCE_DEVICE_WIDE;
import static android.app.admin.flags.Flags.FLAG_PHYSICAL_SIM_POLICY;
import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED;
import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.app.admin.PolicyIdentifier;
import android.processor.devicepolicy.AllowedDpcTypes;
import android.processor.devicepolicy.AllowedRoles;
import android.processor.devicepolicy.EnumPolicyDefinition;
import android.processor.devicepolicy.EnumResolutionMechanism;
import android.processor.devicepolicy.PolicyDefinition;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Policies related to device connectivity management. */
@FlaggedApi(FLAG_PHYSICAL_SIM_POLICY)
public class DeviceConnectivityManagement {

    private DeviceConnectivityManagement() {}

    /** Specifies that the user is allowed to use physical SIMs on the device. */
    @FlaggedApi(FLAG_PHYSICAL_SIM_POLICY)
    public static final int PHYSICAL_SIM_ALLOWED = 1;

    /** Specifies that the user is NOT allowed to use physical SIMs on the device. */
    @FlaggedApi(FLAG_PHYSICAL_SIM_POLICY)
    public static final int PHYSICAL_SIM_DISALLOWED = 2;

    /** TODO: Document this properly. */
    @Hide
    @IntDef(
            prefix = {"PHYSICAL_SIM_"},
            value = {PHYSICAL_SIM_ALLOWED, PHYSICAL_SIM_DISALLOWED})
    @Retention(RetentionPolicy.SOURCE)
    public @interface PhysicalSimValue {}

    /**
     * Policy that controls whether the usage of physical SIMs is allowed.
     *
     * <p>When enforced, this policy blocks all functionality of physical SIMs, effectively
     * preventing them from being activated or used on the device. This policy does not affect any
     * embedded SIMs (eSIMs).
     *
     * <p><b>Warning:</b> This policy applies immediately upon enablement. Callers should proceed
     * with caution to avoid unintended user disruption.
     */
    @FlaggedApi(FLAG_PHYSICAL_SIM_POLICY)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            requiredPermission = MANAGE_DEVICE_POLICY_PHYSICAL_SIM,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = PhysicalSimValue.class,
            defaultValue = PHYSICAL_SIM_ALLOWED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {PHYSICAL_SIM_DISALLOWED, PHYSICAL_SIM_ALLOWED}))
    public static final PolicyIdentifier<Integer> PHYSICAL_SIM =
            new PolicyIdentifier<>("PHYSICAL_SIM");
}

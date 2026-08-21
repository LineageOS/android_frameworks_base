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

import static android.Manifest.permission.MANAGE_DEVICE_POLICY_MANAGED_SUBSCRIPTIONS;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE;
import static android.app.admin.DevicePolicyManager.RESOURCE_DEVICE_WIDE;
import static android.app.admin.flags.Flags.FLAG_MANAGED_ESIM_OUTGOING_TRANSFER_POLICY;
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

/** Controls for device radio settings. */
@FlaggedApi(FLAG_MANAGED_ESIM_OUTGOING_TRANSFER_POLICY)
public class DeviceRadioState {

    private DeviceRadioState() {}

    /** Specifies that the user is allowed to transfer managed eSIMs from the device. */
    @FlaggedApi(FLAG_MANAGED_ESIM_OUTGOING_TRANSFER_POLICY)
    public static final int MANAGED_ESIM_OUTGOING_TRANSFER_ALLOWED = 1;

    /** Specifies that the user is not allowed to transfer managed eSIMs from the device. */
    @FlaggedApi(FLAG_MANAGED_ESIM_OUTGOING_TRANSFER_POLICY)
    public static final int MANAGED_ESIM_OUTGOING_TRANSFER_DISALLOWED = 2;

    /** Possible values of {@link #MANAGED_ESIM_OUTGOING_TRANSFER}. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"MANAGED_ESIM_OUTGOING_TRANSFER_"},
            value = {
                MANAGED_ESIM_OUTGOING_TRANSFER_ALLOWED,
                MANAGED_ESIM_OUTGOING_TRANSFER_DISALLOWED
            })
    public @interface ManagedEsimOutgoingTransfer {}

    /**
     * Policy that controls whether outgoing transfer is allowed for managed embedded subscriptions.
     */
    @FlaggedApi(FLAG_MANAGED_ESIM_OUTGOING_TRANSFER_POLICY)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            requiredPermission = MANAGE_DEVICE_POLICY_MANAGED_SUBSCRIPTIONS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            intDef = ManagedEsimOutgoingTransfer.class,
            defaultValue = MANAGED_ESIM_OUTGOING_TRANSFER_ALLOWED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                MANAGED_ESIM_OUTGOING_TRANSFER_DISALLOWED,
                                MANAGED_ESIM_OUTGOING_TRANSFER_ALLOWED
                            }))
    public static final PolicyIdentifier<Integer> MANAGED_ESIM_OUTGOING_TRANSFER =
            new SimplePolicyIdentifier<>("MANAGED_ESIM_OUTGOING_TRANSFER");
}

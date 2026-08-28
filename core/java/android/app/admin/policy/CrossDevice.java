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
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_TASK_CONTINUITY_HANDOFF;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_PARENT_USER;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_USER;
import static android.app.admin.DevicePolicyManager.RESOURCE_PER_USER;
import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED;
import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.app.admin.PolicyIdentifier;
import android.app.admin.PolicyIdentifier.SimplePolicyIdentifier;
import android.app.admin.flags.Flags;
import android.processor.devicepolicy.AllowedDpcTypes;
import android.processor.devicepolicy.AllowedRoles;
import android.processor.devicepolicy.EnumPolicyDefinition;
import android.processor.devicepolicy.EnumResolutionMechanism;
import android.processor.devicepolicy.PolicyDefinition;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Policies related to cross-device experiences. */
@FlaggedApi(Flags.FLAG_POLICY_STREAMLINING_TASK_CONTINUITY_HANDOFF)
public final class CrossDevice {

    private CrossDevice() {}

    /**
     * Value for {@link #TASK_CONTINUITY_HANDOFF} indicating that task continuity handoff is
     * allowed. Applications will be able to send data and exchange task metadata with other devices
     * for Handoff.
     */
    @FlaggedApi(Flags.FLAG_POLICY_STREAMLINING_TASK_CONTINUITY_HANDOFF)
    public static final int TASK_CONTINUITY_HANDOFF_ALLOWED = 1;

    /**
     * Value for {@link #TASK_CONTINUITY_HANDOFF} indicating that task continuity handoff is
     * disallowed. No applications will be able to send data to other devices for Handoff, nor will
     * the current device exchange task metadata for other devices.
     */
    @FlaggedApi(Flags.FLAG_POLICY_STREAMLINING_TASK_CONTINUITY_HANDOFF)
    public static final int TASK_CONTINUITY_HANDOFF_DISALLOWED = 2;

    /** Valid values for the {@link #TASK_CONTINUITY_HANDOFF} policy. */
    @Hide
    @IntDef(
            prefix = {"TASK_CONTINUITY_HANDOFF_"},
            value = {TASK_CONTINUITY_HANDOFF_ALLOWED, TASK_CONTINUITY_HANDOFF_DISALLOWED})
    @Retention(RetentionPolicy.SOURCE)
    public @interface TaskContinuityHandoffValue {}

    /**
     * Policy that controls if the user is allowed to hand off tasks to other devices. When
     * disallowed, no applications will be able to send data to other devices for Handoff, nor will
     * the current device exchange task metadata for other devices.
     *
     * <p>This policy shares internal state with {@link
     * android.os.UserManager#DISALLOW_TASK_CONTINUITY_HANDOFF}. Using both simultaneously will
     * cause undefined behavior.
     */
    @FlaggedApi(Flags.FLAG_POLICY_STREAMLINING_TASK_CONTINUITY_HANDOFF)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {
                                POLICY_SCOPE_DEVICE,
                                POLICY_SCOPE_PARENT_USER,
                                POLICY_SCOPE_USER
                            },
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_TASK_CONTINUITY_HANDOFF,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            intDef = TaskContinuityHandoffValue.class,
            defaultValue = TASK_CONTINUITY_HANDOFF_ALLOWED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                TASK_CONTINUITY_HANDOFF_DISALLOWED,
                                TASK_CONTINUITY_HANDOFF_ALLOWED
                            }))
    public static final PolicyIdentifier<Integer> TASK_CONTINUITY_HANDOFF =
            new SimplePolicyIdentifier<>("TASK_CONTINUITY_HANDOFF");
}

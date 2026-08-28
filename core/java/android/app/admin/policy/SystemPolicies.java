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
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_FIRST_USE_HINTS;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_FUN;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_USER;
import static android.app.admin.DevicePolicyManager.RESOURCE_PER_USER;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_EASTER_EGGS;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_FIRST_USE_HINTS;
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

/** Policies related to system settings. */
@FlaggedApi(FLAG_POLICY_STREAMLINING_EASTER_EGGS)
public final class SystemPolicies {

    private SystemPolicies() {}

    /** Easter eggs are disallowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_EASTER_EGGS)
    public static final int EASTER_EGGS_DISALLOWED = 1;

    /** Easter eggs are allowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_EASTER_EGGS)
    public static final int EASTER_EGGS_ALLOWED = 2;

    /** Possible values {@link #EASTER_EGGS} */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"EASTER_EGGS_"},
            value = {
                EASTER_EGGS_DISALLOWED,
                EASTER_EGGS_ALLOWED,
            })
    public @interface EasterEggsValue {}

    /**
     * Policy that controls whether the user is allowed to access various Easter egg games.
     *
     * <p>Note: This policy shares internal state with {@link android.os.UserManager#DISALLOW_FUN}.
     * Using both simultaneously will cause undefined behavior.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_EASTER_EGGS)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_FUN,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            profileOwnerOnUser0 = ALLOWED,
                                            fullUserProfileOwner = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            intDef = EasterEggsValue.class,
            defaultValue = EASTER_EGGS_ALLOWED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                EASTER_EGGS_DISALLOWED,
                                EASTER_EGGS_ALLOWED,
                            }))
    public static final PolicyIdentifier<Integer> EASTER_EGGS =
            new SimplePolicyIdentifier<>("EASTER_EGGS");

    /** First-use hints are enabled (not skipped). */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_FIRST_USE_HINTS)
    public static final int FIRST_USE_HINTS_ENABLED = 1;

    /** First-use hints are disabled (skipped). */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_FIRST_USE_HINTS)
    public static final int FIRST_USE_HINTS_DISABLED = 2;

    /** Possible values for {@link #FIRST_USE_HINTS}. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"FIRST_USE_HINTS_"},
            value = {
                FIRST_USE_HINTS_ENABLED,
                FIRST_USE_HINTS_DISABLED,
            })
    public @interface FirstUseHintsValue {}

    /**
     * Policy that controls whether first-use hints are shown or skipped for the user.
     *
     * <p>First-use hints are introductory prompts and onboarding hints displayed when an
     * application or feature is launched for the first time.
     *
     * <p>When changed for an existing user, the new setting applies to subsequent application
     * launches and does not retroactively re-show or dismiss hints that have already been
     * displayed.
     *
     * <p>This policy shares internal state with {@link
     * android.provider.Settings.Secure#SKIP_FIRST_USE_HINTS}. Using both simultaneously will cause
     * undefined behavior.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_FIRST_USE_HINTS)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_FIRST_USE_HINTS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            profileOwnerOnUser0 = DISALLOWED,
                                            fullUserProfileOwner = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            intDef = FirstUseHintsValue.class,
            defaultValue = FIRST_USE_HINTS_ENABLED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {FIRST_USE_HINTS_ENABLED, FIRST_USE_HINTS_DISABLED}))
    public static final PolicyIdentifier<Integer> FIRST_USE_HINTS =
            new SimplePolicyIdentifier<>("FIRST_USE_HINTS");
}

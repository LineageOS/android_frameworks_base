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
 * distributed under separate license, the "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app.admin.policy;

import static android.Manifest.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_LOCK_SCREEN_MESSAGE;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_SUPPORT_MESSAGE;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_USER;
import static android.app.admin.DevicePolicyManager.RESOURCE_DEVICE_WIDE;
import static android.app.admin.DevicePolicyManager.RESOURCE_PER_USER;
import static android.app.admin.PolicySizeVerifier.MAX_SHORT_SUPPORT_MESSAGE_LENGTH;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_LOCKSCREEN_MESSAGE;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_SHORT_SUPPORT_MESSAGE;
import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED;
import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.app.admin.DeviceAdminReceiver;
import android.app.admin.PolicyIdentifier;
import android.app.admin.PolicyIdentifier.SimplePolicyIdentifier;
import android.content.Intent;
import android.processor.devicepolicy.AllowedDpcTypes;
import android.processor.devicepolicy.AllowedRoles;
import android.processor.devicepolicy.PolicyDefinition;
import android.processor.devicepolicy.StringPolicyDefinition;
import android.processor.devicepolicy.StringResolutionMechanism;
import android.processor.devicepolicy.StringValidation;

/** Branding related policies. */
@FlaggedApi(FLAG_POLICY_STREAMLINING_LOCKSCREEN_MESSAGE)
public class Branding {

    private Branding() {}

    /**
     * Policy that sets a custom message to be shown on the lock screen. This message is displayed
     * on the device screen when locked, and is useful for a lost or stolen device.
     *
     * <p>The message set using this method overrides any owner information manually set by the user
     * and prevents the user from further changing it.
     *
     * <p>If the message is {@code null} then the device owner info is cleared and the user owner
     * info is shown on the lock screen if it is set.
     *
     * <p>If the message contains only whitespaces then the message on the lock screen will be blank
     * and the user will not be allowed to change it.
     *
     * <p>If the message needs to be localized, it is the responsibility of the {@link
     * DeviceAdminReceiver} to listen to the {@link Intent#ACTION_LOCALE_CHANGED} broadcast and set
     * a new version of this string accordingly.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_LOCKSCREEN_MESSAGE)
    @NonNull
    @StringPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            requiredPermission = MANAGE_DEVICE_POLICY_LOCK_SCREEN_MESSAGE,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            resolutionMechanism = @StringResolutionMechanism(custom = true),
            validation = @StringValidation(emptyStringAllowed = false))
    public static final PolicyIdentifier<String> LOCK_SCREEN_MESSAGE =
            new SimplePolicyIdentifier<>("LOCK_SCREEN_MESSAGE");

    /**
     * Policy that sets a custom message to be shown to the user in a dialog box when they try to
     * perform a restricted action.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SHORT_SUPPORT_MESSAGE)
    @NonNull
    @StringPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_SUPPORT_MESSAGE,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            financedDeviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            validation = @StringValidation(maxLength = MAX_SHORT_SUPPORT_MESSAGE_LENGTH),
            resolutionMechanism = @StringResolutionMechanism(notCoexistable = true))
    public static final PolicyIdentifier<String> SHORT_SUPPORT_MESSAGE =
            new SimplePolicyIdentifier<>("SHORT_SUPPORT_MESSAGE");
}

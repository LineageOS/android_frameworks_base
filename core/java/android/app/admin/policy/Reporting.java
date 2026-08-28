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
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_DEVICE_SECURITY_LOGGING;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_NETWORK_LOGGING;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_USER_SECURITY_LOGGING;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_USER;
import static android.app.admin.DevicePolicyManager.RESOURCE_DEVICE_WIDE;
import static android.app.admin.DevicePolicyManager.RESOURCE_PER_USER;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_NETWORK_LOGGING_ENABLED;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED;
import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED;
import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED_WHEN_AFFILIATED;
import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.app.admin.DevicePolicyManager;
import android.app.admin.PolicyIdentifier;
import android.app.admin.PolicyIdentifier.SimplePolicyIdentifier;
import android.processor.devicepolicy.AllowedDpcTypes;
import android.processor.devicepolicy.AllowedRoles;
import android.processor.devicepolicy.EnumPolicyDefinition;
import android.processor.devicepolicy.EnumResolutionMechanism;
import android.processor.devicepolicy.PolicyDefinition;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Class containing policy definitions for Reporting. */
@FlaggedApi(FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED)
public final class Reporting {
    private Reporting() {}

    /** Network logging is enabled. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_NETWORK_LOGGING_ENABLED)
    public static final int NETWORK_LOGGING_ENABLED = 1;

    /** Network logging is disabled. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_NETWORK_LOGGING_ENABLED)
    public static final int NETWORK_LOGGING_DISABLED = 2;

    /** Possible values for {@link #NETWORK_LOGGING}. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"NETWORK_LOGGING_"},
            value = {
                NETWORK_LOGGING_ENABLED,
                NETWORK_LOGGING_DISABLED,
            })
    public @interface NetworkLoggingValue {}

    /**
     * Policy that controls whether network logging is enabled or disabled.
     *
     * <p>Network logs contain DNS lookup and connect() library call events. The following library
     * functions are recorded while network logging is active:
     *
     * <ul>
     *   <li>{@code getaddrinfo()}
     *   <li>{@code gethostbyname()}
     *   <li>{@code connect()}
     * </ul>
     *
     * <p>Network logging is a low-overhead tool for forensics but it is not guaranteed to use full
     * system call logging; event reporting is enabled by default for all processes but not strongly
     * enforced. Events from applications using alternative implementations of libc, making direct
     * kernel calls, or deliberately obfuscating traffic may not be recorded.
     *
     * <p>Some common network events may not be reported. For example:
     *
     * <ul>
     *   <li>Applications may hardcode IP addresses to reduce the number of DNS lookups, or use an
     *       alternative system for name resolution, and so avoid calling {@code getaddrinfo()} or
     *       {@code gethostbyname}.
     *   <li>Applications may use datagram sockets for performance reasons, for example for a game
     *       client. Calling {@code connect()} is unnecessary for this kind of socket, so it will
     *       not trigger a network event.
     * </ul>
     *
     * <p>It is possible to directly intercept layer 3 traffic leaving the device using an always-on
     * VPN service. See {@link DevicePolicyManager#setAlwaysOnVpnPackage} and {@link
     * android.net.VpnService} for details.
     *
     * <p><strong>Note:</strong> The device owner won't be able to retrieve network logs if there
     * are unaffiliated secondary users or profiles on the device, regardless of whether the feature
     * is enabled. Logs will be discarded if the internal buffer fills up while waiting for all
     * users to become affiliated. Therefore it's recommended that affiliation ids are set for new
     * users as soon as possible after provisioning via {@link
     * DevicePolicyManager#setAffiliationIds}.
     *
     * @see DevicePolicyManager#setAffiliationIds
     * @see DevicePolicyManager#retrieveNetworkLogs
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_NETWORK_LOGGING_ENABLED)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_NETWORK_LOGGING,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED_WHEN_AFFILIATED,
                                            profileOwnerOnUser0 = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = NetworkLoggingValue.class,
            defaultValue = NETWORK_LOGGING_DISABLED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {NETWORK_LOGGING_ENABLED, NETWORK_LOGGING_DISABLED}))
    public static final PolicyIdentifier<Integer> NETWORK_LOGGING =
            new SimplePolicyIdentifier<>("NETWORK_LOGGING");

    /** Security logging is enabled. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED)
    public static final int SECURITY_LOGGING_ENABLED = 1;

    /** Security logging is disabled. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED)
    public static final int SECURITY_LOGGING_DISABLED = 2;

    /** Possible values for {@link #USER_SECURITY_LOGGING} and {@link #DEVICE_SECURITY_LOGGING}. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"SECURITY_LOGGING_"},
            value = {
                SECURITY_LOGGING_ENABLED,
                SECURITY_LOGGING_DISABLED,
            })
    public @interface SecurityLoggingValue {}

    /**
     * Policy that controls whether user-specific security logging is enabled or disabled.
     *
     * <p>Security logs contain various information intended for security auditing purposes. Because
     * this policy is user-specific, only events occurring within the target user or profile
     * boundary are captured; any events occurring outside this boundary are entirely out of scope.
     *
     * @see android.app.admin.SecurityLog.SecurityEvent
     * @see DevicePolicyManager#retrieveSecurityLogs
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_USER_SECURITY_LOGGING,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = SecurityLoggingValue.class,
            defaultValue = SECURITY_LOGGING_DISABLED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                SECURITY_LOGGING_ENABLED,
                                SECURITY_LOGGING_DISABLED
                            }))
    public static final PolicyIdentifier<Integer> USER_SECURITY_LOGGING =
            new SimplePolicyIdentifier<>("USER_SECURITY_LOGGING");

    /**
     * Policy that controls whether device-wide security logging is enabled or disabled.
     *
     * <p>Security logs contain various information intended for security auditing purposes. Because
     * this policy is device-wide, it controls the logging of global, non-user-specific events
     * across the device.
     *
     * <p>All per-user logs are only controlled by {@code USER_SECURITY_LOGGING}, while {@code
     * DEVICE_SECURITY_LOGGING} controls global events, some of which are still privacy-sensitive
     * like physical volume mount or user login/logout events.
     *
     * <p>{@code DEVICE_SECURITY_LOGGING} operates in two modes: redacting and non-redacting.
     * Whether it operates in redacting mode depends on whether there is any non-affiliated user on
     * the device:
     *
     * <ul>
     *   <li>For Device Owner (DO) and Device Controller (DC) with only affiliated users, it will be
     *       non-redacting.
     *   <li>For COPE Profile Owner (PO) and Device Controller (DC) with non-affiliated users, it
     *       will be redacting.
     * </ul>
     *
     * <p>Therefore, for DO, it will need to turn on {@code DEVICE_SECURITY_LOGGING} as well as
     * {@code USER_SECURITY_LOGGING} for full device-scope logging.
     *
     * <p><strong>Note:</strong> The device owner won't be able to retrieve security logs if there
     * are unaffiliated secondary users or profiles on the device, regardless of whether the feature
     * is enabled. Logs will be discarded if the internal buffer fills up while waiting for all
     * users to become affiliated. Therefore it's recommended that affiliation ids be set for new
     * users as soon as possible after provisioning via {@link
     * DevicePolicyManager#setAffiliationIds}. Non device owners are not subject to this restriction
     * since all privacy-sensitive events happening outside the managed profile would have been
     * redacted already.
     *
     * @see android.app.admin.SecurityLog.SecurityEvent
     * @see DevicePolicyManager#setAffiliationIds
     * @see DevicePolicyManager#retrieveSecurityLogs
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            requiredPermission = MANAGE_DEVICE_POLICY_DEVICE_SECURITY_LOGGING,
                            // We do not require MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL since the
                            // logs are redacted across users for non-affiliated users.
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = SecurityLoggingValue.class,
            defaultValue = SECURITY_LOGGING_DISABLED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                SECURITY_LOGGING_ENABLED,
                                SECURITY_LOGGING_DISABLED
                            }))
    public static final PolicyIdentifier<Integer> DEVICE_SECURITY_LOGGING =
            new SimplePolicyIdentifier<>("DEVICE_SECURITY_LOGGING");
}

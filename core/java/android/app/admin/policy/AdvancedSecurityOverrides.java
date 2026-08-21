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
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_SECURITY_CRITICAL;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_CONTENT_PROTECTION;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_DEVELOPER_OPTIONS;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_INSTALL_UNKNOWN_SOURCES;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_MTE;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_SAFE_BOOT;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_USER;
import static android.app.admin.DevicePolicyManager.RESOURCE_DEVICE_WIDE;
import static android.app.admin.DevicePolicyManager.RESOURCE_PER_USER;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CONTENT_PROTECTION;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_DEVELOPER_OPTIONS;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_MEMORY_TAGGING_EXTENSION;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_SAFE_BOOT;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_UNTRUSTED_APPS;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_VERIFY_APPS;
import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED;
import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.app.admin.DevicePolicyManager;
import android.app.admin.PolicyIdentifier;
import android.app.admin.PolicyIdentifier.SimplePolicyIdentifier;
import android.app.admin.UnsupportedHardwareException;
import android.processor.devicepolicy.AllowedDpcTypes;
import android.processor.devicepolicy.AllowedRoles;
import android.processor.devicepolicy.EnumPolicyDefinition;
import android.processor.devicepolicy.EnumResolutionMechanism;
import android.processor.devicepolicy.PolicyDefinition;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Advanced security settings. These policies could make a managed device less secure, so DPCs might
 * want to consider always setting these policies.
 */
@FlaggedApi(FLAG_POLICY_STREAMLINING_CONTENT_PROTECTION)
public class AdvancedSecurityOverrides {

    private AdvancedSecurityOverrides() {}

    /** Safe boot is disallowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SAFE_BOOT)
    public static final int SAFE_BOOT_DISALLOWED = 1;

    /** Safe boot is allowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SAFE_BOOT)
    public static final int SAFE_BOOT_ALLOWED = 2;

    /** Possible values {@link #SAFE_BOOT} */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"SAFE_BOOT_"},
            value = {
                SAFE_BOOT_DISALLOWED,
                SAFE_BOOT_ALLOWED,
            })
    public @interface SafeBootValue {}

    /**
     * Policy that controls whether the user is allowed to reboot the device into safe boot mode.
     *
     * <p>Note: This policy shares internal state with {@link
     * android.os.UserManager#DISALLOW_SAFE_BOOT}. Using both simultaneously will cause undefined
     * behavior.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SAFE_BOOT)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            requiredPermission = MANAGE_DEVICE_POLICY_SAFE_BOOT,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED,
                                            financedDeviceOwner = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = SafeBootValue.class,
            defaultValue = SAFE_BOOT_ALLOWED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                SAFE_BOOT_DISALLOWED,
                                SAFE_BOOT_ALLOWED,
                            }))
    public static final PolicyIdentifier<Integer> SAFE_BOOT =
            new SimplePolicyIdentifier<>("SAFE_BOOT");

    /** Content protection is not applicable and the user can change it. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_CONTENT_PROTECTION)
    public static final int CONTENT_PROTECTION_USER_CHOICE =
            DevicePolicyManager.CONTENT_PROTECTION_NOT_CONTROLLED_BY_POLICY;

    /** Content protection is disabled and the user cannot change this. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_CONTENT_PROTECTION)
    public static final int CONTENT_PROTECTION_DISABLED =
            DevicePolicyManager.CONTENT_PROTECTION_DISABLED;

    /** Content protection is enabled and the user cannot change this. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_CONTENT_PROTECTION)
    public static final int CONTENT_PROTECTION_ENABLED =
            DevicePolicyManager.CONTENT_PROTECTION_ENABLED;

    /** Possible values of {@link CONTENT_PROTECTION} */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"CONTENT_PROTECTION_"},
            value = {
                CONTENT_PROTECTION_USER_CHOICE,
                CONTENT_PROTECTION_DISABLED,
                CONTENT_PROTECTION_ENABLED,
            })
    public @interface ContentProtectionValue {}

    /**
     * Policy that controls whether content protection, which scans for deceptive apps, is enabled
     * or disabled.
     *
     * <p>Content protection helps protect users from deceptive apps by scanning for malicious
     * behavior and phishing attempts. This policy allows admins to enforce or disable this scanning
     * behavior.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_CONTENT_PROTECTION)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_CONTENT_PROTECTION,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = ContentProtectionValue.class,
            defaultValue = CONTENT_PROTECTION_DISABLED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                CONTENT_PROTECTION_DISABLED,
                                CONTENT_PROTECTION_ENABLED,
                                CONTENT_PROTECTION_USER_CHOICE
                            }))
    public static final PolicyIdentifier<Integer> CONTENT_PROTECTION =
            new SimplePolicyIdentifier<>("CONTENT_PROTECTION");

    /**
     * Enum value for {@link #UNTRUSTED_APPS} indicating that installing apps from untrusted sources
     * is allowed.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_UNTRUSTED_APPS)
    public static final int UNTRUSTED_APPS_ALLOWED = 1;

    /**
     * Enum value for {@link #UNTRUSTED_APPS} indicating that installing apps from untrusted sources
     * is disallowed.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_UNTRUSTED_APPS)
    public static final int UNTRUSTED_APPS_DISALLOWED = 2;

    /** Possible values for {@link #UNTRUSTED_APPS}. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"UNTRUSTED_APPS_"},
            value = {UNTRUSTED_APPS_ALLOWED, UNTRUSTED_APPS_DISALLOWED})
    public @interface UntrustedAppsValue {}

    /**
     * Policy to control whether the user is allowed to enable the "Unknown Sources" setting, that
     * allows installation of apps from unknown sources. Unknown sources exclude ADB and special
     * apps such as trusted app stores.
     *
     * <p>Note: This policy shares internal state with {@link
     * android.os.UserManager#DISALLOW_INSTALL_UNKNOWN_SOURCES} and {@link
     * android.os.UserManager#DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY}. Using both simultaneously
     * will cause undefined behavior.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_UNTRUSTED_APPS)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_INSTALL_UNKNOWN_SOURCES,
                            requiredCrossUserPermission =
                                    MANAGE_DEVICE_POLICY_ACROSS_USERS_SECURITY_CRITICAL,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED,
                                            financedDeviceOwner = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = UntrustedAppsValue.class,
            defaultValue = UNTRUSTED_APPS_ALLOWED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                UNTRUSTED_APPS_DISALLOWED,
                                UNTRUSTED_APPS_ALLOWED,
                            }))
    public static final PolicyIdentifier<Integer> UNTRUSTED_APPS =
            new SimplePolicyIdentifier<>("UNTRUSTED_APPS");

    /** The user can choose whether the Memory Tagging Extension is enabled or not. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_MEMORY_TAGGING_EXTENSION)
    public static final int MEMORY_TAGGING_EXTENSION_USER_CHOICE =
            DevicePolicyManager.MTE_NOT_CONTROLLED_BY_POLICY;

    /** Memory Tagging Extension is enforced to be enabled. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_MEMORY_TAGGING_EXTENSION)
    public static final int MEMORY_TAGGING_EXTENSION_ENABLED = DevicePolicyManager.MTE_ENABLED;

    /** Memory Tagging Extension is enforced to be disabled. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_MEMORY_TAGGING_EXTENSION)
    public static final int MEMORY_TAGGING_EXTENSION_DISABLED = DevicePolicyManager.MTE_DISABLED;

    /** Possible values {@link #MEMORY_TAGGING_EXTENSION} */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"MEMORY_TAGGING_EXTENSION_"},
            value = {
                MEMORY_TAGGING_EXTENSION_USER_CHOICE,
                MEMORY_TAGGING_EXTENSION_ENABLED,
                MEMORY_TAGGING_EXTENSION_DISABLED,
            })
    @FlaggedApi(FLAG_POLICY_STREAMLINING_MEMORY_TAGGING_EXTENSION)
    public @interface MemoryTaggingExtensionValue {}

    /**
     * Policy that controls the Memory Tagging Extension (MTE) state.
     *
     * <p>The MTE is an ARM-specific CPU feature that helps detect memory safety violations. This
     * policy allows enterprise admins to enforce MTE to be always enabled, always disabled, or
     * leave it to the user's choice.
     *
     * <p>Note that modifying this hardware-level memory tagging state is a sensitive operation that
     * affects the entire device and requires a device reboot to take effect.
     *
     * <p>Hardware Support: Because MTE is an ARM-specific feature, it is not supported on all
     * architectures (such as x86 devices). If an admin attempts to set this policy to enforce or
     * disable MTE on hardware that lacks MTE support, {@link DevicePolicyManager#setPolicy} will
     * throw an {@link UnsupportedHardwareException}.
     *
     * <p>Note that setting this policy to {@link #MEMORY_TAGGING_EXTENSION_DISABLED} is restricted
     * to device owner admins only. If a non-device owner admin (such as a profile owner of an
     * organization-owned device) attempts to set this policy to {@link
     * #MEMORY_TAGGING_EXTENSION_DISABLED}, {@link DevicePolicyManager#setPolicy} will throw a
     * {@link SecurityException}.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_MEMORY_TAGGING_EXTENSION)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            requiredPermission = MANAGE_DEVICE_POLICY_MTE,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = MemoryTaggingExtensionValue.class,
            defaultValue = MEMORY_TAGGING_EXTENSION_USER_CHOICE,
            resolutionMechanism = @EnumResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> MEMORY_TAGGING_EXTENSION =
            new SimplePolicyIdentifier<>("MEMORY_TAGGING_EXTENSION");

    /** Application verification is enforced and the user can not turn it off. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_VERIFY_APPS)
    public static final int VERIFY_APPS_ENABLED = 1;

    /** Application verification is not enforced and the user can choose whether to enable it. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_VERIFY_APPS)
    public static final int VERIFY_APPS_USER_CHOICE = 2;

    /** Possible values {@link #VERIFY_APPS} */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"VERIFY_APPS_"},
            value = {
                VERIFY_APPS_ENABLED,
                VERIFY_APPS_USER_CHOICE,
            })
    public @interface VerifyAppsValue {}

    /**
     * Policy that controls whether application verification is enforced. When enforced, the user
     * can not turn off application verification.
     *
     * <p>Note: This policy shares internal state with {@link
     * android.os.UserManager#ENSURE_VERIFY_APPS}. Using both simultaneously will cause undefined
     * behavior.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_VERIFY_APPS)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            requiredPermission = MANAGE_DEVICE_POLICY_INSTALL_UNKNOWN_SOURCES,
                            requiredCrossUserPermission =
                                    MANAGE_DEVICE_POLICY_ACROSS_USERS_SECURITY_CRITICAL,
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED),
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            financedDeviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED)),
            intDef = VerifyAppsValue.class,
            defaultValue = VERIFY_APPS_USER_CHOICE,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                VERIFY_APPS_ENABLED,
                                VERIFY_APPS_USER_CHOICE,
                            }))
    public static final PolicyIdentifier<Integer> VERIFY_APPS =
            new SimplePolicyIdentifier<>("VERIFY_APPS");

    /** Developer options are disallowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_DEVELOPER_OPTIONS)
    public static final int DEVELOPER_OPTIONS_DISALLOWED = 1;

    /** Developer options are allowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_DEVELOPER_OPTIONS)
    public static final int DEVELOPER_OPTIONS_ALLOWED = 2;

    /** Possible values {@link #DEVELOPER_OPTIONS} */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"DEVELOPER_OPTIONS_"},
            value = {
                DEVELOPER_OPTIONS_DISALLOWED,
                DEVELOPER_OPTIONS_ALLOWED,
            })
    public @interface DeveloperOptionsValue {}

    /**
     * Policy that specifies if a user is disallowed from enabling or accessing developer options.
     * When disallowed, it disables developer options immediately, including USB debugging.
     *
     * <p>This policy shares internal state with {@link
     * android.os.UserManager#DISALLOW_DEBUGGING_FEATURES}. Using both simultaneously will cause
     * undefined behavior.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_DEVELOPER_OPTIONS)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = POLICY_SCOPE_DEVICE,
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            requiredPermission = MANAGE_DEVICE_POLICY_DEVELOPER_OPTIONS,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED),
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED,
                                            financedDeviceOwner = ALLOWED)),
            intDef = DeveloperOptionsValue.class,
            defaultValue = DEVELOPER_OPTIONS_ALLOWED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                DEVELOPER_OPTIONS_DISALLOWED,
                                DEVELOPER_OPTIONS_ALLOWED,
                            }))
    public static final PolicyIdentifier<Integer> DEVELOPER_OPTIONS =
            new SimplePolicyIdentifier<>("DEVELOPER_OPTIONS");
}

/*
 * Copyright (C) 2025 The Android Open Source Project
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

package android.app.admin;

import static android.Manifest.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS_SECURITY_CRITICAL;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_APPS_CONTROL;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_ASSIST_CONTENT;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_BLUETOOTH;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_CONTENT_SAFETY_APPS;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_FACTORY_RESET;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_FUN;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_INSTALL_UNKNOWN_SOURCES;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_LOCKSCREEN_MESSAGE;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_MANAGED_SUBSCRIPTIONS;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_SAFE_BOOT;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_SCREEN_CAPTURE;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_UNIVERSAL_CLIPBOARD;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_VPN;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_WIFI;
import static android.Manifest.permission.SET_TIME;
import static android.Manifest.permission.SET_TIME_ZONE;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_USER;
import static android.app.admin.DevicePolicyManager.RESOURCE_DEVICE_WIDE;
import static android.app.admin.DevicePolicyManager.RESOURCE_PER_USER;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_APP_INSTALL;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_APP_UNINSTALL;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_ASSIST_CONTENT;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_AUTO_TIME;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_AUTO_TIME_ZONE;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_DISALLOW_FACTORY_RESET;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_EASTER_EGGS;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_LOCKSCREEN_MESSAGE;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_SAFE_BOOT;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_SCREEN_CAPTURE_API;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_USER_CONFIGURED_VPN;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_VERIFY_APPS;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_WIFI_NETWORK_SELECTION;
import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED;
import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

import android.annotation.FlaggedApi;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.app.admin.flags.Flags;
import android.processor.devicepolicy.AllowedDpcTypes;
import android.processor.devicepolicy.AllowedRoles;
import android.processor.devicepolicy.EnumPolicyDefinition;
import android.processor.devicepolicy.EnumResolutionMechanism;
import android.processor.devicepolicy.ListOfPackagePolicyDefinition;
import android.processor.devicepolicy.ListResolutionMechanism;
import android.processor.devicepolicy.PolicyDefinition;
import android.processor.devicepolicy.StringPolicyDefinition;
import android.processor.devicepolicy.StringResolutionMechanism;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;

/**
 * Represents a type safe identifier for a policy. Use it as a key for {@link
 * DevicePolicyManager#setPolicy setPolicy} and related APIs.
 *
 * <p>Policies should be structured as:
 *
 * <pre>{@code
 * {@literal @}TypePolicyDefinition
 * private static final PolicyIdentifier<Type> POLICY_NAME =
 *     new PolicyIdentifier<>("POLICY_NAME");
 * }</pre>
 *
 * <p>Currently policy definitions are restricted to fields of {@link PolicyIdentifier}. This
 * restriction might be lifted in the future.
 *
 * @param <T> Represents the type of the value that is associated with this identifier.
 */
@FlaggedApi(FLAG_POLICY_STREAMLINING)
public final class PolicyIdentifier<T> {
    private final String mId;

    /**
     * Create an instance of PolicyIdentifier. Should only be used to create the static definitions
     * below.
     *
     * <p><b>This API is only public for testing purposes. Real applications should only use the
     * static instances defined below.</b>
     */
    public PolicyIdentifier(@NonNull String id) {
        this.mId = id;
    }

    /**
     * Get the string representation of this identifier.
     *
     * @return The string representation of this identifier
     * @hide
     */
    @NonNull
    public String getId() {
        return mId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PolicyIdentifier)) return false;
        PolicyIdentifier<?> that = (PolicyIdentifier<?>) o;
        return mId.equals(that.mId);
    }

    @Override
    public int hashCode() {
        return mId.hashCode();
    }

    @Override
    @NonNull
    public String toString() {
        return mId;
    }

    // LINT.IfChange

    /**
     * Screen capture is disallowed. See {@link android.view.Display#FLAG_SECURE} for more details
     * on how blocking works.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SCREEN_CAPTURE_API)
    public static final int SCREEN_CAPTURE_DISALLOWED = 1;

    /** Screen capture is allowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SCREEN_CAPTURE_API)
    public static final int SCREEN_CAPTURE_ALLOWED = 2;

    /**
     * Possible values {@link SCREEN_CAPTURE}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"SCREEN_CAPTURE_"},
            value = {
                SCREEN_CAPTURE_DISALLOWED,
                SCREEN_CAPTURE_ALLOWED,
            })
    public @interface ScreenCaptureValue {}

    /**
     * Policy that controls whether the screen capture is allowed or disallowed. Disallowing screen
     * capture also prevents the content from being shown on display devices that do not have a
     * secure video output. See {@link android.view.Display#FLAG_SECURE} for more details about
     * secure surfaces and secure displays. Throws SecurityException if the caller is not permitted
     * to control screen capture policy. If the scope is set to {@link
     * DevicePolicyManager#POLICY_SCOPE_DEVICE} and the caller is not a profile owner of an
     * organization-owned managed profile or a device owner, a security exception will be thrown.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SCREEN_CAPTURE_API)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_SCREEN_CAPTURE,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            intDef = ScreenCaptureValue.class,
            defaultValue = SCREEN_CAPTURE_ALLOWED,
            resolutionMechanism = @EnumResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> SCREEN_CAPTURE =
            new PolicyIdentifier<>("SCREEN_CAPTURE");

    /** The user can choose whether the time is automatically obtained from the network or not. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_AUTO_TIME)
    public static final int AUTO_TIME_USER_CHOICE =
            DevicePolicyManager.AUTO_TIME_NOT_CONTROLLED_BY_POLICY;

    /**
     * The admin has disabled the time to be automatically obtained from the network. This is not
     * enforced and the user can still enable it.
     *
     * <p><b>Note:</b> Using this value is highly discouraged. Prefer using the {@link
     * #AUTO_TIME_DISABLED} instead.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_AUTO_TIME)
    public static final int AUTO_TIME_DISABLED_UNENFORCED = DevicePolicyManager.AUTO_TIME_DISABLED;

    /**
     * The admin has enabled the time to be automatically obtained from the network. This is not
     * enforced and the user can still disable it.
     *
     * <p><b>Note:</b> Using this value is highly discouraged. Prefer using the {@link
     * #AUTO_TIME_ENABLED} instead.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_AUTO_TIME)
    public static final int AUTO_TIME_ENABLED_UNENFORCED = DevicePolicyManager.AUTO_TIME_ENABLED;

    /**
     * The admin has disabled the time to be automatically obtained from the network. This is
     * enforced and the user cannot enable it.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_AUTO_TIME)
    public static final int AUTO_TIME_DISABLED = 3;

    /**
     * The admin has enabled the time to be automatically obtained from the network. This is
     * enforced and the user cannot disable it.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_AUTO_TIME)
    public static final int AUTO_TIME_ENABLED = 4;

    /**
     * Possible values {@link AUTO_TIME}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"AUTO_TIME_"},
            value = {
                AUTO_TIME_USER_CHOICE,
                AUTO_TIME_DISABLED_UNENFORCED,
                AUTO_TIME_ENABLED_UNENFORCED,
                AUTO_TIME_DISABLED,
                AUTO_TIME_ENABLED,
            })
    public @interface AutoTimeValue {}

    /** Policy that controls whether the time is automatically obtained from the network or not. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_AUTO_TIME)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            requiredPermission = SET_TIME,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED,
                                            profileOwnerOnUser0 = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = AutoTimeValue.class,
            defaultValue = AUTO_TIME_USER_CHOICE,
            resolutionMechanism = @EnumResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> AUTO_TIME = new PolicyIdentifier<>("AUTO_TIME");

    /** Specifies that the user is allowed to transfer managed eSIMs from the device. */
    @FlaggedApi(Flags.FLAG_MANAGED_ESIM_OUTGOING_TRANSFER_POLICY)
    public static final int MANAGED_ESIM_OUTGOING_TRANSFER_ALLOWED = 1;

    /** Specifies that the user is not allowed to transfer managed eSIMs from the device. */
    @FlaggedApi(Flags.FLAG_MANAGED_ESIM_OUTGOING_TRANSFER_POLICY)
    public static final int MANAGED_ESIM_OUTGOING_TRANSFER_DISALLOWED = 2;

    /** @hide */
    @IntDef(
            prefix = {"MANAGED_ESIM_OUTGOING_TRANSFER_"},
            value = {
                MANAGED_ESIM_OUTGOING_TRANSFER_ALLOWED,
                MANAGED_ESIM_OUTGOING_TRANSFER_DISALLOWED
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface ManagedEsimOutgoingTransfer {}

    /**
     * Policy that controls whether outgoing transfer is allowed for managed embedded subscriptions.
     */
    @FlaggedApi(Flags.FLAG_MANAGED_ESIM_OUTGOING_TRANSFER_POLICY)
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
            new PolicyIdentifier<>("MANAGED_ESIM_OUTGOING_TRANSFER");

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
                            requiredPermission = MANAGE_DEVICE_POLICY_LOCKSCREEN_MESSAGE,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            resolutionMechanism = @StringResolutionMechanism(custom = true),
            emptyStringAllowed = false)
    public static final PolicyIdentifier<String> LOCKSCREEN_MESSAGE =
            new PolicyIdentifier<>("LOCKSCREEN_MESSAGE");

    /**
     * Policy that sets the list of packages as the holders of the {@link
     * android.app.role.RoleManager#ROLE_CONTENT_SAFETY} role.
     *
     * <p>When a package is removed from this list, the role will be removed from the package as
     * well.
     */
    @FlaggedApi(android.app.contentsafety.flags.Flags.FLAG_CONTENT_RESTRICTION_API)
    @NonNull
    @ListOfPackagePolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_CONTENT_SAFETY_APPS,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS_FULL,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            resolutionMechanism = @ListResolutionMechanism(union = true))
    public static final PolicyIdentifier<List<PackageIdentifier>> CONTENT_SAFETY_APPS =
            new PolicyIdentifier<>("CONTENT_SAFETY_APPS");

    /** The user can choose whether the device's time zone is set automatically or not. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_AUTO_TIME_ZONE)
    public static final int AUTO_TIME_ZONE_USER_CHOICE =
            DevicePolicyManager.AUTO_TIME_ZONE_NOT_CONTROLLED_BY_POLICY;

    /**
     * The admin has disabled automatic time zone detection. This is not enforced and the user can
     * still enable it.
     *
     * <p><b>Note:</b> Using this value is highly discouraged. Prefer using the {@link
     * #AUTO_TIME_ZONE_DISABLED} instead.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_AUTO_TIME_ZONE)
    public static final int AUTO_TIME_ZONE_DISABLED_UNENFORCED =
            DevicePolicyManager.AUTO_TIME_ZONE_DISABLED;

    /**
     * The admin has enabled the time zone to be automatically obtained from the network. This is
     * not enforced and the user can still disable it.
     *
     * <p><b>Note:</b> Using this value is highly discouraged. Prefer using the {@link
     * #AUTO_TIME_ZONE_ENABLED} instead.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_AUTO_TIME_ZONE)
    public static final int AUTO_TIME_ZONE_ENABLED_UNENFORCED =
            DevicePolicyManager.AUTO_TIME_ZONE_ENABLED;

    /**
     * The admin has disabled automatic time zone detection. This is enforced and the user cannot
     * enable it.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_AUTO_TIME_ZONE)
    public static final int AUTO_TIME_ZONE_DISABLED = 3;

    /**
     * The admin has enabled the time zone to be automatically obtained from the network. This is
     * enforced and the user cannot disable it.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_AUTO_TIME_ZONE)
    public static final int AUTO_TIME_ZONE_ENABLED = 4;

    /**
     * Possible values {@link #AUTO_TIME_ZONE}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"AUTO_TIME_ZONE_"},
            value = {
                AUTO_TIME_ZONE_USER_CHOICE,
                AUTO_TIME_ZONE_DISABLED_UNENFORCED,
                AUTO_TIME_ZONE_ENABLED_UNENFORCED,
                AUTO_TIME_ZONE_DISABLED,
                AUTO_TIME_ZONE_ENABLED,
            })
    public @interface AutoTimeZoneValue {}

    /**
     * Policy that controls whether the device's time zone is set automatically, e.g. obtained from
     * network or location.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_AUTO_TIME_ZONE)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            requiredPermission = SET_TIME_ZONE,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED,
                                            profileOwnerOnUser0 = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = AutoTimeZoneValue.class,
            defaultValue = AUTO_TIME_ZONE_USER_CHOICE,
            resolutionMechanism = @EnumResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> AUTO_TIME_ZONE =
            new PolicyIdentifier<>("AUTO_TIME_ZONE");

    /** The device can connect to any Wi-Fi network. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_NETWORK_SELECTION)
    public static final int WIFI_NETWORK_SELECTION_NO_RESTRICTION = 1;

    /**
     * The device can only connect to managed Wi-Fi networks if any are available. If no managed
     * Wi-Fi networks are available, the device can connect to any network.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_NETWORK_SELECTION)
    public static final int WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE = 2;

    /** The device can connect to managed Wi-Fi networks only. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_NETWORK_SELECTION)
    public static final int WIFI_NETWORK_SELECTION_MANAGED_ONLY = 3;

    /**
     * Possible values for {@link #WIFI_NETWORK_SELECTION}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"WIFI_NETWORK_SELECTION_"},
            value = {
                WIFI_NETWORK_SELECTION_NO_RESTRICTION,
                WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE,
                WIFI_NETWORK_SELECTION_MANAGED_ONLY,
            })
    public @interface WifiNetworkSelectionValue {}

    /**
     * Policy that controls whether the device's Wi-Fi selection is restricted to managed networks.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_NETWORK_SELECTION)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            requiredPermission = MANAGE_DEVICE_POLICY_WIFI,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED,
                                            profileOwnerOnUser0 = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = WifiNetworkSelectionValue.class,
            defaultValue = WIFI_NETWORK_SELECTION_NO_RESTRICTION,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                WIFI_NETWORK_SELECTION_MANAGED_ONLY,
                                WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE,
                                WIFI_NETWORK_SELECTION_NO_RESTRICTION
                            }))
    public static final PolicyIdentifier<Integer> WIFI_NETWORK_SELECTION =
            new PolicyIdentifier<>("WIFI_NETWORK_SELECTION");

    /** Installing Apps is allowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_APP_INSTALL)
    public static final int APP_INSTALL_ALLOWED = 1;

    /** Installing Apps is disallowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_APP_INSTALL)
    public static final int APP_INSTALL_DISALLOWED = 2;

    /**
     * Possible values {@link APP_INSTALL}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"APP_INSTALL_"},
            value = {
                APP_INSTALL_ALLOWED,
                APP_INSTALL_DISALLOWED,
            })
    public @interface AppInstallValue {}

    /** Policy that controls whether app installation is allowed or disallowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_APP_INSTALL)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_APPS_CONTROL,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED,
                                            financedDeviceOwner = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            intDef = AppInstallValue.class,
            defaultValue = APP_INSTALL_ALLOWED,
            resolutionMechanism = @EnumResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> APP_INSTALL =
            new PolicyIdentifier<>("APP_INSTALL");

    /** Uninstalling Apps is allowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_APP_UNINSTALL)
    public static final int APP_UNINSTALL_ALLOWED = 1;

    /** Uninstalling Apps is disallowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_APP_UNINSTALL)
    public static final int APP_UNINSTALL_DISALLOWED = 2;

    /**
     * Possible values {@link APP_UNINSTALL}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"APP_UNINSTALL_"},
            value = {
                APP_UNINSTALL_ALLOWED,
                APP_UNINSTALL_DISALLOWED,
            })
    public @interface AppUninstallValue {}

    /** Policy that controls whether app uninstallation is allowed or disallowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_APP_UNINSTALL)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_APPS_CONTROL,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED,
                                            financedDeviceOwner = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            intDef = AppUninstallValue.class,
            defaultValue = APP_UNINSTALL_ALLOWED,
            resolutionMechanism = @EnumResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> APP_UNINSTALL =
            new PolicyIdentifier<>("APP_UNINSTALL");

    /** Easter eggs are disallowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_EASTER_EGGS)
    public static final int EASTER_EGGS_DISALLOWED = 1;

    /** Easter eggs are allowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_EASTER_EGGS)
    public static final int EASTER_EGGS_ALLOWED = 2;

    /**
     * Possible values {@link EASTER_EGGS}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"EASTER_EGGS_"},
            value = {
                EASTER_EGGS_DISALLOWED,
                EASTER_EGGS_ALLOWED,
            })
    public @interface EasterEggsValue {}

    /**
     * Policy that controls whether the user is allowed to access various Easter egg games across
     * the system (for instance, in settings).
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
                                            managedProfileOwnerOfOrganizationOwnedDevice =
                                                    DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            profileOwnerOnUser0 = ALLOWED,
                                            fullUserProfileOwner = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            intDef = EasterEggsValue.class,
            defaultValue = EASTER_EGGS_ALLOWED,
            resolutionMechanism = @EnumResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> EASTER_EGGS =
            new PolicyIdentifier<>("EASTER_EGGS");

    /**
     * Possible values {@link FACTORY_RESET}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"FACTORY_RESET_"},
            value = {
                FACTORY_RESET_DISALLOWED,
                FACTORY_RESET_ALLOWED,
            })
    public @interface FactoryResetValue {}

    /** The settings menu of the user has factory reset disabled. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_FACTORY_RESET)
    public static final int FACTORY_RESET_DISALLOWED = 1;

    /** The settings menu of the user has the factory reset option. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_FACTORY_RESET)
    public static final int FACTORY_RESET_ALLOWED = 2;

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
            resolutionMechanism = @EnumResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> FACTORY_RESET =
            new PolicyIdentifier<>("FACTORY_RESET");

    /** Bluetooth sharing is disallowed. */
    @FlaggedApi(Flags.FLAG_POLICY_STREAMLINING_BLUETOOTH_SHARING)
    public static final int BLUETOOTH_SHARING_DISALLOWED = 1;

    /** Bluetooth sharing is allowed. */
    @FlaggedApi(Flags.FLAG_POLICY_STREAMLINING_BLUETOOTH_SHARING)
    public static final int BLUETOOTH_SHARING_ALLOWED = 2;

    /**
     * Possible values {@link BLUETOOTH_SHARING}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"BLUETOOTH_SHARING_"},
            value = {
                BLUETOOTH_SHARING_DISALLOWED,
                BLUETOOTH_SHARING_ALLOWED,
            })
    public @interface BluetoothSharingValue {}

    /** Policy that controls whether Bluetooth sharing is allowed or disallowed. */
    @FlaggedApi(Flags.FLAG_POLICY_STREAMLINING_BLUETOOTH_SHARING)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_BLUETOOTH,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            intDef = BluetoothSharingValue.class,
            defaultValue = BLUETOOTH_SHARING_ALLOWED,
            resolutionMechanism = @EnumResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> BLUETOOTH_SHARING =
            new PolicyIdentifier<>("BLUETOOTH_SHARING");

    /** Universal Clipboard is disallowed, preventing clip data being shared user's other devices */
    @FlaggedApi(android.companion.Flags.FLAG_UNIVERSAL_CLIPBOARD)
    public static final int UNIVERSAL_CLIPBOARD_DISALLOWED = 1;

    /**
     * Universal Clipboard is allowed, allowing user to opt in clip data sharing among other user
     * owned devices.
     */
    @FlaggedApi(android.companion.Flags.FLAG_UNIVERSAL_CLIPBOARD)
    public static final int UNIVERSAL_CLIPBOARD_ALLOWED = 2;

    /**
     * Possible values {@link UNIVERSAL_CLIPBOARD}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"UNIVERSAL_CLIPBOARD_"},
            value = {
                UNIVERSAL_CLIPBOARD_DISALLOWED,
                UNIVERSAL_CLIPBOARD_ALLOWED,
            })
    public @interface UniversalClipboardValue {}

    /**
     * Policy that controls whether the Universal Clipboard feature is allowed or disallowed.
     * Universal Clipboard is the feature that allows users to share clip data among their own
     * devices automatically. When disallowed, users cannot enable the feature. When allowed, users
     * can choose to enabled or disable the feature.
     */
    @FlaggedApi(android.companion.Flags.FLAG_UNIVERSAL_CLIPBOARD)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_UNIVERSAL_CLIPBOARD,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            intDef = UniversalClipboardValue.class,
            defaultValue = UNIVERSAL_CLIPBOARD_ALLOWED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                UNIVERSAL_CLIPBOARD_DISALLOWED,
                                UNIVERSAL_CLIPBOARD_ALLOWED
                            }))
    public static final PolicyIdentifier<Integer> UNIVERSAL_CLIPBOARD =
            new PolicyIdentifier<>("UNIVERSAL_CLIPBOARD");

    /** Assist content is disallowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_ASSIST_CONTENT)
    public static final int ASSIST_CONTENT_DISALLOWED = 1;

    /** Assist content is allowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_ASSIST_CONTENT)
    public static final int ASSIST_CONTENT_ALLOWED = 2;

    /**
     * Possible values for {@link #ASSIST_CONTENT}.
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"ASSIST_CONTENT_"},
            value = {
                ASSIST_CONTENT_DISALLOWED,
                ASSIST_CONTENT_ALLOWED,
            })
    public @interface AssistContentValue {}

    /**
     * Policy that controls whether assist content is allowed or disallowed. Disallowing assist
     * content prevents screenshots and information about an app from being sent to a privileged app
     * such as the Assistant app.
     *
     * <p>Note: This policy shares internal state with {@link
     * android.os.UserManager#DISALLOW_ASSIST_CONTENT}. Using both simultaneously will cause
     * undefined behavior.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_ASSIST_CONTENT)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_ASSIST_CONTENT,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            fullUserProfileOwner = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = DISALLOWED)),
            intDef = AssistContentValue.class,
            defaultValue = ASSIST_CONTENT_ALLOWED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {ASSIST_CONTENT_DISALLOWED, ASSIST_CONTENT_ALLOWED}))
    public static final PolicyIdentifier<Integer> ASSIST_CONTENT =
            new PolicyIdentifier<>("ASSIST_CONTENT");

    /** Safe boot is disallowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SAFE_BOOT)
    public static final int SAFE_BOOT_DISALLOWED = 1;

    /** Safe boot is allowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_SAFE_BOOT)
    public static final int SAFE_BOOT_ALLOWED = 2;

    /**
     * Possible values {@link SAFE_BOOT}
     *
     * @hide
     */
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
            resolutionMechanism = @EnumResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> SAFE_BOOT = new PolicyIdentifier<>("SAFE_BOOT");

    /** Configuring VPN is disallowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_USER_CONFIGURED_VPN)
    public static final int USER_CONFIGURED_VPN_DISALLOWED = 1;

    /** Configuring VPN is allowed. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_USER_CONFIGURED_VPN)
    public static final int USER_CONFIGURED_VPN_ALLOWED = 2;

    /**
     * Possible values {@link #USER_CONFIGURED_VPN}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"USER_CONFIGURED_VPN_"},
            value = {
                USER_CONFIGURED_VPN_DISALLOWED,
                USER_CONFIGURED_VPN_ALLOWED,
            })
    public @interface UserConfiguredVpnValue {}

    /**
     * Policy that controls whether the user is allowed to configure VPN. Disallowing VPN
     * configuration prevents the user from adding, removing, or modifying VPN configurations, and
     * also removes the VPNs that were previously configured by the user.
     *
     * <p>Note: This policy shares internal state with {@link
     * android.os.UserManager#DISALLOW_CONFIG_VPN}. Using both simultaneously will cause undefined
     * behavior.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_USER_CONFIGURED_VPN)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_PER_USER,
                            requiredPermission = MANAGE_DEVICE_POLICY_VPN,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED,
                                            fullUserProfileOwner = ALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = UserConfiguredVpnValue.class,
            defaultValue = USER_CONFIGURED_VPN_ALLOWED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                USER_CONFIGURED_VPN_DISALLOWED,
                                USER_CONFIGURED_VPN_ALLOWED
                            }))
    public static final PolicyIdentifier<Integer> USER_CONFIGURED_VPN =
            new PolicyIdentifier<>("USER_CONFIGURED_VPN");

    // Make sure to update the policy metadata file when updating the definitions above by running
    // the following commands:
    // m framework-minus-apex
    // cp out/soong/.intermediates/frameworks/base/framework-minus-apex/android_common/javac
    // /*/anno/android/processor/devicepolicy/policies.textproto
    // frameworks/base/tools/policymetadata/policies.textproto

    /** Application verification is enforced and the user can not turn it off. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_VERIFY_APPS)
    public static final int VERIFY_APPS_ENFORCED = 1;

    /** Application verification is not enforced and the user can choose whether to enable it. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_VERIFY_APPS)
    public static final int VERIFY_APPS_USER_CHOICE = 2;

    /**
     * Possible values {@link #VERIFY_APPS}
     *
     * @hide
     */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"VERIFY_APPS_"},
            value = {
                VERIFY_APPS_ENFORCED,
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
            resolutionMechanism = @EnumResolutionMechanism(custom = true))
    public static final PolicyIdentifier<Integer> VERIFY_APPS =
            new PolicyIdentifier<>("VERIFY_APPS");

    // LINT.ThenChange(/tools/policymetadata/policies.textproto)
}

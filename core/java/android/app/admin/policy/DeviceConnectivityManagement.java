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
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_BLUETOOTH;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_CELLULAR_DATA_USAGE;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_MOBILE_NETWORK;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_PHYSICAL_SIM;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_USB_DATA_SIGNALLING;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_USB_FILE_TRANSFER;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_VPN;
import static android.Manifest.permission.MANAGE_DEVICE_POLICY_WIFI;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_USER;
import static android.app.admin.DevicePolicyManager.RESOURCE_DEVICE_WIDE;
import static android.app.admin.DevicePolicyManager.RESOURCE_PER_USER;
import static android.app.admin.flags.Flags.FLAG_PHYSICAL_SIM_POLICY;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_DISALLOW_USB_FILE_TRANSFER;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_USB_DATA_SIGNALING;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_USER_CONFIGURED_VPN;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_WIFI_LOCAL_ONLY_HOTSPOT;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_WIFI_NETWORK_SELECTION;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL;
import static android.processor.devicepolicy.AllowedDpcTypes.ALLOWED;
import static android.processor.devicepolicy.AllowedDpcTypes.DISALLOWED;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.app.admin.PolicyIdentifier;
import android.app.admin.flags.Flags;
import android.processor.devicepolicy.AllowedDpcTypes;
import android.processor.devicepolicy.AllowedRoles;
import android.processor.devicepolicy.EnumPolicyDefinition;
import android.processor.devicepolicy.EnumResolutionMechanism;
import android.processor.devicepolicy.PolicyDefinition;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Covers controls for device connectivity such as Wi-Fi, USB data access, keyboard/mouse
 * connections, and more.
 */
@FlaggedApi(FLAG_PHYSICAL_SIM_POLICY)
public class DeviceConnectivityManagement {

    private DeviceConnectivityManagement() {}

    /** Covers USB controls. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_USB_FILE_TRANSFER)
    public static final class Usb {
        private Usb() {}

        /** USB file transfer is allowed. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_USB_FILE_TRANSFER)
        public static final int USB_FILE_TRANSFER_ALLOWED = 1;

        /** USB file transfer is disallowed. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_USB_FILE_TRANSFER)
        public static final int USB_FILE_TRANSFER_DISALLOWED = 2;

        /** Possible values of {@link USB_FILE_TRANSFER} */
        @Hide
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(
                prefix = {"USB_FILE_TRANSFER_"},
                value = {
                    USB_FILE_TRANSFER_ALLOWED,
                    USB_FILE_TRANSFER_DISALLOWED,
                })
        public @interface UsbFileTransferValue {}

        /**
         * Policy that controls whether USB file transfer is allowed or disallowed.
         *
         * <p>When disallowed ({@link #USB_FILE_TRANSFER_DISALLOWED}), file transfer over USB is
         * blocked.
         *
         * <p>Note: This restriction shares internal state with the policy {@link
         * android.os.UserManager#DISALLOW_USB_FILE_TRANSFER}. Using both simultaneously will cause
         * undefined behavior.
         */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_USB_FILE_TRANSFER)
        @NonNull
        @EnumPolicyDefinition(
                base =
                        @PolicyDefinition(
                                allowedScopes = {POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE},
                                affectedResource = RESOURCE_PER_USER,
                                requiredPermission = MANAGE_DEVICE_POLICY_USB_FILE_TRANSFER,
                                requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                                allowedDpcTypes =
                                        @AllowedDpcTypes(
                                                deviceOwner = ALLOWED,
                                                managedProfileOwnerOfOrganizationOwnedDevice =
                                                        ALLOWED,
                                                managedProfileOwnerOfPersonalOwnedDevice =
                                                        DISALLOWED,
                                                fullUserProfileOwner = ALLOWED,
                                                profileOwnerOnUser0 = ALLOWED),
                                allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
                intDef = UsbFileTransferValue.class,
                defaultValue = USB_FILE_TRANSFER_ALLOWED,
                resolutionMechanism =
                        @EnumResolutionMechanism(
                                mostRestrictive = {
                                    USB_FILE_TRANSFER_DISALLOWED,
                                    USB_FILE_TRANSFER_ALLOWED
                                }))
        public static final PolicyIdentifier<Integer> USB_FILE_TRANSFER =
                new PolicyIdentifier<>("USB_FILE_TRANSFER");

        /** USB data signaling is allowed. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_USB_DATA_SIGNALING)
        public static final int USB_DATA_SIGNALING_ALLOWED = 1;

        /** USB data signaling is disallowed. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_USB_DATA_SIGNALING)
        public static final int USB_DATA_SIGNALING_DISALLOWED = 2;

        /** Possible values of {@link USB_DATA_SIGNALING} */
        @Hide
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(
                prefix = {"USB_DATA_SIGNALING_"},
                value = {
                    USB_DATA_SIGNALING_ALLOWED,
                    USB_DATA_SIGNALING_DISALLOWED,
                })
        public @interface UsbDataSignalingValue {}

        /**
         * Policy that controls whether USB data signaling is allowed or disallowed.
         *
         * <p>When disallowed ({@link #USB_DATA_SIGNALING_DISALLOWED}), data signaling over USB is
         * disabled. This typically disables data transfer but may still allow charging.
         *
         * <p>Note: Disabling USB data signaling will effectively block file transfer over USB as
         * well, regardless of the state of the {@link #USB_FILE_TRANSFER} policy.
         */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_USB_DATA_SIGNALING)
        @NonNull
        @EnumPolicyDefinition(
                base =
                        @PolicyDefinition(
                                allowedScopes = {POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE},
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                requiredPermission = MANAGE_DEVICE_POLICY_USB_DATA_SIGNALLING,
                                requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                                allowedDpcTypes =
                                        @AllowedDpcTypes(
                                                deviceOwner = ALLOWED,
                                                managedProfileOwnerOfOrganizationOwnedDevice =
                                                        ALLOWED,
                                                managedProfileOwnerOfPersonalOwnedDevice =
                                                        DISALLOWED,
                                                fullUserProfileOwner = ALLOWED,
                                                profileOwnerOnUser0 = ALLOWED),
                                allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
                intDef = UsbDataSignalingValue.class,
                defaultValue = USB_DATA_SIGNALING_ALLOWED,
                resolutionMechanism =
                        @EnumResolutionMechanism(
                                mostRestrictive = {
                                    USB_DATA_SIGNALING_DISALLOWED,
                                    USB_DATA_SIGNALING_ALLOWED
                                }))
        public static final PolicyIdentifier<Integer> USB_DATA_SIGNALING =
                new PolicyIdentifier<>("USB_DATA_SIGNALING");
    }

    /** Covers mobile networks controls. */
    @FlaggedApi(FLAG_PHYSICAL_SIM_POLICY)
    public static final class MobileNetworks {
        private MobileNetworks() {}

        /** Specifies that the user is allowed to use physical SIMs on the device. */
        @FlaggedApi(FLAG_PHYSICAL_SIM_POLICY)
        public static final int PHYSICAL_SIM_ALLOWED = 1;

        /** Specifies that the user is NOT allowed to use physical SIMs on the device. */
        @FlaggedApi(FLAG_PHYSICAL_SIM_POLICY)
        public static final int PHYSICAL_SIM_DISALLOWED = 2;

        /** Possible values of {@link PHYSICAL_SIM} */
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
         * preventing them from being activated or used on the device. This policy does not affect
         * any embedded SIMs (eSIMs).
         *
         * <p><b>Warning:</b> This policy applies immediately upon enablement. Callers should
         * proceed with caution to avoid unintended user disruption.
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
                                                managedProfileOwnerOfOrganizationOwnedDevice =
                                                        ALLOWED,
                                                managedProfileOwnerOfPersonalOwnedDevice =
                                                        DISALLOWED,
                                                fullUserProfileOwner = DISALLOWED),
                                allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
                intDef = PhysicalSimValue.class,
                defaultValue = PHYSICAL_SIM_ALLOWED,
                resolutionMechanism =
                        @EnumResolutionMechanism(
                                mostRestrictive = {PHYSICAL_SIM_DISALLOWED, PHYSICAL_SIM_ALLOWED}))
        public static final PolicyIdentifier<Integer> PHYSICAL_SIM =
                new PolicyIdentifier<>("PHYSICAL_SIM");

        /**
         * Cellular data usage is allowed on the device and the user can choose to turn it on / off.
         */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
        public static final int CELLULAR_DATA_USAGE_USER_CHOICE = 1;

        /** Cellular data is off and is not allowed to turn it on. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
        public static final int CELLULAR_DATA_USAGE_DISABLED = 2;

        /** Possible values {@link #CELLULAR_DATA_USAGE} */
        @Hide
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(
                prefix = {"CELLULAR_DATA_USAGE_"},
                value = {
                    CELLULAR_DATA_USAGE_USER_CHOICE,
                    CELLULAR_DATA_USAGE_DISABLED,
                })
        public @interface CellularDataUsageValue {}

        /**
         * Policy that controls whether cellular data usage is allowed on the device.
         *
         * <p>When the policy value is {@link #CELLULAR_DATA_USAGE_DISABLED}, cellular data usage is
         * disabled on the device and the user cannot turn it on or off. This policy applies
         * immediately upon enablement and will interrupt any active cellular data connections.
         */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
        @NonNull
        @EnumPolicyDefinition(
                base =
                        @PolicyDefinition(
                                allowedScopes = {POLICY_SCOPE_DEVICE},
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                requiredPermission = MANAGE_DEVICE_POLICY_CELLULAR_DATA_USAGE,
                                requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                                allowedDpcTypes =
                                        @AllowedDpcTypes(
                                                deviceOwner = ALLOWED,
                                                managedProfileOwnerOfOrganizationOwnedDevice =
                                                        ALLOWED,
                                                managedProfileOwnerOfPersonalOwnedDevice =
                                                        DISALLOWED,
                                                fullUserProfileOwner = DISALLOWED,
                                                profileOwnerOnUser0 = DISALLOWED),
                                allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
                intDef = CellularDataUsageValue.class,
                defaultValue = CELLULAR_DATA_USAGE_USER_CHOICE,
                resolutionMechanism =
                        @EnumResolutionMechanism(
                                mostRestrictive = {
                                    CELLULAR_DATA_USAGE_DISABLED,
                                    CELLULAR_DATA_USAGE_USER_CHOICE
                                }))
        public static final PolicyIdentifier<Integer> CELLULAR_DATA_USAGE =
                new PolicyIdentifier<>("CELLULAR_DATA_USAGE");
    }

    /** Covers VPN controls. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_USER_CONFIGURED_VPN)
    public static final class Vpn {
        private Vpn() {}

        /** Configuring VPN is disallowed. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_USER_CONFIGURED_VPN)
        public static final int USER_CONFIGURED_VPN_DISALLOWED = 1;

        /** Configuring VPN is allowed. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_USER_CONFIGURED_VPN)
        public static final int USER_CONFIGURED_VPN_ALLOWED = 2;

        /** Possible values {@link #USER_CONFIGURED_VPN} */
        @Hide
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
         * configuration prevents the user from adding, removing, or modifying VPN configurations,
         * and also removes the VPNs that were previously configured by the user.
         *
         * <p>Note: This policy shares internal state with {@link
         * android.os.UserManager#DISALLOW_CONFIG_VPN}. Using both simultaneously will cause
         * undefined behavior.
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
                                                managedProfileOwnerOfOrganizationOwnedDevice =
                                                        ALLOWED,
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
    }

    /** Covers Wi-Fi controls. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_NETWORK_SELECTION)
    public static final class Wifi {
        private Wifi() {}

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

        /** Possible values for {@link #WIFI_NETWORK_SELECTION} */
        @Hide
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
         * Policy that controls whether the device's Wi-Fi selection is restricted to managed
         * networks.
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
                                                managedProfileOwnerOfOrganizationOwnedDevice =
                                                        ALLOWED,
                                                managedProfileOwnerOfPersonalOwnedDevice =
                                                        DISALLOWED,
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

        /** Wi-Fi tethering can use any security level. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL)
        public static final int WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_ANY = 1;

        /** Wi-Fi tethering must use at least WPA2 personal security level. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL)
        public static final int WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_PERSONAL = 2;

        /** Wi-Fi tethering must use at least WPA2/WPA3 personal security level. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL)
        public static final int WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_WPA3_PERSONAL = 3;

        /** Wi-Fi tethering must use at least WPA3 personal security level. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL)
        public static final int WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA3_PERSONAL = 4;

        /** Possible values for {@link #WIFI_TETHERING_MINIMUM_SECURITY_LEVEL} */
        @Hide
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(
                prefix = {"WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_"},
                value = {
                    WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_ANY,
                    WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_PERSONAL,
                    WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_WPA3_PERSONAL,
                    WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA3_PERSONAL,
                })
        public @interface WifiTetheringSecurityLevel {}

        /**
         * Policy that controls the minimum security level required for Wi-Fi tethering.
         *
         * <p>This policy applies to the device's Wi-Fi hotspot (SoftAp) configuration. When set,
         * the Wi-Fi tethering configuration is immediately checked for compliance. If the existing
         * configuration is less secure than the required minimum level, the configuration will be
         * updated to meet the minimum security requirement. If Wi-Fi tethering is currently active
         * when a more restrictive policy is enacted, it will be stopped immediately (disconnecting
         * any connected clients) before the configuration is automatically updated to the new
         * minimum security level. A system notification will also be shown to the user to inform
         * them of the security level change.
         *
         * <p>The available security levels get progressively more restrictive in the following
         * order (from least to most restrictive):
         *
         * <ul>
         *   <li>{@link #WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_ANY}: Allows any security level.
         *   <li>{@link #WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_PERSONAL}: Requires at least
         *       WPA2 personal security.
         *   <li>{@link #WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_WPA3_PERSONAL}: Requires at
         *       least WPA2/WPA3 personal transition mode security.
         *   <li>{@link #WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA3_PERSONAL}: Requires WPA3
         *       personal security.
         * </ul>
         */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_TETHERING_MINIMUM_SECURITY_LEVEL)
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
                                                managedProfileOwnerOfOrganizationOwnedDevice =
                                                        ALLOWED,
                                                managedProfileOwnerOfPersonalOwnedDevice =
                                                        DISALLOWED,
                                                fullUserProfileOwner = DISALLOWED),
                                allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
                intDef = WifiTetheringSecurityLevel.class,
                defaultValue = WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_ANY,
                resolutionMechanism =
                        @EnumResolutionMechanism(
                                mostRestrictive = {
                                    WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA3_PERSONAL,
                                    WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_WPA3_PERSONAL,
                                    WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_PERSONAL,
                                    WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_ANY
                                }))
        public static final PolicyIdentifier<Integer> WIFI_TETHERING_MINIMUM_SECURITY_LEVEL =
                new PolicyIdentifier<>("WIFI_TETHERING_MINIMUM_SECURITY_LEVEL");

        /** Wi-Fi local-only hotspot is enabled. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_LOCAL_ONLY_HOTSPOT)
        public static final int WIFI_LOCAL_ONLY_HOTSPOT_ENABLED = 1;

        /** Wi-Fi local-only hotspot is disabled. */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_LOCAL_ONLY_HOTSPOT)
        public static final int WIFI_LOCAL_ONLY_HOTSPOT_DISABLED = 2;

        /** Possible values for {@link #WIFI_LOCAL_ONLY_HOTSPOT}. */
        @Hide
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(
                prefix = {"WIFI_LOCAL_ONLY_HOTSPOT_"},
                value = {
                    WIFI_LOCAL_ONLY_HOTSPOT_ENABLED,
                    WIFI_LOCAL_ONLY_HOTSPOT_DISABLED,
                })
        public @interface WifiLocalOnlyHotspotValue {}

        /**
         * Policy that controls whether the user is allowed to configure a Wi-Fi local-only hotspot.
         *
         * <p>A Wi-Fi local-only hotspot is a hotspot that provides local connectivity between
         * devices on the same network but does not provide internet connectivity/tethering (e.g.
         * for peer-to-peer data sharing).
         *
         * <p>When this policy is set to {@link #WIFI_LOCAL_ONLY_HOTSPOT_DISABLED}, it applies
         * immediately, and any existing active local-only hotspot is terminated immediately.
         */
        @FlaggedApi(FLAG_POLICY_STREAMLINING_WIFI_LOCAL_ONLY_HOTSPOT)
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
                                                managedProfileOwnerOfOrganizationOwnedDevice =
                                                        ALLOWED,
                                                managedProfileOwnerOfPersonalOwnedDevice =
                                                        DISALLOWED,
                                                fullUserProfileOwner = DISALLOWED),
                                allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
                intDef = WifiLocalOnlyHotspotValue.class,
                defaultValue = WIFI_LOCAL_ONLY_HOTSPOT_ENABLED,
                resolutionMechanism =
                        @EnumResolutionMechanism(
                                mostRestrictive = {
                                    WIFI_LOCAL_ONLY_HOTSPOT_DISABLED,
                                    WIFI_LOCAL_ONLY_HOTSPOT_ENABLED
                                }))
        public static final PolicyIdentifier<Integer> WIFI_LOCAL_ONLY_HOTSPOT =
                new PolicyIdentifier<>("WIFI_LOCAL_ONLY_HOTSPOT");
    }

    /** Network reset is allowed. */
    @FlaggedApi(Flags.FLAG_POLICY_STREAMLINING_NETWORK_RESET)
    public static final int NETWORK_RESET_ALLOWED = 1;

    /** Network reset is disallowed. */
    @FlaggedApi(Flags.FLAG_POLICY_STREAMLINING_NETWORK_RESET)
    public static final int NETWORK_RESET_DISALLOWED = 2;

    /** Possible values {@link NETWORK_RESET} */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"NETWORK_RESET_"},
            value = {
                NETWORK_RESET_ALLOWED,
                NETWORK_RESET_DISALLOWED,
            })
    public @interface NetworkResetValue {}

    /**
     * Policy that controls whether the user is permitted to reset network settings from Settings.
     *
     * <p>Note: This policy shares internal state with {@link
     * android.os.UserManager#DISALLOW_NETWORK_RESET}. Using both simultaneously will cause
     * undefined behavior.
     */
    @FlaggedApi(Flags.FLAG_POLICY_STREAMLINING_NETWORK_RESET)
    @NonNull
    @EnumPolicyDefinition(
            base =
                    @PolicyDefinition(
                            allowedScopes = {POLICY_SCOPE_DEVICE},
                            affectedResource = RESOURCE_DEVICE_WIDE,
                            requiredPermission = MANAGE_DEVICE_POLICY_MOBILE_NETWORK,
                            requiredCrossUserPermission = MANAGE_DEVICE_POLICY_ACROSS_USERS,
                            allowedDpcTypes =
                                    @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = ALLOWED,
                                            profileOwnerOnUser0 = ALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            fullUserProfileOwner = DISALLOWED),
                            allowedRoles = @AllowedRoles(deviceController = ALLOWED)),
            intDef = NetworkResetValue.class,
            defaultValue = NETWORK_RESET_ALLOWED,
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                NETWORK_RESET_DISALLOWED,
                                NETWORK_RESET_ALLOWED,
                            }))
    public static final PolicyIdentifier<Integer> NETWORK_RESET =
            new PolicyIdentifier<>("NETWORK_RESET");


    /** TODO(535044752): Remove when all callers have been migrated. */
    @Hide
    public static final int WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_ANY = 1;

    /** TODO(535044752): Remove when all callers have been migrated. */
    @Hide
    public static final int WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_PERSONAL = 2;

    /** TODO(535044752): Remove when all callers have been migrated. */
    @Hide
    public static final int WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_WPA3_PERSONAL = 3;

    /** TODO(535044752): Remove when all callers have been migrated. */
    @Hide
    public static final int WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA3_PERSONAL = 4;

    /** Possible values for {@link #WIFI_TETHERING_MINIMUM_SECURITY_LEVEL} */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_"},
            value = {
                WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_ANY,
                WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_PERSONAL,
                WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA2_WPA3_PERSONAL,
                WIFI_TETHERING_MINIMUM_SECURITY_LEVEL_WPA3_PERSONAL,
            })
    public @interface WifiTetheringSecurityLevel {}

    /** TODO(535044752): Remove when all callers have been migrated. */
    @Hide
    public static final PolicyIdentifier<Integer> WIFI_TETHERING_MINIMUM_SECURITY_LEVEL =
            new PolicyIdentifier<>("WIFI_TETHERING_MINIMUM_SECURITY_LEVEL");

    /** Bluetooth sharing is disallowed. */
    @FlaggedApi(Flags.FLAG_POLICY_STREAMLINING_BLUETOOTH_SHARING)
    public static final int BLUETOOTH_SHARING_DISALLOWED = 1;

    /** Bluetooth sharing is allowed. */
    @FlaggedApi(Flags.FLAG_POLICY_STREAMLINING_BLUETOOTH_SHARING)
    public static final int BLUETOOTH_SHARING_ALLOWED = 2;

    /** Possible values {@link BLUETOOTH_SHARING} */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"BLUETOOTH_SHARING_"},
            value = {
                BLUETOOTH_SHARING_DISALLOWED,
                BLUETOOTH_SHARING_ALLOWED,
            })
    public @interface BluetoothSharingValue {}

    /**
     * Policy that controls whether Bluetooth sharing is allowed or disallowed.
     *
     * <p>Note: This policy shares internal state with the restriction {@link
     * android.os.UserManager#DISALLOW_BLUETOOTH_SHARING}. Using both simultaneously will cause
     * undefined behavior.
     */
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
            resolutionMechanism =
                    @EnumResolutionMechanism(
                            mostRestrictive = {
                                BLUETOOTH_SHARING_DISALLOWED,
                                BLUETOOTH_SHARING_ALLOWED,
                            }))
    public static final PolicyIdentifier<Integer> BLUETOOTH_SHARING =
            new PolicyIdentifier<>("BLUETOOTH_SHARING");

    /** Will be removed when callers are updated to use the new location. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_USB_FILE_TRANSFER)
    public static final int USB_FILE_TRANSFER_ALLOWED = Usb.USB_FILE_TRANSFER_ALLOWED;

    /** Will be removed when callers are updated to use the new location. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_USB_FILE_TRANSFER)
    public static final int USB_FILE_TRANSFER_DISALLOWED = Usb.USB_FILE_TRANSFER_DISALLOWED;

    /** Will be removed when callers are updated to use the new location. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"USB_FILE_TRANSFER_"},
            value = {
                USB_FILE_TRANSFER_ALLOWED,
                USB_FILE_TRANSFER_DISALLOWED,
            })
    public @interface UsbFileTransferValue {}

    /** Will be removed when callers are updated to use the new location. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_DISALLOW_USB_FILE_TRANSFER)
    @NonNull
    public static final PolicyIdentifier<Integer> USB_FILE_TRANSFER =
            new PolicyIdentifier<>("USB_FILE_TRANSFER");

    /** Will be removed when callers are updated to use the new location. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_USB_DATA_SIGNALING)
    public static final int USB_DATA_SIGNALING_ALLOWED = Usb.USB_DATA_SIGNALING_ALLOWED;

    /** Will be removed when callers are updated to use the new location. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_USB_DATA_SIGNALING)
    public static final int USB_DATA_SIGNALING_DISALLOWED = Usb.USB_DATA_SIGNALING_DISALLOWED;

    /** Will be removed when callers are updated to use the new location. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"USB_DATA_SIGNALING_"},
            value = {
                USB_DATA_SIGNALING_ALLOWED,
                USB_DATA_SIGNALING_DISALLOWED,
            })
    public @interface UsbDataSignalingValue {}

    /** Will be removed when callers are updated to use the new location. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_USB_DATA_SIGNALING)
    @NonNull
    public static final PolicyIdentifier<Integer> USB_DATA_SIGNALING =
            new PolicyIdentifier<>("USB_DATA_SIGNALING");

    /** Will be removed when callers are updated to use the new location. */
    @FlaggedApi(FLAG_PHYSICAL_SIM_POLICY)
    public static final int PHYSICAL_SIM_ALLOWED = 1;

    /** Will be removed when callers are updated to use the new location. */
    @FlaggedApi(FLAG_PHYSICAL_SIM_POLICY)
    public static final int PHYSICAL_SIM_DISALLOWED = 2;

    /** Will be removed when callers are updated to use the new location. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"PHYSICAL_SIM_"},
            value = {
                PHYSICAL_SIM_ALLOWED,
                PHYSICAL_SIM_DISALLOWED,
            })
    public @interface PhysicalSimValue {}

    /** Will be removed when callers are updated to use the new location. */
    @FlaggedApi(FLAG_PHYSICAL_SIM_POLICY)
    @NonNull
    public static final PolicyIdentifier<Integer> PHYSICAL_SIM = MobileNetworks.PHYSICAL_SIM;

    /** Will be removed when callers are updated to use the new location. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    public static final int CELLULAR_DATA_USAGE_USER_CHOICE = 1;

    /** Will be removed when callers are updated to use the new location. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    public static final int CELLULAR_DATA_USAGE_DISABLED = 2;

    /** Will be removed when callers are updated to use the new location. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"CELLULAR_DATA_USAGE_"},
            value = {
                CELLULAR_DATA_USAGE_USER_CHOICE,
                CELLULAR_DATA_USAGE_DISABLED,
            })
    public @interface CellularDataUsageValue {}

    /** Will be removed when callers are updated to use the new location. */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    @NonNull
    public static final PolicyIdentifier<Integer> CELLULAR_DATA_USAGE =
            MobileNetworks.CELLULAR_DATA_USAGE;
}

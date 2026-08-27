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

package com.android.server.devicepolicy.handlers;

import static android.app.admin.DevicePolicyManager.DEVICE_OWNER;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.admin.DevicePolicyManager;
import android.app.admin.policy.AdvancedSecurityOverrides;
import android.app.admin.policy.ApplicationManagement;
import android.app.admin.policy.CrossDevice;
import android.app.admin.policy.DataLeakPrevention;
import android.app.admin.policy.DeviceConnectivityManagement;
import android.app.admin.policy.Security;
import android.app.admin.policy.SystemPolicies;
import android.companion.Flags;
import android.os.ServiceSpecificException;
import android.os.UserManager;

import com.android.internal.util.Preconditions;
import com.android.server.devicepolicy.CallerIdentity;
import com.android.server.devicepolicy.PolicyDefinition;

import java.util.ArrayList;
import java.util.List;

/** {@code PolicyHandlerFactory} constructs all the supported {@link PolicyHandler} instances. */
public class PolicyHandlerFactory {

    public interface Delegate {
        PolicyDefinition<Boolean> getPolicyDefinitionForUserRestriction(
                @UserManager.UserRestrictionKey String restriction);

        boolean isMteSupported();
    }

    public static List<PolicyHandler<?>> build(Delegate delegate) {
        List<PolicyHandler<?>> handlers = new ArrayList<>();

        // Note: You don't need to manually add a handler here if your policy handler is completely
        // default, so don't write
        // handlers.add(new PolicyHandler<Type>(PolicyIdentifier.THE_KEY));
        // Instead, simply write nothing and the system will create a policy handler for you.
        //
        // Keep the policy handlers sorted.
        // go/keep-sorted start

        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        AdvancedSecurityOverrides.DEVELOPER_OPTIONS,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_DEBUGGING_FEATURES),
                        /* trueValue= */ AdvancedSecurityOverrides.DEVELOPER_OPTIONS_DISALLOWED,
                        /* falseValue= */ AdvancedSecurityOverrides.DEVELOPER_OPTIONS_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        AdvancedSecurityOverrides.SAFE_BOOT,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_SAFE_BOOT),
                        /* trueValue= */ AdvancedSecurityOverrides.SAFE_BOOT_DISALLOWED,
                        /* falseValue= */ AdvancedSecurityOverrides.SAFE_BOOT_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        AdvancedSecurityOverrides.VERIFY_APPS,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.ENSURE_VERIFY_APPS),
                        /* trueValue= */ AdvancedSecurityOverrides.VERIFY_APPS_ENABLED,
                        /* falseValue= */ AdvancedSecurityOverrides.VERIFY_APPS_USER_CHOICE));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        ApplicationManagement.APP_INSTALL,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_INSTALL_APPS),
                        /* trueValue= */ ApplicationManagement.APP_INSTALL_DISALLOWED,
                        /* falseValue= */ ApplicationManagement.APP_INSTALL_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        ApplicationManagement.APP_UNINSTALL,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_UNINSTALL_APPS),
                        /* trueValue= */ ApplicationManagement.APP_UNINSTALL_DISALLOWED,
                        /* falseValue= */ ApplicationManagement.APP_UNINSTALL_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        DataLeakPrevention.ASSIST_CONTENT,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_ASSIST_CONTENT),
                        /* trueValue= */ DataLeakPrevention.ASSIST_CONTENT_DISALLOWED,
                        /* falseValue= */ DataLeakPrevention.ASSIST_CONTENT_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        DataLeakPrevention.CONTENT_CAPTURE,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_CONTENT_CAPTURE),
                        /* trueValue= */ DataLeakPrevention.CONTENT_CAPTURE_DISALLOWED,
                        /* falseValue= */ DataLeakPrevention.CONTENT_CAPTURE_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        DataLeakPrevention.PHYSICAL_MEDIA_ACCESS,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA),
                        /* trueValue= */ DataLeakPrevention.PHYSICAL_MEDIA_ACCESS_DISALLOWED,
                        /* falseValue= */ DataLeakPrevention.PHYSICAL_MEDIA_ACCESS_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        DataLeakPrevention.SCREEN_CAPTURE,
                        PolicyDefinition.SCREEN_CAPTURE_DISABLED,
                        /* trueValue= */ DataLeakPrevention.SCREEN_CAPTURE_DISALLOWED,
                        /* falseValue= */ DataLeakPrevention.SCREEN_CAPTURE_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        DeviceConnectivityManagement.BLUETOOTH_SHARING,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_BLUETOOTH_SHARING),
                        /* trueValue= */ DeviceConnectivityManagement.BLUETOOTH_SHARING_DISALLOWED,
                        /* falseValue= */ DeviceConnectivityManagement.BLUETOOTH_SHARING_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        DeviceConnectivityManagement.NETWORK_RESET,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_NETWORK_RESET),
                        /* trueValue= */ DeviceConnectivityManagement.NETWORK_RESET_DISALLOWED,
                        /* falseValue= */ DeviceConnectivityManagement.NETWORK_RESET_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        DeviceConnectivityManagement.Usb.USB_DATA_SIGNALING,
                        PolicyDefinition.USB_DATA_SIGNALING,
                        /* trueValue= */ DeviceConnectivityManagement.Usb
                                .USB_DATA_SIGNALING_ALLOWED,
                        /* falseValue= */ DeviceConnectivityManagement.Usb
                                .USB_DATA_SIGNALING_DISALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        DeviceConnectivityManagement.Usb.USB_FILE_TRANSFER,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_USB_FILE_TRANSFER),
                        /* trueValue= */ DeviceConnectivityManagement.Usb
                                .USB_FILE_TRANSFER_DISALLOWED,
                        /* falseValue= */ DeviceConnectivityManagement.Usb
                                .USB_FILE_TRANSFER_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        DeviceConnectivityManagement.Vpn.USER_CONFIGURED_VPN,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_CONFIG_VPN),
                        /* trueValue= */ DeviceConnectivityManagement.Vpn
                                .USER_CONFIGURED_VPN_DISALLOWED,
                        /* falseValue= */ DeviceConnectivityManagement.Vpn
                                .USER_CONFIGURED_VPN_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        DeviceConnectivityManagement.Wifi.WIFI_DIRECT,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_WIFI_DIRECT),
                        /* trueValue= */ DeviceConnectivityManagement.Wifi.WIFI_DIRECT_DISALLOWED,
                        /* falseValue= */ DeviceConnectivityManagement.Wifi.WIFI_DIRECT_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        Security.FACTORY_RESET,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_FACTORY_RESET),
                        /* trueValue= */ Security.FACTORY_RESET_DISALLOWED,
                        /* falseValue= */ Security.FACTORY_RESET_ALLOWED));
        handlers.add(
                new EnumStoredAsBooleanPolicyHandler(
                        SystemPolicies.EASTER_EGGS,
                        delegate.getPolicyDefinitionForUserRestriction(UserManager.DISALLOW_FUN),
                        /* trueValue= */ SystemPolicies.EASTER_EGGS_DISALLOWED,
                        /* falseValue= */ SystemPolicies.EASTER_EGGS_ALLOWED));
        handlers.add(
                new EnumStoredAsGlobalAndLocalBooleanPolicyHandler(
                        AdvancedSecurityOverrides.UNTRUSTED_APPS,
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY),
                        delegate.getPolicyDefinitionForUserRestriction(
                                UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES),
                        /* trueValue= */ AdvancedSecurityOverrides.UNTRUSTED_APPS_DISALLOWED,
                        /* falseValue= */ AdvancedSecurityOverrides.UNTRUSTED_APPS_ALLOWED));
        handlers.add(
                new ListOfPackageIdentifierPolicyHandler(
                        ApplicationManagement.CONTENT_SAFETY_APPS,
                        PolicyDefinition.CONTENT_SAFETY_APPS));
        handlers.add(
                new PolicyHandler<>(AdvancedSecurityOverrides.MEMORY_TAGGING_EXTENSION) {
                    @Override
                    protected void validateValue(
                            @NonNull CallerIdentity caller, @Nullable Integer value) {
                        super.validateValue(caller, value);
                        if (value == null) {
                            return;
                        }
                        if (!delegate.isMteSupported()) {
                            throw new ServiceSpecificException(
                                    DevicePolicyManager.ERROR_MTE_UNSUPPORTED,
                                    "device does not support MTE");
                        }
                        // DISABLED setting is restricted to device owner. If we want to allow this
                        // in the future, it should be done with a separate permission.
                        if (value == AdvancedSecurityOverrides.MEMORY_TAGGING_EXTENSION_DISABLED) {
                            Preconditions.checkCallAuthorization(
                                    getDpcType(caller) == DEVICE_OWNER,
                                    "Setting MEMORY_TAGGING_EXTENSION to"
                                            + " MEMORY_TAGGING_EXTENSION_DISABLED is restricted to"
                                            + " device owner admins only.");
                        }
                    }
                });
        if (Flags.taskContinuity()) {
            handlers.add(
                    new EnumStoredAsBooleanPolicyHandler(
                            CrossDevice.TASK_CONTINUITY_HANDOFF,
                            delegate.getPolicyDefinitionForUserRestriction(
                                    UserManager.DISALLOW_TASK_CONTINUITY_HANDOFF),
                            /* trueValue= */ CrossDevice.TASK_CONTINUITY_HANDOFF_DISALLOWED,
                            /* falseValue= */ CrossDevice.TASK_CONTINUITY_HANDOFF_ALLOWED));
        }

        // go/keep-sorted end
        return handlers;
    }
}

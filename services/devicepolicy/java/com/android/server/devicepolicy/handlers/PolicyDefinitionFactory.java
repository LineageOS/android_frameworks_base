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

package com.android.server.devicepolicy.handlers;

import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_PARENT_USER;
import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_USER;
import static android.app.admin.policy.DateTime.AUTO_TIME;
import static android.app.admin.policy.DateTime.AUTO_TIME_ZONE;
import static android.app.role.RoleManager.ROLE_DEVICE_CONTROLLER;
import static android.app.role.RoleManager.ROLE_SYSTEM_FINANCED_DEVICE_CONTROLLER;
import static android.app.role.RoleManager.ROLE_SYSTEM_SUPERVISION;

import static com.android.server.devicepolicy.PolicyDefinition.POLICY_FLAG_GLOBAL_ONLY_POLICY;
import static com.android.server.devicepolicy.PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.admin.DevicePolicyIdentifiers;
import android.app.admin.NoArgsPolicyKey;
import android.app.admin.PolicyIdentifier;
import android.app.admin.PolicyValue;
import android.app.admin.metadata.EnumPolicyMetadata;
import android.app.admin.metadata.GeneratedPolicyMetadata;
import android.app.admin.metadata.IntegerPolicyMetadata;
import android.app.admin.metadata.ListPolicyMetadata;
import android.app.admin.metadata.LongPolicyMetadata;
import android.app.admin.metadata.PackagePolicyMetadata;
import android.app.admin.metadata.PolicyMetadata;
import android.app.admin.metadata.ResolutionMechanismMetadata;
import android.app.admin.metadata.StringPolicyMetadata;
import android.app.admin.policy.AdvancedSecurityOverrides;
import android.app.admin.policy.ApplicationManagement;
import android.app.admin.policy.Branding;
import android.app.admin.policy.DataLeakPrevention;
import android.app.admin.policy.DeviceConnectivityManagement;
import android.app.admin.policy.Reporting;
import android.util.Pair;

import androidx.annotation.VisibleForTesting;

import com.android.server.devicepolicy.EnforcingAdmin;
import com.android.server.devicepolicy.IntegerPolicySerializer;
import com.android.server.devicepolicy.LeastRecent;
import com.android.server.devicepolicy.ListOfStringPolicySerializer;
import com.android.server.devicepolicy.ListUnion;
import com.android.server.devicepolicy.LongPolicySerializer;
import com.android.server.devicepolicy.MostRecent;
import com.android.server.devicepolicy.MostRestrictive;
import com.android.server.devicepolicy.PackagePolicySerializer;
import com.android.server.devicepolicy.PolicyDefinition;
import com.android.server.devicepolicy.PolicyEnforcerCallbacks;
import com.android.server.devicepolicy.PolicySerializer;
import com.android.server.devicepolicy.ResolutionMechanism;
import com.android.server.devicepolicy.StringPolicySerializer;
import com.android.server.devicepolicy.TopPriority;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Creates a {@link PolicyDefinition.Builder} based on the information from the {@link
 * PolicyIdentifier} and {@link PolicyMetadata}.
 */
public class PolicyDefinitionFactory {

    @VisibleForTesting
    public interface Factory<T> {

        @Nullable
        public PolicyDefinition<T> build(@NonNull Supplier<PolicyDefinition.Builder<T>> builder);
    }
    ;

    private static final Map<PolicyIdentifier, Factory> FACTORIES = new java.util.HashMap<>();

    /**
     * A list of custom factory methods to create the {@link PolicyDefinition} for storing a policy
     * inside the {@link DevicePolicyEngine}.
     *
     * <p>New policies likely do *not* need to register a custom factory method here, unless they
     * use a custom resolution mechanism.
     *
     * <p>The passed in {@code builder} is pre-populated with the information from the policy
     * annotations:
     *
     * <ol>
     *   <li>{@code key}: Set to a no-args key with the identifier used in the policy annotations.
     *   <li>{@code resolutionMechanism}: This field currently has no default, so it *must* be
     *       manually set.
     *   <li>{@code enforcerCallback}: This field defaults to {@link PolicyEnforcerCallbacks.noOp}.
     * </ol>
     *
     * <p>Your factory method can return `null` when the policy is stored as a different type than
     * the type used in the policy annotation. For example, pre-existing boolean policies are stored
     * as a boolean but represented as an enum in the annotations.
     */
    static {
        // Keep the factories sorted
        // go/keep-sorted start

        addFactory(
                AUTO_TIME,
                builder -> {
                    return builder.get()
                            // Override the name so it matches the name previously used to store
                            // this policy inside DPE. This way no migration is needed.
                            .setKey(new NoArgsPolicyKey(DevicePolicyIdentifiers.AUTO_TIME_POLICY))
                            // TODO(b/464477084): Add a resolution mechanism for AUTO_TIME to
                            // include most restrictive resolution approach.
                            .setResolutionMechanism(
                                    new TopPriority<>(
                                            List.of(
                                                    EnforcingAdmin.getRoleAuthorityOf(
                                                            ROLE_SYSTEM_SUPERVISION),
                                                    EnforcingAdmin.getRoleAuthorityOf(
                                                            ROLE_SYSTEM_FINANCED_DEVICE_CONTROLLER),
                                                    EnforcingAdmin.DPC_AUTHORITY)))
                            .setEnforcerCallback(PolicyEnforcerCallbacks::setAutoTimePolicy)
                            .build();
                });
        addFactory(
                AUTO_TIME_ZONE,
                builder -> {
                    return builder.get()
                            // Override the name so it matches the name previously used to store
                            // this policy inside DPE. This way no migration is needed.
                            .setKey(
                                    new NoArgsPolicyKey(
                                            DevicePolicyIdentifiers.AUTO_TIMEZONE_POLICY))
                            // TODO(b/464477084): Add a resolution mechanism for AUTO_TIME_ZONE to
                            // include most restrictive resolution approach.
                            .setResolutionMechanism(
                                    new TopPriority<>(
                                            List.of(
                                                    EnforcingAdmin.getRoleAuthorityOf(
                                                            ROLE_SYSTEM_SUPERVISION),
                                                    EnforcingAdmin.getRoleAuthorityOf(
                                                            ROLE_SYSTEM_FINANCED_DEVICE_CONTROLLER),
                                                    EnforcingAdmin.DPC_AUTHORITY)))
                            .setEnforcerCallback(PolicyEnforcerCallbacks::setAutoTimeZonePolicy)
                            .build();
                });
        addFactory(
                AdvancedSecurityOverrides.CONTENT_PROTECTION,
                builder -> {
                    return builder.get()
                            .setKey(
                                    new NoArgsPolicyKey(
                                            DevicePolicyIdentifiers.CONTENT_PROTECTION_POLICY))
                            .setEnforcerCallback(
                                    PolicyEnforcerCallbacks::setContentProtectionPolicy)
                            .build();
                });
        addFactory(
                AdvancedSecurityOverrides.DEVELOPER_OPTIONS,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                AdvancedSecurityOverrides.MEMORY_TAGGING_EXTENSION,
                builder ->
                        builder.get()
                                // Create the PolicyDefinition using pre-existing policy key
                                // MEMORY_TAGGING_POLICY
                                .setKey(
                                        new NoArgsPolicyKey(
                                                DevicePolicyIdentifiers.MEMORY_TAGGING_POLICY))
                                .setResolutionMechanism(
                                        new TopPriority<>(
                                                List.of(
                                                        EnforcingAdmin.getRoleAuthorityOf(
                                                                ROLE_DEVICE_CONTROLLER),
                                                        EnforcingAdmin.DPC_AUTHORITY)))
                                .setEnforcerCallback(PolicyEnforcerCallbacks::setMtePolicy)
                                .build());
        addFactory(
                AdvancedSecurityOverrides.SAFE_BOOT,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                AdvancedSecurityOverrides.UNTRUSTED_APPS,
                builder -> {
                    // This (pre-existing) enum policy is stored as two booleans inside DPE.
                    return null;
                });
        addFactory(
                AdvancedSecurityOverrides.VERIFY_APPS,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                ApplicationManagement.APP_INSTALL,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                ApplicationManagement.APP_UNINSTALL,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                ApplicationManagement.CONTENT_SAFETY_APPS,
                builder -> {
                    // This policy is stored as a list of package names inside DPE.
                    return null;
                });
        addFactory(
                Branding.LOCK_SCREEN_MESSAGE,
                builder -> {
                    return builder.get()
                            // TODO(b/457343029): Replace with DPC priority.
                            .setResolutionMechanism(new MostRecent<>())
                            .setEnforcerCallback(PolicyEnforcerCallbacks::setLockScreenInfoPolicy)
                            .build();
                });
        addFactory(
                DataLeakPrevention.ASSIST_CONTENT,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                DataLeakPrevention.PHYSICAL_MEDIA_ACCESS,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                DataLeakPrevention.SCREEN_CAPTURE,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                DeviceConnectivityManagement.BLUETOOTH_SHARING,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                DeviceConnectivityManagement.MobileNetworks.CELLULAR_DATA_USAGE,
                builder -> {
                    return builder.get()
                            .setEnforcerCallback(
                                    PolicyEnforcerCallbacks::setCellularDataUsagePolicy)
                            .build();
                });
        addFactory(
                DeviceConnectivityManagement.MobileNetworks.PHYSICAL_SIM,
                builder -> {
                    return builder.get()
                            .setEnforcerCallback(PolicyEnforcerCallbacks::setPhysicalSimPolicy)
                            .build();
                });
        addFactory(
                DeviceConnectivityManagement.NETWORK_RESET,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                DeviceConnectivityManagement.Usb.USB_DATA_SIGNALING,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                DeviceConnectivityManagement.Usb.USB_FILE_TRANSFER,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                PolicyIdentifier.EASTER_EGGS,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                PolicyIdentifier.FACTORY_RESET,
                builder -> {
                    return null;
                });
        addFactory(
                PolicyIdentifier.USER_CONFIGURED_VPN,
                builder -> {
                    // This (pre-existing) enum policy is stored as a boolean inside DPE.
                    return null;
                });
        addFactory(
                Reporting.NETWORK_LOGGING,
                builder -> {
                    return builder.get()
                            .setEnforcerCallback(PolicyEnforcerCallbacks::enforceNetworkLogging)
                            .build();
                });

        // go/keep-sorted end
    }

    public static Map<PolicyIdentifier<?>, PolicyDefinition<?>> buildAll() {
        return buildAll(GeneratedPolicyMetadata.getAllPolicyMetadata());
    }

    /** Builds the {@link PolicyDefinition}s for every {@link PolicyMetadata} passed in. */
    public static Map<PolicyIdentifier<?>, PolicyDefinition<?>> buildAll(
            Collection<PolicyMetadata<?>> allPolicyMetadata) {
        return allPolicyMetadata.stream()
                .map(m -> new Pair<>(m.getId(), build(m)))
                .filter(pair -> pair.second != null)
                .collect(Collectors.toMap(pair -> pair.first, pair -> pair.second));
    }

    @Nullable
    private static <T> PolicyDefinition<T> build(@NonNull PolicyMetadata<T> metadata) {
        return new Helper(metadata, FACTORIES).build();
    }

    @VisibleForTesting
    @Nullable
    public static <T> PolicyDefinition<T> build(
            @NonNull PolicyMetadata<T> metadata, Map<PolicyIdentifier, Factory> factories) {
        return new Helper(metadata, factories).build();
    }

    private static <T> void addFactory(PolicyIdentifier<T> identifier, Factory<T> factory) {
        FACTORIES.put(identifier, factory);
    }

    private static class Helper<T> {
        private @NonNull PolicyIdentifier<T> mIdentifier;
        private @NonNull PolicyMetadata<T> mMetadata;
        private @NonNull final Map<PolicyIdentifier, Factory> mFactories;

        Helper(
                @NonNull PolicyMetadata<T> metadata,
                @NonNull Map<PolicyIdentifier, Factory> factories) {
            this.mIdentifier = metadata.getId();
            this.mMetadata = metadata;
            this.mFactories = factories;
        }

        public PolicyDefinition<T> build() {
            if (mFactories.containsKey(mIdentifier)) {
                return mFactories.get(mIdentifier).build(() -> createPrePopulatedBuilder());
            }

            return createPrePopulatedBuilder().build();
        }

        public PolicyDefinition.Builder<T> createPrePopulatedBuilder() {
            var builder =
                    PolicyDefinition.<T>builder()
                            .setKey(new NoArgsPolicyKey(mIdentifier.getId()))
                            .setPolicyIdentifier(mIdentifier)
                            .setEnforcerCallback(PolicyEnforcerCallbacks::noOp)
                            .setSerializer(getSerializer());

            if (mMetadata.getResolutionMechanism() != null) {
                builder.setResolutionMechanism(
                        convertResolutionMechanism(mMetadata.getResolutionMechanism()));
            }

            if (isGlobalOnly()) {
                builder.addFlag(POLICY_FLAG_GLOBAL_ONLY_POLICY);
            }

            if (isLocalOnly()) {
                builder.addFlag(POLICY_FLAG_LOCAL_ONLY_POLICY);
            }

            return builder;
        }

        private boolean isGlobalOnly() {
            return mMetadata.getAllowedScopes().contains(POLICY_SCOPE_DEVICE)
                    && !mMetadata.getAllowedScopes().contains(POLICY_SCOPE_USER)
                    && !mMetadata.getAllowedScopes().contains(POLICY_SCOPE_PARENT_USER);
        }

        private boolean isLocalOnly() {
            return (mMetadata.getAllowedScopes().contains(POLICY_SCOPE_USER)
                            || mMetadata.getAllowedScopes().contains(POLICY_SCOPE_PARENT_USER))
                    && !mMetadata.getAllowedScopes().contains(POLICY_SCOPE_DEVICE);
        }

        // Converts from the metadata version of the resolution mechanism to the
        // version used by the `DevicePolicyEngine`.
        private ResolutionMechanism<T> convertResolutionMechanism(
                @NonNull ResolutionMechanismMetadata<T> input) {
            return switch (input) {
                case ResolutionMechanismMetadata.MostRestrictive m ->
                        new MostRestrictive<T>(convertValues(m.getMostToLeastRestrictiveValues()));
                case ResolutionMechanismMetadata.NotCoexistable n -> new LeastRecent<T>();
                case ResolutionMechanismMetadata.ListUnion m -> getListUnionResolutionMechanism();
                default ->
                        throw new UnsupportedOperationException(
                                "Unsupported resolution mechanism: " + input.getClass());
            };
        }

        private ResolutionMechanism<T> getListUnionResolutionMechanism() {
            return (ResolutionMechanism<T>)
                    switch (mMetadata) {
                        case ListPolicyMetadata l ->
                                switch (l.getElementMetadata()) {
                                    case StringPolicyMetadata s -> ListUnion.STRING;
                                    case PackagePolicyMetadata p ->
                                            throw new UnsupportedOperationException(
                                                    "ListUnion is not supported on package list"
                                                        + " policies. Please use"
                                                        + " ListOfPackageIdentifierPolicyHandler in"
                                                        + " the factory.");
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    "Unsupported list policy: " + l.getId());
                                };
                        default ->
                                throw new UnsupportedOperationException(
                                        "ListUnion is only supported on list policies but got: "
                                                + mMetadata.getId());
                    };
        }

        private List<PolicyValue<T>> convertValues(Collection<T> values) {
            var convertor = PolicyValueConvertor.getInstance(mMetadata);
            return values.stream().map(v -> convertor.toPolicyValue(v)).toList();
        }

        @Nullable
        private PolicySerializer<T> getSerializer() {
            // Cast is safe since metadata already checked the type when building.
            return (PolicySerializer<T>)
                    switch (mMetadata) {
                        case EnumPolicyMetadata e -> new IntegerPolicySerializer();
                        case IntegerPolicyMetadata e -> new IntegerPolicySerializer();
                        case LongPolicyMetadata l -> new LongPolicySerializer();
                        case StringPolicyMetadata s -> new StringPolicySerializer();
                        case PackagePolicyMetadata p -> new PackagePolicySerializer();
                        case ListPolicyMetadata l -> getListSerializer(l);
                        default ->
                                throw new UnsupportedOperationException(
                                        "Unsupported policy: " + mMetadata.getId());
                    };
        }

        @Nullable
        private PolicySerializer<List<T>> getListSerializer(ListPolicyMetadata<T> listPolicy) {
            // Cast is safe since metadata already checked the type when building.
            return (PolicySerializer)
                    switch (listPolicy.getElementMetadata()) {
                        case StringPolicyMetadata s -> new ListOfStringPolicySerializer();
                        // No serializer for package lists. Should always use
                        // ListOfPackageIdentifierPolicyHandler in the factory.
                        case PackagePolicyMetadata p ->
                                throw new UnsupportedOperationException(
                                        "No serializer for package lists. Use"
                                                + " ListOfPackageIdentifierPolicyHandler in the"
                                                + " factory.");
                        default ->
                                throw new UnsupportedOperationException(
                                        "Unsupported list policy: " + listPolicy.getId());
                    };
        }
    }
}

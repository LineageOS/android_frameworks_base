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

package com.android.server.devicepolicy.engine;

import android.annotation.NonNull;
import android.app.admin.DevicePolicyIdentifiers;
import android.app.admin.PackagePolicyKey;
import android.app.admin.PolicyKey;
import android.app.admin.UserRestrictionPolicyKey;
import android.app.admin.flags.Flags;
import android.os.UserHandle;

import com.android.server.devicepolicy.EnforcingAdmin;
import com.android.server.devicepolicy.PolicyDefinition;
import com.android.server.devicepolicy.engine.TransactionManager.ReadTransaction;
import com.android.server.utils.Slogf;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** A helper class housing non-trivial store and topology queries to keep Core slim. */
class Queries {
    private static final String TAG = "Queries";

    private Queries() {}

    /**
     * Returns {@code true} if the resolved policy value matches the value set by the given admin.
     *
     * <p>This method implements what in V1 is DevicePolicyEngine.isPolicyApplied()
     */
    static <V> boolean resolvedValueMatchesOwn(
            @NonNull ReadTransaction transaction,
            @NonNull PolicyDefinition<V> policy,
            @NonNull EnforcingAdmin admin,
            @NonNull Scope scope) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(policy);
        Objects.requireNonNull(admin);
        Objects.requireNonNull(scope);

        if (!transaction.getTopology().containsScope(scope)) {
            Slogf.wtf(TAG, "resolvedValueMatchesOwn: scope does not exist %s", scope);
            return false;
        }

        if (policy.isNonCoexistablePolicy()) {
            return true;
        }

        Resource resource;
        if (policy.affectsDeviceWideResource()) {
            resource = Resource.deviceWide();
        } else if (scope instanceof Scope.User userScope) {
            resource = Resource.perUser(userScope.userId());
        } else {
            resource = Resource.perUser(UserHandle.USER_SYSTEM);
        }

        var store = transaction.getStore();
        V adminValue = store.getAdminPolicy(scope, policy.getPolicyKey(), admin.getAdminKey());
        V resolvedValue = store.getResolvedValue(resource, policy.getPolicyKey());

        if (adminValue == null || resolvedValue == null) {
            return Objects.equals(adminValue, resolvedValue);
        }

        if (Flags.removeHackInPolicyEngine()) {
            return policy.getResolutionMechanism()
                    .isPolicyApplied(
                            policy.makePolicyValue(adminValue),
                            policy.makePolicyValue(resolvedValue));
        } else {
            var policyId = policy.getPolicyKey().getIdentifier();
            if (DevicePolicyIdentifiers.USER_CONTROL_DISABLED_PACKAGES_POLICY.equals(policyId)
                    || DevicePolicyIdentifiers.PACKAGES_SUSPENDED_POLICY.equals(policyId)) {
                // noinspection unchecked
                var parsedResolvedValue = (Set<String>) resolvedValue;
                // noinspection unchecked
                var parsedAdminValue = (Set<String>) adminValue;
                return parsedResolvedValue.containsAll(parsedAdminValue);
            }
            return Objects.equals(adminValue, resolvedValue);
        }
    }

    /**
     * Returns all local policy keys set by a specific admin for a user. This only includes keys
     * that have the same identifier as the given policy definition.
     */
    @NonNull
    static Set<PolicyKey> getLocalPolicyKeysSetByAdmin(
            @NonNull ReadTransaction transaction,
            @NonNull PolicyDefinition<?> policyDefinition,
            @NonNull EnforcingAdmin admin,
            int userId) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(policyDefinition);
        Objects.requireNonNull(admin);

        var scope = Scope.user(userId);
        if (!transaction.getTopology().containsScope(scope)) {
            Slogf.wtf(TAG, "getLocalPolicyKeysSetByAdmin: scope does not exist %s", scope);
            return new HashSet<>();
        }

        if (policyDefinition.isGlobalOnlyPolicy()) {
            return new HashSet<>();
        }
        var store = transaction.getStore();
        return store.getPoliciesForScope(scope).stream()
                .filter(key -> key.hasSameIdentifierAs(policyDefinition.getPolicyKey()))
                .filter(key -> store.getAdminPolicy(scope, key, admin.getAdminKey()) != null)
                .collect(Collectors.toSet());
    }

    /**
     * Returns all local policy keys set by any admin for a user. This only includes keys that have
     * the same identifier as the given policy definition.
     */
    @NonNull
    static Set<PolicyKey> getLocalPolicyKeysSetByAllAdmins(
            @NonNull ReadTransaction transaction,
            @NonNull PolicyDefinition<?> policyDefinition,
            int userId) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(policyDefinition);

        var scope = Scope.user(userId);
        if (!transaction.getTopology().containsScope(scope)) {
            Slogf.wtf(TAG, "getLocalPolicyKeysSetByAllAdmins: scope does not exist %s", scope);
            return new HashSet<>();
        }

        if (policyDefinition.isGlobalOnlyPolicy()) {
            return new HashSet<>();
        }
        var store = transaction.getStore();
        return store.getPoliciesForScope(scope).stream()
                .filter(key -> key.hasSameIdentifierAs(policyDefinition.getPolicyKey()))
                .collect(Collectors.toSet());
    }

    /**
     * Returns all user restriction policy keys set to {@code true} by the admin in V2 for the given
     * user, or for the device scope if userId is {@link UserHandle#USER_ALL}.
     */
    @NonNull
    static Set<UserRestrictionPolicyKey> getUserRestrictionPolicyKeysForAdmin(
            @NonNull ReadTransaction transaction, @NonNull EnforcingAdmin admin, int userId) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(admin);

        var scope = userId == UserHandle.USER_ALL ? Scope.device() : Scope.user(userId);
        if (!transaction.getTopology().containsScope(scope)) {
            Slogf.wtf(TAG, "getUserRestrictionPolicyKeysForAdmin: scope does not exist %s", scope);
            return new HashSet<>();
        }

        var store = transaction.getStore();
        return store.getPoliciesForScope(scope).stream()
                .filter(key -> key instanceof UserRestrictionPolicyKey)
                .filter(
                        key -> {
                            Boolean value =
                                    (Boolean) store.getAdminPolicy(scope, key, admin.getAdminKey());
                            return Boolean.TRUE.equals(value);
                        })
                .map(key -> (UserRestrictionPolicyKey) key)
                .collect(Collectors.toSet());
    }

    /**
     * Identifies all policy targets that must be forcefully re-applied during system boot,
     * typically because their enforcement status is not persisted.
     */
    @NonNull
    static Map<Resource, Set<PolicyKey>> getTargetsToEnforceOnBoot(
            @NonNull ReadTransaction transaction, PolicyRepository policyRepository) {
        return transaction.getStore().getResolvedTargets().stream()
                .filter(
                        target ->
                                !policyRepository.shouldSkipEnforcementIfNotChanged(
                                        target.policyKey()))
                .collect(
                        Collectors.groupingBy(
                                ResolutionTarget::resource,
                                Collectors.mapping(
                                        ResolutionTarget::policyKey, Collectors.toSet())));
    }

    /**
     * Identifies all package-specific policies for a given package and user that must be
     * re-applied, for example, after a package update.
     */
    @NonNull
    static Map<Resource, Set<PolicyKey>> getTargetsToReapplyForPackage(
            @NonNull ReadTransaction transaction, @NonNull String packageName, int userId) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(packageName);

        var resource = Resource.perUser(userId);
        if (!transaction.getTopology().containsResource(resource)) {
            Slogf.wtf(TAG, "getTargetsToReapplyForPackage: resource does not exist %s", resource);
            return Map.of();
        }
        var policyKeys =
                transaction.getStore().getResolvedPoliciesForResource(resource).stream()
                        .filter(
                                policyKey ->
                                        policyKey instanceof PackagePolicyKey key
                                                && packageName.equals(key.getPackageName()))
                        .collect(Collectors.toSet());
        return policyKeys.isEmpty() ? Map.of() : Map.of(resource, policyKeys);
    }
}

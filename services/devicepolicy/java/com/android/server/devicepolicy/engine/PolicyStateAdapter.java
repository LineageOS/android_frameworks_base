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
import android.annotation.Nullable;
import android.app.admin.PolicyKey;
import android.app.admin.PolicyValue;

import com.android.server.devicepolicy.AdminKey;
import com.android.server.devicepolicy.EnforcingAdmin;
import com.android.server.devicepolicy.PolicyDefinition;
import com.android.server.devicepolicy.PolicyState;
import com.android.server.devicepolicy.ResolvedPolicy;
import com.android.server.devicepolicy.engine.TransactionManager.ReadTransaction;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * An adapter to represent policies stored in V2 as PolicyState objects so that V1 code can use them
 * for policy size accounting and XML serialization.
 */
class PolicyStateAdapter {

    private static final String TAG = "PolicyStateAdapter";

    PolicyStateAdapter() {}

    /** Returns a synthetic, immutable PolicyState representation for user-scoped policy. */
    @NonNull
    <V> PolicyState<V> getLocalPolicyState(
            @NonNull ReadTransaction transaction,
            @NonNull PolicyDefinition<V> policyDef,
            int userId) {
        return makeLocalPolicyState(transaction, policyDef, List.of(Scope.user(userId)), userId);
    }

    /**
     * Returns a synthetic, immutable PolicyState representing a V2 policy evaluated at the global
     * device scope.
     */
    @NonNull
    <V> PolicyState<V> getGlobalPolicyState(
            @NonNull ReadTransaction transaction, @NonNull PolicyDefinition<V> policyDef) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(policyDef);

        var store = transaction.getStore();
        var scope = Scope.device();
        var adminPolicies = new LinkedHashMap<EnforcingAdmin, PolicyValue<V>>();
        store.getAdminPoliciesAsMap(scope, policyDef.getPolicyKey())
                .forEach(
                        (key, value) -> {
                            adminPolicies.put(key, policyDef.makePolicyValue((V) value));
                        });

        PolicyValue<V> resolvedValue = null;
        if (policyDef.affectsDeviceWideResource()) {
            V rawValue = store.getResolvedValue(Resource.deviceWide(), policyDef.getPolicyKey());
            resolvedValue = rawValue == null ? null : policyDef.makePolicyValue(rawValue);
        } else {
            // For global policies V1 always does "global" resolution - i.e. only using values set
            // at device scope. If the policy affects a per-user resource, V2 doesn't do that, the
            // policy only gets resolved at user resources. To maintain compatibility this code
            // simulates "global" resolution.
            ResolvedPolicy<V> resolved = policyDef.getResolutionMechanism().resolve(adminPolicies);
            resolvedValue = resolved != null ? resolved.getResolvedPolicyValue() : null;
        }

        return new ReadOnlyPolicyState<>(policyDef, adminPolicies, resolvedValue);
    }

    /** Writes all user and device scoped policies to disk using provided writer. */
    void writePolicies(
            @NonNull ReadTransaction transaction,
            @NonNull PolicyRepository repository,
            @NonNull PolicyWriter writer)
            throws IOException {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(repository);
        Objects.requireNonNull(writer);

        // Write local policies for all user scopes present in the topology.
        for (Scope scope : transaction.getTopology().getScopes()) {
            if (!(scope instanceof Scope.User userScope)) {
                continue;
            }
            writeLocalPolicies(transaction, userScope, repository, writer);
        }

        // Write "global" policies.
        writeGlobalPolicies(transaction, repository, writer);
    }

    /** Writes policies set at device scope as "global" policies. */
    private void writeGlobalPolicies(
            ReadTransaction transaction, PolicyRepository repository, PolicyWriter writer)
            throws IOException {
        for (PolicyKey policyKey : transaction.getStore().getPoliciesForScope(Scope.device())) {
            PolicyDefinition<?> policyDef = repository.getPolicyDefinition(policyKey);
            PolicyState<?> policyState = getGlobalPolicyState(transaction, policyDef);
            if (!policyState.getPoliciesSetByAdmins().isEmpty()) {
                writer.writeGlobalPolicy(policyKey, policyState);
            }
        }
    }

    /**
     * Writes policies set at user scope as local policies for a given user scope.
     *
     * <p>In V1 when an inheritable policy is set on a user which has an inheritable profile, the
     * policy is carbon-copied into the profile as if the admin set it in the profile directly, and
     * thus it is present in the XML. V2 doesn't make carbon copies, instead policy set on parent's
     * scope affects the profile via resolution and propagation rules. To make persisted state
     * compatible with V1, this method produces carbon copies when necessary.
     */
    private void writeLocalPolicies(
            ReadTransaction transaction,
            Scope.User userScope,
            PolicyRepository repository,
            PolicyWriter writer)
            throws IOException {
        var store = transaction.getStore();
        int userId = userScope.userId();

        // We can write only one local policy per user per policy key, otherwise they'll override
        // each other when reading. That means we can't just have an additional call to
        // writeLocalPolicy to write a carbon copy while processing parent policies, instead we
        // need to have a single writeLocalPolicy call per policy key which will include both
        // policies set by admins on the user itself and on its parent.

        // Collect all policy keys for which we need to write local policies for the given user:
        // first add all policies set on the user itself.
        Set<PolicyKey> policyKeys = new LinkedHashSet<>(store.getPoliciesForScope(userScope));
        // If there user is an inheritable profiles, also include policy keys for inheritable
        // policies set on the parent.
        Scope.User parentScope = getInheritableParentScope(transaction, userId);
        if (parentScope != null) {
            for (PolicyKey parentKey : store.getPoliciesForScope(parentScope)) {
                if (repository.getPolicyDefinition(parentKey).isInheritable()) {
                    policyKeys.add(parentKey);
                }
            }
        }

        // Write local policies for all these policy keys.
        for (PolicyKey policyKey : policyKeys) {
            PolicyDefinition<?> policyDef = repository.getPolicyDefinition(policyKey);

            // If there is a parent scope and the policy is inheritable, include policies set at
            // parent scope when constructing the PolicyState for writing.
            List<Scope.User> contributingScopes =
                    parentScope != null && policyDef.isInheritable()
                            ? List.of(userScope, parentScope)
                            : List.of(userScope);
            PolicyState<?> policyState =
                    makeLocalPolicyState(transaction, policyDef, contributingScopes, userId);

            if (!policyState.getPoliciesSetByAdmins().isEmpty()) {
                writer.writeLocalPolicy(userId, policyKey, policyState);
            }
        }
    }

    private <V> PolicyState<V> makeLocalPolicyState(
            @NonNull ReadTransaction transaction,
            @NonNull PolicyDefinition<V> policyDef,
            @NonNull List<Scope.User> scopes,
            int targetUserId) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(policyDef);

        var store = transaction.getStore();
        var adminPolicies = new LinkedHashMap<EnforcingAdmin, PolicyValue<V>>();

        for (var scope : scopes) {
            store.getAdminPoliciesAsMap(scope, policyDef.getPolicyKey())
                    .forEach(
                            (key, value) -> {
                                adminPolicies.put(key, policyDef.makePolicyValue((V) value));
                            });
        }

        // In V1 local policies are always resolved at the user scope and can't affect a device-wide
        // resource. So all user-scoped policies affecting device-wide resources must be handled by
        // V2 and resolved values stored in XML don't matter for them - they'll be recomputed.
        V rawResolvedalue =
                policyDef.affectsDeviceWideResource()
                        ? null
                        : store.getResolvedValue(
                                Resource.perUser(targetUserId), policyDef.getPolicyKey());
        PolicyValue<V> resolvedValue =
                rawResolvedalue == null ? null : policyDef.makePolicyValue(rawResolvedalue);

        return new ReadOnlyPolicyState<>(policyDef, adminPolicies, resolvedValue);
    }

    /** Returns the parent user scope if the given user is an inheritable child profile. */
    @Nullable
    private Scope.User getInheritableParentScope(ReadTransaction transaction, int userId) {
        var parentScopes =
                transaction
                        .getTopology()
                        .getAffectingScopes(
                                Resource.perUser(userId),
                                List.of(PolicyPropagationRule.INHERITABLE_PROFILE));
        if (parentScopes.isEmpty()) {
            return null;
        }
        return (Scope.User) parentScopes.get(0);
    }

    /**
     * Returns true if the policy value matches the value already set by the same admin on the
     * parent scope of an inheritable profile.
     */
    @SuppressWarnings("unchecked")
    <V> boolean isCarbonCopiedFromParent(
            @NonNull ReadTransaction transaction,
            @NonNull Scope scope,
            @NonNull PolicyDefinition<V> policy,
            @NonNull AdminKey adminKey,
            @Nullable V value) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(policy);
        Objects.requireNonNull(adminKey);
        if (!policy.isInheritable() || !(scope instanceof Scope.User userScope)) {
            return false;
        }
        Scope.User parentScope = getInheritableParentScope(transaction, userScope.userId());
        if (parentScope == null) {
            return false;
        }
        V parentValue =
                (V)
                        transaction
                                .getStore()
                                .getAdminPolicy(parentScope, policy.getPolicyKey(), adminKey);
        return Objects.equals(parentValue, value);
    }

    /**
     * A read-only representation of a PolicyState, intended for bridging V2 policies to V1 code.
     * Any attempt to modify the state through this object will throw an
     * UnsupportedOperationException.
     */
    static class ReadOnlyPolicyState<V> extends PolicyState<V> {

        /** Creates a new read-only policy state. */
        public ReadOnlyPolicyState(
                @NonNull PolicyDefinition<V> policyDefinition,
                @NonNull LinkedHashMap<EnforcingAdmin, PolicyValue<V>> policiesSetByAdmins,
                @Nullable PolicyValue<V> currentEnforcedPolicy) {
            super(policyDefinition, policiesSetByAdmins, currentEnforcedPolicy);
        }

        @Override
        public boolean addPolicy(@NonNull EnforcingAdmin admin, @Nullable PolicyValue<V> policy) {
            throw new UnsupportedOperationException("Cannot mutate a V2 PolicyState via V1 APIs");
        }

        @Override
        public boolean addPolicy(
                @NonNull EnforcingAdmin admin,
                @Nullable PolicyValue<V> policy,
                @Nullable LinkedHashMap<EnforcingAdmin, PolicyValue<V>> globalPoliciesSetByAdmins) {
            throw new UnsupportedOperationException("Cannot mutate a V2 PolicyState via V1 APIs");
        }

        @Override
        public boolean removePolicy(@NonNull EnforcingAdmin admin) {
            throw new UnsupportedOperationException("Cannot mutate a V2 PolicyState via V1 APIs");
        }

        @Override
        public boolean removePolicy(
                @NonNull EnforcingAdmin admin,
                @Nullable LinkedHashMap<EnforcingAdmin, PolicyValue<V>> globalPoliciesSetByAdmins) {
            throw new UnsupportedOperationException("Cannot mutate a V2 PolicyState via V1 APIs");
        }

        @Override
        public boolean resolvePolicy(
                @Nullable LinkedHashMap<EnforcingAdmin, PolicyValue<V>> globalPoliciesSetByAdmins) {
            throw new UnsupportedOperationException("Cannot mutate a V2 PolicyState via V1 APIs");
        }
    }
}

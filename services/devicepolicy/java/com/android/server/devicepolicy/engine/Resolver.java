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

import com.android.server.devicepolicy.EnforcingAdmin;
import com.android.server.devicepolicy.PolicyDefinition;
import com.android.server.devicepolicy.ResolvedPolicy;
import com.android.server.devicepolicy.engine.TransactionManager.ReadTransaction;
import com.android.server.utils.Slogf;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Handles policy resolution logic. Determines which resources are affected by policies and computes
 * resolved values based on the precedence rules in {@link PolicyTopology}.
 */
class Resolver {
    private static final String TAG = Tag.of(Resolver.class);

    private final PolicyRepository mPolicyRepository;

    Resolver(@NonNull PolicyRepository policyRepository) {
        mPolicyRepository = Objects.requireNonNull(policyRepository);
    }

    /**
     * Represents the result of a policy resolution for a specific resource.
     *
     * @param resolvedPolicy The resulting resolved policy.
     * @param adminPolicies The map of admins to their policies that were inputs to the resolution.
     */
    public record ResolutionResult<V>(
            @Nullable ResolvedPolicy<V> resolvedPolicy,
            @NonNull Map<EnforcingAdmin, PolicyValue<V>> adminPolicies) {
        public ResolutionResult {
            Objects.requireNonNull(adminPolicies);
        }
    }

    /**
     * Resolves policies affected by changes at the specified scopes and returns any resulting
     * changes to resolved values.
     */
    @NonNull
    List<ResolvedValueUpdate<?>> resolvePolicies(
            @NonNull ReadTransaction transaction,
            @NonNull Map<Scope, Set<PolicyKey>> affectedPolicies) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(affectedPolicies);
        var targets = getResolutionTargets(transaction, affectedPolicies);
        return computeUpdates(transaction, targets);
    }

    /**
     * Resolves policies affected by dirty topology edges and returns any resulting changes to
     * resolved values.
     */
    @NonNull
    List<ResolvedValueUpdate<?>> resolvePolicies(
            @NonNull ReadTransaction transaction, @NonNull Set<PolicyTopology.Path> dirtyEdges) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(dirtyEdges);
        var targets = getResolutionTargets(transaction, dirtyEdges);
        return computeUpdates(transaction, targets);
    }

    @NonNull
    private Set<ResolutionTarget> getResolutionTargets(
            @NonNull ReadTransaction transaction,
            @NonNull Map<Scope, Set<PolicyKey>> affectedPolicies) {
        var targetsToResolve = new LinkedHashSet<ResolutionTarget>();
        for (var entry : affectedPolicies.entrySet()) {
            targetsToResolve.addAll(
                    getResolutionTargets(transaction, entry.getKey(), entry.getValue()));
        }
        return targetsToResolve;
    }

    /**
     * Finds all resources and policy keys affected by a change to the given policies at the
     * specified scope.
     */
    @NonNull
    private Set<ResolutionTarget> getResolutionTargets(
            @NonNull ReadTransaction transaction,
            @NonNull Scope scope,
            @NonNull Set<PolicyKey> policyKeys) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(policyKeys);
        var targetsToResolve = new LinkedHashSet<ResolutionTarget>();
        if (!transaction.getTopology().containsScope(scope)) {
            Slogf.wtf(TAG, "getResolutionTargets: scope does not exist %s", scope);
            return targetsToResolve;
        }
        for (PolicyKey policyKey : policyKeys) {
            var rules = mPolicyRepository.getPropagationRules(policyKey);
            for (Resource resource : transaction.getTopology().getAffectedResources(scope, rules)) {
                targetsToResolve.add(new ResolutionTarget(resource, policyKey));
            }
        }
        return targetsToResolve;
    }

    /** Maps dirty edges from a topology update into specific resolution targets. */
    @NonNull
    private Set<ResolutionTarget> getResolutionTargets(
            @NonNull ReadTransaction transaction, @NonNull Set<PolicyTopology.Path> dirtyEdges) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(dirtyEdges);
        var targetsToResolve = new LinkedHashSet<ResolutionTarget>();
        for (PolicyTopology.Path edge : dirtyEdges) {
            // For each edge we look at policies set at its scope.
            var policyKeys = transaction.getStore().getPoliciesForScope(edge.scope());
            for (PolicyKey policyKey : policyKeys) {
                // Only taking into account policies using the rule of the edge.
                if (!mPolicyRepository.getPropagationRules(policyKey).contains(edge.rule())) {
                    continue;
                }
                // Only need to resolve such policies at edge's resource if it still exists.
                if (!transaction.getTopology().containsResource(edge.resource())) {
                    continue;
                }
                targetsToResolve.add(new ResolutionTarget(edge.resource(), policyKey));
            }
        }
        return targetsToResolve;
    }

    /**
     * Retrieves the set of enforcing admins that contributed to the resolved policy value at the
     * specified resource.
     */
    @NonNull
    <V> Set<EnforcingAdmin> getEnforcingAdmins(
            @NonNull ReadTransaction transaction,
            @NonNull Resource resource,
            @NonNull PolicyDefinition<V> policyDefinition) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(resource);
        Objects.requireNonNull(policyDefinition);
        ResolutionResult<V> resolutionResult =
                resolveForResource(transaction, resource, policyDefinition);
        ResolvedPolicy<V> resolvedPolicy = resolutionResult.resolvedPolicy();
        if (resolvedPolicy == null || resolvedPolicy.getResolvedPolicyValue() == null) {
            return Collections.emptySet();
        }
        return resolvedPolicy.getContributingAdmins();
    }

    /** Resolves the policy for a specific resource. */
    @NonNull
    <V> ResolutionResult<V> resolveForResource(
            @NonNull ReadTransaction transaction,
            @NonNull Resource resource,
            @NonNull PolicyDefinition<V> policy) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(resource);
        Objects.requireNonNull(policy);

        var rules = policy.getPropagationRules();
        Slogf.d(
                TAG,
                "Resolving policy %s at resource %s with rules %s",
                policy.getPolicyKey().getIdentifier(),
                resource,
                rules);

        var adminPolicies = new LinkedHashMap<EnforcingAdmin, PolicyValue<V>>();

        // Rules are empty iff the policy is non-coexistable, should not resolve in this case.
        if (rules.isEmpty()) {
            return new ResolutionResult<>(null, adminPolicies);
        }

        if (!transaction.getTopology().containsResource(resource)) {
            Slogf.wtf(TAG, "resolveForResource: resource does not exist %s", resource);
            return new ResolutionResult<>(null, adminPolicies);
        }

        var affectingScopes = transaction.getTopology().getAffectingScopes(resource, rules);
        for (var scope : affectingScopes) {
            Map<EnforcingAdmin, V> valuesAtScope =
                    transaction.getStore().getAdminPoliciesAsMap(scope, policy.getPolicyKey());
            for (var entry : valuesAtScope.entrySet()) {
                var admin = entry.getKey();
                var value = entry.getValue();
                if (!adminPolicies.containsKey(admin)) {
                    adminPolicies.put(admin, policy.makePolicyValue(value));
                    Slogf.d(TAG, "Including in resolution: admin %s, value %s", admin, value);
                } else {
                    Slogf.d(
                            TAG,
                            "Skipping value %s for admin %s as it is shadowed "
                                    + "by a higher-precedence rule",
                            value,
                            admin);
                }
            }
        }
        return new ResolutionResult<>(
                policy.getResolutionMechanism().resolve(adminPolicies), adminPolicies);
    }

    /** Computes any resulting resolved value changes for a list of targets. */
    @NonNull
    private List<ResolvedValueUpdate<?>> computeUpdates(
            @NonNull ReadTransaction transaction, @NonNull Collection<ResolutionTarget> targets) {
        var localUpdates = new ArrayList<ResolvedValueUpdate<?>>();
        for (var target : targets) {
            PolicyDefinition<?> policy = mPolicyRepository.getPolicyDefinition(target.policyKey());
            ResolvedValueUpdate<?> update = computeSingleUpdate(transaction, target, policy);
            if (update != null) {
                localUpdates.add(update);
            }
        }
        return localUpdates;
    }

    /**
     * Computes the update for a single resolution target.
     *
     * @return the {@link ResolvedValueUpdate} if the resolved value has changed, {@code null}
     *     otherwise.
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private <V> ResolvedValueUpdate<V> computeSingleUpdate(
            @NonNull ReadTransaction transaction,
            @NonNull ResolutionTarget target,
            @NonNull PolicyDefinition<V> policyDef) {
        ResolutionResult<V> resolutionResult =
                resolveForResource(transaction, target.resource(), policyDef);
        ResolvedPolicy<V> resolvedPolicy = resolutionResult.resolvedPolicy();

        V rawResolvedValue =
                resolvedPolicy != null ? resolvedPolicy.getResolvedPolicyValue().getValue() : null;
        V oldValue = transaction.getStore().getResolvedValue(target.resource(), target.policyKey());

        if (!Objects.equals(rawResolvedValue, oldValue)) {
            return new ResolvedValueUpdate<>(
                    policyDef,
                    target.resource(),
                    rawResolvedValue,
                    oldValue,
                    resolutionResult.adminPolicies());
        }
        return null;
    }
}

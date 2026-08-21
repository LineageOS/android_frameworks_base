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

import com.android.server.devicepolicy.AdminKey;
import com.android.server.devicepolicy.EnforcingAdmin;
import com.android.server.utils.Slogf;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Data repository for the Device Policy Engine. This class owns the raw state maps for admin-set
 * policies and their resolved values. It is not thread-safe and expects external synchronization.
 */
public class Store implements ReadOnlyStore {
    private static final String TAG = Tag.of(Store.class);

    /**
     * Policy values set by admins: Scope -> PolicyKey -> Admin -> Value.
     *
     * <p>NB: LinkedHashMap is used for the innermost map to preserve order of insertion and is
     * necessary for order-based resolution mechanisms like LeastRecent.
     */
    private final Map<Scope, Map<PolicyKey, LinkedHashMap<AdminKey, Object>>> mAdminPolicies =
            new HashMap<>();

    /** Resolved policy values: Resource -> PolicyKey -> Value. */
    private final Map<Resource, Map<PolicyKey, Object>> mResolvedValues = new HashMap<>();

    /**
     * EnforcingAdmins corresponding to admin keys. EnforcingAdmin data (e.g. authorities, roles) is
     * necessary for policy resolution.
     */
    private final Map<AdminKey, EnforcingAdmin> mEnforcingAdmins = new HashMap<>();

    @NonNull private final Runnable mOnWrite;

    /**
     * Constructs a new Store.
     *
     * @param onWrite A callback to be executed when the store needs to be persisted.
     */
    public Store(@NonNull Runnable onWrite) {
        mOnWrite = Objects.requireNonNull(onWrite);
    }

    /**
     * Triggers the persistence of the current store state. This method invokes the onWrite callback
     * provided during construction.
     */
    public void write() {
        mOnWrite.run();
    }

    /**
     * Registers or updates an enforcing admin in the store. If an admin with the same key already
     * exists, it will be replaced.
     */
    public void putEnforcingAdmin(@NonNull EnforcingAdmin admin) {
        Objects.requireNonNull(admin);
        mEnforcingAdmins.put(admin.getAdminKey(), admin);
    }

    /**
     * Records a policy value set by an admin at a specific scope, or removes the policy if {@code
     * value} is null.
     */
    public <V> void putAdminPolicy(
            @NonNull Scope scope,
            @NonNull PolicyKey policyKey,
            @NonNull AdminKey admin,
            @Nullable V value) {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(policyKey);
        Objects.requireNonNull(admin);

        if (value == null) {
            removeAdminPolicy(scope, policyKey, admin);
        } else {
            var adminMap =
                    mAdminPolicies
                            .computeIfAbsent(scope, k -> new HashMap<>())
                            // LinkedHashMap to preserve order for LeastRecent resolution mechanism.
                            .computeIfAbsent(policyKey, k -> new LinkedHashMap<>());
            // Admin is removed first to update its order.
            adminMap.remove(admin);
            adminMap.put(admin, value);
        }
    }

    private <V> void removeAdminPolicy(
            @NonNull Scope scope, @NonNull PolicyKey policyKey, @NonNull AdminKey admin) {
        var scopePolicies = mAdminPolicies.get(scope);
        if (scopePolicies == null) return;

        var adminPolicies = scopePolicies.get(policyKey);
        if (adminPolicies == null) return;

        adminPolicies.remove(admin);

        if (adminPolicies.isEmpty()) {
            scopePolicies.remove(policyKey);
            if (scopePolicies.isEmpty()) {
                mAdminPolicies.remove(scope);
            }
        }
    }

    @NonNull
    private Map<AdminKey, Object> getAdminPolicies(
            @NonNull Scope scope, @NonNull PolicyKey policyKey) {
        var scopePolicies = mAdminPolicies.get(scope);
        if (scopePolicies == null) {
            return Collections.emptyMap();
        }
        var adminPolicies = scopePolicies.get(policyKey);
        return adminPolicies != null ? adminPolicies : Collections.emptyMap();
    }

    /**
     * Retrieves the policy value set by a specific admin at a specific scope. Returns null if the
     * admin has not set a value for this policy at this scope.
     */
    @Override
    @Nullable
    public <V> V getAdminPolicy(
            @NonNull Scope scope, @NonNull PolicyKey policyKey, @NonNull AdminKey admin) {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(policyKey);
        Objects.requireNonNull(admin);
        var policyValue = getAdminPolicies(scope, policyKey).get(admin);
        //noinspection unchecked
        return (V) policyValue;
    }

    /**
     * Returns a map of all enforcing admins and their raw values for a specific policy and scope.
     * The map iteration order is not guaranteed.
     */
    @Override
    @NonNull
    public <V> Map<EnforcingAdmin, V> getAdminPoliciesAsMap(
            @NonNull Scope scope, @NonNull PolicyKey policyKey) {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(policyKey);
        var policyValues = getAdminPolicies(scope, policyKey);
        Map<EnforcingAdmin, V> result = new LinkedHashMap<>();
        policyValues.forEach(
                (adminKey, value) -> {
                    var admin = mEnforcingAdmins.get(adminKey);
                    if (admin == null) {
                        Slogf.wtf(TAG, "Cant find EnforcingAdmin for %s", adminKey);
                    } else {
                        //noinspection unchecked
                        result.put(admin, (V) value);
                    }
                });
        return result;
    }

    /**
     * Returns a set of all enforcing admins that have set a value for a specific policy and scope.
     */
    @Override
    @NonNull
    public Set<EnforcingAdmin> getEnforcingAdminsForPolicy(
            @NonNull Scope scope, @NonNull PolicyKey policyKey) {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(policyKey);
        var adminKeys = getAdminPolicies(scope, policyKey).keySet();
        Set<EnforcingAdmin> result = new LinkedHashSet<>();
        for (var adminKey : adminKeys) {
            var admin = mEnforcingAdmins.get(adminKey);
            if (admin != null) {
                result.add(admin);
            } else {
                Slogf.wtf(TAG, "Cant find EnforcingAdmin for %s", adminKey);
            }
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * Returns a list of all user scopes that have at least one policy set. The order of the
     * returned list is not guaranteed.
     */
    @Override
    @NonNull
    public List<Scope.User> getUsersWithPolicies() {
        return mAdminPolicies.keySet().stream()
                .filter(scope -> scope instanceof Scope.User)
                .map(scope -> (Scope.User) scope)
                .collect(Collectors.toList());
    }

    /**
     * Returns a set of all policy keys that have values set at a specific scope. Returns an empty
     * set if the scope has no policies set.
     */
    @Override
    @NonNull
    public Set<PolicyKey> getPoliciesForScope(@NonNull Scope scope) {
        Objects.requireNonNull(scope);
        return Collections.unmodifiableSet(
                mAdminPolicies.getOrDefault(scope, Collections.emptyMap()).keySet());
    }

    /**
     * Completely removes a scope and all its associated admin policies from the store. If the scope
     * does not exist, this method does nothing.
     */
    public void removeScope(@NonNull Scope scope) {
        Objects.requireNonNull(scope);
        mAdminPolicies.remove(scope);
    }

    /**
     * Completely removes a resource and all its resolved values from the store. If the resource
     * does not exist, this method does nothing.
     */
    public void removeResource(@NonNull Resource resource) {
        Objects.requireNonNull(resource);
        mResolvedValues.remove(resource);
    }

    /**
     * Records the current resolved value of a policy for a specific resource, or removes the policy
     * if {@code value} is null.
     */
    public <V> void putResolvedValue(
            @NonNull Resource resource, @NonNull PolicyKey policyKey, @Nullable V value) {
        Objects.requireNonNull(resource);
        Objects.requireNonNull(policyKey);
        if (value == null) {
            var resourcePolicies = mResolvedValues.get(resource);
            if (resourcePolicies == null) return;

            resourcePolicies.remove(policyKey);
            if (resourcePolicies.isEmpty()) {
                mResolvedValues.remove(resource);
            }
        } else {
            mResolvedValues.computeIfAbsent(resource, k -> new HashMap<>()).put(policyKey, value);
        }
    }

    /**
     * Retrieves the current resolved value of a policy for a specific resource. Returns null if no
     * resolved value is stored for this resource and policy.
     */
    @Override
    @Nullable
    public <V> V getResolvedValue(@NonNull Resource resource, @NonNull PolicyKey policyKey) {
        Objects.requireNonNull(resource);
        Objects.requireNonNull(policyKey);
        var policyValue =
                mResolvedValues.getOrDefault(resource, Collections.emptyMap()).get(policyKey);
        //noinspection unchecked
        return (V) policyValue;
    }

    /**
     * Returns a set of all policy keys that have resolved values for a specific resource. Returns
     * an empty set if the resource has no resolved policies.
     */
    @Override
    @NonNull
    public Set<PolicyKey> getResolvedPoliciesForResource(@NonNull Resource resource) {
        Objects.requireNonNull(resource);
        return Collections.unmodifiableSet(
                mResolvedValues.getOrDefault(resource, Collections.emptyMap()).keySet());
    }

    /** Returns all resolved policies and their associated resources in the store as targets. */
    @Override
    @NonNull
    public Set<ResolutionTarget> getResolvedTargets() {
        Set<ResolutionTarget> targets = new HashSet<>();
        mResolvedValues.forEach(
                (resource, policyMap) -> {
                    for (PolicyKey policyKey : policyMap.keySet()) {
                        targets.add(new ResolutionTarget(resource, policyKey));
                    }
                });
        return targets;
    }

    /** Removes all policies set by the given admin across all scopes. */
    @NonNull
    public Map<Scope, Set<PolicyKey>> removeAllAdminPolicies(@NonNull AdminKey admin) {
        Objects.requireNonNull(admin);
        return modifyAdminPolicies(adminValues -> adminValues.remove(admin) != null);
    }

    /** Transfers all policies set by an old admin to a new admin. */
    @NonNull
    public Map<Scope, Set<PolicyKey>> transferAdminPolicies(
            @NonNull AdminKey oldAdmin, @NonNull AdminKey newAdmin) {
        Objects.requireNonNull(oldAdmin);
        Objects.requireNonNull(newAdmin);
        return modifyAdminPolicies(
                adminValues -> {
                    if (adminValues.containsKey(oldAdmin)) {
                        var value = adminValues.remove(oldAdmin);
                        adminValues.put(newAdmin, value);
                        return true;
                    }
                    return false;
                });
    }

    private Map<Scope, Set<PolicyKey>> modifyAdminPolicies(
            Predicate<Map<AdminKey, Object>> modifier) {
        Map<Scope, Set<PolicyKey>> affected = new LinkedHashMap<>();

        mAdminPolicies
                .entrySet()
                .removeIf(
                        scopeEntry -> {
                            var scope = scopeEntry.getKey();
                            var policyMap = scopeEntry.getValue();
                            Set<PolicyKey> affectedPolicies = new HashSet<>();

                            policyMap
                                    .entrySet()
                                    .removeIf(
                                            policyEntry -> {
                                                var policyKey = policyEntry.getKey();
                                                var adminValues = policyEntry.getValue();

                                                if (modifier.test(adminValues)) {
                                                    affectedPolicies.add(policyKey);
                                                    return adminValues.isEmpty();
                                                }
                                                return false;
                                            });

                            if (!affectedPolicies.isEmpty()) {
                                affected.put(scope, affectedPolicies);
                            }

                            return policyMap.isEmpty();
                        });

        return affected;
    }
}

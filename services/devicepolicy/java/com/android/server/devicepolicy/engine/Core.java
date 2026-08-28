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
import android.app.admin.UserRestrictionPolicyKey;

import com.android.server.devicepolicy.AdminKey;
import com.android.server.devicepolicy.EnforcingAdmin;
import com.android.server.devicepolicy.PolicyDefinition;
import com.android.server.devicepolicy.PolicyState;
import com.android.server.devicepolicy.engine.TransactionManager.WriteTransaction;
import com.android.server.utils.Slogf;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The core engine for device policy management. This class coordinates locks, manages raw policy
 * state using {@link Store}, and delegates resolution logic to {@link Resolver}. It computes state
 * differences based on policy changes or system events and returns a list of {@link
 * ResolvedValueUpdate} to the facade to be enforced.
 */
public class Core {
    private static final String TAG = Tag.of(Core.class);

    private final TransactionManager mTransactionManager;
    private final PolicyRepository mPolicyRepository;
    private final Resolver mResolver;
    private final PolicyStateAdapter mPolicyStateAdapter = new PolicyStateAdapter();

    /**
     * Constructs the core policy engine.
     *
     * @param policyRepository The repository containing all known policy definitions.
     * @param onWrite A runnable to be executed after any state change is written to the store.
     */
    public Core(@NonNull PolicyRepository policyRepository, @NonNull Runnable onWrite) {
        Objects.requireNonNull(policyRepository);
        Objects.requireNonNull(onWrite);
        mTransactionManager = new TransactionManager(onWrite);
        mPolicyRepository = policyRepository;
        mResolver = new Resolver(policyRepository);
    }

    /**
     * Sets a policy value for a specific admin at a given scope. This method calculates any
     * resulting changes to resolved policy values across the system due to this change and returns
     * them. The changes are also persisted.
     *
     * @param value The value of the policy to set, or null to remove the policy.
     */
    @NonNull
    public <V> List<ResolvedValueUpdate<?>> setPolicy(
            @NonNull Scope scope,
            @NonNull PolicyDefinition<V> policy,
            @NonNull EnforcingAdmin admin,
            @Nullable V value) {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(policy);
        Objects.requireNonNull(admin);
        Slogf.d(
                TAG,
                "Setting policy %s by %s at %s to %s",
                policy.getPolicyKey().getIdentifier(),
                admin,
                scope,
                value);
        return mTransactionManager.writeTransaction(
                transaction -> {
                    transaction.getStore().putEnforcingAdmin(admin);
                    if (!transaction.getTopology().containsScope(scope)) {
                        Slogf.wtf(TAG, "setPolicy: scope does not exist %s", scope);
                        return List.of();
                    }
                    if (Objects.equals(
                            value,
                            transaction
                                    .getStore()
                                    .getAdminPolicy(
                                            scope, policy.getPolicyKey(), admin.getAdminKey()))) {
                        Slogf.d(TAG, "Admin policy value unchanged, ignoring.");
                        return List.of();
                    }
                    transaction.requestPersist();
                    return setAndResolvePolicyInMemory(
                            transaction, scope, policy, admin.getAdminKey(), value);
                });
    }

    /**
     * Loads a policy value for an admin and scope into the in-memory store. This method is only
     * intended for use while loading from XML, so it does not persist the changes.
     */
    public <V> void loadAdminPolicy(
            @NonNull Scope scope,
            @NonNull PolicyDefinition<V> policy,
            @NonNull EnforcingAdmin admin,
            @Nullable V value) {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(policy);
        Objects.requireNonNull(admin);
        mTransactionManager.writeTransaction(
                transaction -> {
                    transaction.getStore().putEnforcingAdmin(admin);
                    if (!transaction.getTopology().containsScope(scope)) {
                        Slogf.wtf(TAG, "loadAdminPolicy: scope does not exist %s", scope);
                        return null;
                    }
                    if (mPolicyStateAdapter.isCarbonCopiedFromParent(
                            transaction, scope, policy, admin.getAdminKey(), value)) {
                        Slogf.d(
                                TAG,
                                "Skipping carbon-copied policy %s for scope %s by admin %s",
                                policy.getPolicyKey().getIdentifier(),
                                scope,
                                admin.getAdminKey());
                        return null;
                    }
                    setAndResolvePolicyInMemory(
                            transaction, scope, policy, admin.getAdminKey(), value);
                    return null;
                });
    }

    /**
     * Migrates all policies from an old admin key to a new one. This is used when an admin's
     * identifying key changes. Returns any resulting changes to resolved policy values.
     */
    @NonNull
    public List<ResolvedValueUpdate<?>> transferAdmin(
            @NonNull AdminKey oldAdmin, @NonNull EnforcingAdmin newAdmin) {
        Objects.requireNonNull(oldAdmin);
        Objects.requireNonNull(newAdmin);
        return mTransactionManager.writeTransaction(
                transaction -> {
                    transaction.getStore().putEnforcingAdmin(newAdmin);
                    var affected =
                            transaction
                                    .getStore()
                                    .transferAdminPolicies(oldAdmin, newAdmin.getAdminKey());
                    if (affected.isEmpty()) {
                        return List.of();
                    }
                    var updates = mResolver.resolvePolicies(transaction, affected);
                    commitResolvedValueUpdates(transaction, updates);
                    transaction.requestPersist();
                    return updates;
                });
    }

    /**
     * Wipes all policies associated with a specific admin. Returns any resulting changes to
     * resolved policy values.
     */
    @NonNull
    public List<ResolvedValueUpdate<?>> removeAdminPolicies(@NonNull AdminKey admin) {
        Objects.requireNonNull(admin);
        return mTransactionManager.writeTransaction(
                transaction -> {
                    var affected = transaction.getStore().removeAllAdminPolicies(admin);
                    if (affected.isEmpty()) {
                        return List.of();
                    }
                    var updates = mResolver.resolvePolicies(transaction, affected);
                    commitResolvedValueUpdates(transaction, updates);
                    transaction.requestPersist();
                    return updates;
                });
    }

    /**
     * Removes all policies set by admins matching the given predicate at the specified scope.
     * Populates {@code outRemovedAdmins} with the admins whose policies were removed. Returns any
     * resulting changes to resolved policy values.
     */
    @NonNull
    public List<ResolvedValueUpdate<?>> removePoliciesForAdmins(
            @NonNull Scope scope,
            @NonNull Predicate<EnforcingAdmin> adminPredicate,
            @NonNull Set<EnforcingAdmin> outRemovedAdmins) {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(adminPredicate);
        Objects.requireNonNull(outRemovedAdmins);
        return mTransactionManager.writeTransaction(
                transaction -> {
                    if (!transaction.getTopology().containsScope(scope)) {
                        Slogf.wtf(TAG, "removePoliciesForAdmins: scope does not exist %s", scope);
                        return List.of();
                    }
                    var affectedPolicies = new HashSet<PolicyKey>();
                    var toRemove = new HashMap<PolicyKey, List<EnforcingAdmin>>();

                    // Collect what needs to be removed.
                    for (var policyKey : transaction.getStore().getPoliciesForScope(scope)) {
                        for (var admin :
                                transaction
                                        .getStore()
                                        .getEnforcingAdminsForPolicy(scope, policyKey)) {
                            if (adminPredicate.test(admin)) {
                                toRemove.computeIfAbsent(policyKey, k -> new ArrayList<>())
                                        .add(admin);
                            }
                        }
                    }

                    // Perform the actual removals.
                    toRemove.forEach(
                            (policyKey, admins) ->
                                    admins.forEach(
                                            admin -> {
                                                transaction
                                                        .getStore()
                                                        .putAdminPolicy(
                                                                scope,
                                                                policyKey,
                                                                admin.getAdminKey(),
                                                                null);
                                                affectedPolicies.add(policyKey);
                                                outRemovedAdmins.add(admin);
                                            }));

                    if (affectedPolicies.isEmpty()) {
                        return List.of();
                    }
                    var updates =
                            mResolver.resolvePolicies(transaction, Map.of(scope, affectedPolicies));
                    commitResolvedValueUpdates(transaction, updates);
                    transaction.requestPersist();
                    return updates;
                });
    }

    /**
     * Processes a system event, updating the policy topology and re-resolving any affected
     * policies. Returns all resulting resolved value updates.
     */
    @NonNull
    public List<ResolvedValueUpdate<?>> processEvent(@NonNull Event event) {
        Objects.requireNonNull(event);
        Slogf.d(TAG, "Handling event %s", event);
        return mTransactionManager.writeTransaction(
                transaction -> {
                    var dirtyEdges = transaction.getTopology().processEvent(event);
                    var updates = mResolver.resolvePolicies(transaction, dirtyEdges);
                    commitResolvedValueUpdates(transaction, updates);

                    // Note: policies are cleaned up from store after resolution because resolver
                    // needs to see policies that were set at the removed scope. This creates a
                    // brief window where store has policies for a scope not present in the topology
                    // but because it is a write transaction, it shouldn't be observable externally.
                    if (event instanceof Event.UserRemoved(int userId)) {
                        transaction.getStore().removeScope(Scope.user(userId));
                        transaction.getStore().removeResource(Resource.perUser(userId));
                    }
                    Slogf.d(TAG, "Done handling event %s", event);
                    return updates;
                });
    }

    /**
     * Registers or updates an enforcing admin in the internal store. This makes the engine aware of
     * a new or changed admin that can set policies.
     */
    public void syncEnforcingAdmin(@NonNull EnforcingAdmin admin) {
        Objects.requireNonNull(admin);
        mTransactionManager.writeTransaction(
                transaction -> {
                    transaction.getStore().putEnforcingAdmin(admin);
                    // The enforcing admin map is not persisted to the policy engine store directly;
                    // it is handled by the V1 legacy storage mechanism. No requestPersist needed.
                    return null;
                });
    }

    /** Retrieves the current raw policy value set by a specific admin at a specific scope. */
    @Nullable
    public <V> V getPolicy(
            @NonNull Scope scope, @NonNull PolicyDefinition<V> policy, @NonNull AdminKey admin) {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(policy);
        Objects.requireNonNull(admin);
        return mTransactionManager.readTransaction(
                transaction -> {
                    if (!transaction.getTopology().containsScope(scope)) {
                        Slogf.wtf(TAG, "getPolicy: scope does not exist %s", scope);
                        return null;
                    }
                    return transaction
                            .getStore()
                            .getAdminPolicy(scope, policy.getPolicyKey(), admin);
                });
    }

    /**
     * Retrieves all policies and their raw values set by admins at a specific scope for a given
     * policy definition.
     */
    @NonNull
    public <V> Map<EnforcingAdmin, V> getAdminPolicies(
            @NonNull Scope scope, @NonNull PolicyDefinition<V> policy) {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(policy);
        return mTransactionManager.readTransaction(
                transaction -> {
                    if (!transaction.getTopology().containsScope(scope)) {
                        Slogf.wtf(TAG, "getAdminPolicies: scope does not exist %s", scope);
                        return Map.of();
                    }
                    return transaction
                            .getStore()
                            .getAdminPoliciesAsMap(scope, policy.getPolicyKey());
                });
    }

    /** Returns the current resolved value of a policy for a specific resource. */
    @Nullable
    public <V> V getResolvedValue(@NonNull Resource resource, @NonNull PolicyDefinition<V> policy) {
        Objects.requireNonNull(resource);
        Objects.requireNonNull(policy);
        return mTransactionManager.readTransaction(
                transaction -> {
                    if (!transaction.getTopology().containsResource(resource)) {
                        Slogf.wtf(TAG, "getResolvedValue: resource does not exist %s", resource);
                        return null;
                    }
                    return transaction.getStore().getResolvedValue(resource, policy.getPolicyKey());
                });
    }

    /**
     * Retrieves the set of enforcing admins that contributed to the resolved policy value at the
     * specified resource.
     */
    @NonNull
    public <V> Set<EnforcingAdmin> getEnforcingAdminsForResolvedPolicy(
            @NonNull Resource resource, @NonNull PolicyDefinition<V> policy) {
        Objects.requireNonNull(resource);
        Objects.requireNonNull(policy);
        return mTransactionManager.readTransaction(
                transaction -> mResolver.getEnforcingAdmins(transaction, resource, policy));
    }

    /**
     * Returns true if the current resolved policy state for a given policy, admin, and scope
     * matches what the admin has set.
     */
    public <V> boolean resolvedValueMatchesOwn(
            @NonNull Scope scope,
            @NonNull PolicyDefinition<V> policy,
            @NonNull EnforcingAdmin admin) {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(policy);
        Objects.requireNonNull(admin);
        return mTransactionManager.readTransaction(
                transaction -> Queries.resolvedValueMatchesOwn(transaction, policy, admin, scope));
    }

    /** Returns a list of users who have at least one policy set at their user scope. */
    @NonNull
    public List<Scope.User> getUsersWithPolicies() {
        return mTransactionManager.readTransaction(
                transaction -> transaction.getStore().getUsersWithPolicies());
    }

    /**
     * Identifies all policy targets that must be forcefully re-applied during system boot,
     * typically because their enforcement status is not persisted.
     */
    @NonNull
    public Map<Resource, Set<PolicyKey>> getTargetsToEnforceOnBoot() {
        return mTransactionManager.readTransaction(
                transaction -> Queries.getTargetsToEnforceOnBoot(transaction, mPolicyRepository));
    }

    /**
     * Identifies all package-specific policies for a given package and user that must be
     * re-applied, for example, after a package update.
     */
    @NonNull
    public Map<Resource, Set<PolicyKey>> getTargetsToReapplyForPackage(
            int userId, @NonNull String packageName) {
        Objects.requireNonNull(packageName);
        return mTransactionManager.readTransaction(
                transaction ->
                        Queries.getTargetsToReapplyForPackage(transaction, packageName, userId));
    }

    /**
     * Returns a synthetic, immutable PolicyState representing a V2 policy evaluated at the local
     * user scope.
     */
    @NonNull
    public <V> PolicyState<V> getLocalPolicyState(int userId, @NonNull PolicyDefinition<V> policy) {
        Objects.requireNonNull(policy);
        return mTransactionManager.readTransaction(
                transaction -> {
                    if (!transaction.getTopology().containsScope(Scope.user(userId))) {
                        Slogf.wtf(
                                TAG,
                                "getLocalPolicyState: scope does not exist for user %d",
                                userId);
                        return new PolicyStateAdapter.ReadOnlyPolicyState<>(
                                policy, new LinkedHashMap<>(), null);
                    }
                    return mPolicyStateAdapter.getLocalPolicyState(transaction, policy, userId);
                });
    }

    /**
     * Returns a synthetic, immutable PolicyState representing a V2 policy evaluated at the global
     * device scope.
     */
    @NonNull
    public <V> PolicyState<V> getGlobalPolicyState(@NonNull PolicyDefinition<V> policy) {
        Objects.requireNonNull(policy);
        return mTransactionManager.readTransaction(
                transaction -> mPolicyStateAdapter.getGlobalPolicyState(transaction, policy));
    }

    /** Returns all local policy keys set by a specific admin for a user in V2. */
    @NonNull
    public Set<PolicyKey> getLocalPolicyKeysSetByAdmin(
            int userId, @NonNull PolicyDefinition<?> policy, @NonNull EnforcingAdmin admin) {
        Objects.requireNonNull(policy);
        Objects.requireNonNull(admin);
        return mTransactionManager.readTransaction(
                transaction ->
                        Queries.getLocalPolicyKeysSetByAdmin(transaction, policy, admin, userId));
    }

    /** Returns all local policy keys set by any admin for a user in V2. */
    @NonNull
    public Set<PolicyKey> getLocalPolicyKeysSetByAllAdmins(
            int userId, @NonNull PolicyDefinition<?> policy) {
        Objects.requireNonNull(policy);
        return mTransactionManager.readTransaction(
                transaction ->
                        Queries.getLocalPolicyKeysSetByAllAdmins(transaction, policy, userId));
    }

    /** Returns all user restriction policy keys set by the admin for a user in V2. */
    @NonNull
    public Set<UserRestrictionPolicyKey> getUserRestrictionPolicyKeysForAdmin(
            int userId, @NonNull EnforcingAdmin admin) {
        Objects.requireNonNull(admin);
        return mTransactionManager.readTransaction(
                transaction ->
                        Queries.getUserRestrictionPolicyKeysForAdmin(transaction, admin, userId));
    }

    /**
     * Iterates over the store and emits all local and global policies, including synthesized carbon
     * copies for inheritable profiles to maintain V1 compatibility.
     */
    public void writePolicies(@NonNull PolicyWriter writer) throws IOException {
        Objects.requireNonNull(writer);

        // Transactions don't throw checked exceptions, so IOE is wrapped and rethrown.
        try {
            mTransactionManager.readTransaction(
                    transaction -> {
                        try {
                            mPolicyStateAdapter.writePolicies(
                                    transaction, mPolicyRepository, writer);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                        return null;
                    });
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private <V> List<ResolvedValueUpdate<?>> setAndResolvePolicyInMemory(
            @NonNull WriteTransaction transaction,
            @NonNull Scope scope,
            @NonNull PolicyDefinition<V> policy,
            @NonNull AdminKey admin,
            @Nullable V value) {
        transaction.getStore().putAdminPolicy(scope, policy.getPolicyKey(), admin, value);
        var updates =
                mResolver.resolvePolicies(
                        transaction, Map.of(scope, Set.of(policy.getPolicyKey())));
        commitResolvedValueUpdates(transaction, updates);
        return updates;
    }

    private void commitResolvedValueUpdates(
            @NonNull WriteTransaction transaction, @NonNull List<ResolvedValueUpdate<?>> updates) {
        for (var update : updates) {
            transaction
                    .getStore()
                    .putResolvedValue(
                            update.resource(),
                            update.policyDefinition().getPolicyKey(),
                            update.newValue());
        }
    }
}

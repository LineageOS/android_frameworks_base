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

import java.util.List;
import java.util.Map;
import java.util.Set;

/** A read-only interface providing access to the raw policy state maps and resolved values. */
public interface ReadOnlyStore {
    /** Retrieves the policy value set by a specific admin at a specific scope. */
    @Nullable
    <V> V getAdminPolicy(
            @NonNull Scope scope, @NonNull PolicyKey policyKey, @NonNull AdminKey admin);

    /**
     * Returns a map of all enforcing admins and their raw values for a specific policy and scope.
     */
    @NonNull
    <V> Map<EnforcingAdmin, V> getAdminPoliciesAsMap(
            @NonNull Scope scope, @NonNull PolicyKey policyKey);

    /**
     * Returns a set of all enforcing admins that have set a value for a specific policy and scope.
     */
    @NonNull
    Set<EnforcingAdmin> getEnforcingAdminsForPolicy(
            @NonNull Scope scope, @NonNull PolicyKey policyKey);

    /** Returns a list of all user scopes that have at least one policy set. */
    @NonNull
    List<Scope.User> getUsersWithPolicies();

    /** Returns a set of all policy keys that have values set at a specific scope. */
    @NonNull
    Set<PolicyKey> getPoliciesForScope(@NonNull Scope scope);

    /** Retrieves the current resolved value of a policy for a specific resource. */
    @Nullable
    <V> V getResolvedValue(@NonNull Resource resource, @NonNull PolicyKey policyKey);

    /** Returns a set of all policy keys that have resolved values for a specific resource. */
    @NonNull
    Set<PolicyKey> getResolvedPoliciesForResource(@NonNull Resource resource);

    /** Returns all resolved policies and their associated resources in the store as targets. */
    @NonNull
    Set<ResolutionTarget> getResolvedTargets();
}

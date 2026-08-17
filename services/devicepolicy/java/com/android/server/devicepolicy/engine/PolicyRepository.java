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
import android.app.admin.PolicyKey;
import android.app.admin.PolicyValue;

import com.android.server.devicepolicy.PolicyDefinition;

import java.util.List;

/**
 * A repository for querying policy properties and retrieving policy definitions.
 *
 * <p>The purpose is to ensure that we can operate on {@link PolicyKey}s across the V2 engine. It
 * prevents misusing a generic policy definition where a specific one is needed, by encapsulating
 * the generic lookup and specific instantiation logic.
 *
 * <p>All {@link PolicyKey}s passed to this interface MUST be valid and known to the implementation.
 * If an unknown key is queried, an {@link IllegalArgumentException} will be thrown.
 */
public interface PolicyRepository {

    /**
     * Returns a specific PolicyDefinition for the given key. Will allocate new object if the policy
     * is generic.
     *
     * @param policyKey the key to look up
     * @return a specific policy definition
     * @throws IllegalArgumentException if the policy key is unknown
     */
    @NonNull
    <V> PolicyDefinition<V> getPolicyDefinition(@NonNull PolicyKey policyKey);

    /**
     * Checks if the policy associated with the given key should skip enforcement on boot if its
     * value hasn't changed.
     *
     * @param policyKey the key to check
     * @return true if enforcement should be skipped, false otherwise
     * @throws IllegalArgumentException if the policy key is unknown
     */
    boolean shouldSkipEnforcementIfNotChanged(@NonNull PolicyKey policyKey);

    /**
     * Retrieves the propagation rules for the policy associated with the given key.
     *
     * @param policyKey the key to check
     * @return the list of propagation rules
     * @throws IllegalArgumentException if the policy key is unknown
     */
    @NonNull
    List<PolicyPropagationRule> getPropagationRules(@NonNull PolicyKey policyKey);

    /**
     * Returns a PolicyValue wrapping a raw value.
     *
     * @param policyKey the key associated with the policy
     * @param value the raw value
     * @return a PolicyValue wrapping the raw value
     * @throws IllegalArgumentException if the policy key is unknown
     */
    <V> PolicyValue<V> makePolicyValue(@NonNull PolicyKey policyKey, V value);
}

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

package android.app.admin.metadata;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.app.admin.PolicyIdentifier;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * Provide access to the policy metadata generated at compile time using information from the {@link
 * android.app.admin.PolicyIdentifier}.
 */
@Hide
public class GeneratedPolicyMetadata {
    private static Map<PolicyIdentifier<?>, PolicyMetadata<?>> sPolicies = new HashMap<>();

    private static final List<Supplier<Collection<PolicyMetadata<?>>>> sPolicySuppliers =
            new CopyOnWriteArrayList<>();

    /**
     * Adds a supplier for policy metadata. This method is only used by the generated
     * `SomePolicyGroup`Policies class' static initializer. It will be executed during the AOT
     * compilation time, so that policies are already initialized during the OS boot loading time.
     */
    @Hide
    static void addPolicySupplier(Supplier<Collection<PolicyMetadata<?>>> policySupplier) {
        sPolicySuppliers.add(policySupplier);
    }

    /**
     * Get the policy metadata for a policy.
     *
     * @param id The identifier for the policy
     * @return Policy metadata for the policy
     * @param <T> The type of the policy
     * @throws IllegalArgumentException if the policy can not be found
     */
    @SuppressWarnings("unchecked")
    @NonNull
    public static <T> PolicyMetadata<T> getPolicyMetadata(@NonNull PolicyIdentifier<T> id) {
        ensureInitialized();
        // This cast is safe since key and value used the same T during construction.
        PolicyMetadata<T> metadata = (PolicyMetadata<T>) sPolicies.get(id);

        if (metadata == null) {
            throw new IllegalArgumentException(
                    "Policy identifier "
                            + id
                            + " could not be found. If this is the first policy added to a new"
                            + " grouping, please add new entries to"
                            + " boot/boot-image-profile-extra.txt");
        }

        return metadata;
    }

    @NonNull
    public static Collection<PolicyMetadata<?>> getAllPolicyMetadata() {
        ensureInitialized();
        return sPolicies.values();
    }

    private static void ensureInitialized() {
        if (sPolicySuppliers.isEmpty()) {
            if (sPolicies.isEmpty()) {
                throw new IllegalStateException("No policies have been registered");
            }
            return;
        }
        synchronized (sPolicies) {
            for (Supplier<Collection<PolicyMetadata<?>>> supplier : sPolicySuppliers) {
                for (PolicyMetadata<?> policy : supplier.get()) {
                    sPolicies.put(policy.getId(), policy);
                }
            }
            sPolicySuppliers.clear();
        }
    }
}

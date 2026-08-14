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
import android.app.admin.PolicyValue;

import com.android.server.devicepolicy.EnforcingAdmin;
import com.android.server.devicepolicy.PolicyDefinition;

import java.util.Map;
import java.util.Objects;

/**
 * Represents a change in the resolved value of a policy for a specific resource. This record holds
 * the details of the update, which can be used to apply the changes.
 *
 * @param policyDefinition The definition of the policy that changed.
 * @param resource The resource for which the policy value changed.
 * @param newValue The new resolved value of the policy.
 * @param oldValue The previous resolved value of the policy.
 * @param adminPolicies The map of admins to their policies that were inputs to the resolution.
 */
public record ResolvedValueUpdate<V>(
        @NonNull PolicyDefinition<V> policyDefinition,
        @NonNull Resource resource,
        @Nullable V newValue,
        @Nullable V oldValue,
        @NonNull Map<EnforcingAdmin, PolicyValue<V>> adminPolicies) {
    public ResolvedValueUpdate {
        Objects.requireNonNull(policyDefinition);
        Objects.requireNonNull(resource);
        Objects.requireNonNull(adminPolicies);
    }
}

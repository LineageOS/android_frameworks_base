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

package com.android.server.devicepolicy;

import android.annotation.NonNull;
import android.app.admin.PackageSetPolicyValue;
import android.app.admin.PolicyValue;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Set;

final class StringSetIntersection implements ResolutionMechanism<Set<String>> {

    @Override
    public ResolvedPolicy<Set<String>> resolve(
            @NonNull LinkedHashMap<EnforcingAdmin, PolicyValue<Set<String>>> adminPolicies) {
        Objects.requireNonNull(adminPolicies);
        Set<String> intersectionOfPolicies = null;
        for (PolicyValue<Set<String>> policy : adminPolicies.values()) {
            if (intersectionOfPolicies == null) {
                intersectionOfPolicies = new HashSet<>(policy.getValue());
            } else {
                intersectionOfPolicies.retainAll(policy.getValue());
            }
        }
        if (intersectionOfPolicies == null) {
            return null;
        }
        // Note that the resulting set below may be empty, but that's fine:
        // particular policy should decide what is the meaning of an empty set.
        return new ResolvedPolicy<>(
                new PackageSetPolicyValue(intersectionOfPolicies),
                // All admins who set a value will be included in the enforcing admins list as
                // the intersection value will contain the items that is set by all admins.
                adminPolicies.keySet());
    }

    @Override
    public android.app.admin.StringSetIntersection getParcelableResolutionMechanism() {
        return new android.app.admin.StringSetIntersection();
    }

    @Override
    public String toString() {
        return "StringSetIntersection {}";
    }
}

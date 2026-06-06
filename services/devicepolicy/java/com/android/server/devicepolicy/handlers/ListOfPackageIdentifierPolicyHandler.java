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

package com.android.server.devicepolicy.handlers;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.admin.PackageIdentifier;
import android.app.admin.PackageSetPolicyValue;
import android.app.admin.PolicyIdentifier;
import android.app.admin.metadata.PolicyMetadata;

import com.android.server.devicepolicy.CallerIdentity;
import com.android.server.devicepolicy.PolicyDefinition;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * PolicyHandler for a policy that is modeled as a list of {@link PackageIdentifier} in the policy
 * annotations but which is stored as a set of package names in the {@code DevicePolicyEngine}.
 */
public class ListOfPackageIdentifierPolicyHandler extends PolicyHandler<List<PackageIdentifier>> {

    private final PolicyDefinition<Set<String>> mPolicyDefinition;

    public ListOfPackageIdentifierPolicyHandler(
            @NonNull PolicyIdentifier<List<PackageIdentifier>> identifier,
            @NonNull PolicyDefinition<Set<String>> definition) {
        super(identifier);
        mPolicyDefinition = definition;
    }

    @Override
    protected void storePolicyValue(
            CallerIdentity caller, int scope, List<PackageIdentifier> value) {
        if (value == null) {
            clearPolicy(caller, mPolicyDefinition, scope);
        } else {
            Set<String> packageNames =
                    value.stream()
                            .map(PackageIdentifier::getPackageName)
                            .collect(Collectors.toSet());
            storePolicy(caller, mPolicyDefinition, scope, new PackageSetPolicyValue(packageNames));
        }
    }

    @Override
    protected List<PackageIdentifier> getPolicyValue(CallerIdentity caller, int scope) {
        Set<String> packageNames = getPolicySetByAdmin(caller, mPolicyDefinition, scope);
        return toPackageIdentifiers(packageNames);
    }

    @Override
    protected List<PackageIdentifier> getResolvedPerUserPolicyValue(int userId) {
        Set<String> packageNames =
                getDelegate().getResolvedPerUserPolicy(userId, mPolicyDefinition);
        return toPackageIdentifiers(packageNames);
    }

    @Override
    protected List<PackageIdentifier> getResolvedDeviceWidePolicyValue() {
        Set<String> packageNames = getDelegate().getResolvedDeviceWidePolicy(mPolicyDefinition);
        return toPackageIdentifiers(packageNames);
    }

    @Override
    public void initialize(
            @NonNull Delegate delegate,
            @Nullable PolicyDefinition<List<PackageIdentifier>> definition,
            @NonNull PolicyMetadata<List<PackageIdentifier>> metadata) {
        super.initialize(delegate, definition, metadata);

        checkPolicyDefinitionFactoryIsUpdated(definition);
    }

    private List<PackageIdentifier> toPackageIdentifiers(Set<String> packageNames) {
        if (packageNames == null) {
            return null;
        }
        return packageNames.stream().map(PackageIdentifier::new).collect(Collectors.toList());
    }

    private void checkPolicyDefinitionFactoryIsUpdated(
            @Nullable PolicyDefinition<List<PackageIdentifier>> generatedDefinition) {
        if (generatedDefinition != null) {
            throw new IllegalStateException(
                    "When using `ListOfPackageIdentifierPolicyHandler` you must "
                            + "update PolicyDefinitionFactory to return `null` for your key ("
                            + getKey()
                            + ")");
        }
    }
}

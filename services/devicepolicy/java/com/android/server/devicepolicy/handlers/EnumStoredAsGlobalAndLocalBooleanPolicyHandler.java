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

import static android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.admin.BooleanPolicyValue;
import android.app.admin.PolicyIdentifier;
import android.app.admin.metadata.EnumPolicyMetadata;
import android.app.admin.metadata.PolicyMetadata;

import com.android.server.devicepolicy.CallerIdentity;
import com.android.server.devicepolicy.PolicyDefinition;

import java.util.Set;

/**
 * PolicyHandler for a policy that is modeled as an enum in the policy annotations but which is
 * stored as one of two booleans in the {@code DevicePolicyEngine} based on the scope.
 *
 * <p>Used for preexisting policies that had both a local and a global user restriction.
 */
public class EnumStoredAsGlobalAndLocalBooleanPolicyHandler extends PolicyHandler<Integer> {

    private final PolicyDefinition<Boolean> mLocalPolicyDefinition;
    private final PolicyDefinition<Boolean> mGlobalPolicyDefinition;
    private final int mTrueValue;
    private final int mFalseValue;

    public EnumStoredAsGlobalAndLocalBooleanPolicyHandler(
            @NonNull PolicyIdentifier<Integer> identifier,
            @NonNull PolicyDefinition<Boolean> globalDefinition,
            @NonNull PolicyDefinition<Boolean> localDefinition,
            int trueValue,
            int falseValue) {
        super(identifier);
        mGlobalPolicyDefinition = globalDefinition;
        mLocalPolicyDefinition = localDefinition;
        mTrueValue = trueValue;
        mFalseValue = falseValue;
    }

    @Override
    protected void storePolicyValue(CallerIdentity caller, int scope, Integer value) {
        PolicyDefinition<Boolean> definition = getPolicyDefinitionForScope(scope);
        if (value == null) {
            clearPolicy(caller, definition, scope);
        } else {
            boolean booleanValue = enumToBoolean(value);
            storePolicy(caller, definition, scope, new BooleanPolicyValue(booleanValue));
        }
    }

    @Override
    protected Integer getPolicyValue(CallerIdentity caller, int scope) {
        PolicyDefinition<Boolean> definition = getPolicyDefinitionForScope(scope);
        Boolean booleanValue = getPolicySetByAdmin(caller, definition, scope);
        return boxedBooleanToEnum(booleanValue);
    }

    @Override
    protected Integer getResolvedPerUserPolicyValue(int userId) {
        Boolean globalValue =
                getDelegate().getResolvedPerUserPolicy(userId, mGlobalPolicyDefinition);
        Boolean localValue = getDelegate().getResolvedPerUserPolicy(userId, mLocalPolicyDefinition);
        return resolveInternal(globalValue, localValue);
    }

    @Override
    protected Integer getResolvedDeviceWidePolicyValue() {
        Boolean globalValue = getDelegate().getResolvedDeviceWidePolicy(mGlobalPolicyDefinition);
        Boolean localValue = getDelegate().getResolvedDeviceWidePolicy(mLocalPolicyDefinition);
        return resolveInternal(globalValue, localValue);
    }

    @Override
    public void initialize(
            @NonNull Delegate delegate,
            @Nullable PolicyDefinition<Integer> definition,
            @NonNull PolicyMetadata<Integer> metadata) {
        super.initialize(delegate, definition, metadata);

        checkAllowedValuesMatchGivenTrueAndFalseValues();
        checkPolicyDefinitionFactoryIsUpdated(definition);
    }

    private Integer resolveInternal(Boolean val1, Boolean val2) {
        if (val1 == null && val2 == null) {
            return null;
        }
        boolean result = Boolean.TRUE.equals(val1) || Boolean.TRUE.equals(val2);
        return boxedBooleanToEnum(result);
    }

    private PolicyDefinition<Boolean> getPolicyDefinitionForScope(int scope) {
        return (scope == POLICY_SCOPE_DEVICE) ? mGlobalPolicyDefinition : mLocalPolicyDefinition;
    }

    private Integer boxedBooleanToEnum(Boolean value) {
        if (value == null) {
            return null;
        } else if (value) {
            return mTrueValue;
        } else {
            return mFalseValue;
        }
    }

    private boolean enumToBoolean(int value) {
        return (value == mTrueValue);
    }

    private void checkAllowedValuesMatchGivenTrueAndFalseValues() {
        var enumPolicy = (EnumPolicyMetadata) getPolicyMetadata();
        var expectedValues = Set.of(mTrueValue, mFalseValue);
        if (!enumPolicy.getAllowedValues().equals(expectedValues)) {
            throw new IllegalStateException(
                    "Policy "
                            + getKey()
                            + " should only accept the values passed into the "
                            + "constructor (which are "
                            + expectedValues
                            + "), but the policy actually accepts "
                            + enumPolicy.getAllowedValues());
        }
    }

    private void checkPolicyDefinitionFactoryIsUpdated(
            @Nullable PolicyDefinition<Integer> generatedDefinition) {
        if (generatedDefinition != null) {
            throw new IllegalStateException(
                    "When using this custom handler you must update "
                            + "PolicyDefinitionFactory to return `null` for your key ("
                            + getKey()
                            + ")");
        }
    }
}

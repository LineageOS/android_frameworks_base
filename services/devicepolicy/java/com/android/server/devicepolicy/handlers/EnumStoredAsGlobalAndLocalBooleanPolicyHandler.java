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
 * stored as one of two booleans in the {@code DevicePolicyEngine} based on the scope, **AND** as
 * the enum.
 *
 * <p>Used for preexisting policies that had both a local and a global user restriction.
 *
 * <p>Why does this store both the boolean and the enum?
 * <li>The boolean value 'false' is historically never stored; the policy was either set to 'true'
 *     or it was not set. Callers started relying on this and make assumptions like 'if there is an
 *     enforcing admin, the boolean is set to true'. We do not control all callers, so we can not
 *     change this behavior.
 * <li>The streamlined enum policy explicitly supports 3 states. Collapsing this on the 'true or
 *     absent' boolean state is unexpected, and it breaks our CTS tests. So when querying the enum,
 *     we must be able to distinguish between 'explicitly set to false' and 'unset' .
 */
public class EnumStoredAsGlobalAndLocalBooleanPolicyHandler extends PolicyHandler<Integer> {

    private final PolicyDefinition<Boolean> mLocalBooleanPolicyDefinition;
    private final PolicyDefinition<Boolean> mGlobalBooleanPolicyDefinition;
    private final int mTrueValue;
    private final int mFalseValue;

    public EnumStoredAsGlobalAndLocalBooleanPolicyHandler(
            @NonNull PolicyIdentifier<Integer> identifier,
            @NonNull PolicyDefinition<Boolean> globalDefinition,
            @NonNull PolicyDefinition<Boolean> localDefinition,
            int trueValue,
            int falseValue) {
        super(identifier);
        mGlobalBooleanPolicyDefinition = globalDefinition;
        mLocalBooleanPolicyDefinition = localDefinition;
        mTrueValue = trueValue;
        mFalseValue = falseValue;
    }

    @Override
    protected void storePolicyValue(CallerIdentity caller, int scope, Integer value) {
        storeEnumValue(caller, scope, value);
        storeBooleanValue(caller, scope, value);
    }

    private void storeEnumValue(CallerIdentity caller, int scope, Integer value) {
        super.storePolicyValue(caller, scope, value);
    }

    private void storeBooleanValue(CallerIdentity caller, int scope, Integer enumValue) {
        PolicyDefinition<Boolean> booleanDefinition = getPolicyDefinitionForScope(scope);
        // Maintain historical behavior: Store the boolean only when set to 'true'.
        if (enumValue == null || enumValue == mFalseValue) {
            clearPolicy(caller, booleanDefinition, scope);
        } else {
            storePolicy(caller, booleanDefinition, scope, new BooleanPolicyValue(true));
        }
    }

    @Override
    public void initialize(
            @NonNull Delegate delegate,
            @Nullable PolicyDefinition<Integer> definition,
            @NonNull PolicyMetadata<Integer> metadata) {
        super.initialize(delegate, definition, metadata);

        checkAllowedValuesMatchGivenTrueAndFalseValues();
    }

    private PolicyDefinition<Boolean> getPolicyDefinitionForScope(int scope) {
        if (scope == POLICY_SCOPE_DEVICE) {
            return mGlobalBooleanPolicyDefinition;
        }
        return mLocalBooleanPolicyDefinition;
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
}

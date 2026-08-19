/*
 * Copyright (C) 2024 The Android Open Source Project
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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.app.admin.NoArgsPolicyKey;
import android.app.admin.flags.Flags;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.server.devicepolicy.engine.PolicyPropagationRule;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class PolicyDefinitionTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    @EnableFlags({Flags.FLAG_POLICY_ENGINE_V2, Flags.FLAG_ALL_POLICIES_IN_ENGINE_V2})
    public void testComputePropagationRules_default_returnsSelfAndDeviceToUser() {
        PolicyDefinition<Boolean> policy =
                PolicyDefinition.<Boolean>builder()
                        .setKey(new NoArgsPolicyKey("test_key"))
                        .setSerializer(new BooleanPolicySerializer())
                        .setResolutionMechanism(PolicyDefinition.TRUE_MORE_RESTRICTIVE)
                        .setEnforcerCallback(PolicyEnforcerCallbacks::noOp)
                        .build();

        assertThat(policy.getPropagationRules())
                .containsExactly(PolicyPropagationRule.SELF, PolicyPropagationRule.DEVICE_TO_USER)
                .inOrder();
    }

    @Test
    @EnableFlags({Flags.FLAG_POLICY_ENGINE_V2, Flags.FLAG_ALL_POLICIES_IN_ENGINE_V2})
    public void testComputePropagationRules_localOnlyPolicy_returnsSelf() {
        PolicyDefinition<Boolean> policy =
                PolicyDefinition.<Boolean>builder()
                        .setKey(new NoArgsPolicyKey("test_key"))
                        .setSerializer(new BooleanPolicySerializer())
                        .setResolutionMechanism(PolicyDefinition.TRUE_MORE_RESTRICTIVE)
                        .setEnforcerCallback(PolicyEnforcerCallbacks::noOp)
                        .addFlag(PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY)
                        .build();

        assertThat(policy.getPropagationRules()).containsExactly(PolicyPropagationRule.SELF);
    }

    @Test
    @EnableFlags({Flags.FLAG_POLICY_ENGINE_V2, Flags.FLAG_ALL_POLICIES_IN_ENGINE_V2})
    public void testComputePropagationRules_globalOnlyPolicy_returnsDeviceToUser() {
        PolicyDefinition<Boolean> policy =
                PolicyDefinition.<Boolean>builder()
                        .setKey(new NoArgsPolicyKey("test_key"))
                        .setSerializer(new BooleanPolicySerializer())
                        .setResolutionMechanism(PolicyDefinition.TRUE_MORE_RESTRICTIVE)
                        .setEnforcerCallback(PolicyEnforcerCallbacks::noOp)
                        .addFlag(PolicyDefinition.POLICY_FLAG_GLOBAL_ONLY_POLICY)
                        .build();

        assertThat(policy.getPropagationRules())
                .containsExactly(PolicyPropagationRule.DEVICE_TO_USER);
    }

    @Test
    @EnableFlags({Flags.FLAG_POLICY_ENGINE_V2, Flags.FLAG_ALL_POLICIES_IN_ENGINE_V2})
    public void testComputePropagationRules_inheritablePolicy_includesInheritableProfile() {
        PolicyDefinition<Boolean> policy =
                PolicyDefinition.<Boolean>builder()
                        .setKey(new NoArgsPolicyKey("test_key"))
                        .setSerializer(new BooleanPolicySerializer())
                        .setResolutionMechanism(PolicyDefinition.TRUE_MORE_RESTRICTIVE)
                        .setEnforcerCallback(PolicyEnforcerCallbacks::noOp)
                        .addFlag(PolicyDefinition.POLICY_FLAG_INHERITABLE)
                        .build();

        assertThat(policy.getPropagationRules())
                .containsExactly(
                        PolicyPropagationRule.SELF,
                        PolicyPropagationRule.INHERITABLE_PROFILE,
                        PolicyPropagationRule.DEVICE_TO_USER)
                .inOrder();
    }

    @Test
    @EnableFlags({Flags.FLAG_POLICY_ENGINE_V2, Flags.FLAG_ALL_POLICIES_IN_ENGINE_V2})
    public void
            testComputePropagationRules_deviceWideResource_returnsSessionActiveAndDeviceToDevice() {
        PolicyDefinition<Boolean> policy =
                PolicyDefinition.<Boolean>builder()
                        .setKey(new NoArgsPolicyKey("test_key"))
                        .setSerializer(new BooleanPolicySerializer())
                        .setResolutionMechanism(PolicyDefinition.TRUE_MORE_RESTRICTIVE)
                        .setEnforcerCallback(PolicyEnforcerCallbacks::noOp)
                        .addFlag(PolicyDefinition.POLICY_FLAG_DEVICE_WIDE_RESOURCE)
                        .build();

        assertThat(policy.getPropagationRules())
                .containsExactly(
                        PolicyPropagationRule.SESSION_ACTIVE,
                        PolicyPropagationRule.DEVICE_TO_DEVICE)
                .inOrder();
    }

    @Test
    @EnableFlags({Flags.FLAG_POLICY_ENGINE_V2, Flags.FLAG_ALL_POLICIES_IN_ENGINE_V2})
    public void testComputePropagationRules_deviceWideResourceGlobalOnly_returnsDeviceToDevice() {
        PolicyDefinition<Boolean> policy =
                PolicyDefinition.<Boolean>builder()
                        .setKey(new NoArgsPolicyKey("test_key"))
                        .setSerializer(new BooleanPolicySerializer())
                        .setResolutionMechanism(PolicyDefinition.TRUE_MORE_RESTRICTIVE)
                        .setEnforcerCallback(PolicyEnforcerCallbacks::noOp)
                        .addFlag(PolicyDefinition.POLICY_FLAG_DEVICE_WIDE_RESOURCE)
                        .addFlag(PolicyDefinition.POLICY_FLAG_GLOBAL_ONLY_POLICY)
                        .build();

        assertThat(policy.getPropagationRules())
                .containsExactly(PolicyPropagationRule.DEVICE_TO_DEVICE);
    }

    @Test
    @EnableFlags({Flags.FLAG_POLICY_ENGINE_V2, Flags.FLAG_ALL_POLICIES_IN_ENGINE_V2})
    public void testComputePropagationRules_nonCoexistablePolicy_returnsEmpty() {
        PolicyDefinition<Boolean> policy =
                PolicyDefinition.<Boolean>builder()
                        .setKey(new NoArgsPolicyKey("test_key"))
                        .setSerializer(new BooleanPolicySerializer())
                        .setResolutionMechanism(PolicyDefinition.TRUE_MORE_RESTRICTIVE)
                        .setEnforcerCallback(PolicyEnforcerCallbacks::noOp)
                        .addFlag(PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY)
                        .addFlag(PolicyDefinition.POLICY_FLAG_NON_COEXISTABLE_POLICY)
                        .build();

        assertThat(policy.getPropagationRules()).isEmpty();
    }

    @Test
    @DisableFlags({Flags.FLAG_POLICY_ENGINE_V2, Flags.FLAG_ALL_POLICIES_IN_ENGINE_V2})
    public void testComputePropagationRules_flagPolicyEngineV2Disabled_returnsNull() {
        PolicyDefinition<Boolean> policy =
                PolicyDefinition.<Boolean>builder()
                        .setKey(new NoArgsPolicyKey("test_key"))
                        .setSerializer(new BooleanPolicySerializer())
                        .setResolutionMechanism(PolicyDefinition.TRUE_MORE_RESTRICTIVE)
                        .setEnforcerCallback(PolicyEnforcerCallbacks::noOp)
                        .build();

        assertThrows(IllegalStateException.class, () -> policy.getPropagationRules());
    }
}

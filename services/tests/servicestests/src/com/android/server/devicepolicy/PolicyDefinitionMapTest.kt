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

package com.android.server.devicepolicy

import android.app.admin.NoArgsPolicyKey
import android.app.admin.PackagePolicyKey
import android.app.admin.StringPolicyValue
import android.app.admin.flags.Flags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import com.android.server.devicepolicy.engine.PolicyPropagationRule
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
@EnableFlags(Flags.FLAG_POLICY_ENGINE_V2, Flags.FLAG_ALL_POLICIES_IN_ENGINE_V2)
class PolicyDefinitionMapTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val currentPolicies = mutableMapOf<String, PolicyDefinition<*>>()
    private val currentGenericPolicyIdentifiers = mutableSetOf<String>()

    private lateinit var policyMap: PolicyDefinitionMap

    @Before
    fun setUp() {
        currentPolicies.clear()
        currentGenericPolicyIdentifiers.clear()
        registerPolicy(createStringPolicy("baselinePolicy"))
    }

    private fun recreatePolicyMap() {
        policyMap = PolicyDefinitionMap(currentPolicies, currentGenericPolicyIdentifiers)
    }

    private fun <T> registerPolicy(policy: PolicyDefinition<T>): PolicyDefinition<T> {
        currentPolicies[policy.policyKey.identifier] = policy
        recreatePolicyMap()
        return policy
    }

    private fun <T> registerGenericPolicy(
        policy: PolicyDefinition<T>,
        genericIdentifier: String = policy.policyKey.identifier,
    ): PolicyDefinition<T> {
        currentPolicies[policy.policyKey.identifier] = policy
        currentGenericPolicyIdentifiers.add(genericIdentifier)
        recreatePolicyMap()
        return policy
    }

    @Test
    fun getPolicyDefinition_nonGenericPolicy_returnsOriginalDefinition() {
        val policy = registerPolicy(createStringPolicy("testPolicy"))

        val definition = policyMap.getPolicyDefinition<String>(policy.policyKey)

        assertThat(definition).isSameInstanceAs(policy)
    }

    @Test
    fun getPolicyDefinition_genericPolicy_returnsSpecificDefinitionWithTargetKey() {
        val genericPolicy = registerGenericPolicy(createGenericStringPolicy("genericStringPolicy"))
        val specificKey = PackagePolicyKey("genericStringPolicy", "com.example.app")

        val definition = policyMap.getPolicyDefinition<String>(specificKey)

        assertThat(definition.policyKey).isEqualTo(specificKey)
        assertThat(definition).isNotSameInstanceAs(genericPolicy)
    }

    @Test
    fun getPolicyDefinition_unknownPolicyKey_throwsIllegalArgumentException() {
        val unknownKey = NoArgsPolicyKey("unknown_policy_identifier")

        val thrown =
            assertThrows(IllegalArgumentException::class.java) {
                policyMap.getPolicyDefinition<Any>(unknownKey)
            }

        assertThat(thrown).hasMessageThat().contains("Unknown policy key")
    }

    @Test
    fun shouldSkipEnforcementIfNotChanged_flagPresent_returnsTrue() {
        val policy =
            registerPolicy(
                createStringPolicy(
                    "policyWithSkipFlag",
                    flags =
                        PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY or
                            PolicyDefinition.POLICY_FLAG_SKIP_ENFORCEMENT_IF_UNCHANGED,
                )
            )

        assertThat(policyMap.shouldSkipEnforcementIfNotChanged(policy.policyKey)).isTrue()
    }

    @Test
    fun shouldSkipEnforcementIfNotChanged_flagAbsent_returnsFalse() {
        val policy =
            registerPolicy(
                createStringPolicy(
                    "policyWithoutSkipFlag",
                    flags = PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY,
                )
            )

        assertThat(policyMap.shouldSkipEnforcementIfNotChanged(policy.policyKey)).isFalse()
    }

    @Test
    fun getPropagationRules_delegatesToPolicyDefinition() {
        val policy =
            registerPolicy(
                createStringPolicy(
                    "localPolicy",
                    flags = PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY,
                )
            )

        assertThat(policyMap.getPropagationRules(policy.policyKey))
            .containsExactly(PolicyPropagationRule.SELF)
    }

    @Test
    fun makePolicyValue_delegatesToPolicyDefinition() {
        val policy = registerPolicy(createStringPolicy("stringPolicy"))

        val policyValue = policyMap.makePolicyValue(policy.policyKey, "value")

        assertThat(policyValue).isEqualTo(StringPolicyValue("value"))
    }

    companion object {
        private fun createStringPolicy(
            name: String = "testStringPolicy",
            flags: Int = PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY,
        ): PolicyDefinition<String> =
            PolicyDefinition(
                NoArgsPolicyKey(name),
                MostRecent(),
                flags,
                PolicyEnforcerCallbacks::noOp,
                StringPolicySerializer(),
            )

        private fun createGenericStringPolicy(
            identifier: String = "testGenericStringPolicy",
            flags: Int = PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY,
        ): PolicyDefinition<String> =
            PolicyDefinition(
                PackagePolicyKey(identifier),
                MostRecent(),
                flags,
                PolicyEnforcerCallbacks::noOp,
                StringPolicySerializer(),
            )
    }
}

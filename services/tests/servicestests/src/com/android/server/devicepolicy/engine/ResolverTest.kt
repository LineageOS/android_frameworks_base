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

package com.android.server.devicepolicy.engine

import android.app.admin.NoArgsPolicyKey
import android.app.admin.PolicyKey
import android.app.admin.flags.Flags
import android.content.ComponentName
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import com.android.server.devicepolicy.EnforcingAdmin
import com.android.server.devicepolicy.MostRecent
import com.android.server.devicepolicy.PolicyDefinition
import com.android.server.devicepolicy.PolicyEnforcerCallbacks
import com.android.server.devicepolicy.ResolutionMechanism
import com.android.server.devicepolicy.StringPolicySerializer
import com.android.server.devicepolicy.engine.PolicyPropagationRule.DEVICE_TO_DEVICE
import com.android.server.devicepolicy.engine.PolicyTopology.Path
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@EnableFlags(Flags.FLAG_POLICY_ENGINE_V2)
class ResolverTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val policyRepository = mock<PolicyRepository>()
    private val transactionManager = TransactionManager {}
    private val resolver = Resolver(policyRepository)

    private val ADMIN_1 =
        EnforcingAdmin.createEnterpriseEnforcingAdmin(
            ComponentName("com.example.admin1", "Receiver"),
            10,
        )
    private val ADMIN_2 =
        EnforcingAdmin.createEnterpriseEnforcingAdmin(
            ComponentName("com.example.admin2", "Receiver"),
            10,
        )

    private var policyCounter = 0

    private fun makePolicyDefinition(
        globalOnly: Boolean = false,
        localOnly: Boolean = false,
        deviceWide: Boolean = false,
        inheritable: Boolean = false,
        nonCoexistable: Boolean = false,
        mechanism: ResolutionMechanism<String> = MostRecent(),
    ): PolicyDefinition<String> {
        val key = NoArgsPolicyKey("test_policy_${++policyCounter}")
        var flags = PolicyDefinition.POLICY_FLAG_NONE
        if (globalOnly) flags = flags or PolicyDefinition.POLICY_FLAG_GLOBAL_ONLY_POLICY
        if (localOnly) flags = flags or PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY
        if (deviceWide) flags = flags or PolicyDefinition.POLICY_FLAG_DEVICE_WIDE_RESOURCE
        if (inheritable) flags = flags or PolicyDefinition.POLICY_FLAG_INHERITABLE
        if (nonCoexistable) flags = flags or PolicyDefinition.POLICY_FLAG_NON_COEXISTABLE_POLICY

        val policyDef =
            PolicyDefinition(
                key,
                mechanism,
                flags,
                PolicyEnforcerCallbacks::noOp,
                StringPolicySerializer(),
            )
        whenever(policyRepository.getPolicyDefinition<String>(key)).doReturn(policyDef)
        whenever(policyRepository.getPropagationRules(key)).doReturn(policyDef.propagationRules)
        return policyDef
    }

    private fun setAdminPolicy(scope: Scope, key: PolicyKey, admin: EnforcingAdmin, value: Any?) {
        transactionManager.writeTransaction { tx ->
            tx.store.putEnforcingAdmin(admin)
            tx.store.putAdminPolicy(scope, key, admin.adminKey, value)
        }
    }

    private fun setResolvedPolicy(resource: Resource, key: PolicyKey, value: Any?) {
        transactionManager.writeTransaction { tx ->
            tx.store.putResolvedValue(resource, key, value)
        }
    }

    /** Tests that resolving policies for a scope not present in the topology returns no updates. */
    @Test
    fun resolvePolicies_scopeDoesNotExist_returnsEmpty() {
        val policyDef = makePolicyDefinition(localOnly = true)

        val updates =
            transactionManager.readTransaction { tx ->
                resolver.resolvePolicies(tx, mapOf(Scope.user(99) to setOf(policyDef.policyKey)))
            }

        assertThat(updates).isEmpty()
    }

    /**
     * Tests that dirty topology edges trigger resolution updates for matching policies and
     * resources.
     */
    @Test
    fun resolvePolicies_dirtyEdges_returnsMatchingUpdates() {
        val policyDef = makePolicyDefinition(globalOnly = true, deviceWide = true)
        val otherPolicyDef = makePolicyDefinition(nonCoexistable = true, localOnly = true)

        setAdminPolicy(Scope.device(), policyDef.policyKey, ADMIN_1, "newValue")
        setAdminPolicy(Scope.device(), otherPolicyDef.policyKey, ADMIN_1, "otherValue")

        val dirtyEdges = setOf(Path(Scope.device(), DEVICE_TO_DEVICE, Resource.deviceWide()))
        val updates =
            transactionManager.readTransaction { tx -> resolver.resolvePolicies(tx, dirtyEdges) }

        assertThat(updates).hasSize(1)
        val update = updates[0]
        assertThat(update.resource()).isEqualTo(Resource.deviceWide())
        assertThat(update.policyDefinition().policyKey).isEqualTo(policyDef.policyKey)
        assertThat(update.newValue()).isEqualTo("newValue")
    }

    /** Tests that dirty edges pointing to resources not in the topology are filtered out. */
    @Test
    fun resolvePolicies_dirtyEdges_filtersMissingResources() {
        val policyDef = makePolicyDefinition(globalOnly = true, deviceWide = true)
        setAdminPolicy(Scope.device(), policyDef.policyKey, ADMIN_1, "value")

        // Resource.perUser(99) is intentionally not in the topology
        val dirtyEdges = setOf(Path(Scope.device(), DEVICE_TO_DEVICE, Resource.perUser(99)))
        val updates =
            transactionManager.readTransaction { tx -> resolver.resolvePolicies(tx, dirtyEdges) }

        assertThat(updates).isEmpty()
    }

    /**
     * Tests that resolving a policy at a non-existent resource returns a result with null resolved
     * policy.
     */
    @Test
    fun resolveForResource_resourceDoesNotExist_returnsNull() {
        val policyDef = makePolicyDefinition(localOnly = true)
        // Resource.perUser(99) is intentionally not in the topology

        val result =
            transactionManager.readTransaction { tx ->
                resolver.resolveForResource(tx, Resource.perUser(99), policyDef)
            }

        assertThat(result.resolvedPolicy()).isNull()
        assertThat(result.adminPolicies()).isEmpty()
    }

    /**
     * Tests that higher precedence scopes shadow policies set at lower precedence scopes by the
     * same admin.
     */
    @Test
    fun resolveForResource_shadowingLogic_preservesHighestPrecedence() {
        val policyDef = makePolicyDefinition(deviceWide = true)
        transactionManager.writeTransaction { tx ->
            tx.topology.processEvent(Event.UserCreated(10))
            tx.topology.processEvent(Event.UserStarted(10))
        }

        setAdminPolicy(Scope.user(10), policyDef.policyKey, ADMIN_1, "LocalValue1")
        setAdminPolicy(Scope.device(), policyDef.policyKey, ADMIN_1, "GlobalValue1")
        setAdminPolicy(Scope.device(), policyDef.policyKey, ADMIN_2, "GlobalValue2")

        val result =
            transactionManager.readTransaction { tx ->
                resolver.resolveForResource(tx, Resource.deviceWide(), policyDef)
            }

        // ADMIN_1 preserves "LocalValue1" because Scope.user took precedence, shadowing
        // "GlobalValue1".
        // ADMIN_2 is added with "GlobalValue2".
        assertThat(result.adminPolicies()).hasSize(2)
        assertThat(result.adminPolicies()[ADMIN_1]?.value).isEqualTo("LocalValue1")
        assertThat(result.adminPolicies()[ADMIN_2]?.value).isEqualTo("GlobalValue2")
        assertThat(result.resolvedPolicy()).isNotNull()
    }

    /**
     * Tests that resolving policies when resolved value does not change returns an empty list of
     * updates.
     */
    @Test
    fun resolvePolicies_noChange_returnsEmptyUpdates() {
        val policyDef = makePolicyDefinition(globalOnly = true, deviceWide = true)

        setAdminPolicy(Scope.device(), policyDef.policyKey, ADMIN_1, "value1")
        setResolvedPolicy(
            Resource.deviceWide(),
            policyDef.policyKey,
            "value1",
        ) // Matches existing resolved value

        val updates =
            transactionManager.readTransaction { tx ->
                resolver.resolvePolicies(tx, mapOf(Scope.device() to setOf(policyDef.policyKey)))
            }

        assertThat(updates).isEmpty()
    }

    /**
     * Tests that resolving a policy change produces a ResolvedValueUpdate without mutating the
     * store.
     */
    @Test
    fun resolvePolicies_withChange_returnsUpdateWithoutMutatingStore() {
        val policyDef = makePolicyDefinition(globalOnly = true, deviceWide = true)

        setAdminPolicy(Scope.device(), policyDef.policyKey, ADMIN_1, "newValue")
        // No prior resolved value in store

        val updates =
            transactionManager.readTransaction { tx ->
                resolver.resolvePolicies(tx, mapOf(Scope.device() to setOf(policyDef.policyKey)))
            }

        assertThat(updates).hasSize(1)
        val update = updates[0]
        assertThat(update.policyDefinition().policyKey).isEqualTo(policyDef.policyKey)
        assertThat(update.resource()).isEqualTo(Resource.deviceWide())
        assertThat(update.oldValue()).isNull()
        assertThat(update.newValue()).isEqualTo("newValue")

        // Assert store was not mutated
        val resolvedValue =
            transactionManager.readTransaction { tx ->
                tx.store.getResolvedValue<String>(Resource.deviceWide(), policyDef.policyKey)
            }
        assertThat(resolvedValue).isNull()
    }

    /**
     * Tests that getEnforcingAdmins returns all admins contributing to the resolved value at a
     * resource.
     */
    @Test
    fun getEnforcingAdmins_returnsContributingAdmins() {
        val policyDef = makePolicyDefinition(globalOnly = true, deviceWide = true)

        setAdminPolicy(Scope.device(), policyDef.policyKey, ADMIN_1, "Value1")

        val admins =
            transactionManager.readTransaction { tx ->
                resolver.getEnforcingAdmins(tx, Resource.deviceWide(), policyDef)
            }

        assertThat(admins).containsExactly(ADMIN_1)
    }

    /**
     * Tests that getEnforcingAdmins returns an empty set when no policy is resolved at the
     * resource.
     */
    @Test
    fun getEnforcingAdmins_noResolvedPolicy_returnsEmptySet() {
        val policyDef = makePolicyDefinition(globalOnly = true, deviceWide = true)
        // No admin policies set, so resolution produces no resolved policy

        val admins =
            transactionManager.readTransaction { tx ->
                resolver.getEnforcingAdmins(tx, Resource.deviceWide(), policyDef)
            }

        assertThat(admins).isEmpty()
    }

    /**
     * Tests that when an admin policy is removed, resolvePolicies produces an update with a null
     * newValue.
     */
    @Test
    fun resolvePolicies_policyRemoved_returnsUpdateWithNullNewValue() {
        val policyDef = makePolicyDefinition(globalOnly = true, deviceWide = true)

        setResolvedPolicy(Resource.deviceWide(), policyDef.policyKey, "oldValue")
        // No admin policy is currently set in the store (policy was cleared)

        val updates =
            transactionManager.readTransaction { tx ->
                resolver.resolvePolicies(tx, mapOf(Scope.device() to setOf(policyDef.policyKey)))
            }

        assertThat(updates).hasSize(1)
        val update = updates[0]
        assertThat(update.resource()).isEqualTo(Resource.deviceWide())
        assertThat(update.policyDefinition().policyKey).isEqualTo(policyDef.policyKey)
        assertThat(update.oldValue()).isEqualTo("oldValue")
        assertThat(update.newValue()).isNull()
    }

    /**
     * Tests that resolvePolicies resolves all affected policy keys across multiple scopes
     * simultaneously.
     */
    @Test
    fun resolvePolicies_multipleScopesAndPolicies_resolvesAllTargets() {
        val policy1 = makePolicyDefinition(globalOnly = true, deviceWide = true)
        val policy2 = makePolicyDefinition(deviceWide = true)
        transactionManager.writeTransaction { tx ->
            tx.topology.processEvent(Event.UserCreated(10))
            tx.topology.processEvent(Event.UserStarted(10))
        }

        setAdminPolicy(Scope.device(), policy1.policyKey, ADMIN_1, "value1")
        setAdminPolicy(Scope.user(10), policy2.policyKey, ADMIN_2, "value2")

        val updates =
            transactionManager.readTransaction { tx ->
                resolver.resolvePolicies(
                    tx,
                    mapOf(
                        Scope.device() to setOf(policy1.policyKey),
                        Scope.user(10) to setOf(policy2.policyKey),
                    ),
                )
            }

        assertThat(updates).hasSize(2)
        val updatedKeys = updates.map { it.policyDefinition().policyKey }
        assertThat(updatedKeys).containsExactly(policy1.policyKey, policy2.policyKey)
    }

    /**
     * Tests that when a policy's propagation rules affect multiple resources (e.g., an inheritable
     * policy affecting both the user and their child profile), updates are generated for all
     * affected resources.
     */
    @Test
    fun resolvePolicies_ruleAffectsMultipleResources_resolvesAllResources() {
        val parentUserId = 10
        val profileUserId = 11
        val policyDef = makePolicyDefinition(inheritable = true)

        transactionManager.writeTransaction { tx ->
            tx.topology.processEvent(Event.UserCreated(parentUserId))
            tx.topology.processEvent(Event.UserCreated(profileUserId))
            tx.topology.processEvent(Event.InheritableProfile(profileUserId, parentUserId))
        }

        setAdminPolicy(Scope.user(parentUserId), policyDef.policyKey, ADMIN_1, "newValue")

        val updates =
            transactionManager.readTransaction { tx ->
                resolver.resolvePolicies(
                    tx,
                    mapOf(Scope.user(parentUserId) to setOf(policyDef.policyKey)),
                )
            }

        assertThat(updates).hasSize(2)
        val updatedResources = updates.map { it.resource() }
        assertThat(updatedResources)
            .containsExactly(Resource.perUser(parentUserId), Resource.perUser(profileUserId))
    }
}

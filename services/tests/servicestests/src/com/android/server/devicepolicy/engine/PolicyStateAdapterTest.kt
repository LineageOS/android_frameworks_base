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

import android.app.admin.LongPolicyValue
import android.app.admin.NoArgsPolicyKey
import android.app.admin.PolicyKey
import android.content.ComponentName
import android.content.Context
import android.os.UserHandle
import com.android.server.devicepolicy.EnforcingAdmin
import com.android.server.devicepolicy.LongPolicySerializer
import com.android.server.devicepolicy.MostRestrictive
import com.android.server.devicepolicy.PolicyDefinition
import com.android.server.devicepolicy.PolicyState
import com.google.common.truth.Truth.assertThat
import java.util.LinkedHashMap
import java.util.concurrent.CompletableFuture
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class PolicyStateAdapterTest {

    private val transactionManager = TransactionManager {}
    private val policyRepository = mock<PolicyRepository>()
    private val writer = mock<PolicyWriter>()
    private val adapter = PolicyStateAdapter()

    private val SYSTEM_USER_ID = UserHandle.USER_SYSTEM
    private val USER_10_ID = 10
    private val USER_11_ID = 11

    private val ADMIN_1 =
        EnforcingAdmin.createEnterpriseEnforcingAdmin(
            ComponentName("com.example.admin1", "Receiver"),
            SYSTEM_USER_ID,
        )
    private val ADMIN_2 =
        EnforcingAdmin.createEnterpriseEnforcingAdmin(
            ComponentName("com.example.admin2", "Receiver"),
            SYSTEM_USER_ID,
        )

    private val POLICY_KEY_LONG = NoArgsPolicyKey("long_policy")
    private val POLICY_KEY_GLOBAL = NoArgsPolicyKey("global_policy")

    private fun createPolicyDef(
        key: PolicyKey,
        localOnly: Boolean = false,
        globalOnly: Boolean = false,
        deviceWide: Boolean = false,
        inheritable: Boolean = false,
        userRestriction: Boolean = false,
    ): PolicyDefinition<Long> {
        var flags = 0
        if (localOnly) flags = flags or PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY
        if (globalOnly) flags = flags or PolicyDefinition.POLICY_FLAG_GLOBAL_ONLY_POLICY
        if (deviceWide) flags = flags or PolicyDefinition.POLICY_FLAG_DEVICE_WIDE_RESOURCE
        if (inheritable) flags = flags or PolicyDefinition.POLICY_FLAG_INHERITABLE
        if (userRestriction) flags = flags or PolicyDefinition.POLICY_FLAG_USER_RESTRICTION_POLICY

        val def =
            PolicyDefinition(
                key,
                MostRestrictive(listOf(LongPolicyValue(100L), LongPolicyValue(10L))),
                flags,
                { _: Long?, _: Context?, _: Int, _: PolicyKey? ->
                    CompletableFuture.completedFuture(true)
                },
                LongPolicySerializer(),
            )
        whenever(policyRepository.getPolicyDefinition<Long>(key)).thenReturn(def)
        return def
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

    @Before
    fun setUp() {
        transactionManager.writeTransaction { tx ->
            tx.topology.processEvent(Event.UserCreated(SYSTEM_USER_ID))
            tx.topology.processEvent(Event.UserStarted(SYSTEM_USER_ID))
            tx.topology.processEvent(Event.UserCreated(USER_10_ID))
            tx.topology.processEvent(Event.UserStarted(USER_10_ID))
            tx.topology.processEvent(Event.UserCreated(USER_11_ID))
            tx.topology.processEvent(Event.UserStarted(USER_11_ID))
        }
    }

    /**
     * Tests that getLocalPolicyState returns a synthetic PolicyState with the admin policies and
     * resolved value for a user-scoped policy.
     */
    @Test
    fun getLocalPolicyState_userSpecificPolicy_returnsSyntheticPolicyState() {
        val policyDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true)
        setAdminPolicy(Scope.user(USER_10_ID), POLICY_KEY_LONG, ADMIN_1, 100L)
        setResolvedPolicy(Resource.perUser(USER_10_ID), POLICY_KEY_LONG, 100L)

        val state =
            transactionManager.readTransaction { tx ->
                adapter.getLocalPolicyState(tx, policyDef, USER_10_ID)
            }

        assertThat(state.policiesSetByAdmins.keys).containsExactly(ADMIN_1)
        assertThat(state.currentResolvedPolicy?.value).isEqualTo(100L)
    }

    /**
     * Tests that getLocalPolicyState returns a PolicyState with a null resolved policy value when
     * no resolved value exists in the store.
     */
    @Test
    fun getLocalPolicyState_nullResolvedValue_returnsNullResolvedValue() {
        val policyDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true)

        val state =
            transactionManager.readTransaction { tx ->
                adapter.getLocalPolicyState(tx, policyDef, USER_10_ID)
            }

        assertThat(state.policiesSetByAdmins).isEmpty()
        assertThat(state.currentResolvedPolicy).isNull()
    }

    /**
     * Tests that getGlobalPolicyState returns a synthetic PolicyState with the admin policies and
     * resolved value for a device-wide policy.
     */
    @Test
    fun getGlobalPolicyState_deviceWidePolicy_returnsSyntheticPolicyState() {
        val policyDef = createPolicyDef(POLICY_KEY_GLOBAL, globalOnly = true, deviceWide = true)
        setAdminPolicy(Scope.device(), POLICY_KEY_GLOBAL, ADMIN_1, 100L)
        setResolvedPolicy(Resource.deviceWide(), POLICY_KEY_GLOBAL, 100L)

        val state =
            transactionManager.readTransaction { tx -> adapter.getGlobalPolicyState(tx, policyDef) }

        assertThat(state.policiesSetByAdmins.keys).containsExactly(ADMIN_1)
        assertThat(state.currentResolvedPolicy?.value).isEqualTo(100L)
    }

    /**
     * Tests that getGlobalPolicyState computes the resolved policy value on the fly using the
     * policy definition's resolution mechanism for non-device-wide policies.
     */
    @Test
    fun getGlobalPolicyState_computesStateOnTheFly() {
        val policyDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true)
        setAdminPolicy(Scope.device(), POLICY_KEY_LONG, ADMIN_1, 100L)
        setAdminPolicy(Scope.device(), POLICY_KEY_LONG, ADMIN_2, 10L)

        val state =
            transactionManager.readTransaction { tx -> adapter.getGlobalPolicyState(tx, policyDef) }

        assertThat(state.policiesSetByAdmins.keys).containsExactly(ADMIN_1, ADMIN_2)
        assertThat(state.currentResolvedPolicy).isNotNull()
    }

    /**
     * Tests that getGlobalPolicyState returns a PolicyState with empty admin policies and null
     * resolved value when no policies are set for the global scope.
     */
    @Test
    fun getGlobalPolicyState_nullResolvedValue() {
        val policyDef = createPolicyDef(POLICY_KEY_GLOBAL, globalOnly = true, deviceWide = true)

        val state =
            transactionManager.readTransaction { tx -> adapter.getGlobalPolicyState(tx, policyDef) }

        assertThat(state.policiesSetByAdmins).isEmpty()
        assertThat(state.currentResolvedPolicy).isNull()
    }

    /** Tests that writePolicies emits local policies for users with policies set in the store. */
    @Test
    fun writePolicies_emitsLocalUserPolicies() {
        val policyDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true)
        setAdminPolicy(Scope.user(USER_10_ID), POLICY_KEY_LONG, ADMIN_1, 100L)
        setResolvedPolicy(Resource.perUser(USER_10_ID), POLICY_KEY_LONG, 100L)

        transactionManager.readTransaction { tx ->
            adapter.writePolicies(tx, policyRepository, writer)
        }

        verify(writer).writeLocalPolicy(eq(USER_10_ID), eq(POLICY_KEY_LONG), any())
    }

    /**
     * Tests that writePolicies emits carbon-copied policies for inheritable child profiles when an
     * inheritable policy is set on the parent user.
     */
    @Test
    fun writePolicies_emitsCarbonCopiedPolicies() {
        transactionManager.writeTransaction { tx ->
            tx.topology.processEvent(Event.InheritableProfile(USER_11_ID, USER_10_ID))
        }
        val inheritableDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true, inheritable = true)
        setAdminPolicy(Scope.user(USER_10_ID), POLICY_KEY_LONG, ADMIN_1, 100L)
        setResolvedPolicy(Resource.perUser(USER_10_ID), POLICY_KEY_LONG, 100L)
        setResolvedPolicy(Resource.perUser(USER_11_ID), POLICY_KEY_LONG, 100L)

        transactionManager.readTransaction { tx ->
            adapter.writePolicies(tx, policyRepository, writer)
        }

        verify(writer).writeLocalPolicy(eq(USER_10_ID), eq(POLICY_KEY_LONG), any())
        verify(writer).writeLocalPolicy(eq(USER_11_ID), eq(POLICY_KEY_LONG), any())
    }

    /**
     * Tests that writePolicies does not emit carbon-copied policies for child profiles if the
     * policy is not marked as inheritable.
     */
    @Test
    fun writePolicies_skipsNonInheritablePolicies() {
        transactionManager.writeTransaction { tx ->
            tx.topology.processEvent(Event.InheritableProfile(USER_11_ID, USER_10_ID))
        }
        createPolicyDef(POLICY_KEY_LONG, localOnly = true, inheritable = false)
        setAdminPolicy(Scope.user(USER_10_ID), POLICY_KEY_LONG, ADMIN_1, 100L)
        setResolvedPolicy(Resource.perUser(USER_10_ID), POLICY_KEY_LONG, 100L)

        transactionManager.readTransaction { tx ->
            adapter.writePolicies(tx, policyRepository, writer)
        }

        verify(writer).writeLocalPolicy(eq(USER_10_ID), eq(POLICY_KEY_LONG), any())
        verify(writer, never()).writeLocalPolicy(eq(USER_11_ID), any(), any())
    }

    /** Tests that writePolicies emits global policies set on the device scope. */
    @Test
    fun writePolicies_emitsGlobalPolicies() {
        val policyDef = createPolicyDef(POLICY_KEY_GLOBAL, globalOnly = true, deviceWide = true)
        setAdminPolicy(Scope.device(), POLICY_KEY_GLOBAL, ADMIN_1, 100L)
        setResolvedPolicy(Resource.deviceWide(), POLICY_KEY_GLOBAL, 100L)

        transactionManager.readTransaction { tx ->
            adapter.writePolicies(tx, policyRepository, writer)
        }

        val captor = argumentCaptor<PolicyState<Long>>()
        verify(writer).writeGlobalPolicy(eq(POLICY_KEY_GLOBAL), captor.capture())
        assertThat(captor.firstValue.policiesSetByAdmins.keys).containsExactly(ADMIN_1)
        assertThat(captor.firstValue.currentResolvedPolicy?.value).isEqualTo(100L)
    }

    /**
     * Tests that getLocalPolicyState handles non-existent user scopes gracefully, returning an
     * empty PolicyState.
     */
    @Test
    fun getLocalPolicyState_scopeNotInTopology_handlesMissingScopeGracefully() {
        val nonExistentUserId = 99
        val policyDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true)

        val state =
            transactionManager.readTransaction { tx ->
                adapter.getLocalPolicyState(tx, policyDef, nonExistentUserId)
            }

        assertThat(state.policiesSetByAdmins).isEmpty()
        assertThat(state.currentResolvedPolicy).isNull()
    }

    /**
     * Tests that getGlobalPolicyState returns a null resolved value for non-device-wide policies
     * when no admin policies are set.
     */
    @Test
    fun getGlobalPolicyState_nonDeviceWidePolicy_emptyAdminPolicies_returnsNullResolvedValue() {
        val policyDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true)

        val state =
            transactionManager.readTransaction { tx -> adapter.getGlobalPolicyState(tx, policyDef) }

        assertThat(state.policiesSetByAdmins).isEmpty()
        assertThat(state.currentResolvedPolicy).isNull()
    }

    /**
     * Tests that writePolicies does not emit any policies if no admin policies are set in the
     * store.
     */
    @Test
    fun writePolicies_emptyAdminPolicies_doesNotEmit() {
        createPolicyDef(POLICY_KEY_LONG, localOnly = true)
        createPolicyDef(POLICY_KEY_GLOBAL, globalOnly = true, deviceWide = true)

        transactionManager.readTransaction { tx ->
            adapter.writePolicies(tx, policyRepository, writer)
        }

        verify(writer, never()).writeLocalPolicy(any(), any(), any())
        verify(writer, never()).writeGlobalPolicy(any(), any())
    }

    /**
     * Tests that writePolicies aggregates policies from both parent and child users when emitting
     * carbon-copied policies for inheritable child profiles.
     */
    @Test
    fun writePolicies_carbonCopy_aggregatesParentAndChildAdmins() {
        transactionManager.writeTransaction { tx ->
            tx.topology.processEvent(Event.InheritableProfile(USER_11_ID, USER_10_ID))
        }
        createPolicyDef(POLICY_KEY_LONG, localOnly = true, inheritable = true)

        setAdminPolicy(Scope.user(USER_10_ID), POLICY_KEY_LONG, ADMIN_1, 100L)
        setAdminPolicy(Scope.user(USER_11_ID), POLICY_KEY_LONG, ADMIN_2, 10L)
        setResolvedPolicy(Resource.perUser(USER_10_ID), POLICY_KEY_LONG, 100L)
        setResolvedPolicy(Resource.perUser(USER_11_ID), POLICY_KEY_LONG, 10L)

        transactionManager.readTransaction { tx ->
            adapter.writePolicies(tx, policyRepository, writer)
        }

        val captor = argumentCaptor<PolicyState<Long>>()
        verify(writer).writeLocalPolicy(eq(USER_11_ID), eq(POLICY_KEY_LONG), captor.capture())
        assertThat(captor.firstValue.policiesSetByAdmins.keys).containsExactly(ADMIN_1, ADMIN_2)
        assertThat(captor.firstValue.currentResolvedPolicy?.value).isEqualTo(10L)
    }

    @Test
    fun isCarbonCopiedFromParent_nonInheritablePolicy_returnsFalse() {
        transactionManager.writeTransaction { tx ->
            tx.topology.processEvent(Event.InheritableProfile(USER_11_ID, USER_10_ID))
        }
        val nonInheritableDef =
            createPolicyDef(POLICY_KEY_LONG, localOnly = true, inheritable = false)
        setAdminPolicy(Scope.user(USER_10_ID), POLICY_KEY_LONG, ADMIN_1, 100L)

        val isCarbonCopy =
            transactionManager.readTransaction { tx ->
                adapter.isCarbonCopiedFromParent(
                    tx,
                    Scope.user(USER_11_ID),
                    nonInheritableDef,
                    ADMIN_1.adminKey,
                    100L,
                )
            }

        assertThat(isCarbonCopy).isFalse()
    }

    @Test
    fun isCarbonCopiedFromParent_notAUserScope_returnsFalse() {
        val inheritableDef = createPolicyDef(POLICY_KEY_LONG, globalOnly = true, inheritable = true)

        val isCarbonCopy =
            transactionManager.readTransaction { tx ->
                adapter.isCarbonCopiedFromParent(
                    tx,
                    Scope.device(),
                    inheritableDef,
                    ADMIN_1.adminKey,
                    100L,
                )
            }

        assertThat(isCarbonCopy).isFalse()
    }

    @Test
    fun isCarbonCopiedFromParent_userHasNoParentScope_returnsFalse() {
        val inheritableDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true, inheritable = true)

        val isCarbonCopy =
            transactionManager.readTransaction { tx ->
                adapter.isCarbonCopiedFromParent(
                    tx,
                    Scope.user(USER_10_ID),
                    inheritableDef,
                    ADMIN_1.adminKey,
                    100L,
                )
            }

        assertThat(isCarbonCopy).isFalse()
    }

    @Test
    fun isCarbonCopiedFromParent_parentPolicyValueMissing_returnsFalse() {
        transactionManager.writeTransaction { tx ->
            tx.topology.processEvent(Event.InheritableProfile(USER_11_ID, USER_10_ID))
        }
        val inheritableDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true, inheritable = true)

        val isCarbonCopy =
            transactionManager.readTransaction { tx ->
                adapter.isCarbonCopiedFromParent(
                    tx,
                    Scope.user(USER_11_ID),
                    inheritableDef,
                    ADMIN_1.adminKey,
                    100L,
                )
            }

        assertThat(isCarbonCopy).isFalse()
    }

    @Test
    fun isCarbonCopiedFromParent_parentPolicyValueDifferent_returnsFalse() {
        transactionManager.writeTransaction { tx ->
            tx.topology.processEvent(Event.InheritableProfile(USER_11_ID, USER_10_ID))
        }
        val inheritableDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true, inheritable = true)
        setAdminPolicy(Scope.user(USER_10_ID), POLICY_KEY_LONG, ADMIN_1, 100L)

        val isCarbonCopy =
            transactionManager.readTransaction { tx ->
                adapter.isCarbonCopiedFromParent(
                    tx,
                    Scope.user(USER_11_ID),
                    inheritableDef,
                    ADMIN_1.adminKey,
                    50L,
                )
            }

        assertThat(isCarbonCopy).isFalse()
    }

    @Test
    fun isCarbonCopiedFromParent_matchesParentValue_returnsTrue() {
        transactionManager.writeTransaction { tx ->
            tx.topology.processEvent(Event.InheritableProfile(USER_11_ID, USER_10_ID))
        }
        val inheritableDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true, inheritable = true)
        setAdminPolicy(Scope.user(USER_10_ID), POLICY_KEY_LONG, ADMIN_1, 100L)

        val isCarbonCopy =
            transactionManager.readTransaction { tx ->
                adapter.isCarbonCopiedFromParent(
                    tx,
                    Scope.user(USER_11_ID),
                    inheritableDef,
                    ADMIN_1.adminKey,
                    100L,
                )
            }

        assertThat(isCarbonCopy).isTrue()
    }

    /**
     * Tests that ReadOnlyPolicyState prevents mutations via V1 methods by throwing
     * UnsupportedOperationException.
     */
    @Test
    fun readOnlyPolicyState_mutationsThrowException() {
        val policyDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true)
        val state =
            PolicyStateAdapter.ReadOnlyPolicyState(
                policyDef,
                LinkedHashMap(),
                LongPolicyValue(100L),
            )

        assertThrows(UnsupportedOperationException::class.java) {
            state.addPolicy(ADMIN_1, LongPolicyValue(100L))
        }
        assertThrows(UnsupportedOperationException::class.java) {
            state.addPolicy(ADMIN_1, LongPolicyValue(100L), LinkedHashMap())
        }
        assertThrows(UnsupportedOperationException::class.java) { state.removePolicy(ADMIN_1) }
        assertThrows(UnsupportedOperationException::class.java) {
            state.removePolicy(ADMIN_1, LinkedHashMap())
        }
        assertThrows(UnsupportedOperationException::class.java) {
            state.resolvePolicy(LinkedHashMap())
        }
    }

    /**
     * Tests that methods in PolicyStateAdapter throw NullPointerException when required arguments
     * are null.
     */
    @Test
    @Suppress("UNCHECKED_CAST")
    fun nullArguments_throwNullPointerException() {
        val policyDef = createPolicyDef(POLICY_KEY_LONG, localOnly = true)

        assertThrows(NullPointerException::class.java) {
            adapter.getLocalPolicyState(
                null as Any? as TransactionManager.ReadTransaction,
                policyDef,
                USER_10_ID,
            )
        }
        assertThrows(NullPointerException::class.java) {
            transactionManager.readTransaction { tx ->
                adapter.getLocalPolicyState(tx, null as Any? as PolicyDefinition<Long>, USER_10_ID)
            }
        }
        assertThrows(NullPointerException::class.java) {
            adapter.getGlobalPolicyState(
                null as Any? as TransactionManager.ReadTransaction,
                policyDef,
            )
        }
        assertThrows(NullPointerException::class.java) {
            transactionManager.readTransaction { tx ->
                adapter.getGlobalPolicyState(tx, null as Any? as PolicyDefinition<Long>)
            }
        }
        assertThrows(NullPointerException::class.java) {
            adapter.writePolicies(
                null as Any? as TransactionManager.ReadTransaction,
                policyRepository,
                writer,
            )
        }
        assertThrows(NullPointerException::class.java) {
            transactionManager.readTransaction { tx ->
                adapter.writePolicies(tx, null as Any? as PolicyRepository, writer)
            }
        }
        assertThrows(NullPointerException::class.java) {
            transactionManager.readTransaction { tx ->
                adapter.writePolicies(tx, policyRepository, null as Any? as PolicyWriter)
            }
        }
        assertThrows(NullPointerException::class.java) {
            adapter.isCarbonCopiedFromParent(
                null as Any? as TransactionManager.ReadTransaction,
                Scope.user(USER_10_ID),
                policyDef,
                ADMIN_1.adminKey,
                100L,
            )
        }
        assertThrows(NullPointerException::class.java) {
            transactionManager.readTransaction { tx ->
                adapter.isCarbonCopiedFromParent(
                    tx,
                    null as Any? as Scope,
                    policyDef,
                    ADMIN_1.adminKey,
                    100L,
                )
            }
        }
        assertThrows(NullPointerException::class.java) {
            transactionManager.readTransaction { tx ->
                adapter.isCarbonCopiedFromParent(
                    tx,
                    Scope.user(USER_10_ID),
                    null as Any? as PolicyDefinition<Long>,
                    ADMIN_1.adminKey,
                    100L,
                )
            }
        }
        assertThrows(NullPointerException::class.java) {
            transactionManager.readTransaction { tx ->
                adapter.isCarbonCopiedFromParent(
                    tx,
                    Scope.user(USER_10_ID),
                    policyDef,
                    null as Any? as com.android.server.devicepolicy.AdminKey,
                    100L,
                )
            }
        }
    }
}

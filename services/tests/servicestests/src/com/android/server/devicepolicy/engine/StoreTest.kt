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
import android.content.ComponentName
import com.android.server.devicepolicy.EnforcingAdmin
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class StoreTest {

    private lateinit var store: Store
    private var writeCount = 0

    private val USER_10 = 10
    private val USER_20 = 20

    private val SCOPE_USER_10 = Scope.user(USER_10)
    private val SCOPE_USER_20 = Scope.user(USER_20)
    private val SCOPE_DEVICE = Scope.device()

    private val RESOURCE_USER_10 = Resource.perUser(USER_10)
    private val RESOURCE_USER_20 = Resource.perUser(USER_20)
    private val RESOURCE_DEVICE = Resource.deviceWide()

    private val POLICY_KEY_1 = NoArgsPolicyKey("policy_1")
    private val POLICY_KEY_2 = NoArgsPolicyKey("policy_2")

    private val ENFORCING_ADMIN_1 =
        EnforcingAdmin.createEnterpriseEnforcingAdmin(
            ComponentName("com.example.admin1", "Receiver"),
            USER_10,
        )
    private val ENFORCING_ADMIN_2 =
        EnforcingAdmin.createEnterpriseEnforcingAdmin(
            ComponentName("com.example.admin2", "Receiver"),
            USER_10,
        )

    private val ADMIN_1 = ENFORCING_ADMIN_1.adminKey
    private val ADMIN_2 = ENFORCING_ADMIN_2.adminKey
    private val UNKNOWN_ADMIN =
        EnforcingAdmin.createEnterpriseEnforcingAdmin(
                ComponentName("com.example.unknown", "Receiver"),
                USER_10,
            )
            .adminKey

    @Before
    fun setUp() {
        writeCount = 0
        store = Store { writeCount++ }
        store.putEnforcingAdmin(ENFORCING_ADMIN_1)
        store.putEnforcingAdmin(ENFORCING_ADMIN_2)
    }

    /** Tests that adding an enforcing admin replaces any existing admin with the same key. */
    @Test
    fun putEnforcingAdmin_replacesExistingAdmin() {
        val updatedAdmin =
            EnforcingAdmin.createEnterpriseEnforcingAdmin(
                ComponentName(ADMIN_1.getPackageName(), "ReceiverUpdated"),
                USER_10,
            )
        store.putEnforcingAdmin(updatedAdmin)
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "value1")

        val admins = store.getEnforcingAdminsForPolicy(SCOPE_USER_10, POLICY_KEY_1)
        assertThat(admins).containsExactly(updatedAdmin)
    }

    /** Tests storing and retrieving a non-null admin policy value. */
    @Test
    fun putAndGetAdminPolicy_returnsStoredValue() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "value1")

        val value: String? = store.getAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1)
        assertThat(value).isEqualTo("value1")
    }

    /** Tests that an admin policy value can be explicitly set to null. */
    @Test
    fun putAdminPolicy_nullValue_storesNullValue() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, null)

        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1)).isNull()
        val policies = store.getAdminPoliciesAsMap<String>(SCOPE_USER_10, POLICY_KEY_1)
        assertThat(policies).containsKey(ENFORCING_ADMIN_1)
        assertThat(policies[ENFORCING_ADMIN_1]).isNull()
    }

    /** Tests that setting a policy value for an admin overwrites the previous value. */
    @Test
    fun putAdminPolicy_overwritesExistingValue() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "value1")
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "value2")

        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1))
            .isEqualTo("value2")
    }

    /** Tests retrieving the set of enforcing admins that set a specific policy. */
    @Test
    fun getEnforcingAdminsForPolicy_returnsEnforcingAdmins() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "value1")
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_2, "value2")

        val admins = store.getEnforcingAdminsForPolicy(SCOPE_USER_10, POLICY_KEY_1)
        assertThat(admins).containsExactly(ENFORCING_ADMIN_1, ENFORCING_ADMIN_2)
    }

    /**
     * Tests that getEnforcingAdminsForPolicy returns an empty set when no admins set the policy.
     */
    @Test
    fun getEnforcingAdminsForPolicy_nonExistentScopeOrPolicy_returnsEmptySet() {
        assertThat(store.getEnforcingAdminsForPolicy(SCOPE_USER_10, POLICY_KEY_1)).isEmpty()

        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "value1")

        assertThat(store.getEnforcingAdminsForPolicy(SCOPE_USER_20, POLICY_KEY_1)).isEmpty()
        assertThat(store.getEnforcingAdminsForPolicy(SCOPE_USER_10, POLICY_KEY_2)).isEmpty()
    }

    /** Tests that getEnforcingAdminsForPolicy skips admins without a registered EnforcingAdmin. */
    @Test
    fun getEnforcingAdminsForPolicy_unknownEnforcingAdmin_skipsAdmin() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, UNKNOWN_ADMIN, "value1")

        val admins = store.getEnforcingAdminsForPolicy(SCOPE_USER_10, POLICY_KEY_1)
        assertThat(admins).isEmpty()
    }

    /** Tests removing an admin policy when it is the only policy, pruning the scope. */
    @Test
    fun removeAdminPolicy_removesValueAndPrunesScope() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "value1")
        assertThat(store.getUsersWithPolicies()).containsExactly(SCOPE_USER_10)

        store.removeAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1)

        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1)).isNull()
        assertThat(store.getUsersWithPolicies()).isEmpty()
    }

    /** Tests removing an admin policy when multiple admins set the policy, retaining others. */
    @Test
    fun removeAdminPolicy_multipleAdminsOnPolicy_removesOnlyTargetAdmin() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_2, "val2")

        store.removeAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1)

        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1)).isNull()
        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_2))
            .isEqualTo("val2")
        assertThat(store.getPoliciesForScope(SCOPE_USER_10)).containsExactly(POLICY_KEY_1)
    }

    /**
     * Tests removing an admin policy when other policies exist on the scope, retaining other keys.
     */
    @Test
    fun removeAdminPolicy_multiplePoliciesOnScope_removesOnlyTargetPolicy() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_2, ADMIN_1, "val2")

        store.removeAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1)

        assertThat(store.getPoliciesForScope(SCOPE_USER_10)).containsExactly(POLICY_KEY_2)
        assertThat(store.getUsersWithPolicies()).containsExactly(SCOPE_USER_10)
    }

    /** Tests that removing a non-existent scope, policy, or admin does nothing. */
    @Test
    fun removeAdminPolicy_nonExistentScopeOrPolicyOrAdmin_doesNothing() {
        store.removeAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1)

        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")

        store.removeAdminPolicy(SCOPE_USER_10, POLICY_KEY_2, ADMIN_1)
        store.removeAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_2)

        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1))
            .isEqualTo("val1")
    }

    /** Tests that getAdminPolicy returns null when scope, policy, or admin is not found. */
    @Test
    fun getAdminPolicy_nonExistentScopeOrPolicyOrAdmin_returnsNull() {
        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1)).isNull()

        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")

        assertThat(store.getAdminPolicy<String>(SCOPE_USER_20, POLICY_KEY_1, ADMIN_1)).isNull()
        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_2, ADMIN_1)).isNull()
        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_2)).isNull()
    }

    /** Tests retrieving the map of EnforcingAdmin to policy values for a scope and key. */
    @Test
    fun getAdminPoliciesAsMap_returnsEnforcingAdminToValueMap() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_2, "val2")

        val map = store.getAdminPoliciesAsMap<String>(SCOPE_USER_10, POLICY_KEY_1)
        assertThat(map).containsExactly(ENFORCING_ADMIN_1, "val1", ENFORCING_ADMIN_2, "val2")
    }

    /** Tests that getAdminPoliciesAsMap returns an empty map for non-existent scope or policy. */
    @Test
    fun getAdminPoliciesAsMap_nonExistentScopeOrPolicy_returnsEmptyMap() {
        assertThat(store.getAdminPoliciesAsMap<String>(SCOPE_USER_10, POLICY_KEY_1)).isEmpty()

        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")

        assertThat(store.getAdminPoliciesAsMap<String>(SCOPE_USER_20, POLICY_KEY_1)).isEmpty()
        assertThat(store.getAdminPoliciesAsMap<String>(SCOPE_USER_10, POLICY_KEY_2)).isEmpty()
    }

    /** Tests that getAdminPoliciesAsMap skips admins without a registered EnforcingAdmin. */
    @Test
    fun getAdminPoliciesAsMap_unknownEnforcingAdmin_skipsAdmin() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, UNKNOWN_ADMIN, "val1")

        val map = store.getAdminPoliciesAsMap<String>(SCOPE_USER_10, POLICY_KEY_1)
        assertThat(map).isEmpty()
    }

    /** Tests that getUsersWithPolicies returns only User scopes and ignores the device scope. */
    @Test
    fun getUsersWithPolicies_ignoresDeviceScope() {
        store.putAdminPolicy(SCOPE_DEVICE, POLICY_KEY_1, ADMIN_1, "val1")
        assertThat(store.getUsersWithPolicies()).isEmpty()

        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val2")
        assertThat(store.getUsersWithPolicies()).containsExactly(SCOPE_USER_10)
    }

    /** Tests retrieving all policy keys set for a specific scope. */
    @Test
    fun getPoliciesForScope_returnsAllPoliciesForScope() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_2, ADMIN_2, "val2")

        assertThat(store.getPoliciesForScope(SCOPE_USER_10))
            .containsExactly(POLICY_KEY_1, POLICY_KEY_2)
        assertThat(store.getPoliciesForScope(SCOPE_USER_20)).isEmpty()
    }

    /** Tests that removeScope removes all policies set under that scope. */
    @Test
    fun removeScope_removesAllPoliciesForScope() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_2, ADMIN_2, "val2")
        store.putAdminPolicy(SCOPE_USER_20, POLICY_KEY_1, ADMIN_1, "val3")

        store.removeScope(SCOPE_USER_10)

        assertThat(store.getPoliciesForScope(SCOPE_USER_10)).isEmpty()
        assertThat(store.getUsersWithPolicies()).containsExactly(SCOPE_USER_20)
    }

    /** Tests that removing a non-existent scope does nothing. */
    @Test
    fun removeScope_nonExistentScope_doesNothing() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")
        store.removeScope(SCOPE_USER_20)
        assertThat(store.getPoliciesForScope(SCOPE_USER_10)).containsExactly(POLICY_KEY_1)
    }

    /** Tests storing and retrieving resolved policy values for a resource. */
    @Test
    fun putAndGetResolvedValue_storesAndRetrievesValue() {
        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_1, "resolved1")

        val resolved: String? = store.getResolvedValue(RESOURCE_USER_10, POLICY_KEY_1)
        assertThat(resolved).isEqualTo("resolved1")
    }

    /** Tests that setting a resolved policy value to null removes the policy. */
    @Test
    fun putResolvedValue_nullValue_removesPolicy() {
        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_1, "resolved1")
        assertThat(store.resolvedTargets)
            .containsExactly(ResolutionTarget(RESOURCE_USER_10, POLICY_KEY_1))

        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_1, null)

        val resolved: String? = store.getResolvedValue(RESOURCE_USER_10, POLICY_KEY_1)
        assertThat(resolved).isNull()
        assertThat(store.getResolvedPoliciesForResource(RESOURCE_USER_10)).isEmpty()
        assertThat(store.resolvedTargets).isEmpty()
    }

    /**
     * Tests that setting a resolved policy value to null when multiple policies exist removes only
     * the target policy.
     */
    @Test
    fun putResolvedValue_nullValue_multiplePolicies_removesOnlyTargetPolicy() {
        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_1, "resolved1")
        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_2, "resolved2")

        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_1, null)

        assertThat(store.getResolvedValue<String>(RESOURCE_USER_10, POLICY_KEY_1)).isNull()
        assertThat(store.getResolvedValue<String>(RESOURCE_USER_10, POLICY_KEY_2))
            .isEqualTo("resolved2")
        assertThat(store.getResolvedPoliciesForResource(RESOURCE_USER_10))
            .containsExactly(POLICY_KEY_2)
        assertThat(store.resolvedTargets)
            .containsExactly(ResolutionTarget(RESOURCE_USER_10, POLICY_KEY_2))
    }

    /**
     * Tests that setting a null resolved value on a non-existent policy or resource does nothing.
     */
    @Test
    fun putResolvedValue_nullValue_nonExistentPolicy_doesNothing() {
        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_1, null)

        assertThat(store.getResolvedValue<String>(RESOURCE_USER_10, POLICY_KEY_1)).isNull()
        assertThat(store.getResolvedPoliciesForResource(RESOURCE_USER_10)).isEmpty()
        assertThat(store.resolvedTargets).isEmpty()
    }

    /** Tests that getResolvedValue returns null for missing resource or policy key. */
    @Test
    fun getResolvedValue_nonExistentResourceOrPolicy_returnsNull() {
        assertThat(store.getResolvedValue<String>(RESOURCE_USER_10, POLICY_KEY_1)).isNull()

        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_1, "resolved1")

        assertThat(store.getResolvedValue<String>(RESOURCE_USER_20, POLICY_KEY_1)).isNull()
        assertThat(store.getResolvedValue<String>(RESOURCE_USER_10, POLICY_KEY_2)).isNull()
    }

    /** Tests that removeResource removes all resolved values for the specified resource. */
    @Test
    fun removeResource_removesResolvedValuesForResource() {
        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_1, "resolved1")
        store.putResolvedValue(RESOURCE_USER_20, POLICY_KEY_1, "resolved2")

        store.removeResource(RESOURCE_USER_10)

        assertThat(store.getResolvedValue<String>(RESOURCE_USER_10, POLICY_KEY_1)).isNull()
        assertThat(store.getResolvedPoliciesForResource(RESOURCE_USER_10)).isEmpty()
        assertThat(store.getResolvedValue<String>(RESOURCE_USER_20, POLICY_KEY_1))
            .isEqualTo("resolved2")
    }

    /** Tests that removing a non-existent resource does nothing. */
    @Test
    fun removeResource_nonExistentResource_doesNothing() {
        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_1, "resolved1")
        store.removeResource(RESOURCE_USER_20)
        assertThat(store.getResolvedValue<String>(RESOURCE_USER_10, POLICY_KEY_1))
            .isEqualTo("resolved1")
    }

    /** Tests retrieving all policy keys with resolved values for a resource. */
    @Test
    fun getResolvedPoliciesForResource_returnsAllPoliciesForResource() {
        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_1, "val1")
        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_2, "val2")

        assertThat(store.getResolvedPoliciesForResource(RESOURCE_USER_10))
            .containsExactly(POLICY_KEY_1, POLICY_KEY_2)
        assertThat(store.getResolvedPoliciesForResource(RESOURCE_USER_20)).isEmpty()
    }

    /** Tests retrieving all resolution targets (resource + policy key pairs) across the store. */
    @Test
    fun getResolvedTargets_returnsAllResolutionTargets() {
        assertThat(store.resolvedTargets).isEmpty()

        store.putResolvedValue(RESOURCE_USER_10, POLICY_KEY_1, "val1")
        store.putResolvedValue(RESOURCE_USER_20, POLICY_KEY_2, "val2")

        assertThat(store.resolvedTargets)
            .containsExactly(
                ResolutionTarget(RESOURCE_USER_10, POLICY_KEY_1),
                ResolutionTarget(RESOURCE_USER_20, POLICY_KEY_2),
            )
    }

    /**
     * Tests that removeAllAdminPolicies removes all policies set by an admin and prunes empty
     * scopes.
     */
    @Test
    fun removeAllAdminPolicies_prunesScopeWhenEmpty() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_2, ADMIN_1, "val2")
        store.putAdminPolicy(SCOPE_USER_20, POLICY_KEY_1, ADMIN_2, "val3")

        assertThat(store.getUsersWithPolicies()).containsExactly(SCOPE_USER_10, SCOPE_USER_20)

        val affected = store.removeAllAdminPolicies(ADMIN_1)

        assertThat(affected).containsKey(SCOPE_USER_10)
        assertThat(affected[SCOPE_USER_10]).containsExactly(POLICY_KEY_1, POLICY_KEY_2)

        // Verify user 10 is pruned and no longer returned in getUsersWithPolicies
        assertThat(store.getUsersWithPolicies()).containsExactly(SCOPE_USER_20)
        assertThat(store.getPoliciesForScope(SCOPE_USER_10)).isEmpty()
    }

    /**
     * Tests that removeAllAdminPolicies removes only policies for the target admin when others
     * exist.
     */
    @Test
    fun removeAllAdminPolicies_multipleAdmins_removesOnlyTargetAdminAndRetainsOther() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_2, "val2")

        val affected = store.removeAllAdminPolicies(ADMIN_1)

        assertThat(affected[SCOPE_USER_10]).containsExactly(POLICY_KEY_1)
        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1)).isNull()
        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_2))
            .isEqualTo("val2")
        assertThat(store.getPoliciesForScope(SCOPE_USER_10)).containsExactly(POLICY_KEY_1)
        assertThat(store.getUsersWithPolicies()).containsExactly(SCOPE_USER_10)
    }

    /** Tests that removeAllAdminPolicies returns an empty map when admin has no policies. */
    @Test
    fun removeAllAdminPolicies_nonExistentAdmin_returnsEmptyMap() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")

        val affected = store.removeAllAdminPolicies(UNKNOWN_ADMIN)
        assertThat(affected).isEmpty()
        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1))
            .isEqualTo("val1")
    }

    /** Tests that transferAdminPolicies migrates policies from old admin to new admin. */
    @Test
    fun transferAdminPolicies_transfersValuesAndPrunesWhenEmpty() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")

        val affected = store.transferAdminPolicies(ADMIN_1, ADMIN_2)

        assertThat(affected).containsKey(SCOPE_USER_10)
        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1)).isNull()
        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_2))
            .isEqualTo("val1")
        assertThat(store.getUsersWithPolicies()).containsExactly(SCOPE_USER_10)
    }

    /** Tests that transferAdminPolicies returns an empty map when old admin has no policies. */
    @Test
    fun transferAdminPolicies_nonExistentAdmin_returnsEmptyMap() {
        store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1, "val1")

        val affected = store.transferAdminPolicies(UNKNOWN_ADMIN, ADMIN_2)
        assertThat(affected).isEmpty()
        assertThat(store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1))
            .isEqualTo("val1")
    }

    /** Tests that write triggers the persistence callback. */
    @Test
    fun write_triggersOnWriteCallback() {
        store.write()
        assertThat(writeCount).isEqualTo(1)
    }

    /** Tests that null arguments for all public methods throw NullPointerException. */
    @Test
    fun nullArguments_throwNullPointerException() {
        assertThrows(NullPointerException::class.java) { Store(null!!) }
        assertThrows(NullPointerException::class.java) { store.putEnforcingAdmin(null!!) }
        assertThrows(NullPointerException::class.java) {
            store.putAdminPolicy(null!!, POLICY_KEY_1, ADMIN_1, "val")
        }
        assertThrows(NullPointerException::class.java) {
            store.putAdminPolicy(SCOPE_USER_10, null!!, ADMIN_1, "val")
        }
        assertThrows(NullPointerException::class.java) {
            store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, null!!, "val")
        }
        assertThrows(NullPointerException::class.java) {
            store.removeAdminPolicy(null!!, POLICY_KEY_1, ADMIN_1)
        }
        assertThrows(NullPointerException::class.java) {
            store.removeAdminPolicy(SCOPE_USER_10, null!!, ADMIN_1)
        }
        assertThrows(NullPointerException::class.java) {
            store.removeAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, null!!)
        }
        assertThrows(NullPointerException::class.java) {
            store.getAdminPolicy<String>(null!!, POLICY_KEY_1, ADMIN_1)
        }
        assertThrows(NullPointerException::class.java) {
            store.getAdminPolicy<String>(SCOPE_USER_10, null!!, ADMIN_1)
        }
        assertThrows(NullPointerException::class.java) {
            store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, null!!)
        }
        assertThrows(NullPointerException::class.java) {
            store.getAdminPoliciesAsMap<String>(null!!, POLICY_KEY_1)
        }
        assertThrows(NullPointerException::class.java) {
            store.getAdminPoliciesAsMap<String>(SCOPE_USER_10, null!!)
        }
        assertThrows(NullPointerException::class.java) {
            store.getEnforcingAdminsForPolicy(null!!, POLICY_KEY_1)
        }
        assertThrows(NullPointerException::class.java) {
            store.getEnforcingAdminsForPolicy(SCOPE_USER_10, null!!)
        }
        assertThrows(NullPointerException::class.java) { store.getPoliciesForScope(null!!) }
        assertThrows(NullPointerException::class.java) { store.removeScope(null!!) }
        assertThrows(NullPointerException::class.java) { store.removeResource(null!!) }
        assertThrows(NullPointerException::class.java) {
            store.putResolvedValue(null!!, POLICY_KEY_1, "val")
        }
        assertThrows(NullPointerException::class.java) {
            store.putResolvedValue(RESOURCE_USER_10, null!!, "val")
        }
        assertThrows(NullPointerException::class.java) {
            store.getResolvedValue<String>(null!!, POLICY_KEY_1)
        }
        assertThrows(NullPointerException::class.java) {
            store.getResolvedValue<String>(RESOURCE_USER_10, null!!)
        }
        assertThrows(NullPointerException::class.java) {
            store.getResolvedPoliciesForResource(null!!)
        }
        assertThrows(NullPointerException::class.java) { store.removeAllAdminPolicies(null!!) }
        assertThrows(NullPointerException::class.java) {
            store.transferAdminPolicies(null!!, ADMIN_2)
        }
        assertThrows(NullPointerException::class.java) {
            store.transferAdminPolicies(ADMIN_1, null!!)
        }
    }
}

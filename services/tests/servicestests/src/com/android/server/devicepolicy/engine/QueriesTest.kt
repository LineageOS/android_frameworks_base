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

import android.app.admin.DevicePolicyIdentifiers
import android.app.admin.NoArgsPolicyKey
import android.app.admin.PackagePolicyKey
import android.app.admin.PolicyKey
import android.app.admin.UserRestrictionPolicyKey
import android.app.admin.flags.Flags
import android.content.ComponentName
import android.content.Context
import android.os.UserHandle.USER_ALL
import android.os.UserHandle.USER_SYSTEM
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import com.android.server.devicepolicy.EnforcingAdmin
import com.android.server.devicepolicy.FlagUnion
import com.android.server.devicepolicy.IntegerPolicySerializer
import com.android.server.devicepolicy.PolicyDefinition
import com.android.server.devicepolicy.PolicySerializer
import com.android.server.devicepolicy.ResolutionMechanism
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CompletableFuture
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class QueriesTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val policyRepository = mock<PolicyRepository>()
    private val transactionManager = TransactionManager {}

    private val ADMIN_1 =
        EnforcingAdmin.createEnterpriseEnforcingAdmin(
            ComponentName("com.example.admin1", "Receiver"),
            USER_SYSTEM,
        )
    private val ADMIN_2 =
        EnforcingAdmin.createEnterpriseEnforcingAdmin(
            ComponentName("com.example.admin2", "Receiver"),
            USER_SYSTEM,
        )

    private val TEST_POLICY_KEY = NoArgsPolicyKey("test_policy")
    private val RESTRICTION_POLICY_KEY =
        UserRestrictionPolicyKey("test_restriction", "test_restriction")

    private fun <T> createPolicyDef(
        key: PolicyKey,
        resolutionMechanism: ResolutionMechanism<T> = mock(),
        serializer: PolicySerializer<T> = mock(),
        localOnly: Boolean = false,
        globalOnly: Boolean = false,
        deviceWide: Boolean = false,
        inheritable: Boolean = false,
        userRestriction: Boolean = false,
        nonCoexistable: Boolean = false,
    ): PolicyDefinition<T> {
        val builder =
            PolicyDefinition.builder<T>()
                .setKey(key)
                .setResolutionMechanism(resolutionMechanism)
                .setEnforcerCallback { _: T?, _: Context?, _: Int, _: PolicyKey? ->
                    CompletableFuture.completedFuture(true)
                }
                .setSerializer(serializer)

        if (localOnly) builder.addFlag(PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY)
        if (globalOnly) builder.addFlag(PolicyDefinition.POLICY_FLAG_GLOBAL_ONLY_POLICY)
        if (deviceWide) builder.addFlag(PolicyDefinition.POLICY_FLAG_DEVICE_WIDE_RESOURCE)
        if (inheritable) builder.addFlag(PolicyDefinition.POLICY_FLAG_INHERITABLE)
        if (userRestriction) builder.addFlag(PolicyDefinition.POLICY_FLAG_USER_RESTRICTION_POLICY)
        if (nonCoexistable) builder.addFlag(PolicyDefinition.POLICY_FLAG_NON_COEXISTABLE_POLICY)

        return builder.build()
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
            tx.topology.processEvent(Event.UserCreated(USER_SYSTEM))
            tx.topology.processEvent(Event.UserStarted(USER_SYSTEM))
            tx.topology.processEvent(Event.UserCreated(10))
            tx.topology.processEvent(Event.UserStarted(10))
            tx.topology.processEvent(Event.UserCreated(11))
            tx.topology.processEvent(Event.UserStarted(11))
        }
    }

    /**
     * Tests that resolvedValueMatchesOwn returns true when both the admin-specific value and the
     * resolved value are null.
     */
    @Test
    fun resolvedValueMatchesOwn_nullAdminAndNullResolved_returnsTrue() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true)

        val applied =
            transactionManager.readTransaction { tx ->
                Queries.resolvedValueMatchesOwn(tx, policyDef, ADMIN_1, Scope.user(10))
            }

        assertThat(applied).isTrue()
    }

    /**
     * Tests that resolvedValueMatchesOwn returns false when the admin has not set a policy value
     * (null) but a resolved value exists in the store.
     */
    @Test
    fun resolvedValueMatchesOwn_nullAdminNonNullResolved_returnsFalse() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true)
        setResolvedPolicy(Resource.perUser(10), TEST_POLICY_KEY, 1L)

        val applied =
            transactionManager.readTransaction { tx ->
                Queries.resolvedValueMatchesOwn(tx, policyDef, ADMIN_1, Scope.user(10))
            }

        assertThat(applied).isFalse()
    }

    /**
     * Tests that resolvedValueMatchesOwn returns false when the admin has set a policy value but no
     * resolved value exists in the store.
     */
    @Test
    fun resolvedValueMatchesOwn_nonNullAdminNullResolved_returnsFalse() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, 1L)

        val applied =
            transactionManager.readTransaction { tx ->
                Queries.resolvedValueMatchesOwn(tx, policyDef, ADMIN_1, Scope.user(10))
            }

        assertThat(applied).isFalse()
    }

    /**
     * Tests that resolvedValueMatchesOwn returns false and handles gracefully when the requested
     * scope is not present in the policy topology.
     */
    @Test
    fun resolvedValueMatchesOwn_scopeNotInTopology_returnsFalse() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, 1L)

        val applied =
            transactionManager.readTransaction { tx ->
                Queries.resolvedValueMatchesOwn(tx, policyDef, ADMIN_1, Scope.user(99))
            }

        assertThat(applied).isFalse()
    }

    /**
     * Tests that resolvedValueMatchesOwn always returns true for non-coexistable policies without
     * evaluating resolution mechanisms.
     */
    @Test
    fun resolvedValueMatchesOwn_nonCoexistablePolicy_returnsTrue() {
        val policyDef =
            createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true, nonCoexistable = true)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, 1L)

        val applied =
            transactionManager.readTransaction { tx ->
                Queries.resolvedValueMatchesOwn(tx, policyDef, ADMIN_1, Scope.user(10))
            }

        assertThat(applied).isTrue()
    }

    /**
     * Tests that resolvedValueMatchesOwn uses the policy definition's resolution mechanism when
     * FLAG_REMOVE_HACK_IN_POLICY_ENGINE is enabled and returns true on a match.
     */
    @Test
    @EnableFlags(Flags.FLAG_REMOVE_HACK_IN_POLICY_ENGINE)
    fun resolvedValueMatchesOwn_flagTrue_usesResolutionMechanism_returnsTrue() {
        val policyDef =
            createPolicyDef(
                TEST_POLICY_KEY,
                resolutionMechanism = FlagUnion(),
                serializer = IntegerPolicySerializer(),
                localOnly = true,
            )
        val adminFlag = 1 // 0b01
        val resolvedFlags = 3 // 0b11 (1 | 2)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, adminFlag)
        setResolvedPolicy(Resource.perUser(10), TEST_POLICY_KEY, resolvedFlags)

        val applied =
            transactionManager.readTransaction { tx ->
                Queries.resolvedValueMatchesOwn(tx, policyDef, ADMIN_1, Scope.user(10))
            }

        assertThat(applied).isTrue()
    }

    /**
     * Tests that resolvedValueMatchesOwn uses the policy definition's resolution mechanism when
     * FLAG_REMOVE_HACK_IN_POLICY_ENGINE is enabled and returns false on a mismatch.
     */
    @Test
    @EnableFlags(Flags.FLAG_REMOVE_HACK_IN_POLICY_ENGINE)
    fun resolvedValueMatchesOwn_flagTrue_usesResolutionMechanism_returnsFalse() {
        val policyDef =
            createPolicyDef(
                TEST_POLICY_KEY,
                resolutionMechanism = FlagUnion(),
                serializer = IntegerPolicySerializer(),
                localOnly = true,
            )
        val adminFlag = 2 // 0b10
        val resolvedFlags = 1 // 0b01
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, adminFlag)
        setResolvedPolicy(Resource.perUser(10), TEST_POLICY_KEY, resolvedFlags)

        val applied =
            transactionManager.readTransaction { tx ->
                Queries.resolvedValueMatchesOwn(tx, policyDef, ADMIN_1, Scope.user(10))
            }

        assertThat(applied).isFalse()
    }

    /**
     * Tests that device-wide resource policies correctly resolve against the device-wide resource
     * when checking if a policy is applied.
     */
    @Test
    @EnableFlags(Flags.FLAG_REMOVE_HACK_IN_POLICY_ENGINE)
    fun resolvedValueMatchesOwn_resourceMapping_deviceWide() {
        val policyDef =
            createPolicyDef(
                TEST_POLICY_KEY,
                resolutionMechanism = FlagUnion(),
                serializer = IntegerPolicySerializer(),
                globalOnly = true,
                deviceWide = true,
            )
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, 1)
        setResolvedPolicy(Resource.deviceWide(), TEST_POLICY_KEY, 3)

        val applied =
            transactionManager.readTransaction { tx ->
                Queries.resolvedValueMatchesOwn(tx, policyDef, ADMIN_1, Scope.user(10))
            }

        assertThat(applied).isTrue()
    }

    /**
     * Tests that non-user scope policies fall back to resolving against the system user resource.
     */
    @Test
    @EnableFlags(Flags.FLAG_REMOVE_HACK_IN_POLICY_ENGINE)
    fun resolvedValueMatchesOwn_resourceMapping_scopeDeviceFallback() {
        val policyDef =
            createPolicyDef(
                TEST_POLICY_KEY,
                resolutionMechanism = FlagUnion(),
                serializer = IntegerPolicySerializer(),
                localOnly = true,
            )
        setAdminPolicy(Scope.device(), TEST_POLICY_KEY, ADMIN_1, 1)
        setResolvedPolicy(Resource.perUser(USER_SYSTEM), TEST_POLICY_KEY, 3)

        val applied =
            transactionManager.readTransaction { tx ->
                Queries.resolvedValueMatchesOwn(tx, policyDef, ADMIN_1, Scope.device())
            }

        assertThat(applied).isTrue()
    }

    /**
     * Tests the legacy behavior for USER_CONTROL_DISABLED_PACKAGES_POLICY where the policy is
     * considered applied if the resolved set contains all packages set by the admin.
     */
    @Test
    @DisableFlags(Flags.FLAG_REMOVE_HACK_IN_POLICY_ENGINE)
    fun resolvedValueMatchesOwn_flagFalse_userControlDisabledPackages() {
        val pkgKey = NoArgsPolicyKey(DevicePolicyIdentifiers.USER_CONTROL_DISABLED_PACKAGES_POLICY)
        val policyDef = createPolicyDef<Set<String>>(pkgKey, localOnly = true)

        setAdminPolicy(Scope.user(10), pkgKey, ADMIN_1, setOf("pkg1"))
        setResolvedPolicy(Resource.perUser(10), pkgKey, setOf("pkg1", "pkg2"))

        val applied =
            transactionManager.readTransaction { tx ->
                Queries.resolvedValueMatchesOwn(tx, policyDef, ADMIN_1, Scope.user(10))
            }

        assertThat(applied).isTrue() // resolved contains admin
    }

    /**
     * Tests the legacy behavior for PACKAGES_SUSPENDED_POLICY where the policy is considered not
     * applied if the resolved set does not contain all packages set by the admin.
     */
    @Test
    @DisableFlags(Flags.FLAG_REMOVE_HACK_IN_POLICY_ENGINE)
    fun resolvedValueMatchesOwn_flagFalse_packagesSuspended() {
        val pkgKey = NoArgsPolicyKey(DevicePolicyIdentifiers.PACKAGES_SUSPENDED_POLICY)
        val policyDef = createPolicyDef<Set<String>>(pkgKey, localOnly = true)

        setAdminPolicy(Scope.user(10), pkgKey, ADMIN_1, setOf("pkg1"))
        setResolvedPolicy(Resource.perUser(10), pkgKey, setOf("pkg2"))

        val applied =
            transactionManager.readTransaction { tx ->
                Queries.resolvedValueMatchesOwn(tx, policyDef, ADMIN_1, Scope.user(10))
            }

        assertThat(applied).isFalse() // resolved does NOT contain admin
    }

    /**
     * Tests the legacy fallback behavior when FLAG_REMOVE_HACK_IN_POLICY_ENGINE is disabled,
     * falling back to simple equality comparison for standard policies.
     */
    @Test
    @DisableFlags(Flags.FLAG_REMOVE_HACK_IN_POLICY_ENGINE)
    fun resolvedValueMatchesOwn_flagFalse_legacyFallback() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, 1L)
        setResolvedPolicy(Resource.perUser(10), TEST_POLICY_KEY, 1L)

        val applied =
            transactionManager.readTransaction { tx ->
                Queries.resolvedValueMatchesOwn(tx, policyDef, ADMIN_1, Scope.user(10))
            }

        assertThat(applied).isTrue()
    }

    /**
     * Tests that getLocalPolicyKeysSetByAdmin returns policy keys set by the specified admin that
     * match the policy identifier.
     */
    @Test
    fun getLocalPolicyKeysSetByAdmin_returnsMatchingKeys() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, 1L)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getLocalPolicyKeysSetByAdmin(tx, policyDef, ADMIN_1, /* userId= */ 10)
            }

        assertThat(keys).containsExactly(TEST_POLICY_KEY)
    }

    /**
     * Tests that getLocalPolicyKeysSetByAdmin returns an empty set when queried for a global-only
     * policy definition.
     */
    @Test
    fun getLocalPolicyKeysSetByAdmin_globalOnlyReturnsEmpty() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, globalOnly = true, deviceWide = true)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, 1L)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getLocalPolicyKeysSetByAdmin(tx, policyDef, ADMIN_1, /* userId= */ 10)
            }

        assertThat(keys).isEmpty()
    }

    /**
     * Tests that getLocalPolicyKeysSetByAdmin returns an empty set when the specified admin has not
     * set any policies under the given scope.
     */
    @Test
    fun getLocalPolicyKeysSetByAdmin_noPoliciesSetReturnsEmpty() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_2, 1L)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getLocalPolicyKeysSetByAdmin(tx, policyDef, ADMIN_1, /* userId= */ 10)
            }

        assertThat(keys).isEmpty()
    }

    /**
     * Tests that getLocalPolicyKeysSetByAdmin filters out policies set by the admin with different
     * policy identifiers.
     */
    @Test
    fun getLocalPolicyKeysSetByAdmin_wrongIdentifierFilteredOut() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true)
        val wrongKey = NoArgsPolicyKey("wrong_identifier")
        setAdminPolicy(Scope.user(10), wrongKey, ADMIN_1, 1L)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getLocalPolicyKeysSetByAdmin(tx, policyDef, ADMIN_1, /* userId= */ 10)
            }

        assertThat(keys).isEmpty()
    }

    /**
     * Tests that getLocalPolicyKeysSetByAdmin returns an empty set when the target scope is not
     * present in the policy topology.
     */
    @Test
    fun getLocalPolicyKeysSetByAdmin_scopeNotInTopology_returnsEmpty() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, 1L)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getLocalPolicyKeysSetByAdmin(tx, policyDef, ADMIN_1, /* userId= */ 99)
            }

        assertThat(keys).isEmpty()
    }

    /**
     * Tests that getLocalPolicyKeysSetByAllAdmins returns policy keys matching the policy
     * identifier set by any admin for the user.
     */
    @Test
    fun getLocalPolicyKeysSetByAllAdmins_returnsMatchingKeys() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, 1L)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getLocalPolicyKeysSetByAllAdmins(tx, policyDef, /* userId= */ 10)
            }

        assertThat(keys).containsExactly(TEST_POLICY_KEY)
    }

    /**
     * Tests that getLocalPolicyKeysSetByAllAdmins returns keys set across multiple distinct admins
     * under the user scope.
     */
    @Test
    fun getLocalPolicyKeysSetByAllAdmins_multipleAdmins_returnsAllKeys() {
        val packagePolicy1 = PackagePolicyKey("pkg_res", "com.example.app1")
        val packagePolicy2 = PackagePolicyKey("pkg_res", "com.example.app2")
        val policyDef = createPolicyDef<String>(packagePolicy1, localOnly = true)

        setAdminPolicy(Scope.user(10), packagePolicy1, ADMIN_1, "value1")
        setAdminPolicy(Scope.user(10), packagePolicy2, ADMIN_2, "value2")

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getLocalPolicyKeysSetByAllAdmins(tx, policyDef, /* userId= */ 10)
            }

        assertThat(keys).containsExactly(packagePolicy1, packagePolicy2)
    }

    /**
     * Tests that getLocalPolicyKeysSetByAllAdmins returns an empty set when queried for a
     * global-only policy definition.
     */
    @Test
    fun getLocalPolicyKeysSetByAllAdmins_globalOnlyReturnsEmpty() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, globalOnly = true, deviceWide = true)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, 1L)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getLocalPolicyKeysSetByAllAdmins(tx, policyDef, /* userId= */ 10)
            }

        assertThat(keys).isEmpty()
    }

    /**
     * Tests that getLocalPolicyKeysSetByAllAdmins returns an empty set when no admins have set
     * matching policies under the given scope.
     */
    @Test
    fun getLocalPolicyKeysSetByAllAdmins_noMatchingPoliciesReturnsEmpty() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getLocalPolicyKeysSetByAllAdmins(tx, policyDef, /* userId= */ 10)
            }

        assertThat(keys).isEmpty()
    }

    /**
     * Tests that getLocalPolicyKeysSetByAllAdmins returns an empty set when the target scope is not
     * present in the policy topology.
     */
    @Test
    fun getLocalPolicyKeysSetByAllAdmins_scopeNotInTopology_returnsEmpty() {
        val policyDef = createPolicyDef<Long>(TEST_POLICY_KEY, localOnly = true)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, 1L)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getLocalPolicyKeysSetByAllAdmins(tx, policyDef, /* userId= */ 99)
            }

        assertThat(keys).isEmpty()
    }

    /**
     * Tests that getUserRestrictionPolicyKeysForAdmin returns restriction policy keys set to true
     * by the admin under a user scope.
     */
    @Test
    fun getUserRestrictionPolicyKeysForAdmin_returnsTrueRestrictionsLocal() {
        setAdminPolicy(Scope.user(10), RESTRICTION_POLICY_KEY, ADMIN_1, true)
        setAdminPolicy(Scope.user(10), TEST_POLICY_KEY, ADMIN_1, 1L)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getUserRestrictionPolicyKeysForAdmin(tx, ADMIN_1, /* userId= */ 10)
            }

        assertThat(keys).containsExactly(RESTRICTION_POLICY_KEY)
    }

    /**
     * Tests that getUserRestrictionPolicyKeysForAdmin returns restriction policy keys set to true
     * by the admin under the device scope when USER_ALL is queried.
     */
    @Test
    fun getUserRestrictionPolicyKeysForAdmin_returnsTrueRestrictionsDevice() {
        setAdminPolicy(Scope.device(), RESTRICTION_POLICY_KEY, ADMIN_1, true)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getUserRestrictionPolicyKeysForAdmin(tx, ADMIN_1, /* userId= */ USER_ALL)
            }

        assertThat(keys).containsExactly(RESTRICTION_POLICY_KEY)
    }

    /**
     * Tests that getUserRestrictionPolicyKeysForAdmin ignores restriction policies set to false.
     */
    @Test
    fun getUserRestrictionPolicyKeysForAdmin_ignoresFalseRestrictions() {
        setAdminPolicy(Scope.user(10), RESTRICTION_POLICY_KEY, ADMIN_1, false)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getUserRestrictionPolicyKeysForAdmin(tx, ADMIN_1, /* userId= */ 10)
            }

        assertThat(keys).isEmpty()
    }

    /** Tests that getUserRestrictionPolicyKeysForAdmin ignores non-restriction policy keys. */
    @Test
    fun getUserRestrictionPolicyKeysForAdmin_ignoresNonRestrictionPolicies() {
        val packageKey = PackagePolicyKey("pkg_res", "com.example.pkg")
        setAdminPolicy(Scope.user(10), packageKey, ADMIN_1, true)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getUserRestrictionPolicyKeysForAdmin(tx, ADMIN_1, /* userId= */ 10)
            }

        assertThat(keys).isEmpty()
    }

    /**
     * Tests that getUserRestrictionPolicyKeysForAdmin ignores restriction policies set by other
     * admins.
     */
    @Test
    fun getUserRestrictionPolicyKeysForAdmin_ignoresRestrictionsOtherAdmins() {
        setAdminPolicy(Scope.user(10), RESTRICTION_POLICY_KEY, ADMIN_2, true)

        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getUserRestrictionPolicyKeysForAdmin(tx, ADMIN_1, /* userId= */ 10)
            }

        assertThat(keys).isEmpty()
    }

    /**
     * Tests that getUserRestrictionPolicyKeysForAdmin returns an empty set when the target scope is
     * not present in the policy topology.
     */
    @Test
    fun getUserRestrictionPolicyKeysForAdmin_scopeNotInTopology_returnsEmpty() {
        val keys =
            transactionManager.readTransaction { tx ->
                Queries.getUserRestrictionPolicyKeysForAdmin(tx, ADMIN_1, /* userId= */ 99)
            }

        assertThat(keys).isEmpty()
    }

    /**
     * Tests that getTargetsToEnforceOnBoot returns an empty map when there are no resolved targets
     * in the store.
     */
    @Test
    fun getTargetsToEnforceOnBoot_emptyStore_returnsEmptyMap() {
        val targets =
            transactionManager.readTransaction { tx ->
                Queries.getTargetsToEnforceOnBoot(tx, policyRepository)
            }

        assertThat(targets).isEmpty()
    }

    /**
     * Tests that getTargetsToEnforceOnBoot excludes policy targets that the repository indicates
     * can skip enforcement when unchanged.
     */
    @Test
    fun getTargetsToEnforceOnBoot_filtersOutSkippedTargets() {
        val policyKey1 = NoArgsPolicyKey("policy_1")
        val policyKey2 = NoArgsPolicyKey("policy_2")
        whenever(policyRepository.shouldSkipEnforcementIfNotChanged(policyKey1)) doReturn true
        whenever(policyRepository.shouldSkipEnforcementIfNotChanged(policyKey2)) doReturn false

        setResolvedPolicy(Resource.perUser(10), policyKey1, 1L)
        setResolvedPolicy(Resource.perUser(10), policyKey2, 2L)

        val targets =
            transactionManager.readTransaction { tx ->
                Queries.getTargetsToEnforceOnBoot(tx, policyRepository)
            }

        assertThat(targets).containsExactly(Resource.perUser(10), setOf(policyKey2))
    }

    /**
     * Tests that getTargetsToEnforceOnBoot correctly groups all policy keys requiring enforcement
     * on boot by their respective target resources.
     */
    @Test
    fun getTargetsToEnforceOnBoot_groupsTargetsByResource() {
        val policyKey1 = NoArgsPolicyKey("policy_1")
        val policyKey2 = NoArgsPolicyKey("policy_2")
        val policyKey3 = NoArgsPolicyKey("policy_3")
        whenever(policyRepository.shouldSkipEnforcementIfNotChanged(any())) doReturn false

        setResolvedPolicy(Resource.perUser(10), policyKey1, 1L)
        setResolvedPolicy(Resource.perUser(10), policyKey2, 2L)
        setResolvedPolicy(Resource.perUser(11), policyKey1, 1L)
        setResolvedPolicy(Resource.deviceWide(), policyKey3, 3L)

        val targets =
            transactionManager.readTransaction { tx ->
                Queries.getTargetsToEnforceOnBoot(tx, policyRepository)
            }

        assertThat(targets)
            .containsExactly(
                Resource.perUser(10),
                setOf(policyKey1, policyKey2),
                Resource.perUser(11),
                setOf(policyKey1),
                Resource.deviceWide(),
                setOf(policyKey3),
            )
    }

    /**
     * Tests that getTargetsToReapplyForPackage returns all resolved package policy keys matching
     * the specified package name for the user resource.
     */
    @Test
    fun getTargetsToReapplyForPackage_matchingPackage_returnsMappedPolicies() {
        val packageKey1 = PackagePolicyKey("pkg_res_1", "com.example.app")
        val packageKey2 = PackagePolicyKey("pkg_res_2", "com.example.app")

        setResolvedPolicy(Resource.perUser(10), packageKey1, true)
        setResolvedPolicy(Resource.perUser(10), packageKey2, true)

        val targets =
            transactionManager.readTransaction { tx ->
                Queries.getTargetsToReapplyForPackage(tx, "com.example.app", /* userId= */ 10)
            }

        assertThat(targets).containsExactly(Resource.perUser(10), setOf(packageKey1, packageKey2))
    }

    /**
     * Tests that getTargetsToReapplyForPackage filters out non-package policy keys and package
     * policy keys targeting other package names.
     */
    @Test
    fun getTargetsToReapplyForPackage_differentPackageAndNonPackageKeys_filteredOut() {
        val packageKeyOther = PackagePolicyKey("pkg_res", "com.other.app")
        val nonPackageKey = NoArgsPolicyKey("no_args_res")

        setResolvedPolicy(Resource.perUser(10), packageKeyOther, true)
        setResolvedPolicy(Resource.perUser(10), nonPackageKey, true)

        val targets =
            transactionManager.readTransaction { tx ->
                Queries.getTargetsToReapplyForPackage(tx, "com.example.app", /* userId= */ 10)
            }

        assertThat(targets).isEmpty()
    }

    /**
     * Tests that getTargetsToReapplyForPackage returns an empty map when no resolved policies exist
     * for the given resource.
     */
    @Test
    fun getTargetsToReapplyForPackage_noPoliciesForResource_returnsEmptyMap() {
        val targets =
            transactionManager.readTransaction { tx ->
                Queries.getTargetsToReapplyForPackage(tx, "com.example.app", /* userId= */ 10)
            }

        assertThat(targets).isEmpty()
    }

    /**
     * Tests that getTargetsToReapplyForPackage returns an empty map when the resource is not
     * present in the policy topology.
     */
    @Test
    fun getTargetsToReapplyForPackage_resourceNotInTopology_returnsEmptyMap() {
        val packageKey = PackagePolicyKey("pkg_res", "com.example.app")
        setResolvedPolicy(Resource.perUser(99), packageKey, true)

        val targets =
            transactionManager.readTransaction { tx ->
                Queries.getTargetsToReapplyForPackage(tx, "com.example.app", /* userId= */ 99)
            }

        assertThat(targets).isEmpty()
    }
}

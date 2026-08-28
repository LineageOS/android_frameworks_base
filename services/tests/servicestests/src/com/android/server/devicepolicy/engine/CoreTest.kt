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

import android.app.admin.BooleanPolicyValue
import android.app.admin.LongPolicyValue
import android.app.admin.NoArgsPolicyKey
import android.app.admin.PackagePolicyKey
import android.app.admin.PolicyKey
import android.app.admin.UserRestrictionPolicyKey
import android.app.admin.flags.Flags
import android.content.ComponentName
import android.content.Context
import android.os.UserHandle
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import com.android.server.devicepolicy.BooleanPolicySerializer
import com.android.server.devicepolicy.EnforcingAdmin
import com.android.server.devicepolicy.LongPolicySerializer
import com.android.server.devicepolicy.MostRestrictive
import com.android.server.devicepolicy.PolicyDefinition
import com.android.server.devicepolicy.PolicyDefinitionMap
import com.android.server.devicepolicy.PolicyState
import com.google.common.truth.Truth.assertThat
import java.io.IOException
import java.util.concurrent.CompletableFuture
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@EnableFlags(Flags.FLAG_POLICY_ENGINE_V2)
class CoreTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val context = mock<Context>()
    private lateinit var core: Core
    private lateinit var policyDefinitionMap: PolicyDefinitionMap
    private var writeCount = 0

    private val SYSTEM_USER_ID = UserHandle.USER_SYSTEM
    private val USER_10_ID = 10
    private val USER_20_ID = 20
    private val NON_EXISTENT_USER_ID = 999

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

    private val STRICT_VALUE = 100L
    private val LENIENT_VALUE = 10L

    private val POLICY_SELF by lazy {
        PolicyDefinition(
            NoArgsPolicyKey("self_policy"),
            MostRestrictive(listOf(LongPolicyValue(STRICT_VALUE), LongPolicyValue(LENIENT_VALUE))),
            PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY,
            { _: Long?, _: Context?, _: Int, _: PolicyKey? ->
                CompletableFuture.completedFuture(true)
            },
            LongPolicySerializer(),
        )
    }

    private val POLICY_DEVICE_TO_DEVICE by lazy {
        PolicyDefinition(
            NoArgsPolicyKey("device_to_device_policy"),
            MostRestrictive(listOf(LongPolicyValue(STRICT_VALUE), LongPolicyValue(LENIENT_VALUE))),
            PolicyDefinition.POLICY_FLAG_GLOBAL_ONLY_POLICY,
            { _: Long?, _: Context?, _: Int, _: PolicyKey? ->
                CompletableFuture.completedFuture(true)
            },
            LongPolicySerializer(),
        )
    }

    private val POLICY_DEVICE_TO_USER by lazy {
        PolicyDefinition(
            NoArgsPolicyKey("device_to_user_policy"),
            MostRestrictive(listOf(LongPolicyValue(STRICT_VALUE), LongPolicyValue(LENIENT_VALUE))),
            PolicyDefinition.POLICY_FLAG_NONE,
            { _: Long?, _: Context?, _: Int, _: PolicyKey? ->
                CompletableFuture.completedFuture(true)
            },
            LongPolicySerializer(),
        )
    }

    private val POLICY_INHERITABLE by lazy {
        PolicyDefinition(
            NoArgsPolicyKey("inheritable_policy"),
            MostRestrictive(listOf(LongPolicyValue(STRICT_VALUE), LongPolicyValue(LENIENT_VALUE))),
            PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY or
                PolicyDefinition.POLICY_FLAG_INHERITABLE,
            { _: Long?, _: Context?, _: Int, _: PolicyKey? ->
                CompletableFuture.completedFuture(true)
            },
            LongPolicySerializer(),
        )
    }

    private val POLICY_SESSION_ACTIVE by lazy {
        PolicyDefinition(
            NoArgsPolicyKey("session_active_policy"),
            MostRestrictive(listOf(LongPolicyValue(STRICT_VALUE), LongPolicyValue(LENIENT_VALUE))),
            PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY or
                PolicyDefinition.POLICY_FLAG_DEVICE_WIDE_RESOURCE,
            { _: Long?, _: Context?, _: Int, _: PolicyKey? ->
                CompletableFuture.completedFuture(true)
            },
            LongPolicySerializer(),
        )
    }

    private var enforcerInvocations = mutableListOf<String>()

    private val POLICY_ENFORCER_TRACKED by lazy {
        PolicyDefinition(
            NoArgsPolicyKey("enforcer_tracked_policy"),
            MostRestrictive(listOf(LongPolicyValue(STRICT_VALUE), LongPolicyValue(LENIENT_VALUE))),
            PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY,
            { value: Long?, _: Context?, _: Int, _: PolicyKey? ->
                enforcerInvocations.add("enforcer_tracked_policy:$value")
                CompletableFuture.completedFuture(true)
            },
            LongPolicySerializer(),
        )
    }

    private val POLICY_SKIP_BOOT by lazy {
        PolicyDefinition(
            NoArgsPolicyKey("skip_boot_policy"),
            MostRestrictive(listOf(LongPolicyValue(STRICT_VALUE), LongPolicyValue(LENIENT_VALUE))),
            PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY or
                PolicyDefinition.POLICY_FLAG_SKIP_ENFORCEMENT_IF_UNCHANGED,
            { value: Long?, _: Context?, _: Int, _: PolicyKey? ->
                enforcerInvocations.add("skip_boot_policy:$value")
                CompletableFuture.completedFuture(true)
            },
            LongPolicySerializer(),
        )
    }

    private val POLICY_PACKAGE by lazy {
        PolicyDefinition(
            PackagePolicyKey("package_policy", "com.example.pkg"),
            MostRestrictive(listOf(LongPolicyValue(STRICT_VALUE), LongPolicyValue(LENIENT_VALUE))),
            PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY or
                PolicyDefinition.POLICY_FLAG_PACKAGE_POLICY,
            { value: Long?, _: Context?, _: Int, _: PolicyKey? ->
                enforcerInvocations.add("package_policy:$value")
                CompletableFuture.completedFuture(true)
            },
            LongPolicySerializer(),
        )
    }

    private val POLICY_RESTRICTION by lazy {
        PolicyDefinition(
            UserRestrictionPolicyKey("test_restriction", "test_restriction"),
            MostRestrictive(listOf(BooleanPolicyValue(true), BooleanPolicyValue(false))),
            PolicyDefinition.POLICY_FLAG_LOCAL_ONLY_POLICY or
                PolicyDefinition.POLICY_FLAG_USER_RESTRICTION_POLICY,
            { _: Boolean?, _: Context?, _: Int, _: PolicyKey? ->
                CompletableFuture.completedFuture(true)
            },
            BooleanPolicySerializer(),
        )
    }

    @Before
    fun setUp() {
        policyDefinitionMap =
            PolicyDefinitionMap(
                mapOf(
                    POLICY_SELF.policyKey.identifier to POLICY_SELF,
                    POLICY_INHERITABLE.policyKey.identifier to POLICY_INHERITABLE,
                    POLICY_DEVICE_TO_DEVICE.policyKey.identifier to POLICY_DEVICE_TO_DEVICE,
                    POLICY_DEVICE_TO_USER.policyKey.identifier to POLICY_DEVICE_TO_USER,
                    POLICY_SESSION_ACTIVE.policyKey.identifier to POLICY_SESSION_ACTIVE,
                    POLICY_ENFORCER_TRACKED.policyKey.identifier to POLICY_ENFORCER_TRACKED,
                    POLICY_SKIP_BOOT.policyKey.identifier to POLICY_SKIP_BOOT,
                    POLICY_PACKAGE.policyKey.identifier to POLICY_PACKAGE,
                    POLICY_RESTRICTION.policyKey.identifier to POLICY_RESTRICTION,
                )
            )

        writeCount = 0
        core = Core(policyDefinitionMap) { writeCount++ }

        whenever(context.getSystemService(any<Class<*>>())).thenReturn(null)
    }

    /**
     * Tests that explicitly syncing an enforcing admin updates the stored admin metadata for
     * existing policies.
     */
    @Test
    fun syncEnforcingAdmin_existingAdminUpdated_updatesAdminInStore() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        // Create an admin with the same AdminKey (same package and userId) but different
        // metadata (receiver class name).
        val updatedAdmin1 =
            EnforcingAdmin.createEnterpriseEnforcingAdmin(
                ComponentName(ADMIN_1.adminKey.packageName, "UpdatedReceiver"),
                ADMIN_1.adminKey.userId,
            )
        core.syncEnforcingAdmin(updatedAdmin1)

        val policies = core.getAdminPolicies(Scope.user(USER_10_ID), POLICY_SELF)
        val admin = policies.keys.first()
        assertThat(admin).isEqualTo(updatedAdmin1)
    }

    /**
     * Tests that setting a policy with updated admin metadata implicitly updates the stored admin
     * metadata for existing policies.
     */
    @Test
    fun setPolicy_existingAdminUpdated_updatesAdminInStore() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        // Create an admin with the same AdminKey (same package and userId) but different
        // metadata (receiver class name).
        val updatedAdmin1 =
            EnforcingAdmin.createEnterpriseEnforcingAdmin(
                ComponentName(ADMIN_1.adminKey.packageName, "UpdatedReceiver"),
                ADMIN_1.adminKey.userId,
            )
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, updatedAdmin1, STRICT_VALUE)

        val policies = core.getAdminPolicies(Scope.user(USER_10_ID), POLICY_SELF)
        val admin = policies.keys.first()
        assertThat(admin).isEqualTo(updatedAdmin1)
    }

    /** Tests retrieving raw admin policies for a policy key and scope. */
    @Test
    fun getAdminPolicies_successfullyRetrievesAdminPolicies() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        val policies = core.getAdminPolicies(Scope.user(USER_10_ID), POLICY_SELF)
        assertThat(policies).containsExactly(ADMIN_1, STRICT_VALUE)
    }

    /** Tests that getAdminPolicies returns an empty map when the requested scope does not exist. */
    @Test
    fun getAdminPolicies_scopeDoesNotExist_returnsEmptyMap() {
        val policies = core.getAdminPolicies(Scope.user(NON_EXISTENT_USER_ID), POLICY_SELF)
        assertThat(policies).isEmpty()
    }

    /** Tests retrieving the list of user scopes that have at least one policy set. */
    @Test
    fun getUsersWithPolicies_successfullyRetrievesUsersWithPolicies() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.device(), POLICY_DEVICE_TO_DEVICE, ADMIN_1, STRICT_VALUE)
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        val users = core.getUsersWithPolicies()
        assertThat(users.map { it.userId() }).containsExactly(USER_10_ID)
    }

    /** Tests that getUsersWithPolicies returns an empty list when no user policies are set. */
    @Test
    fun getUsersWithPolicies_emptyStore_returnsEmptyList() {
        val users = core.getUsersWithPolicies()
        assertThat(users).isEmpty()
    }

    /** Tests setting a new policy value, triggering persistence and updating the resolved value. */
    @Test
    fun setPolicy_policyValueIsChanged() {
        core.processEvent(Event.UserCreated(SYSTEM_USER_ID))
        val initialWrites = writeCount
        val updates = core.setPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        assertThat(updates).hasSize(1)
        assertThat(updates[0].newValue).isEqualTo(STRICT_VALUE)
        assertThat(writeCount).isEqualTo(initialWrites + 1)

        val resolved = core.getResolvedValue(Resource.perUser(SYSTEM_USER_ID), POLICY_SELF)
        assertThat(resolved).isEqualTo(STRICT_VALUE)
    }

    /** Tests that setting an identical policy value returns no updates and skips persistence. */
    @Test
    fun setPolicy_policyValueIsUnchanged() {
        core.processEvent(Event.UserCreated(SYSTEM_USER_ID))
        core.setPolicy(Scope.user(SYSTEM_USER_ID), POLICY_ENFORCER_TRACKED, ADMIN_1, STRICT_VALUE)
        enforcerInvocations.clear()
        val previousWrites = writeCount

        val updates =
            core.setPolicy(
                Scope.user(SYSTEM_USER_ID),
                POLICY_ENFORCER_TRACKED,
                ADMIN_1,
                STRICT_VALUE,
            )

        assertThat(updates).isEmpty()
        assertThat(enforcerInvocations).isEmpty()
        assertThat(writeCount).isEqualTo(previousWrites)
    }

    /** Tests clearing a policy by setting its value to null. */
    @Test
    fun setPolicy_nullValue_clearsPolicyAndResolves() {
        core.processEvent(Event.UserCreated(SYSTEM_USER_ID))
        core.setPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        val updates = core.setPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1, null)

        assertThat(updates).hasSize(1)
        assertThat(updates[0].newValue).isNull()
        assertThat(updates[0].oldValue).isEqualTo(STRICT_VALUE)
        assertThat(core.getPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1.adminKey))
            .isNull()
        assertThat(core.getResolvedValue(Resource.perUser(SYSTEM_USER_ID), POLICY_SELF)).isNull()
    }

    /**
     * Tests that setting a policy on a non-existent scope returns an empty list without persisting.
     */
    @Test
    fun setPolicy_scopeDoesNotExist_returnsEmptyList() {
        val previousWrites = writeCount
        val updates =
            core.setPolicy(Scope.user(NON_EXISTENT_USER_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        assertThat(updates).isEmpty()
        assertThat(writeCount).isEqualTo(previousWrites)
    }

    /** Tests loading an admin policy directly into memory without persisting to disk. */
    @Test
    fun loadAdminPolicy_successfullyLoadsPolicy() {
        core.processEvent(Event.UserCreated(SYSTEM_USER_ID))
        val previousWrites = writeCount
        core.loadAdminPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        assertThat(writeCount).isEqualTo(previousWrites)

        val resolved = core.getResolvedValue(Resource.perUser(SYSTEM_USER_ID), POLICY_SELF)
        assertThat(resolved).isEqualTo(STRICT_VALUE)
    }

    /** Tests loading a null policy value directly into memory to remove an admin policy. */
    @Test
    fun loadAdminPolicy_nullValue_removesPolicy() {
        core.processEvent(Event.UserCreated(SYSTEM_USER_ID))
        core.loadAdminPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        core.loadAdminPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1, null)

        val resolved = core.getResolvedValue(Resource.perUser(SYSTEM_USER_ID), POLICY_SELF)
        assertThat(resolved).isNull()
    }

    /** Tests that loadAdminPolicy on a non-existent scope safely does nothing. */
    @Test
    fun loadAdminPolicy_scopeDoesNotExist_safelyIgnored() {
        core.loadAdminPolicy(Scope.user(NON_EXISTENT_USER_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        val resolved = core.getResolvedValue(Resource.perUser(NON_EXISTENT_USER_ID), POLICY_SELF)
        assertThat(resolved).isNull()
    }

    /**
     * Tests that loading a carbon-copied policy on an inheritable profile that exactly matches the
     * policy on the parent is skipped and not stored on the child profile scope.
     */
    @Test
    fun loadAdminPolicy_carbonCopiedPolicyFromParent_skipsLoading() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.processEvent(Event.UserCreated(USER_20_ID))
        core.processEvent(Event.InheritableProfile(USER_20_ID, USER_10_ID))

        core.loadAdminPolicy(Scope.user(USER_10_ID), POLICY_INHERITABLE, ADMIN_1, STRICT_VALUE)
        core.loadAdminPolicy(Scope.user(USER_20_ID), POLICY_INHERITABLE, ADMIN_1, STRICT_VALUE)

        assertThat(core.getPolicy(Scope.user(USER_20_ID), POLICY_INHERITABLE, ADMIN_1.adminKey))
            .isNull()
        assertThat(core.getResolvedValue(Resource.perUser(USER_20_ID), POLICY_INHERITABLE))
            .isEqualTo(STRICT_VALUE)
    }

    /**
     * Tests that loading a policy on an inheritable profile with a different value from the parent
     * is not treated as a carbon copy and is stored.
     */
    @Test
    fun loadAdminPolicy_differentValueFromParent_loadsPolicy() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.processEvent(Event.UserCreated(USER_20_ID))
        core.processEvent(Event.InheritableProfile(USER_20_ID, USER_10_ID))

        core.loadAdminPolicy(Scope.user(USER_10_ID), POLICY_INHERITABLE, ADMIN_1, STRICT_VALUE)
        core.loadAdminPolicy(Scope.user(USER_20_ID), POLICY_INHERITABLE, ADMIN_1, LENIENT_VALUE)

        assertThat(core.getPolicy(Scope.user(USER_20_ID), POLICY_INHERITABLE, ADMIN_1.adminKey))
            .isEqualTo(LENIENT_VALUE)
    }

    /** Tests retrieving the exact policy value set by a specific admin. */
    @Test
    fun getPolicy_retrievesPolicyValueSuccessfully() {
        core.processEvent(Event.UserCreated(SYSTEM_USER_ID))
        core.setPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        val adminPolicy = core.getPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1.adminKey)
        assertThat(adminPolicy).isEqualTo(STRICT_VALUE)
    }

    /** Tests that getPolicy returns null when the requested scope does not exist. */
    @Test
    fun getPolicy_scopeDoesNotExist_returnsNull() {
        val adminPolicy =
            core.getPolicy(Scope.user(NON_EXISTENT_USER_ID), POLICY_SELF, ADMIN_1.adminKey)
        assertThat(adminPolicy).isNull()
    }

    /** Tests that getPolicy returns null when the policy has not been set by the admin. */
    @Test
    fun getPolicy_policyNotSet_returnsNull() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        val adminPolicy = core.getPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1.adminKey)
        assertThat(adminPolicy).isNull()
    }

    /** Tests retrieving enforcing admins that contributed to a resolved policy value. */
    @Test
    fun getEnforcingAdminsForResolvedPolicy_returnsContributingAdmins() {
        core.processEvent(Event.UserCreated(SYSTEM_USER_ID))
        core.setPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        val admins =
            core.getEnforcingAdminsForResolvedPolicy(Resource.perUser(SYSTEM_USER_ID), POLICY_SELF)
        assertThat(admins).containsExactly(ADMIN_1)
    }

    /**
     * Tests that getEnforcingAdminsForResolvedPolicy returns an empty set when no policy is
     * resolved.
     */
    @Test
    fun getEnforcingAdminsForResolvedPolicy_returnsEmptySetForNull() {
        val admins =
            core.getEnforcingAdminsForResolvedPolicy(Resource.perUser(SYSTEM_USER_ID), POLICY_SELF)
        assertThat(admins).isEmpty()
    }

    /** Tests retrieving the resolved policy value for a specific resource. */
    @Test
    fun getResolvedValue_retrievesResolvedValueSuccessfully() {
        core.processEvent(Event.UserCreated(SYSTEM_USER_ID))
        core.setPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        val resolved = core.getResolvedValue(Resource.perUser(SYSTEM_USER_ID), POLICY_SELF)
        assertThat(resolved).isEqualTo(STRICT_VALUE)
    }

    /** Tests that getResolvedValue returns null when the queried resource does not exist. */
    @Test
    fun getResolvedValue_resourceDoesNotExist_returnsNull() {
        val resolved = core.getResolvedValue(Resource.perUser(NON_EXISTENT_USER_ID), POLICY_SELF)
        assertThat(resolved).isNull()
    }

    /**
     * Tests that getResolvedValue returns null when no value has been resolved for the resource.
     */
    @Test
    fun getResolvedValue_policyNotResolved_returnsNull() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        val resolved = core.getResolvedValue(Resource.perUser(USER_10_ID), POLICY_SELF)
        assertThat(resolved).isNull()
    }

    /**
     * Tests processing a non-removal event like UserCreated and propagating policies accordingly.
     */
    @Test
    fun processEvent_processesNonRemovalEvent() {
        core.setPolicy(Scope.device(), POLICY_DEVICE_TO_USER, ADMIN_1, STRICT_VALUE)
        assertThat(core.getResolvedValue(Resource.perUser(USER_10_ID), POLICY_DEVICE_TO_USER))
            .isNull()

        val updates = core.processEvent(Event.UserCreated(USER_10_ID))

        assertThat(updates).hasSize(1)
        assertThat(updates[0].newValue).isEqualTo(STRICT_VALUE)
        assertThat(core.getResolvedValue(Resource.perUser(USER_10_ID), POLICY_DEVICE_TO_USER))
            .isEqualTo(STRICT_VALUE)
    }

    /** Tests processing a UserRemoved event and cleaning up the associated scope and resource. */
    @Test
    fun processEvent_processesUserRemovedEventWithCleanup() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        val updates = core.processEvent(Event.UserRemoved(USER_10_ID))

        assertThat(updates).isEmpty()
        assertThat(core.getResolvedValue(Resource.perUser(USER_10_ID), POLICY_SELF)).isNull()
        assertThat(core.getPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1.adminKey)).isNull()
    }

    /**
     * Tests that removing a user who set a session-active policy re-resolves the device-wide
     * resource and emits an update clearing the policy.
     */
    @Test
    fun processEvent_userRemovedWithSessionActivePolicy_reResolvesDeviceWideResource() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.processEvent(Event.UserStarted(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SESSION_ACTIVE, ADMIN_1, STRICT_VALUE)

        assertThat(core.getResolvedValue(Resource.deviceWide(), POLICY_SESSION_ACTIVE))
            .isEqualTo(STRICT_VALUE)

        val updates = core.processEvent(Event.UserRemoved(USER_10_ID))

        assertThat(updates).hasSize(1)
        val update = updates[0]
        assertThat(update.resource()).isEqualTo(Resource.deviceWide())
        assertThat(update.policyDefinition().policyKey).isEqualTo(POLICY_SESSION_ACTIVE.policyKey)
        assertThat(update.oldValue()).isEqualTo(STRICT_VALUE)
        assertThat(update.newValue()).isNull()

        assertThat(core.getResolvedValue(Resource.deviceWide(), POLICY_SESSION_ACTIVE)).isNull()
        assertThat(core.getPolicy(Scope.user(USER_10_ID), POLICY_SESSION_ACTIVE, ADMIN_1.adminKey))
            .isNull()
    }

    /**
     * Tests transferring policies from an old admin to a new admin and updating resolved values.
     */
    @Test
    fun transferAdmin_successfulTransferWithPolicies() {
        core.processEvent(Event.UserCreated(SYSTEM_USER_ID))
        core.setPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        val previousWrites = writeCount

        val updates = core.transferAdmin(ADMIN_1.adminKey, ADMIN_2)

        assertThat(updates).isEmpty()
        assertThat(writeCount).isEqualTo(previousWrites + 1)
        assertThat(core.getPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1.adminKey))
            .isNull()
        assertThat(core.getPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_2.adminKey))
            .isEqualTo(STRICT_VALUE)
    }

    /** Tests that transferring an admin with no policies returns an empty list. */
    @Test
    fun transferAdmin_successfulTransferWithNoPolicies() {
        val previousWrites = writeCount
        val updates = core.transferAdmin(ADMIN_1.adminKey, ADMIN_2)
        assertThat(updates).isEmpty()
        assertThat(writeCount).isEqualTo(previousWrites)
    }

    /** Tests removing all policies set by an admin across all scopes. */
    @Test
    fun removeAdminPolicies_successfulRemovalOfAdminWithPolicies() {
        core.processEvent(Event.UserCreated(SYSTEM_USER_ID))
        core.setPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        val previousWrites = writeCount

        val updates = core.removeAdminPolicies(ADMIN_1.adminKey)

        assertThat(updates).hasSize(1)
        assertThat(updates[0].newValue).isNull()
        assertThat(writeCount).isEqualTo(previousWrites + 1)
        assertThat(core.getPolicy(Scope.user(SYSTEM_USER_ID), POLICY_SELF, ADMIN_1.adminKey))
            .isNull()
    }

    /** Tests that removing policies for an admin with no policies returns an empty list. */
    @Test
    fun removeAdminPolicies_successfulRemovalOfAdminWithNoPolicies() {
        val previousWrites = writeCount
        val updates = core.removeAdminPolicies(ADMIN_1.adminKey)
        assertThat(updates).isEmpty()
        assertThat(writeCount).isEqualTo(previousWrites)
    }

    /** Tests removing multiple policies set by an admin without concurrent modification errors. */
    @Test
    fun removePoliciesForAdmins_concurrentModificationException() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        core.setPolicy(Scope.user(USER_10_ID), POLICY_INHERITABLE, ADMIN_1, STRICT_VALUE)

        val removedAdmins = mutableSetOf<EnforcingAdmin>()
        val updates =
            core.removePoliciesForAdmins(Scope.user(USER_10_ID), { it == ADMIN_1 }, removedAdmins)

        assertThat(updates).hasSize(2)
        assertThat(removedAdmins).containsExactly(ADMIN_1)
        assertThat(core.getPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1.adminKey)).isNull()
        assertThat(core.getPolicy(Scope.user(USER_10_ID), POLICY_INHERITABLE, ADMIN_1.adminKey))
            .isNull()
    }

    /** Tests successfully removing policies for admins matching the given predicate. */
    @Test
    fun removePoliciesForAdmins_successfulRemovalOfMatchingAdmins() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        val removedAdmins = mutableSetOf<EnforcingAdmin>()

        val updates =
            core.removePoliciesForAdmins(Scope.user(USER_10_ID), { it == ADMIN_1 }, removedAdmins)

        assertThat(updates).hasSize(1)
        assertThat(removedAdmins).containsExactly(ADMIN_1)
        assertThat(core.getPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1.adminKey)).isNull()
    }

    /**
     * Tests that removePoliciesForAdmins does not remove policies when the predicate matches no
     * admins.
     */
    @Test
    fun removePoliciesForAdmins_noMatchingAdmins() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        val removedAdmins = mutableSetOf<EnforcingAdmin>()

        val updates = core.removePoliciesForAdmins(Scope.user(USER_10_ID), { false }, removedAdmins)

        assertThat(updates).isEmpty()
        assertThat(removedAdmins).isEmpty()
        assertThat(core.getPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1.adminKey))
            .isEqualTo(STRICT_VALUE)
    }

    /** Tests that removePoliciesForAdmins returns an empty list when the scope does not exist. */
    @Test
    fun removePoliciesForAdmins_scopeDoesNotExist_returnsEmptyList() {
        val removedAdmins = mutableSetOf<EnforcingAdmin>()
        val updates =
            core.removePoliciesForAdmins(Scope.user(NON_EXISTENT_USER_ID), { true }, removedAdmins)
        assertThat(updates).isEmpty()
        assertThat(removedAdmins).isEmpty()
    }

    /**
     * Tests that removePoliciesForAdmins returns an empty list when an existing scope has no
     * policies.
     */
    @Test
    fun removePoliciesForAdmins_scopeHasNoPolicies_returnsEmptyList() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        val removedAdmins = mutableSetOf<EnforcingAdmin>()
        val updates = core.removePoliciesForAdmins(Scope.user(USER_10_ID), { true }, removedAdmins)
        assertThat(updates).isEmpty()
        assertThat(removedAdmins).isEmpty()
    }

    /**
     * Tests identifying resolved policy targets that must be forcefully re-enforced on device boot.
     */
    @Test
    fun getTargetsToEnforceOnBoot_returnsListOfResolvedTargets() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SKIP_BOOT, ADMIN_1, STRICT_VALUE)

        val targets = core.getTargetsToEnforceOnBoot()
        val resource = Resource.perUser(USER_10_ID)
        assertThat(targets).containsExactly(resource, setOf(POLICY_SELF.policyKey))
    }

    /** Tests that getTargetsToEnforceOnBoot returns an empty map when no policies are resolved. */
    @Test
    fun getTargetsToEnforceOnBoot_emptyStoreReturnsEmptyList() {
        val targets = core.getTargetsToEnforceOnBoot()
        assertThat(targets).isEmpty()
    }

    /** Tests finding package-specific policy targets for a given package name and user ID. */
    @Test
    fun getTargetsToReapplyForPackage_returnsTargetForMatchingPackageAndUser() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_PACKAGE, ADMIN_1, STRICT_VALUE)

        val targets = core.getTargetsToReapplyForPackage(USER_10_ID, "com.example.pkg")
        val resource = Resource.perUser(USER_10_ID)
        assertThat(targets).containsExactly(resource, setOf(POLICY_PACKAGE.policyKey))
    }

    /** Tests that getTargetsToReapplyForPackage excludes policies for a different user. */
    @Test
    fun getTargetsToReapplyForPackage_excludesMatchingPackageForDifferentUser() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_PACKAGE, ADMIN_1, STRICT_VALUE)

        val targets = core.getTargetsToReapplyForPackage(USER_20_ID, "com.example.pkg")
        assertThat(targets).isEmpty()
    }

    /** Tests that getTargetsToReapplyForPackage excludes policies for a different package name. */
    @Test
    fun getTargetsToReapplyForPackage_excludesMatchingUserWithDifferentPackage() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_PACKAGE, ADMIN_1, STRICT_VALUE)

        val targets = core.getTargetsToReapplyForPackage(USER_10_ID, "com.other.pkg")
        assertThat(targets).isEmpty()
    }

    /** Tests that getTargetsToReapplyForPackage excludes non-package policies. */
    @Test
    fun getTargetsToReapplyForPackage_excludesNonPackagePolicies() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        val targets = core.getTargetsToReapplyForPackage(USER_10_ID, "com.example.pkg")
        assertThat(targets).isEmpty()
    }

    /**
     * Tests verifying that an admin's policy is currently applied when it matches the resolved
     * value.
     */
    @Test
    fun resolvedValueMatchesOwn_policyApplied_returnsTrue() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        val result = core.resolvedValueMatchesOwn(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1)
        assertThat(result).isTrue()
    }

    /**
     * Tests that resolvedValueMatchesOwn returns false when an admin's policy is overridden by a
     * conflicting policy.
     */
    @Test
    fun resolvedValueMatchesOwn_conflictingPolicy_returnsFalse() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_2, LENIENT_VALUE)

        val result = core.resolvedValueMatchesOwn(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_2)
        assertThat(result).isFalse()
    }

    /** Tests retrieving a synthetic local policy state for a user with set policies. */
    @Test
    fun getLocalPolicyState_policySet_returnsPopulatedState() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        val state = core.getLocalPolicyState(USER_10_ID, POLICY_SELF)
        assertThat(state.policyDefinition).isEqualTo(POLICY_SELF)
        assertThat(state.policiesSetByAdmins.mapValues { it.value.value })
            .containsExactly(ADMIN_1, STRICT_VALUE)
        assertThat(state.currentResolvedPolicy?.value).isEqualTo(STRICT_VALUE)
    }

    /** Tests that getLocalPolicyState returns an empty policy state when no policy is set. */
    @Test
    fun getLocalPolicyState_policyNotSet_returnsEmptyState() {
        core.processEvent(Event.UserCreated(USER_10_ID))

        val state = core.getLocalPolicyState(USER_10_ID, POLICY_SELF)
        assertThat(state.policyDefinition).isEqualTo(POLICY_SELF)
        assertThat(state.policiesSetByAdmins).isEmpty()
        assertThat(state.currentResolvedPolicy).isNull()
    }

    /** Tests serializing local and global policies using a policy writer. */
    @Test
    fun writePolicies_delegatesToPolicyStateAdapterSuccessfully() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)
        core.setPolicy(Scope.device(), POLICY_DEVICE_TO_DEVICE, ADMIN_1, STRICT_VALUE)

        val localWrites = mutableListOf<Triple<Int, PolicyKey, PolicyState<*>>>()
        val globalWrites = mutableListOf<Pair<PolicyKey, PolicyState<*>>>()

        core.writePolicies(
            object : PolicyWriter {
                override fun writeLocalPolicy(userId: Int, key: PolicyKey, state: PolicyState<*>) {
                    localWrites.add(Triple(userId, key, state))
                }

                override fun writeGlobalPolicy(key: PolicyKey, state: PolicyState<*>) {
                    globalWrites.add(Pair(key, state))
                }
            }
        )

        assertThat(localWrites).hasSize(1)
        val localWrite = localWrites[0]
        assertThat(localWrite.first).isEqualTo(USER_10_ID)
        assertThat(localWrite.second).isEqualTo(POLICY_SELF.policyKey)
        assertThat(localWrite.third.policiesSetByAdmins).containsKey(ADMIN_1)
        assertThat(localWrite.third.currentResolvedPolicy?.value).isEqualTo(STRICT_VALUE)

        assertThat(globalWrites).hasSize(1)
        val globalWrite = globalWrites[0]
        assertThat(globalWrite.first).isEqualTo(POLICY_DEVICE_TO_DEVICE.policyKey)
        assertThat(globalWrite.second.policiesSetByAdmins).containsKey(ADMIN_1)
        assertThat(globalWrite.second.currentResolvedPolicy?.value).isEqualTo(STRICT_VALUE)
    }

    /**
     * Tests that writePolicies unwraps and rethrows IOException when the writer throws an
     * IOException.
     */
    @Test
    fun writePolicies_ioExceptionThrown_unwrapsAndRethrowsIOException() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        val expectedException = IOException("Disk full")
        val throwingWriter =
            object : PolicyWriter {
                override fun writeLocalPolicy(userId: Int, key: PolicyKey, state: PolicyState<*>) {
                    throw expectedException
                }

                override fun writeGlobalPolicy(key: PolicyKey, state: PolicyState<*>) {
                    throw expectedException
                }
            }

        val thrown = assertThrows(IOException::class.java) { core.writePolicies(throwingWriter) }
        assertThat(thrown).isSameInstanceAs(expectedException)
    }

    /** Tests retrieving a synthetic global policy state for a device scope with set policies. */
    @Test
    fun getGlobalPolicyState_policySet_returnsPopulatedState() {
        core.setPolicy(Scope.device(), POLICY_DEVICE_TO_DEVICE, ADMIN_1, STRICT_VALUE)

        val state = core.getGlobalPolicyState(POLICY_DEVICE_TO_DEVICE)
        assertThat(state.policyDefinition).isEqualTo(POLICY_DEVICE_TO_DEVICE)
        assertThat(state.policiesSetByAdmins.mapValues { it.value.value })
            .containsExactly(ADMIN_1, STRICT_VALUE)
        assertThat(state.currentResolvedPolicy?.value).isEqualTo(STRICT_VALUE)
    }

    /**
     * Tests that getGlobalPolicyState returns an empty policy state when no global policy is set.
     */
    @Test
    fun getGlobalPolicyState_policyNotSet_returnsEmptyState() {
        val state = core.getGlobalPolicyState(POLICY_DEVICE_TO_DEVICE)
        assertThat(state.policyDefinition).isEqualTo(POLICY_DEVICE_TO_DEVICE)
        assertThat(state.policiesSetByAdmins).isEmpty()
        assertThat(state.currentResolvedPolicy).isNull()
    }

    /** Tests retrieving local policy keys set by a specific admin on a user. */
    @Test
    fun getLocalPolicyKeysSetByAdmin_policySet_returnsPolicyKeys() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        val keys = core.getLocalPolicyKeysSetByAdmin(USER_10_ID, POLICY_SELF, ADMIN_1)
        assertThat(keys).containsExactly(POLICY_SELF.policyKey)
    }

    /**
     * Tests that getLocalPolicyKeysSetByAdmin returns an empty set when no policy is set by the
     * admin.
     */
    @Test
    fun getLocalPolicyKeysSetByAdmin_noPolicySetForAdmin_returnsEmptySet() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        val keys = core.getLocalPolicyKeysSetByAdmin(USER_10_ID, POLICY_SELF, ADMIN_2)
        assertThat(keys).isEmpty()
    }

    /** Tests retrieving all local policy keys set by any admin on a user. */
    @Test
    fun getLocalPolicyKeysSetByAllAdmins_policySet_returnsPolicyKeys() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_SELF, ADMIN_1, STRICT_VALUE)

        val keys = core.getLocalPolicyKeysSetByAllAdmins(USER_10_ID, POLICY_SELF)
        assertThat(keys).containsExactly(POLICY_SELF.policyKey)
    }

    /**
     * Tests that getLocalPolicyKeysSetByAllAdmins returns an empty set when no policies are set.
     */
    @Test
    fun getLocalPolicyKeysSetByAllAdmins_noPolicySet_returnsEmptySet() {
        core.processEvent(Event.UserCreated(USER_10_ID))

        val keys = core.getLocalPolicyKeysSetByAllAdmins(USER_10_ID, POLICY_SELF)
        assertThat(keys).isEmpty()
    }

    /** Tests retrieving user restriction keys set to true by an admin for a user. */
    @Test
    fun getUserRestrictionPolicyKeysForAdmin_restrictionSetTrue_returnsKey() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_RESTRICTION, ADMIN_1, true)

        val keys = core.getUserRestrictionPolicyKeysForAdmin(USER_10_ID, ADMIN_1)
        assertThat(keys).containsExactly(POLICY_RESTRICTION.policyKey)
    }

    /**
     * Tests that getUserRestrictionPolicyKeysForAdmin returns an empty set when restriction is set
     * to false.
     */
    @Test
    fun getUserRestrictionPolicyKeysForAdmin_restrictionSetFalse_returnsEmptySet() {
        core.processEvent(Event.UserCreated(USER_10_ID))
        core.setPolicy(Scope.user(USER_10_ID), POLICY_RESTRICTION, ADMIN_1, false)

        val keys = core.getUserRestrictionPolicyKeysForAdmin(USER_10_ID, ADMIN_1)
        assertThat(keys).isEmpty()
    }

    /**
     * Tests that getUserRestrictionPolicyKeysForAdmin returns an empty set when no restriction is
     * set.
     */
    @Test
    fun getUserRestrictionPolicyKeysForAdmin_noRestrictionSet_returnsEmptySet() {
        core.processEvent(Event.UserCreated(USER_10_ID))

        val keys = core.getUserRestrictionPolicyKeysForAdmin(USER_10_ID, ADMIN_1)
        assertThat(keys).isEmpty()
    }

    /** Tests that null arguments for all public methods throw NullPointerException. */
    @Test
    fun nullArguments_throwNullPointerException() {
        assertThrows(NullPointerException::class.java) { Core(null!!) {} }
        assertThrows(NullPointerException::class.java) { Core(policyDefinitionMap, null!!) }
        assertThrows(NullPointerException::class.java) { core.syncEnforcingAdmin(null!!) }
        assertThrows(NullPointerException::class.java) {
            core.getAdminPolicies(null!!, POLICY_SELF)
        }
        assertThrows(NullPointerException::class.java) {
            core.getAdminPolicies<Long>(Scope.device(), null!!)
        }
        assertThrows(NullPointerException::class.java) {
            core.setPolicy(null!!, POLICY_DEVICE_TO_DEVICE, ADMIN_1, STRICT_VALUE)
        }
        assertThrows(NullPointerException::class.java) {
            core.setPolicy(Scope.device(), null!!, ADMIN_1, STRICT_VALUE)
        }
        assertThrows(NullPointerException::class.java) {
            core.setPolicy(Scope.device(), POLICY_DEVICE_TO_DEVICE, null!!, STRICT_VALUE)
        }
        assertThrows(NullPointerException::class.java) {
            core.loadAdminPolicy(null!!, POLICY_DEVICE_TO_DEVICE, ADMIN_1, STRICT_VALUE)
        }
        assertThrows(NullPointerException::class.java) {
            core.loadAdminPolicy(Scope.device(), null!!, ADMIN_1, STRICT_VALUE)
        }
        assertThrows(NullPointerException::class.java) {
            core.loadAdminPolicy(Scope.device(), POLICY_DEVICE_TO_DEVICE, null!!, STRICT_VALUE)
        }
        assertThrows(NullPointerException::class.java) {
            core.getPolicy(null!!, POLICY_SELF, ADMIN_1.adminKey)
        }
        assertThrows(NullPointerException::class.java) {
            core.getPolicy<Long>(Scope.device(), null!!, ADMIN_1.adminKey)
        }
        assertThrows(NullPointerException::class.java) {
            core.getPolicy(Scope.device(), POLICY_SELF, null!!)
        }
        assertThrows(NullPointerException::class.java) {
            core.getEnforcingAdminsForResolvedPolicy<Long>(null!!, POLICY_DEVICE_TO_DEVICE)
        }
        assertThrows(NullPointerException::class.java) {
            core.getEnforcingAdminsForResolvedPolicy<Long>(Resource.deviceWide(), null!!)
        }
        assertThrows(NullPointerException::class.java) {
            core.getResolvedValue(null!!, POLICY_DEVICE_TO_DEVICE)
        }
        assertThrows(NullPointerException::class.java) {
            core.getResolvedValue<Long>(Resource.deviceWide(), null!!)
        }
        assertThrows(NullPointerException::class.java) { core.processEvent(null!!) }
        assertThrows(NullPointerException::class.java) { core.transferAdmin(null!!, ADMIN_2) }
        assertThrows(NullPointerException::class.java) {
            core.transferAdmin(ADMIN_1.adminKey, null!!)
        }
        assertThrows(NullPointerException::class.java) { core.removeAdminPolicies(null!!) }
        assertThrows(NullPointerException::class.java) {
            core.removePoliciesForAdmins(null!!, { true }, mutableSetOf())
        }
        assertThrows(NullPointerException::class.java) {
            core.removePoliciesForAdmins(Scope.device(), null!!, mutableSetOf())
        }
        assertThrows(NullPointerException::class.java) {
            core.removePoliciesForAdmins(Scope.device(), { true }, null!!)
        }
        assertThrows(NullPointerException::class.java) {
            core.getTargetsToReapplyForPackage(USER_10_ID, null!!)
        }
        assertThrows(NullPointerException::class.java) {
            core.resolvedValueMatchesOwn<Long>(null!!, POLICY_DEVICE_TO_DEVICE, ADMIN_1)
        }
        assertThrows(NullPointerException::class.java) {
            core.resolvedValueMatchesOwn<Long>(Scope.device(), null!!, ADMIN_1)
        }
        assertThrows(NullPointerException::class.java) {
            core.resolvedValueMatchesOwn(Scope.device(), POLICY_DEVICE_TO_DEVICE, null!!)
        }
        assertThrows(NullPointerException::class.java) {
            core.getLocalPolicyState<Long>(USER_10_ID, null!!)
        }
        assertThrows(NullPointerException::class.java) { core.writePolicies(null!!) }
        assertThrows(NullPointerException::class.java) { core.getGlobalPolicyState<Long>(null!!) }
        assertThrows(NullPointerException::class.java) {
            core.getLocalPolicyKeysSetByAdmin(
                USER_10_ID,
                null as Any? as PolicyDefinition<*>,
                ADMIN_1,
            )
        }
        assertThrows(NullPointerException::class.java) {
            core.getLocalPolicyKeysSetByAdmin(USER_10_ID, POLICY_SELF, null!!)
        }
        assertThrows(NullPointerException::class.java) {
            core.getLocalPolicyKeysSetByAllAdmins(USER_10_ID, null as Any? as PolicyDefinition<*>)
        }
        assertThrows(NullPointerException::class.java) {
            core.getUserRestrictionPolicyKeysForAdmin(USER_10_ID, null!!)
        }
    }
}

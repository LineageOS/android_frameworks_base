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

package com.android.settingslib.spaprivileged.model.enterprise

import android.app.admin.DevicePolicyManager
import android.app.admin.EnforcingAdmin
import android.app.admin.PolicyEnforcementInfo
import android.app.admin.PolicyIdentifier
import android.app.admin.UnknownAuthority
import android.content.ComponentName
import android.content.Context
import android.os.UserHandle
import android.os.UserManager
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.RestrictedLockUtils
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Spy
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
class RestrictionsProviderTest {
    @get:Rule val mockito: MockitoRule = MockitoJUnit.rule()

    @get:Rule val setFlagsRule = SetFlagsRule()

    @Spy private val context: Context = ApplicationProvider.getApplicationContext()

    @Mock private lateinit var devicePolicyManager: DevicePolicyManager

    @Mock private lateinit var userManager: UserManager

    @Before
    fun setUp() {
        whenever(context.getSystemService(DevicePolicyManager::class.java))
            .thenReturn(devicePolicyManager)
        whenever(context.getSystemService(UserManager::class.java)).thenReturn(userManager)
        whenever(
                devicePolicyManager.getEnforcingAdminsForPolicy(
                    any<PolicyIdentifier<*>>(),
                    any<Int>(),
                    any<Boolean>(),
                )
            )
            .thenReturn(PolicyEnforcementInfo(emptyList()))
        whenever(
                devicePolicyManager.getEnforcingAdminsForPolicy(
                    any<String>(),
                    any<Int>(),
                )
            )
            .thenReturn(PolicyEnforcementInfo(emptyList()))
    }

    @Test
    @DisableFlags(android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    fun restrictions_isEmpty_flagDisabled_returnsTrueWhenOnlyPolicyIdentifiersPresent() {
        val restrictions = Restrictions(policyIdentifiers = listOf(POLICY_IDENTIFIER))

        assertThat(restrictions.isEmpty()).isTrue()
    }

    @Test
    @EnableFlags(android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    fun restrictions_isEmpty_returnsFalseWhenPolicyIdentifiersPresent() {
        val restrictions = Restrictions(policyIdentifiers = listOf(POLICY_IDENTIFIER))

        assertThat(restrictions.isEmpty()).isFalse()
    }

    @Test
    fun restrictions_isEmpty_returnsFalseWhenKeysPresent() {
        val restrictions = Restrictions(keys = listOf(RESTRICTION_KEY))

        assertThat(restrictions.isEmpty()).isFalse()
    }

    @Test
    @DisableFlags(android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    fun getRestrictedMode_flagDisabled_returnsNoRestricted() = runBlocking {
        val restrictions = Restrictions(policyIdentifiers = listOf(POLICY_IDENTIFIER))
        val provider = RestrictionsProviderImpl(context, restrictions)

        val restrictedMode = provider.restrictedMode.first()

        assertThat(restrictedMode).isEqualTo(NoRestricted)
    }

    @Test
    @EnableFlags(android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    fun getRestrictedMode_noPolicyIdentifiers_returnsNoRestricted() = runBlocking {
        val restrictions = Restrictions(policyIdentifiers = emptyList())
        val provider = RestrictionsProviderImpl(context, restrictions)

        val restrictedMode = provider.restrictedMode.first()

        assertThat(restrictedMode).isEqualTo(NoRestricted)
    }

    @Test
    @EnableFlags(android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    fun getRestrictedMode_noEnforcingAdmins_returnsNoRestricted() = runBlocking {
        val restrictions = Restrictions(policyIdentifiers = listOf(POLICY_IDENTIFIER))
        mockGetEnforcingAdminsForPolicy()
        val provider = RestrictionsProviderImpl(context, restrictions)

        val restrictedMode = provider.restrictedMode.first()

        assertThat(restrictedMode).isEqualTo(NoRestricted)
    }

    @Test
    @EnableFlags(android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    fun getRestrictedMode_onlyPolicyIdentifiers_returnsBlockedByAdmin() = runBlocking {
        val restrictions = Restrictions(policyIdentifiers = listOf(POLICY_IDENTIFIER))
        val enforcingAdmin =
            EnforcingAdmin(
                "pkg",
                UnknownAuthority.UNKNOWN_AUTHORITY,
                UserHandle.of(USER_ID),
                ADMIN_COMPONENT,
            )
        mockGetEnforcingAdminsForPolicy(mostImportantAdmin = enforcingAdmin)
        val provider = RestrictionsProviderImpl(context, restrictions)

        val restrictedMode = provider.restrictedMode.first()

        assertThat(restrictedMode).isInstanceOf(BlockedByAdminImpl::class.java)
        val blockedByAdmin = restrictedMode as BlockedByAdminImpl
        val enforcedAdminField =
            BlockedByAdminImpl::class.java.getDeclaredField("enforcedAdmin").apply {
                isAccessible = true
            }
        val enforcedAdmin =
            enforcedAdminField.get(blockedByAdmin) as RestrictedLockUtils.EnforcedAdmin
        assertThat(enforcedAdmin.component).isEqualTo(ADMIN_COMPONENT)
        assertThat(enforcedAdmin.user).isEqualTo(UserHandle.of(USER_ID))
    }

    @Test
    @EnableFlags(
        android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE,
        android.app.admin.flags.Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED,
    )
    fun getRestrictedMode_keysAndPolicyIdentifiers_returnsBlockedByAdmin() = runBlocking {
        val restrictions =
            Restrictions(
                keys = listOf(RESTRICTION_KEY),
                policyIdentifiers = listOf(POLICY_IDENTIFIER),
            )
        whenever(userManager.hasBaseUserRestriction(RESTRICTION_KEY, UserHandle.of(USER_ID)))
            .thenReturn(false)

        val enforcingAdmin =
            EnforcingAdmin(
                "pkg",
                UnknownAuthority.UNKNOWN_AUTHORITY,
                UserHandle.of(USER_ID),
                ADMIN_COMPONENT,
            )
        mockGetEnforcingAdminsForPolicy(mostImportantAdmin = enforcingAdmin)
        val provider = RestrictionsProviderImpl(context, restrictions)

        val restrictedMode = provider.restrictedMode.first()

        assertThat(restrictedMode).isInstanceOf(BlockedByAdminImpl::class.java)
        val blockedByAdmin = restrictedMode as BlockedByAdminImpl
        val enforcedAdminField =
            BlockedByAdminImpl::class.java.getDeclaredField("enforcedAdmin").apply {
                isAccessible = true
            }
        val enforcedAdmin =
            enforcedAdminField.get(blockedByAdmin) as RestrictedLockUtils.EnforcedAdmin
        assertThat(enforcedAdmin.component).isEqualTo(ADMIN_COMPONENT)
        assertThat(enforcedAdmin.user).isEqualTo(UserHandle.of(USER_ID))
    }

    @Test
    @EnableFlags(android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    fun getRestrictedMode_keysRestricted_returnsBaseUser() = runBlocking {
        val restrictions =
            Restrictions(
                keys = listOf(RESTRICTION_KEY),
                policyIdentifiers = listOf(POLICY_IDENTIFIER),
            )
        whenever(userManager.hasBaseUserRestriction(RESTRICTION_KEY, UserHandle.of(USER_ID)))
            .thenReturn(true)
        val provider = RestrictionsProviderImpl(context, restrictions)

        val restrictedMode = provider.restrictedMode.first()

        assertThat(restrictedMode).isEqualTo(BaseUserRestricted)
    }

    private fun mockGetEnforcingAdminsForPolicy(mostImportantAdmin: EnforcingAdmin? = null) {
        val policyState = PolicyEnforcementInfo(listOfNotNull(mostImportantAdmin))
        whenever(
                devicePolicyManager.getEnforcingAdminsForPolicy(
                    any<PolicyIdentifier<*>>(),
                    any<Int>(),
                    any<Boolean>(),
                )
            )
            .thenReturn(policyState)
        whenever(
                devicePolicyManager.getEnforcingAdminsForPolicy(
                    any<String>(),
                    any<Int>(),
                )
            )
            .thenReturn(policyState)
    }

    private companion object {
        const val USER_ID = 0
        const val RESTRICTION_KEY = "restriction_key"
        val ADMIN_COMPONENT = ComponentName("pkg", "cls")
        val POLICY_IDENTIFIER = PolicyIdentifier<Any>("policy_id")
    }
}

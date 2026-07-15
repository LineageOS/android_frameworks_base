/*
 * Copyright (C) 2025 The Android Open Source Project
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

import android.app.admin.DevicePolicyManager
import android.app.admin.DevicePolicyManager.DpcType
import android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE
import android.app.admin.DevicePolicyManager.POLICY_SCOPE_USER
import android.app.admin.DevicePolicyManager.RESOURCE_PER_USER
import android.app.admin.PolicyIdentifier
import android.app.admin.metadata.EnumPolicyMetadata
import android.app.admin.metadata.GeneratedPolicyMetadata
import android.app.admin.metadata.IntegerPolicyMetadata
import android.app.admin.policy.DataLeakPrevention.SCREEN_CAPTURE
import android.app.admin.policy.DataLeakPrevention.SCREEN_CAPTURE_ALLOWED
import android.app.admin.policy.DataLeakPrevention.SCREEN_CAPTURE_DISALLOWED
import android.app.admin.policy.Security
import android.app.admin.policy.SystemPolicies
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GeneratedMetadataTest {
    @Test
    fun policyMetadata_containsScreenCapture() {
        // Make sure that we generate at least one policy correctly.
        val metadata: EnumPolicyMetadata =
            GeneratedPolicyMetadata.getPolicyMetadata(SCREEN_CAPTURE) as EnumPolicyMetadata

        assertThat(metadata.id).isEqualTo(SCREEN_CAPTURE)
        assertThat(metadata.allowedScopes).isEqualTo(setOf(POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE))
        assertThat(metadata.affectedResource).isEqualTo(RESOURCE_PER_USER)
        assertThat(metadata.allowedValues)
            .isEqualTo(setOf(SCREEN_CAPTURE_ALLOWED, SCREEN_CAPTURE_DISALLOWED))
    }

    @Test
    fun policyMetadata_failsOnInvalidId() {
        assertFailsWith<IllegalArgumentException> {
            GeneratedPolicyMetadata.getPolicyMetadata(
                PolicyIdentifier<Integer>("invalid_policy_id")
            )
        }
    }

    @Test
    fun policyMetadata_failsOnInvalidMetadataType() {
        assertFailsWith<ClassCastException> {
            GeneratedPolicyMetadata.getPolicyMetadata(SCREEN_CAPTURE) as IntegerPolicyMetadata
        }
    }

    // Test that ensures the DPC types for policies migrated to the streamlined APIs match the
    // DPC types for their legacy hand-written setter.
    // If this test fails:
    //   * Create a bug for the failing policy.
    //   * Add the policy to the DPC_TYPE_TEST_ALLOWLIST, and refer to the bug in a comment.
    //
    // This test does not cover new policies, so once all policies are migrated this test can be
    // deleted.
    @Test
    fun policyMetadata_dpcTypesForMigratedPoliciesMatchesDpcTypesForOldSetters() {
        val permissionToDpcTypes = toPermissionToDpcTypesMap(PermissionChecker.DPC_PERMISSIONS)
        val generatedPolicies = GeneratedPolicyMetadata.getAllPolicyMetadata()

        generatedPolicies
            .filter { policy ->
                // Do not test policies in the allowlist
                !DPC_TYPE_TEST_ALLOWLIST.contains(policy.id) &&
                    // Do not test policies without a required permission
                    policy.requiredPermission != null &&
                    // Do not test permissions that are not auto-granted to any DPC type.
                    // These are new policies.
                    permissionToDpcTypes.contains(policy.requiredPermission)
            }
            .forEach { policy ->
                val permission = policy.requiredPermission
                val autoGrantedDpcTypes =
                    dpcTypesToString(permissionToDpcTypes[permission] ?: emptySet())
                val dpcTypesInAnnotations = dpcTypesToString(policy.allowedDpcTypes)

                assertWithMessage(
                        "The AllowedDpcTypes in the annotation for policy ${policy.id} (actual)" +
                            " do not match the DpcTypes that are auto-granted to its permission" +
                            " ${permission} (expected)."
                    )
                    .that(dpcTypesInAnnotations)
                    .containsExactlyElementsIn(autoGrantedDpcTypes)
            }
    }

    companion object {
        // Policies for which it is known that their allowedDpcTypes do not match the DpcTypes
        // auto-granted to their permission.
        val DPC_TYPE_TEST_ALLOWLIST: Set<PolicyIdentifier<*>> =
            setOf(
                // TODO(b/507761632): Fix this.
                // missing (2): AFFILIATED_FULL_USER_PROFILE_OWNER,
                // UNAFFILIATED_FULL_USER_PROFILE_OWNER
                SystemPolicies.EASTER_EGGS,
                // TODO(b/507761296): Fix this.
                // unexpected (2): UNAFFILIATED_FULL_USER_PROFILE_OWNER,
                // AFFILIATED_FULL_USER_PROFILE_OWNER
                Security.FACTORY_RESET,
            )

        fun toPermissionToDpcTypesMap(
            dpcTypeToPermissions: Map<Int, List<String>>
        ): Map<String, Set<Int>> {
            val permissionToDpcTypes = mutableMapOf<String, MutableSet<Int>>()

            dpcTypeToPermissions.forEach { (dpcType, permissions) ->
                permissions.forEach { permission ->
                    permissionToDpcTypes.getOrPut(permission) { mutableSetOf() }.add(dpcType)
                }
            }

            return permissionToDpcTypes
        }

        fun dpcTypesToString(dpcTypes: Set<Int>) = dpcTypes.map { dpcTypeToString(it) }

        fun dpcTypeToString(@DpcType dpcType: Int) =
            when (dpcType) {
                DevicePolicyManager.NOT_A_DPC -> "NOT_A_DPC"
                DevicePolicyManager.DEVICE_OWNER -> "DEVICE_OWNER"
                DevicePolicyManager.FINANCED_DEVICE_OWNER -> "FINANCED_DEVICE_OWNER"
                DevicePolicyManager.MANAGED_PROFILE_OWNER_OF_ORGANIZATION_OWNED_DEVICE ->
                    "MANAGED_PROFILE_OWNER_OF_ORGANIZATION_OWNED_DEVICE"
                DevicePolicyManager.PROFILE_OWNER_ON_USER_0 -> "PROFILE_OWNER_ON_USER_0"
                DevicePolicyManager.MANAGED_PROFILE_OWNER_OF_PERSONAL_OWNED_DEVICE ->
                    "MANAGED_PROFILE_OWNER_OF_PERSONAL_OWNED_DEVICE"
                DevicePolicyManager.UNAFFILIATED_FULL_USER_PROFILE_OWNER ->
                    "UNAFFILIATED_FULL_USER_PROFILE_OWNER"
                DevicePolicyManager.AFFILIATED_FULL_USER_PROFILE_OWNER ->
                    "AFFILIATED_FULL_USER_PROFILE_OWNER"
                else -> "UNKNOWN DPC TYPE ${dpcType}"
            }
    }
}

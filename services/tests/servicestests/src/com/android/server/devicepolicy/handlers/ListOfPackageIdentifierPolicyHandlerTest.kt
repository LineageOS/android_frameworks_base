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

package com.android.server.devicepolicy.handlers

import android.app.admin.DevicePolicyManager.NOT_A_DPC
import android.app.admin.DevicePolicyManager.RESOURCE_DEVICE_WIDE
import android.app.admin.NoArgsPolicyKey
import android.app.admin.PackageIdentifier
import android.app.admin.PackageIdentifierTransport
import android.app.admin.PackageSetPolicyValue
import android.app.admin.PolicyValueTransport
import android.app.admin.metadata.ListPolicyMetadata
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.server.devicepolicy.IPermissionChecker
import com.android.server.devicepolicy.PackageSetPolicySerializer
import com.android.server.devicepolicy.PackageSetUnion
import com.android.server.devicepolicy.PolicyDefinition
import com.android.server.devicepolicy.PolicyEnforcerCallbacks
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

@RunWith(AndroidJUnit4::class)
class ListOfPackageIdentifierPolicyHandlerTest {

    val mockDelegate: PolicyHandler.Delegate =
        mock<PolicyHandler.Delegate> {
            on { getDpcType(any()) } doReturn NOT_A_DPC
            on { getPermissionChecker() } doReturn mock<IPermissionChecker>()
        }

    val packageSetDefinition =
        PolicyDefinition<Set<String>>(
            NoArgsPolicyKey(ListOfPackagePolicy.name),
            PackageSetUnion(),
            PolicyEnforcerCallbacks::noOp,
            PackageSetPolicySerializer(),
        )

    fun createHandler(
        metadata: ListPolicyMetadata<PackageIdentifier> = ListOfPackagePolicy.metadata
    ): ListOfPackageIdentifierPolicyHandler {
        val handler =
            ListOfPackageIdentifierPolicyHandler(ListOfPackagePolicy.key, packageSetDefinition)
        handler.initialize(mockDelegate, null, metadata)
        return handler
    }

    @Test
    fun setPolicyUnchecked_shouldAcceptNull() {
        val handler = createHandler()

        handler.setPolicyUnchecked(anyCaller, anyScope, null)

        verify(mockDelegate).clearPolicy(anyCaller, packageSetDefinition, anyScope)
    }

    @Test
    fun setPolicyUnchecked_shouldStoreAsPackageSet() {
        val handler = createHandler()
        val pkg1 = "com.example.pkg1"
        val pkg2 = "com.example.pkg2"
        val transportValue =
            PolicyValueTransport.listOfPackageField(
                listOf(
                    PackageIdentifier(pkg1).createTransport(),
                    PackageIdentifier(pkg2).createTransport(),
                )
            )

        handler.setPolicyUnchecked(anyCaller, anyScope, transportValue)

        verify(mockDelegate)
            .storePolicy(
                eq(anyCaller),
                eq(packageSetDefinition),
                eq(anyScope),
                eq(PackageSetPolicyValue(setOf(pkg1, pkg2))),
            )
    }

    @Test
    fun getPolicyUnchecked_shouldReturnListOfPackageIdentifier() {
        val handler = createHandler()
        val pkg1 = "com.example.pkg1"
        val pkg2 = "com.example.pkg2"
        mockDelegate.stub {
            on { getPolicySetByAdmin<Set<String>>(any(), any(), any()) } doReturn setOf(pkg1, pkg2)
        }

        val result = handler.getPolicyUnchecked(anyCaller, anyScope)

        assertThat(result).isNotNull()
        assertThat(result!!.tag).isEqualTo(PolicyValueTransport.listOfPackageField)
        val packages = result.getListOfPackageField().map { it.packageName }
        assertThat(packages).containsExactly(pkg1, pkg2)
    }

    @Test
    fun getResolvedPerUserPolicyUnchecked_shouldReturnListOfPackageIdentifier() {
        val handler = createHandler()
        val pkg1 = "com.example.pkg1"
        mockDelegate.stub {
            on { getResolvedPerUserPolicy<Set<String>>(any(), any()) } doReturn setOf(pkg1)
        }

        val result = handler.getResolvedPerUserPolicyUnchecked(10)

        assertThat(result).isNotNull()
        assertThat(result.tag).isEqualTo(PolicyValueTransport.listOfPackageField)
        val packages = result.getListOfPackageField().map { it.packageName }
        assertThat(packages).containsExactly(pkg1)
    }

    @Test
    fun getResolvedDeviceWidePolicyUnchecked_shouldReturnListOfPackageIdentifier() {
        val metadata = ListOfPackagePolicy.metadata.copy(affectedResource = RESOURCE_DEVICE_WIDE)
        val handler = createHandler(metadata = metadata)
        val pkg1 = "com.example.pkg1"
        mockDelegate.stub {
            on { getResolvedDeviceWidePolicy<Set<String>>(any()) } doReturn setOf(pkg1)
        }

        val result = handler.getResolvedDeviceWidePolicyUnchecked()

        assertThat(result).isNotNull()
        assertThat(result.tag).isEqualTo(PolicyValueTransport.listOfPackageField)
        val packages = result.getListOfPackageField().map { it.packageName }
        assertThat(packages).containsExactly(pkg1)
    }

    @Test
    fun setPolicyUnchecked_emptyListDisallowed_shouldRejectEmptyList() {
        val metadata = ListOfPackagePolicy.metadata.copy(emptyListAllowed = false)
        val handler = createHandler(metadata = metadata)

        val error =
            assertFailsWith<IllegalArgumentException> {
                handler.setPolicyUnchecked(
                    anyCaller,
                    anyScope,
                    PolicyValueTransport.listOfPackageField(listOf()),
                )
            }

        assertThat(error.message).contains("Empty list is not allowed")
        verify(mockDelegate, never()).storePolicy<Set<String>>(any(), any(), any(), any())
    }

    @Test
    fun setPolicyUnchecked_emptyListAllowed_shouldAllowEmptyList() {
        val metadata = ListOfPackagePolicy.metadata.copy(emptyListAllowed = true)
        val handler = createHandler(metadata = metadata)

        handler.setPolicyUnchecked(
            anyCaller,
            anyScope,
            PolicyValueTransport.listOfPackageField(listOf<PackageIdentifierTransport>()),
        )
        val expectedValue = PackageSetPolicyValue(setOf<String>())
        verify(mockDelegate, times(1))
            .storePolicy<Set<String>>(any(), any(), any(), eq(expectedValue))

        verify(mockDelegate, never()).clearPolicy<Set<String>>(any(), any(), any())
    }

    @Test
    fun setPolicyUnchecked_maxListLength_shouldRejectLongerLists() {
        val listOfPackages =
            listOf(
                PackageIdentifier("test.package.name1"),
                PackageIdentifier("test.package.name2"),
                PackageIdentifier("test.package.name3"),
            )
        val metadataWithMaxListLength = ListOfPackagePolicy.metadata.copy(maxListLength = 2)
        val handler = createHandler(metadata = metadataWithMaxListLength)

        val exception =
            assertFailsWith<IllegalArgumentException> {
                handler.setPolicyUnchecked(
                    anyCaller,
                    anyScope,
                    PolicyValueTransport.listOfPackageField(
                        listOfPackages.map { it.createTransport() }
                    ),
                )
            }
        assertThat(exception.message)
            .contains(
                "The list size is 3, which is larger than the maximum allowed list length 2 for policy ${ListOfPackagePolicy.name}"
            )
    }

    @Test
    fun setPolicyUnchecked_maxListLength_shouldNotRejectShorterLists() {
        val listOfPackages =
            listOf(PackageIdentifier("test.package.name1"), PackageIdentifier("test.package.name2"))
        val metadataWithMaxListLength = ListOfPackagePolicy.metadata.copy(maxListLength = 3)
        val handler = createHandler(metadata = metadataWithMaxListLength)

        handler.setPolicyUnchecked(
            anyCaller,
            anyScope,
            PolicyValueTransport.listOfPackageField(listOfPackages.map { it.createTransport() }),
        )

        val expectedValue = PackageSetPolicyValue(listOfPackages.map { it.packageName }.toSet())
        verify(mockDelegate, times(1))
            .storePolicy<Set<String>>(any(), any(), any(), eq(expectedValue))
        verify(mockDelegate, never()).clearPolicy<Set<String>>(any(), any(), any())
    }

    @Test
    fun setPolicyUnchecked_shouldHandleNull() {
        val handler = createHandler()

        handler.setPolicyUnchecked(anyCaller, anyScope, null)

        verify(mockDelegate).clearPolicy<Set<String>>(any(), any(), any())
        verify(mockDelegate, never()).storePolicy<Set<String>>(any(), any(), any(), any())
    }

    @Test
    fun setPolicyUnchecked_shouldHandleValidValues() {
        val listOfPackages =
            listOf(
                PackageIdentifier("test.package.name1"),
                PackageIdentifier("test.package.name2"),
                PackageIdentifier("test.package.name3"),
            )
        val handler = createHandler()

        handler.setPolicyUnchecked(
            anyCaller,
            anyScope,
            PolicyValueTransport.listOfPackageField(listOfPackages.map { it.createTransport() }),
        )

        val expectedValue = PackageSetPolicyValue(listOfPackages.map { it.packageName }.toSet())
        verify(mockDelegate, times(1))
            .storePolicy<Set<String>>(any(), any(), any(), eq(expectedValue))
        verify(mockDelegate, never()).clearPolicy<Set<String>>(any(), any(), any())
    }

    @Test
    fun setPolicyUnchecked_wrongValueType_shouldReject() {
        val handler = createHandler()

        assertFailsWith<IllegalArgumentException> {
            handler.setPolicyUnchecked(
                anyCaller,
                anyScope,
                PolicyValueTransport.listOfStringField(listOf("wrong_type")),
            )
        }

        verify(mockDelegate, never()).storePolicy<Set<String>>(any(), any(), any(), any())
        verify(mockDelegate, never()).clearPolicy<Set<String>>(any(), any(), any())
    }
}

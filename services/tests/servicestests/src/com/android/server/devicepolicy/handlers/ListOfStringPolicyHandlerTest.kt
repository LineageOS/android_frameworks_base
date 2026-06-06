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

package com.android.server.devicepolicy.handlers

import android.app.admin.DevicePolicyManager.NOT_A_DPC
import android.app.admin.ListOfStringPolicyValue
import android.app.admin.PolicyIdentifier
import android.app.admin.PolicyValueTransport
import android.app.admin.metadata.ListPolicyMetadata
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.server.devicepolicy.IPermissionChecker
import com.android.server.devicepolicy.PolicyDefinition
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

@RunWith(AndroidJUnit4::class)
class ListOfStringPolicyHandlerTest {

    val mockDelegate: PolicyHandler.Delegate =
        mock<PolicyHandler.Delegate> {
            on { getDpcType(any()) } doReturn NOT_A_DPC
            on { getPermissionChecker() } doReturn mock<IPermissionChecker>()
        }

    fun createHandler(
        key: PolicyIdentifier<List<String>> = ListOfStringPolicy.id,
        metadata: ListPolicyMetadata<String> = ListOfStringPolicy.metadata,
        definition: PolicyDefinition<List<String>> = ListOfStringPolicy.definition,
        delegate: PolicyHandler.Delegate = this.mockDelegate,
    ) = PolicyHandler<List<String>>(key, metadata, definition, delegate)

    @Test
    fun setPolicyUnchecked_emptyListDisallowed_shouldRejectEmptyList() {
        val metadata = ListOfStringPolicy.metadata.copy(emptyListAllowed = false)
        val handler = createHandler(metadata = metadata, delegate = mockDelegate)

        val error =
            assertFailsWith<IllegalArgumentException> {
                handler.setPolicyUnchecked(
                    anyCaller,
                    anyScope,
                    PolicyValueTransport.listOfStringField(listOf()),
                )
            }

        assertThat(error.message).contains("Empty list is not allowed")
        verify(mockDelegate, never()).storePolicy<List<String>>(any(), any(), any(), any())
    }

    @Test
    fun setPolicyUnchecked_emptyListAllowed_shouldAllowEmptyList() {
        val metadata = ListOfStringPolicy.metadata.copy(emptyListAllowed = true)
        val handler = createHandler(metadata = metadata, delegate = mockDelegate)

        handler.setPolicyUnchecked(
            anyCaller,
            anyScope,
            PolicyValueTransport.listOfStringField(listOf()),
        )
        val expectedValue = ListOfStringPolicyValue(listOf())
        verify(mockDelegate, times(1)).storePolicy(any(), any(), any(), eq(expectedValue))

        verify(mockDelegate, never()).clearPolicy<List<String>>(any(), any(), any())
    }

    @Test
    fun setPolicyUnchecked_shouldHandleNull() {
        val handler = createHandler(delegate = mockDelegate)

        handler.setPolicyUnchecked(anyCaller, anyScope, null)

        verify(mockDelegate).clearPolicy<List<String>>(any(), any(), any())
        verify(mockDelegate, never()).storePolicy<List<String>>(any(), any(), any(), any())
    }

    @Test
    fun setPolicyUnchecked_shouldHandleValidValues() {
        val listOfStrings = listOf("test_value_1", "test_value_2", "test_value_3")
        val handler = createHandler(delegate = mockDelegate)

        handler.setPolicyUnchecked(
            anyCaller,
            anyScope,
            PolicyValueTransport.listOfStringField(listOfStrings),
        )

        val expectedValue = ListOfStringPolicyValue(listOfStrings)
        verify(mockDelegate, times(1)).storePolicy(any(), any(), any(), eq(expectedValue))

        verify(mockDelegate, never()).clearPolicy<List<String>>(any(), any(), any())
    }

    @Test
    fun setPolicyUnchecked_wrongValueType_shouldReject() {
        val handler = createHandler(delegate = mockDelegate)

        assertFailsWith<IllegalArgumentException> {
            handler.setPolicyUnchecked(
                anyCaller,
                anyScope,
                PolicyValueTransport.stringField("wrongType"),
            )
        }

        verify(mockDelegate, never()).storePolicy<List<String>>(any(), any(), any(), any())
        verify(mockDelegate, never()).clearPolicy<List<String>>(any(), any(), any())
    }

    @Test
    fun setPolicyUnchecked_maxStringLength_shouldRejectLongerStrings() {
        val metadataWithMaxStringLength = ListOfStringPolicy.metadata.copy(maxStringLength = 10)
        val handler = createHandler(metadata = metadataWithMaxStringLength)

        val exception =
            assertFailsWith<IllegalArgumentException> {
                handler.setPolicyUnchecked(
                    anyCaller,
                    anyScope,
                    PolicyValueTransport.listOfStringField(listOf("a".repeat(11))),
                )
            }
        assertThat(exception.message)
            .contains(
                "is longer than the maximum length 10 for policy ${ListOfStringPolicy.name}#elements"
            )
    }

    @Test
    fun setPolicyUnchecked_pureWhitespaceAllowed_shouldAllowPureWhitespace() {
        val metadataAllowingPureWhitespace =
            ListOfStringPolicy.metadata.copy(
                pureWhitespaceAllowed = true,
                unprintableCharactersAllowed = true,
                unstrippedStringAllowed = true,
            )
        val handler = createHandler(metadata = metadataAllowingPureWhitespace)

        val whitespaces = listOf(" ", "\t", "\r", "\n")
        handler.setPolicyUnchecked(
            anyCaller,
            anyScope,
            PolicyValueTransport.listOfStringField(whitespaces),
        )

        verify(mockDelegate)
            .storePolicy(
                anyCaller,
                ListOfStringPolicy.definition,
                anyScope,
                ListOfStringPolicyValue(whitespaces),
            )
    }

    @Test
    fun setPolicyUnchecked_pureWhitespaceDisallowed_shouldRejectPureWhitespace() {
        val metadataBlockingPureWhitespace =
            ListOfStringPolicy.metadata.copy(
                pureWhitespaceAllowed = false,
                unprintableCharactersAllowed = true,
                unstrippedStringAllowed = true,
            )
        val handler = createHandler(metadata = metadataBlockingPureWhitespace)

        for (whitespace in listOf(" ", "\t", "\r", "\n")) {
            val exception =
                assertFailsWith<IllegalArgumentException> {
                    handler.setPolicyUnchecked(
                        anyCaller,
                        anyScope,
                        PolicyValueTransport.listOfStringField(listOf(whitespace)),
                    )
                }
            assertThat(exception.message)
                .contains(
                    "Pure whitespace is not allowed for policy ${ListOfStringPolicy.name}#elements"
                )
        }
    }

    @Test
    fun setPolicyUnchecked_maxListLength_shouldRejectLongerLists() {
        val metadataWithMaxListLength = ListOfStringPolicy.metadata.copy(maxListLength = 2)
        val handler = createHandler(metadata = metadataWithMaxListLength)

        val exception =
            assertFailsWith<IllegalArgumentException> {
                handler.setPolicyUnchecked(
                    anyCaller,
                    anyScope,
                    PolicyValueTransport.listOfStringField(listOf("a", "b", "c")),
                )
            }
        assertThat(exception.message)
            .contains(
                "The list size is 3, which is larger than the maximum allowed list length 2 for policy ${ListOfStringPolicy.name}"
            )
    }

    @Test
    fun setPolicyUnchecked_unstrippedStringAllowed_shouldAllowUnstrippedString() {
        val metadataAllowingUnstrippedString =
            ListOfStringPolicy.metadata.copy(
                pureWhitespaceAllowed = true,
                unstrippedStringAllowed = true,
            )
        val handler = createHandler(metadata = metadataAllowingUnstrippedString)

        val unstrippedStrings = listOf("  middle  ", "prefix  ", "suffix  ", "  ")
        handler.setPolicyUnchecked(
            anyCaller,
            anyScope,
            PolicyValueTransport.listOfStringField(unstrippedStrings),
        )

        verify(mockDelegate)
            .storePolicy(
                anyCaller,
                ListOfStringPolicy.definition,
                anyScope,
                ListOfStringPolicyValue(unstrippedStrings),
            )
    }

    @Test
    fun setPolicyUnchecked_unstrippedStringDisallowed_shouldRejectUnstrippedString() {
        val metadataBlockingUnstrippedString =
            ListOfStringPolicy.metadata.copy(
                pureWhitespaceAllowed = true,
                unstrippedStringAllowed = false,
            )
        val handler = createHandler(metadata = metadataBlockingUnstrippedString)

        for (unstrippedString in listOf("  middle  ", "prefix  ", "suffix  ", "  ")) {
            val exception =
                assertFailsWith<IllegalArgumentException> {
                    handler.setPolicyUnchecked(
                        anyCaller,
                        anyScope,
                        PolicyValueTransport.listOfStringField(listOf(unstrippedString)),
                    )
                }
            assertThat(exception.message)
                .contains(
                    "Unstripped string is not allowed for policy ${ListOfStringPolicy.name}#elements"
                )
        }
    }
}

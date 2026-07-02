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

import android.app.admin.BooleanPolicyValue
import android.app.admin.DevicePolicyManager.NOT_A_DPC
import android.app.admin.DevicePolicyManager.POLICY_SCOPE_DEVICE
import android.app.admin.DevicePolicyManager.POLICY_SCOPE_PARENT_USER
import android.app.admin.DevicePolicyManager.POLICY_SCOPE_USER
import android.app.admin.DevicePolicyManager.RESOURCE_DEVICE_WIDE
import android.app.admin.DevicePolicyManager.RESOURCE_PER_USER
import android.app.admin.IntegerPolicyValue
import android.app.admin.NoArgsPolicyKey
import android.app.admin.PolicyValueTransport
import com.android.server.devicepolicy.BooleanPolicySerializer
import com.android.server.devicepolicy.IPermissionChecker
import com.android.server.devicepolicy.IntegerPolicySerializer
import com.android.server.devicepolicy.MostRecent
import com.android.server.devicepolicy.PolicyDefinition
import com.android.server.devicepolicy.PolicyEnforcerCallbacks
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import com.google.testing.junit.testparameterinjector.TestParameterValuesProvider
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

@RunWith(TestParameterInjector::class)
class EnumStoredAsGlobalAndLocalBooleanPolicyHandlerTest {

    private val mockDelegate: PolicyHandler.Delegate =
        mock<PolicyHandler.Delegate> {
            on { getDpcType(any()) } doReturn NOT_A_DPC
            on { getPermissionChecker() } doReturn mock<IPermissionChecker> {}
        }

    private val globalDefinition =
        PolicyDefinition<Boolean>(
            NoArgsPolicyKey("globalRestriction"),
            MostRecent<Boolean>(),
            PolicyEnforcerCallbacks::noOp,
            BooleanPolicySerializer(),
        )

    private val localDefinition =
        PolicyDefinition<Boolean>(
            NoArgsPolicyKey("localRestriction"),
            MostRecent<Boolean>(),
            PolicyEnforcerCallbacks::noOp,
            BooleanPolicySerializer(),
        )

    private val enumDefinition =
        PolicyDefinition<Int>(
            NoArgsPolicyKey(EnumPolicy.name),
            MostRecent<Int>(),
            PolicyEnforcerCallbacks::noOp,
            IntegerPolicySerializer(),
        )

    private val enumMetadata =
        EnumPolicy.metadata.copy(
            allowedScopes = setOf(POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE, POLICY_SCOPE_PARENT_USER),
            allowedValues = setOf(VALUE_TRUE, VALUE_FALSE),
        )

    private fun createHandler(
        affectedResource: Int = RESOURCE_PER_USER
    ): EnumStoredAsGlobalAndLocalBooleanPolicyHandler {
        val handler =
            EnumStoredAsGlobalAndLocalBooleanPolicyHandler(
                EnumPolicy.key,
                globalDefinition,
                localDefinition,
                /*trueValue=*/ VALUE_TRUE,
                /*falseValue=*/ VALUE_FALSE,
            )
        handler.initialize(
            mockDelegate,
            enumDefinition,
            enumMetadata.copy(affectedResource = affectedResource),
        )
        return handler
    }

    private fun getDefinition(isGlobal: Boolean): PolicyDefinition<Boolean> {
        return if (isGlobal) globalDefinition else localDefinition
    }

    private companion object {
        const val VALUE_TRUE = 1
        const val VALUE_FALSE = 2
    }

    @Test
    fun setPolicyUnchecked_shouldAcceptNull(
        @TestParameter(valuesProvider = ScopesProvider::class) scope: Int
    ) {
        val handler = createHandler()
        val expectedDefinition = getDefinition(isGlobal = scope == POLICY_SCOPE_DEVICE)

        handler.setPolicyUnchecked(anyCaller, scope, null)
        verify(mockDelegate).clearPolicy(anyCaller, expectedDefinition, scope)
        verify(mockDelegate).clearPolicy(anyCaller, enumDefinition, scope)
    }

    @Test
    fun setPolicyUnchecked_shouldRejectValueOfWrongType(
        @TestParameter(valuesProvider = ScopesProvider::class) scope: Int
    ) {
        val handler = createHandler()

        val exception =
            assertFailsWith<IllegalArgumentException> {
                handler.setPolicyUnchecked(
                    anyCaller,
                    scope,
                    PolicyValueTransport.booleanField(true),
                )
            }

        assertThat(exception.message).contains("is not an integer")
    }

    enum class StoreAndGetPolicyTestCase(
        val scope: Int,
        val intValue: Int,
        val boolValue: Boolean,
        val isGlobal: Boolean,
    ) {
        DEVICE_SCOPE_TRUE(POLICY_SCOPE_DEVICE, VALUE_TRUE, true, true),
        DEVICE_SCOPE_FALSE(POLICY_SCOPE_DEVICE, VALUE_FALSE, false, true),
        USER_SCOPE_TRUE(POLICY_SCOPE_USER, VALUE_TRUE, true, false),
        USER_SCOPE_FALSE(POLICY_SCOPE_USER, VALUE_FALSE, false, false),
        PARENT_SCOPE_TRUE(POLICY_SCOPE_PARENT_USER, VALUE_TRUE, true, false),
        PARENT_SCOPE_FALSE(POLICY_SCOPE_PARENT_USER, VALUE_FALSE, false, false),
    }

    @Test
    fun storePolicyValue_shouldUseCorrectDefinition(
        @TestParameter testCase: StoreAndGetPolicyTestCase
    ) {
        val handler = createHandler()
        val expectedBooleanDefinition = getDefinition(isGlobal = testCase.isGlobal)
        val unexpectedBooleanDefinition = getDefinition(isGlobal = !testCase.isGlobal)

        handler.setPolicyUnchecked(
            anyCaller,
            testCase.scope,
            PolicyValueTransport.integerField(testCase.intValue),
        )

        verify(mockDelegate)
            .storePolicy(
                any(),
                eq(enumDefinition),
                eq(testCase.scope),
                eq(IntegerPolicyValue(testCase.intValue)),
            )

        if (testCase.boolValue) {
            verify(mockDelegate)
                .storePolicy(
                    any(),
                    eq(expectedBooleanDefinition),
                    eq(testCase.scope),
                    eq(BooleanPolicyValue(true)),
                )
        } else {
            verify(mockDelegate)
                .clearPolicy(any(), eq(expectedBooleanDefinition), eq(testCase.scope))
        }

        verify(mockDelegate, never())
            .storePolicy(any(), eq(unexpectedBooleanDefinition), any(), any())
        verify(mockDelegate, never()).clearPolicy(any(), eq(unexpectedBooleanDefinition), any())
    }

    @Test
    fun getPolicyValue_shouldReadFromEnum(
        @TestParameter(valuesProvider = ScopesProvider::class) scope: Int,
        @TestParameter("1", "2") value: Int,
    ) {
        val handler = createHandler()
        stubPolicySetByAdmin(scope, value)

        val result = handler.getPolicyUnchecked(anyCaller, scope)

        assertThat(result?.getIntegerField()).isEqualTo(value)
    }

    @Test
    fun getPolicyUnchecked_getUnsetValue(
        @TestParameter(valuesProvider = ScopesProvider::class) scope: Int
    ) {
        val handler = createHandler()
        stubPolicySetByAdmin(scope, null)

        assertThat(handler.getPolicyUnchecked(anyCaller, scope)).isNull()
    }

    @Test
    fun setPolicyUnchecked_shouldRejectValuesOutOfRange() {
        val handler = createHandler()

        val invalidEnumValues = setOf(0, 3, 554, 556, 665, 667, 1000)

        for (enumValue in invalidEnumValues) {
            assertFailsWith<IllegalArgumentException> {
                handler.setPolicyUnchecked(
                    anyCaller,
                    POLICY_SCOPE_DEVICE,
                    PolicyValueTransport.integerField(enumValue),
                )
            }
        }
    }

    @Test
    fun getResolvedPerUserPolicyValue_shouldReadFromEnum() {
        val handler = createHandler()
        val userId = 10
        stubResolvedPerUserPolicy(VALUE_TRUE)

        val result = handler.getResolvedPerUserPolicyUnchecked(userId)
        assertThat(result?.getIntegerField()).isEqualTo(VALUE_TRUE)
    }

    @Test
    fun getResolvedDeviceWidePolicyValue_shouldReadFromEnum() {
        val handler = createHandler(affectedResource = RESOURCE_DEVICE_WIDE)
        stubResolvedDeviceWidePolicy(VALUE_FALSE)

        val result = handler.getResolvedDeviceWidePolicyUnchecked()
        assertThat(result?.getIntegerField()).isEqualTo(VALUE_FALSE)
    }

    private fun stubPolicySetByAdmin(scope: Int, value: Int?) {
        mockDelegate.stub {
            on { getPolicySetByAdmin<Int>(any(), eq(enumDefinition), eq(scope)) } doReturn value
            on { getPolicySetByAdmin<Boolean>(any(), eq(globalDefinition), eq(scope)) } doAnswer
                {
                    throw AssertionError("Should not read the boolean value")
                }
            on { getPolicySetByAdmin<Boolean>(any(), eq(localDefinition), eq(scope)) } doAnswer
                {
                    throw AssertionError("Should not read the boolean value")
                }
        }
    }

    private fun stubResolvedPerUserPolicy(value: Int?) {
        mockDelegate.stub {
            on { getResolvedPerUserPolicy<Int>(any(), eq(enumDefinition)) } doReturn value
            on { getResolvedPerUserPolicy<Boolean>(any(), eq(globalDefinition)) } doAnswer
                {
                    throw AssertionError("Should not read the boolean value")
                }
            on { getResolvedPerUserPolicy<Boolean>(any(), eq(localDefinition)) } doAnswer
                {
                    throw AssertionError("Should not read the boolean value")
                }
        }
    }

    private fun stubResolvedDeviceWidePolicy(value: Int?) {
        mockDelegate.stub {
            on { getResolvedDeviceWidePolicy<Int>(enumDefinition) } doReturn value
            on { getResolvedDeviceWidePolicy<Boolean>(globalDefinition) } doAnswer
                {
                    throw AssertionError("Should not read the boolean value")
                }
            on { getResolvedDeviceWidePolicy<Boolean>(localDefinition) } doAnswer
                {
                    throw AssertionError("Should not read the boolean value")
                }
        }
    }

    private class ScopesProvider : TestParameterValuesProvider() {
        override fun provideValues(context: Context): List<Int> =
            listOf(POLICY_SCOPE_DEVICE, POLICY_SCOPE_USER, POLICY_SCOPE_PARENT_USER)
    }
}

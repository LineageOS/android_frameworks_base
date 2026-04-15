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
import android.app.admin.NoArgsPolicyKey
import android.app.admin.PolicyValueTransport
import com.android.server.devicepolicy.BooleanPolicySerializer
import com.android.server.devicepolicy.IPermissionChecker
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
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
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
            null,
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
        val expectedDefinition = getDefinition(isGlobal = testCase.isGlobal)
        val unexpectedDefinition = getDefinition(isGlobal = !testCase.isGlobal)

        handler.setPolicyUnchecked(
            anyCaller,
            testCase.scope,
            PolicyValueTransport.integerField(testCase.intValue),
        )

        verify(mockDelegate)
            .storePolicy(
                any(),
                eq(expectedDefinition),
                eq(testCase.scope),
                eq(BooleanPolicyValue(testCase.boolValue)),
            )
        verify(mockDelegate, never()).storePolicy(any(), eq(unexpectedDefinition), any(), any())
    }

    @Test
    fun getPolicyValue_shouldUseCorrectDefinition(
        @TestParameter testCase: StoreAndGetPolicyTestCase
    ) {
        val handler = createHandler()
        val expectedDefinition = getDefinition(isGlobal = testCase.isGlobal)

        doReturn(testCase.boolValue)
            .`when`(mockDelegate)
            .getPolicySetByAdmin(any(), eq(expectedDefinition), eq(testCase.scope))

        val result = handler.getPolicyUnchecked(anyCaller, testCase.scope)

        assertThat(result?.getIntegerField()).isEqualTo(testCase.intValue)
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
    fun getPolicyUnchecked_getUnsetValue(
        @TestParameter(valuesProvider = ScopesProvider::class) scope: Int
    ) {
        val handler = createHandler()
        val expectedDefinition = getDefinition(isGlobal = scope == POLICY_SCOPE_DEVICE)

        doReturn(null)
            .`when`(mockDelegate)
            .getPolicySetByAdmin(any(), eq(expectedDefinition), eq(scope))

        assertThat(handler.getPolicyUnchecked(anyCaller, scope)).isNull()
    }

    enum class PerUserResolveTestCase(
        val globalValue: Boolean?,
        val localValue: Boolean?,
        val expectedValue: Int?,
    ) {
        NULL_NULL(null, null, null),
        NULL_TRUE(null, true, VALUE_TRUE),
        NULL_FALSE(null, false, VALUE_FALSE),
        TRUE_NULL(true, null, VALUE_TRUE),
        TRUE_TRUE(true, true, VALUE_TRUE),
        TRUE_FALSE(true, false, VALUE_TRUE),
        FALSE_NULL(false, null, VALUE_FALSE),
        FALSE_TRUE(false, true, VALUE_TRUE),
        FALSE_FALSE(false, false, VALUE_FALSE),
    }

    @Test
    fun getResolvedPerUserPolicyValue_shouldResolveBetweenBothDefinitions(
        @TestParameter testCase: PerUserResolveTestCase
    ) {
        val handler = createHandler()
        val userId = 10

        doReturn(testCase.globalValue)
            .`when`(mockDelegate)
            .getResolvedDeviceWidePolicy(eq(globalDefinition))
        doReturn(testCase.localValue)
            .`when`(mockDelegate)
            .getResolvedPerUserPolicy(eq(userId), eq(localDefinition))

        val result = handler.getResolvedPerUserPolicyUnchecked(userId)
        assertThat(result?.getIntegerField()).isEqualTo(testCase.expectedValue)
    }

    enum class DeviceWideResolveTestCase(val globalValue: Boolean?, val expectedValue: Int?) {
        NULL(null, null),
        TRUE(true, VALUE_TRUE),
        FALSE(false, VALUE_FALSE),
    }

    @Test
    fun getResolvedDeviceWidePolicyValue_shouldOnlyCheckGlobalDefinition(
        @TestParameter testCase: DeviceWideResolveTestCase
    ) {
        val handler = createHandler(affectedResource = RESOURCE_DEVICE_WIDE)

        doReturn(testCase.globalValue)
            .`when`(mockDelegate)
            .getResolvedDeviceWidePolicy(eq(globalDefinition))

        val result = handler.getResolvedDeviceWidePolicyUnchecked()
        assertThat(result?.getIntegerField()).isEqualTo(testCase.expectedValue)

        verify(mockDelegate, never()).getResolvedDeviceWidePolicy(eq(localDefinition))
        verify(mockDelegate, never())
            .getResolvedPerUserPolicy(any<Int>(), any<PolicyDefinition<Boolean>>())
    }

    private class ScopesProvider : TestParameterValuesProvider() {
        override fun provideValues(context: Context): List<Int> =
            listOf(POLICY_SCOPE_DEVICE, POLICY_SCOPE_USER, POLICY_SCOPE_PARENT_USER)
    }
}

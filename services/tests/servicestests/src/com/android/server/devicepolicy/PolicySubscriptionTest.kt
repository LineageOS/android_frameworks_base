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

package com.android.server.devicepolicy

import android.app.admin.DevicePolicyManager
import android.app.admin.IDevicePolicyManager
import android.app.admin.PolicyIdentifier
import android.app.admin.policy.DateTime
import android.app.admin.IDevicePolicyValueCallback
import android.app.admin.PolicyValueTransport
import android.app.admin.ResolvedDeviceWidePolicyCallback
import android.app.admin.policy.DataLeakPrevention
import android.content.Context
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

class PolicySubscriptionTest {
    private val mMockService = mock<IDevicePolicyManager>()
    private val mMockContext = mock<Context>()
    private lateinit var mDpm: DevicePolicyManager
    private val mMockDpmCallback =
            mock<ResolvedDeviceWidePolicyCallback<String>>()
    private val mPolicyIdentifier = PolicyIdentifier<String>("test_policy")
    private val mMockIntDpmCallback =
            mock<ResolvedDeviceWidePolicyCallback<Int>>()

    @Before
    fun setUp() {
        DevicePolicyManager.resetPolicyValueCallbackHandlerForTesting()
        mMockContext.stub {
            on { packageName } doReturn "com.example.test"
        }
        mDpm = DevicePolicyManager(mMockContext, mMockService)
    }

    @After
    fun tearDown() {
        DevicePolicyManager.resetPolicyValueCallbackHandlerForTesting()
    }

    @Test
    fun testDpmAddCallback_callsService() {
        mDpm.addResolvedDeviceWidePolicyCallback(mPolicyIdentifier, Runnable::run, mMockDpmCallback)

        verify(mMockService).addResolvedDeviceWidePolicyCallback(
                eq("com.example.test"),
                eq("test_policy"),
                any()
        )
    }

    @Test
    fun testDpmRemoveCallback_callsService() {
        mDpm.addResolvedDeviceWidePolicyCallback(mPolicyIdentifier, Runnable::run, mMockDpmCallback)

        mDpm.removeResolvedDeviceWidePolicyCallback(mPolicyIdentifier, mMockDpmCallback)

        verify(mMockService).removeResolvedDeviceWidePolicyCallback(
                eq("com.example.test"),
                eq("test_policy"),
                any()
        )
    }

    @Test
    fun testDpmAddCallback_doesNotInvokeCallbackWithInitialValue() {
        val policyIdentifier = DateTime.AUTO_TIME
        val mockCallback = mock<ResolvedDeviceWidePolicyCallback<Int>>()

        mMockService.stub {
            on {
                addResolvedDeviceWidePolicyCallback(any(), eq("AUTO_TIME"), any())
            } doAnswer { _ ->
                null
            }
        }

        mDpm.addResolvedDeviceWidePolicyCallback(policyIdentifier, Runnable::run, mockCallback)

        verify(mockCallback, times(0)).onValueChanged(any(), any(), any())
    }

    @Test
    fun testDpmCallback_invokesUserCallback_forwardsValues() {
        val policyIdentifier = DateTime.AUTO_TIME
        mDpm.addResolvedDeviceWidePolicyCallback(
            policyIdentifier,
            Runnable::run,
            mMockIntDpmCallback
        )

        val callbackCaptor = ArgumentCaptor.forClass(IDevicePolicyValueCallback::class.java)
        verify(mMockService).addResolvedDeviceWidePolicyCallback(
                any(),
                any(),
                callbackCaptor.capture()
        )

        val ipcCallback = callbackCaptor.value

        val newTransport = PolicyValueTransport.integerField(4) // AUTO_TIME_ENABLED
        val oldTransport = PolicyValueTransport.integerField(3) // AUTO_TIME_DISABLED

        ipcCallback.onPolicyValueUpdated("AUTO_TIME", newTransport, oldTransport)

        verify(mMockIntDpmCallback).onValueChanged(eq(policyIdentifier), eq(4), eq(3))
    }

    @Test
    fun testDpmAddMultipleCallbacks_samePolicy() {
        val policyIdentifier = DateTime.AUTO_TIME
        val mockIntCallback2 = mock<ResolvedDeviceWidePolicyCallback<Int>>()
        mDpm.addResolvedDeviceWidePolicyCallback(
            policyIdentifier,
            Runnable::run,
            mMockIntDpmCallback
        )
        mDpm.addResolvedDeviceWidePolicyCallback(policyIdentifier, Runnable::run, mockIntCallback2)

        val callbackCaptor = ArgumentCaptor.forClass(IDevicePolicyValueCallback::class.java)
        verify(mMockService, times(2)).addResolvedDeviceWidePolicyCallback(
                any(),
                eq("AUTO_TIME"),
                callbackCaptor.capture()
        )

        val ipcCallbacks = callbackCaptor.allValues
        assertThat(ipcCallbacks).hasSize(2)

        val mockTransport = PolicyValueTransport.integerField(4)

        ipcCallbacks[0].onPolicyValueUpdated("AUTO_TIME", mockTransport, mockTransport)
        ipcCallbacks[1].onPolicyValueUpdated("AUTO_TIME", mockTransport, mockTransport)

        verify(mMockIntDpmCallback, times(1)).onValueChanged(eq(policyIdentifier), anyOrNull(), anyOrNull())
        verify(mockIntCallback2, times(1)).onValueChanged(eq(policyIdentifier), anyOrNull(), anyOrNull())
    }

    @Test
    fun testDpmAddCallbacks_differentPolicies() {
        val otherPolicyIdentifier = PolicyIdentifier<String>("other_policy")
        val mockDpmCallback2 = mock<ResolvedDeviceWidePolicyCallback<String>>()

        mDpm.addResolvedDeviceWidePolicyCallback(mPolicyIdentifier, Runnable::run, mMockDpmCallback)
        mDpm.addResolvedDeviceWidePolicyCallback(
            otherPolicyIdentifier,
            Runnable::run,
            mockDpmCallback2
        )

        verify(mMockService).addResolvedDeviceWidePolicyCallback(
                eq("com.example.test"),
                eq("test_policy"),
                any()
        )
        verify(mMockService).addResolvedDeviceWidePolicyCallback(
                eq("com.example.test"),
                eq("other_policy"),
                any()
        )
    }

    @Test
    fun testDpmAddUserCallback_callsService() {
        val policyIdentifier = DataLeakPrevention.UNIVERSAL_CLIPBOARD
        val mockUserCallback = mock<android.app.admin.ResolvedPerUserPolicyCallback<Int>>()
        mDpm.addResolvedPerUserPolicyCallback(policyIdentifier, Runnable::run, mockUserCallback)

        val userId = mMockContext.userId
        verify(mMockService).addResolvedPerUserPolicyCallback(
                eq("com.example.test"),
                eq(userId),
                eq("UNIVERSAL_CLIPBOARD"),
                any()
        )
    }

    @Test
    fun testDpmRemoveUserCallback_callsService() {
        val policyIdentifier = DataLeakPrevention.UNIVERSAL_CLIPBOARD
        val mockUserCallback = mock<android.app.admin.ResolvedPerUserPolicyCallback<Int>>()
        mDpm.addResolvedPerUserPolicyCallback(policyIdentifier, Runnable::run, mockUserCallback)

        mDpm.removeResolvedPerUserPolicyCallback(policyIdentifier, mockUserCallback)

        val userId = mMockContext.userId
        verify(mMockService).removeResolvedPerUserPolicyCallback(
                eq("com.example.test"),
                eq(userId),
                eq("UNIVERSAL_CLIPBOARD"),
                any()
        )
    }
}

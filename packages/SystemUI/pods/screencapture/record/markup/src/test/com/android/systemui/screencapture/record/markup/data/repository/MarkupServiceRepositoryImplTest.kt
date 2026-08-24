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

package com.android.systemui.screencapture.record.markup.data.repository

import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.screencapture.record.markup.IMarkupService
import com.android.systemui.screencapture.record.markup.MarkupServiceComponentName
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class MarkupServiceRepositoryImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val testDispatcher = kosmos.testDispatcher

    private val mockContext = mock<Context>()
    private val mockMarkupService = mock<IMarkupService>()
    private val mockBinder = mock<IBinder>()

    private lateinit var underTest: MarkupServiceRepositoryImpl

    @Before
    fun setUp() {
        whenever(mockBinder.queryLocalInterface(any())).thenReturn(mockMarkupService)

        underTest = MarkupServiceRepositoryImpl(context = mockContext, bgContext = testDispatcher)
    }

    private fun captureServiceConnection(): ServiceConnection {
        val connectionCaptor = argumentCaptor<ServiceConnection>()
        verify(mockContext)
            .bindServiceAsUser(
                any(),
                connectionCaptor.capture(),
                eq(Context.BIND_AUTO_CREATE),
                eq(UserHandle.CURRENT),
            )
        return connectionCaptor.firstValue
    }

    private fun connectService(connection: ServiceConnection) {
        connection.onServiceConnected(MarkupServiceComponentName, mockBinder)
    }

    @Test
    fun isAvailable_initiallyFalse() = kosmos.runTest {
        val isAvailable by collectLastValue(underTest.isAvailable)

        assertThat(isAvailable).isFalse()
    }

    @Test
    fun isAvailable_trueWhenServiceConnected() = kosmos.runTest {
        val isAvailable by collectLastValue(underTest.isAvailable)
        assertThat(isAvailable).isFalse()

        underTest.activateIn(testScope)
        runCurrent()

        val connection = captureServiceConnection()
        connectService(connection)
        runCurrent()

        assertThat(isAvailable).isTrue()
    }

    @Test
    fun isAvailable_falseWhenServiceDisconnected() = kosmos.runTest {
        val isAvailable by collectLastValue(underTest.isAvailable)

        underTest.activateIn(testScope)
        runCurrent()

        val connection = captureServiceConnection()
        connectService(connection)
        runCurrent()
        assertThat(isAvailable).isTrue()

        connection.onServiceDisconnected(MarkupServiceComponentName)
        runCurrent()

        assertThat(isAvailable).isFalse()
    }

    @Test
    fun isAvailable_falseWhenBindingDied() = kosmos.runTest {
        val isAvailable by collectLastValue(underTest.isAvailable)

        underTest.activateIn(testScope)
        runCurrent()

        val connection = captureServiceConnection()
        connectService(connection)
        runCurrent()
        assertThat(isAvailable).isTrue()

        connection.onBindingDied(MarkupServiceComponentName)
        runCurrent()

        assertThat(isAvailable).isFalse()
    }

    @Test
    fun isAvailable_falseWhenNullBinding() = kosmos.runTest {
        val isAvailable by collectLastValue(underTest.isAvailable)

        underTest.activateIn(testScope)
        runCurrent()

        val connection = captureServiceConnection()
        connectService(connection)
        runCurrent()
        assertThat(isAvailable).isTrue()

        connection.onNullBinding(MarkupServiceComponentName)
        runCurrent()

        assertThat(isAvailable).isFalse()
    }

    @Test
    fun isAvailable_falseWhenServiceConnectedWithNullBinder() = kosmos.runTest {
        val isAvailable by collectLastValue(underTest.isAvailable)

        underTest.activateIn(testScope)
        runCurrent()

        val connection = captureServiceConnection()
        connection.onServiceConnected(MarkupServiceComponentName, null)
        runCurrent()

        assertThat(isAvailable).isFalse()
    }

    @Test
    fun onActivated_bindsServiceWithCorrectIntentAndUser() = kosmos.runTest {
        val intentCaptor = argumentCaptor<Intent>()

        underTest.activateIn(testScope)
        runCurrent()

        verify(mockContext)
            .bindServiceAsUser(
                intentCaptor.capture(),
                any(),
                eq(Context.BIND_AUTO_CREATE),
                eq(UserHandle.CURRENT),
            )
        assertThat(intentCaptor.firstValue.component).isEqualTo(MarkupServiceComponentName)
    }

    @Test
    fun deactivate_unbindsService() = kosmos.runTest {
        val job = underTest.activateIn(testScope)
        runCurrent()

        val connection = captureServiceConnection()

        job.cancel()
        runCurrent()

        verify(mockContext).unbindService(connection)
    }

    @Test
    fun show_forwardsToServiceWhenConnected() = kosmos.runTest {
        underTest.activateIn(testScope)
        runCurrent()

        val connection = captureServiceConnection()
        connectService(connection)
        runCurrent()

        underTest.show(42, 1)
        runCurrent()

        verify(mockMarkupService).show(42, 1)
    }

    @Test
    fun show_doesNothingWhenNotConnected() = kosmos.runTest {
        underTest.show(42, 1)
        runCurrent()

        verify(mockMarkupService, never()).show(any(), any())
    }

    @Test
    fun hide_forwardsToServiceWhenConnected() = kosmos.runTest {
        underTest.activateIn(testScope)
        runCurrent()

        val connection = captureServiceConnection()
        connectService(connection)
        runCurrent()

        underTest.hide()
        runCurrent()

        verify(mockMarkupService).hide()
    }

    @Test
    fun hide_doesNothingWhenNotConnected() = kosmos.runTest {
        underTest.hide()
        runCurrent()

        verify(mockMarkupService, never()).hide()
    }

    @Test
    fun setColor_forwardsToServiceWhenConnected() = kosmos.runTest {
        underTest.activateIn(testScope)
        runCurrent()

        val connection = captureServiceConnection()
        connectService(connection)
        runCurrent()

        val color = 0x123456
        underTest.setColor(color)
        runCurrent()

        verify(mockMarkupService).setColor(color)
    }

    @Test
    fun setColor_doesNothingWhenNotConnected() = kosmos.runTest {
        val color = 0x123456
        underTest.setColor(color)
        runCurrent()

        verify(mockMarkupService, never()).setColor(any())
    }
}

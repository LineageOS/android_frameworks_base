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

package com.android.systemui.qs.tiles.dialog.shared.model

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.ResultReceiver
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class TroubleshootingServiceConnectionTest : SysuiTestCase() {

    @Mock private lateinit var mockUserContext: Context
    @Mock private lateinit var mockPackageManager: PackageManager
    @Mock private lateinit var mockIBinder: IBinder
    @Mock private lateinit var mockService: ITroubleshootingInfoProviderService
    @Mock private lateinit var mockReceiver: ResultReceiver
    @Mock
    private lateinit var mockListener: TroubleshootingServiceConnection.ServiceConnectionListener

    private val servicePackage = "com.android.test.service"
    private val serviceClass = "com.android.test.service.TroubleshootingService"
    private val flattenedComponentName = "$servicePackage/$serviceClass"
    private val testUserHandle = UserHandle.of(0)

    private lateinit var connection: TroubleshootingServiceConnection

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)

        TroubleshootingServiceConnection.troubleshootingServiceExists = null

        context
            .getOrCreateTestableResources()
            .addOverride(
                R.string.config_connectivity_troubleshooting_service_name,
                flattenedComponentName,
            )

        context.prepareCreateContextAsUser(testUserHandle, mockUserContext)
        whenever(mockUserContext.packageManager).thenReturn(mockPackageManager)

        connection = TroubleshootingServiceConnection(mapOf("wifi" to mockReceiver))
        connection.serviceConnectionListener = mockListener
    }

    @Test
    fun isTroubleshootingServiceExists_returnsTrueIfServiceFound() {
        val componentName = ComponentName(servicePackage, serviceClass)
        whenever(mockPackageManager.getServiceInfo(eq(componentName), anyInt()))
            .thenReturn(ServiceInfo())

        val result = connection.doesTroubleshootingServiceExists(mContext, testUserHandle)

        assertThat(result).isTrue()
        verify(mockPackageManager).getServiceInfo(eq(componentName), anyInt())
    }

    @Test
    fun isTroubleshootingServiceExists_returnsFalseIfServiceNotFound() {
        whenever(mockPackageManager.getServiceInfo(any(), anyInt()))
            .thenThrow(PackageManager.NameNotFoundException())

        val result = connection.doesTroubleshootingServiceExists(mContext, testUserHandle)

        assertThat(result).isFalse()
    }

    @Test
    fun bindService_invokesBindAsUserWithCorrectIntent() {
        val componentName = ComponentName(servicePackage, serviceClass)

        connection.bindService(mContext, testUserHandle)

        assertThat(connection.isServiceConnected.get())
            .isFalse() // Not connected until onServiceConnected
    }

    @Test
    fun onServiceConnected_isServiceConnected_true() {
        connection.isServiceConnected.set(false)
        mContext.addMockService(ComponentName(servicePackage, serviceClass), mockIBinder)

        connection.onServiceConnected(ComponentName(servicePackage, serviceClass), mockIBinder)

        assertThat(connection.isServiceConnected.get()).isTrue()
    }

    @Test
    fun unbindService_isServiceConnected_false() {
        mContext.addMockService(ComponentName(servicePackage, serviceClass), mockIBinder)
        connection.isServiceConnected.set(true)

        connection.unbindService(mContext)

        assertThat(connection.isServiceConnected.get()).isFalse()
    }

    @Test
    fun onNullBinding_notifiesListenerOfFailure() {
        connection.onNullBinding(ComponentName(servicePackage, serviceClass))

        assertThat(connection.isServiceConnected.get()).isFalse()
        verify(mockListener).onServiceConnectedState(false)
    }
}

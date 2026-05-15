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

package android.hardware.hid

import android.Manifest
import android.content.AttributionSource
import android.content.AttributionSourceState
import android.content.Context
import android.content.PermissionChecker
import android.os.RemoteException
import android.permission.PermissionCheckerManager
import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class HidManagerTest {
    private lateinit var context: Context
    private lateinit var service: IHidManager
    private lateinit var hidManager: HidManager
    private lateinit var permissionCheckerManager: PermissionCheckerManager

    @Before
    fun setUp() {
        context = mock(Context::class.java)
        service = mock(IHidManager::class.java)
        permissionCheckerManager = mock(PermissionCheckerManager::class.java)

        whenever(context.getSystemService(PermissionCheckerManager::class.java))
            .thenReturn(permissionCheckerManager)
        whenever(context.getSystemService(eq(Context.PERMISSION_CHECKER_SERVICE)))
            .thenReturn(permissionCheckerManager)

        hidManager = HidManager(context, service)
    }

    @Test
    @Throws(RemoteException::class)
    fun testGetDevices() {
        val infos = mutableListOf<HidDeviceInfo>()
        val info = HidDeviceInfo().apply {
            name = "hidraw0"
            vendorId = 0x1234
            productId = 0x5678
            physicalAddress = "1-1.2"
            uniqueId = "serial123"
            reportDescriptor = byteArrayOf(0x05, 0x01) // Dummy descriptor
            hidrawPath = "/dev/hidraw0"
        }
        infos.add(info)

        whenever(service.devices).thenReturn(infos)

        val devices = hidManager.devices

        assertThat(devices).isNotNull()
        assertThat(devices).hasSize(1)
        assertThat(devices[0].vendorId).isEqualTo(0x1234)
        assertThat(devices[0].productId).isEqualTo(0x5678)
        assertThat(devices[0].physicalAddress).isEqualTo("1-1.2")
        assertThat(devices[0].uniqueId).isEqualTo("serial123")
    }

    @Test
    @Throws(RemoteException::class)
    fun testGetDevices_NoPermission() {
        // Mock the service to throw SecurityException when permission is missing.
        whenever(service.devices).thenThrow(SecurityException("Permission denied"))

        assertThrows(SecurityException::class.java) { hidManager.devices }
    }

    @Test
    @UiThreadTest
    fun testGetDevices_MainThread_ThrowsException() {
        assertThrows(IllegalStateException::class.java) { hidManager.devices }
    }

    @Test
    fun testCanEnumerateDevices_Granted() {
        val attributionSource = mock(AttributionSource::class.java)
        val state = AttributionSourceState()
        whenever(attributionSource.asState()).thenReturn(state)
        whenever(context.attributionSource).thenReturn(attributionSource)
        whenever(
            permissionCheckerManager.checkPermission(
                eq(Manifest.permission.ACCESS_HID),
                eq(state),
                any(),
                anyBoolean(),
                anyBoolean(),
                anyBoolean(),
                anyInt()
            )
        ).thenReturn(PermissionChecker.PERMISSION_GRANTED)

        assertThat(hidManager.canEnumerateDevices()).isTrue()
    }

    @Test
    fun testCanEnumerateDevices_Denied() {
        val attributionSource = mock(AttributionSource::class.java)
        val state = AttributionSourceState()
        whenever(attributionSource.asState()).thenReturn(state)
        whenever(context.attributionSource).thenReturn(attributionSource)
        whenever(
            permissionCheckerManager.checkPermission(
                eq(Manifest.permission.ACCESS_HID),
                eq(state),
                any(),
                anyBoolean(),
                anyBoolean(),
                anyBoolean(),
                anyInt()
            )
        ).thenReturn(PermissionChecker.PERMISSION_HARD_DENIED)

        assertThat(hidManager.canEnumerateDevices()).isFalse()
    }
}

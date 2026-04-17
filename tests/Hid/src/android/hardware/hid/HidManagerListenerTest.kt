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

import android.content.Context
import android.os.RemoteException
import androidx.test.filters.SmallTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.concurrent.Executor

/**
 * Tests for [HidManager] listener registration and unregistration logic.
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class HidManagerListenerTest {

    private lateinit var context: Context
    private lateinit var service: IHidManager
    private lateinit var hidManager: HidManager
    private lateinit var listener: HidDeviceListener
    private val immediateExecutor = Executor { runnable -> runnable.run() }

    @Before
    fun setUp() {
        context = mock(Context::class.java)
        service = mock(IHidManager::class.java)
        listener = mock(HidDeviceListener::class.java)

        hidManager = spy(HidManager(context, service))
    }

    @Test
    @Throws(RemoteException::class)
    fun testRegisterListener_Success() {
        doReturn(true).`when`(hidManager).canEnumerateDevices()

        hidManager.registerListener(listener, immediateExecutor)

        // Verify the service was called to register the listener.
        verify(service).registerListener(any(IHidDeviceListener::class.java))
    }

    @Test
    @Throws(RemoteException::class)
    fun testRegisterListener_DispatchesExistingDevices() {
        doReturn(true).`when`(hidManager).canEnumerateDevices()

        val testInfo = createValidTestDeviceInfo()
        `when`(service.registerListener(any())).thenReturn(listOf(testInfo))

        hidManager.registerListener(listener, immediateExecutor)

        // Verify the listener received the callback for the existing device.
        verify(listener).onHidDeviceAdded(any(HidDevice::class.java))
    }

    @Test
    fun testRegisterListener_NoPermission_ThrowsException() {
        doReturn(false).`when`(hidManager).canEnumerateDevices()

        doThrow(SecurityException("Permission denied"))
            .`when`(service).registerListener(any())

        assertThrows(SecurityException::class.java) {
            hidManager.registerListener(listener, immediateExecutor)
        }

        try {
            verify(service).registerListener(any())
        } catch (e: RemoteException) {
            throw RuntimeException(e)
        }
    }

    @Test
    @Throws(RemoteException::class)
    fun testRegisterListener_Duplicate_IsIgnored() {
        doReturn(true).`when`(hidManager).canEnumerateDevices()

        hidManager.registerListener(listener, immediateExecutor)
        hidManager.registerListener(listener, immediateExecutor)

        // Verify the service was only called once due to internal map check.
        verify(service, times(1)).registerListener(any())
    }

    @Test
    @Throws(RemoteException::class)
    fun testUnregisterListener_Success() {
        doReturn(true).`when`(hidManager).canEnumerateDevices()

        hidManager.registerListener(listener, immediateExecutor)
        hidManager.unregisterListener(listener)

        // Verify the service was called to unregister.
        verify(service).unregisterListener(any())
    }

    @Test
    @Throws(RemoteException::class)
    fun testUnregisterListener_NotRegistered_IsIgnored() {
        hidManager.unregisterListener(listener)

        // Verify the service was never called because the listener wasn't in the internal map.
        verify(service, never()).unregisterListener(any())
    }

    @Test
    @Throws(RemoteException::class)
    fun testUnregisterListener_NoCallbacksAfterUnregister() {
        doReturn(true).`when`(hidManager).canEnumerateDevices()

        // Capture the internal delegate during registration.
        val delegateCaptor = ArgumentCaptor.forClass(IHidDeviceListener::class.java)
        hidManager.registerListener(listener, immediateExecutor)
        verify(service).registerListener(delegateCaptor.capture())
        val capturedDelegate = delegateCaptor.value

        hidManager.unregisterListener(listener)

        // Simulate a callback from the system service.
        val testInfo = createValidTestDeviceInfo()
        capturedDelegate.onHidDeviceAdded(testInfo)
        capturedDelegate.onHidDeviceRemoved(testInfo)

        verify(listener, never()).onHidDeviceAdded(any(HidDevice::class.java))
        verify(listener, never()).onHidDeviceRemoved(any(HidDevice::class.java))
    }

    private fun createValidTestDeviceInfo(): HidDeviceInfo {
        return HidDeviceInfo().apply {
            vendorId = 0x1234
            productId = 0x5678
            transport = HidDevice.TRANSPORT_USB
            physicalAddress = "usb-path"
            uniqueId = "unique-id"
            reportDescriptor = byteArrayOf(0x01)
            name = "Test Device"
            hidrawPath = "/dev/hidraw0"
        }
    }
}

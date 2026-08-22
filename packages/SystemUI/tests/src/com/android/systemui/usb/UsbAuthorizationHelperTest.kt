/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.usb

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Intent
import android.hardware.usb.IUsbManager
import android.hardware.usb.IUsbSerialReader
import android.hardware.usb.UsbAuthorizationStatus
import android.hardware.usb.UsbConfiguration
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.os.Parcelable
import android.provider.Settings
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.res.R
import com.android.systemui.util.settings.FakeGlobalSettings
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.Mockito.eq
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.KArgumentCaptor
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor

@RunWith(AndroidTestingRunner::class)
@TestableLooper.RunWithLooper
@SmallTest
class UsbAuthorizationHelperTest : SysuiTestCase() {
    companion object {
        const val MY_DEVICE_NAME = "foobar"
    }

    @Mock private lateinit var usbManager: IUsbManager
    @Mock private lateinit var broadcastDispatcher: BroadcastDispatcher
    @Mock private lateinit var alertUpdater: AlertUpdater
    @Mock private lateinit var parentActivity: Activity
    @Mock private lateinit var usbDevice1: UsbDevice
    @Mock private lateinit var usbDevice2: UsbDevice
    @Mock private lateinit var usbInterface1: UsbInterface
    @Mock private lateinit var usbInterface2: UsbInterface

    private val globalSettings = FakeGlobalSettings(StandardTestDispatcher())
    private lateinit var helper: UsbAuthorizationHelper

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)

        whenever(parentActivity.resources).thenReturn(context.resources)

        // Mock UsbDevices
        whenever(usbDevice1.deviceName).thenReturn("/dev/bus/usb/001/001")
        whenever(usbDevice1.productName).thenReturn("Mouse")
        whenever(usbDevice1.vendorId).thenReturn(0x1234)
        whenever(usbDevice1.productId).thenReturn(0x5678)

        whenever(usbDevice2.deviceName).thenReturn("/dev/bus/usb/001/002")
        whenever(usbDevice2.productName).thenReturn("Keyboard")

        globalSettings.putString(Settings.Global.DEVICE_NAME, MY_DEVICE_NAME)

        // Setup Helper
        helper =
            UsbAuthorizationHelper(
                context.resources,
                usbManager,
                globalSettings,
                broadcastDispatcher,
                alertUpdater,
                parentActivity,
            )
    }

    @Test
    fun testNewDeviceIntent_addsDevice() {
        val intent = createDeviceIntent(usbDevice1)
        helper.newDeviceIntent(intent)

        // Verify we registered receiver
        verify(broadcastDispatcher)
            .registerReceiver(
                anyOrNull(),
                anyOrNull(),
                anyOrNull(),
                anyOrNull(),
                anyInt(),
                anyOrNull(),
            )

        // Verify text getters
        assertEquals(context.getString(R.string.usb_authorization_title), helper.title)
        assertEquals(
            context.getString(R.string.usb_authorization_message, MY_DEVICE_NAME),
            helper.message,
        )
    }

    @Test
    fun testNewDeviceIntent_multipleDevices() {
        helper.newDeviceIntent(createDeviceIntent(usbDevice1))
        helper.newDeviceIntent(createDeviceIntent(usbDevice2))

        // Verify plural title and message
        assertEquals(context.getString(R.string.usb_authorization_title_multi), helper.title)
        assertEquals(
            context.getString(R.string.usb_authorization_message_multi, MY_DEVICE_NAME),
            helper.message,
        )
    }

    @Test
    fun testNewDeviceIntent_untrusted() {
        val intent = createDeviceIntent(usbDevice1)
        intent.putExtra(UsbAuthorizationHelper.EXTRA_UNTRUSTED, true)

        helper.newDeviceIntent(intent)

        assertEquals(
            context.getString(R.string.usb_authorization_message_untrusted, MY_DEVICE_NAME),
            helper.message,
        )

        // Add one more device and check strings.
        helper.newDeviceIntent(createDeviceIntent(usbDevice2))
        assertEquals(
            context.getString(R.string.usb_authorization_message_multi_untrusted, MY_DEVICE_NAME),
            helper.message,
        )
    }

    @Test
    fun testSendResponse_allow() {
        helper.newDeviceIntent(createDeviceIntent(usbDevice1))
        helper.sendResponse(UsbAuthorizationStatus.AUTHORIZED)

        verify(usbManager)
            .setAuthorizationResponse(
                eq(usbDevice1),
                eq(UsbAuthorizationStatus.AUTHORIZED),
                eq(true),
            )
    }

    @Test
    fun testSendResponse_deny() {
        helper.newDeviceIntent(createDeviceIntent(usbDevice1))
        helper.sendResponse(UsbAuthorizationStatus.DENIED)

        verify(usbManager)
            .setAuthorizationResponse(eq(usbDevice1), eq(UsbAuthorizationStatus.DENIED), eq(true))
    }

    @Test
    fun testComplete_implicitDeny() {
        helper.newDeviceIntent(createDeviceIntent(usbDevice1))

        // complete() called without sendResponse() previously called
        // Should default to DENY
        helper.complete()
        verify(usbManager)
            .setAuthorizationResponse(eq(usbDevice1), eq(UsbAuthorizationStatus.DENIED), eq(true))

        // We should unregister on complete
        verify(broadcastDispatcher).unregisterReceiver(anyOrNull())
    }

    @Test
    fun testComplete_alreadyResponded_doesNotRespondTwice() {
        helper.newDeviceIntent(createDeviceIntent(usbDevice1))

        // User explicitly allowed
        helper.sendResponse(UsbAuthorizationStatus.AUTHORIZED)

        // Activity stops
        helper.complete()

        // Verify we didn't call it again with DENIED
        verify(usbManager, never())
            .setAuthorizationResponse(anyOrNull(), eq(UsbAuthorizationStatus.DENIED), eq(true))
    }

    @Test
    fun testDetach_removesDeviceAndUpdates() {
        helper.newDeviceIntent(createDeviceIntent(usbDevice1))
        helper.newDeviceIntent(createDeviceIntent(usbDevice2))

        // Capture the receiver registered
        val captor: KArgumentCaptor<BroadcastReceiver> = argumentCaptor()
        verify(broadcastDispatcher)
            .registerReceiver(
                captor.capture(),
                anyOrNull(),
                anyOrNull(),
                anyOrNull(),
                anyInt(),
                anyOrNull(),
            )
        val receiver = captor.lastValue
        assertNotNull(receiver)

        // Simulate Detach of Device 1
        val detachIntent = Intent(UsbManager.ACTION_USB_DEVICE_DETACHED)
        detachIntent.putExtra(UsbManager.EXTRA_DEVICE, usbDevice1)
        receiver?.onReceive(context, detachIntent)

        // Should update alert because Device 2 is still there
        verify(alertUpdater).updateAlert()
        verify(parentActivity, never()).finish()
    }

    @Test
    fun testDetach_allDevices_finishesActivity() {
        helper.newDeviceIntent(createDeviceIntent(usbDevice1))

        val captor: KArgumentCaptor<BroadcastReceiver> = argumentCaptor()
        verify(broadcastDispatcher)
            .registerReceiver(
                captor.capture(),
                anyOrNull(),
                anyOrNull(),
                anyOrNull(),
                anyInt(),
                anyOrNull(),
            )

        val receiver = captor.lastValue
        assertNotNull(receiver)

        // Simulate Detach
        val detachIntent = Intent(UsbManager.ACTION_USB_DEVICE_DETACHED)
        detachIntent.putExtra(UsbManager.EXTRA_DEVICE, usbDevice1)
        receiver?.onReceive(context, detachIntent)

        // Should NOT update alert, but finish activity
        verify(alertUpdater, never()).updateAlert()
        verify(parentActivity).finish()
    }

    @Test
    fun testDetach_viaNewIntentAndFinish() {
        helper.newDeviceIntent(createDeviceIntent(usbDevice1))
        helper.newDeviceIntent(createDeviceIntent(usbDevice2))

        // First detach usbDevice1
        val intent1 = createDeviceIntent(usbDevice1)
        intent1.putExtra(UsbAuthorizationHelper.EXTRA_DEVICE_DETACH, true)
        helper.newDeviceIntent(intent1)

        // Should update alert because Device 2 is still there
        verify(alertUpdater).updateAlert()
        verify(parentActivity, never()).finish()

        // Then detach usbDevice2
        val intent2 = createDeviceIntent(usbDevice2)
        intent2.putExtra(UsbAuthorizationHelper.EXTRA_DEVICE_DETACH, true)
        helper.newDeviceIntent(intent2)

        // We should have finished the activity since we have no more devices.
        verify(parentActivity).finish()
    }

    @Test
    fun testUnknownDeviceName_handlesGracefully() {
        whenever(usbDevice1.productName).thenReturn(null)

        helper.newDeviceIntent(createDeviceIntent(usbDevice1))

        val name = helper.getProductNameString(usbDevice1)

        // Should return formatted string with vendor/product ID
        val expected =
            context.getString(
                R.string.usb_authorization_unknown_device,
                usbDevice1.vendorId,
                usbDevice1.productId,
            )
        assertEquals(expected, name)
    }

    @Test
    fun testNewDeviceIntent_savesKnownInterfaces() {
        whenever(usbDevice1.interfaceCount).thenReturn(2)
        whenever(usbDevice1.getInterface(0)).thenReturn(usbInterface1)
        whenever(usbDevice1.getInterface(1)).thenReturn(usbInterface2)

        // Mock Interface 1: Audio (01:*:*)
        whenever(usbInterface1.interfaceClass).thenReturn(0x01)

        // Mock Interface 2: HID Keyboard (03:*:01)
        whenever(usbInterface2.interfaceClass).thenReturn(0x03)
        whenever(usbInterface2.interfaceSubclass).thenReturn(0x01)
        whenever(usbInterface2.interfaceProtocol).thenReturn(0x01)

        helper.newDeviceIntent(createDeviceIntent(usbDevice1))

        val knownInterfaces = helper.getKnownInterfacesForDevice(usbDevice1)
        assertNotNull(knownInterfaces)
        assertEquals(2, knownInterfaces?.size)
        assertTrue(knownInterfaces?.contains(KnownInterfaceType.AUDIO) == true)
        assertTrue(knownInterfaces?.contains(KnownInterfaceType.KEYBOARD) == true)
    }

    @Test
    fun testGetDeviceDescription_mouse() {
        whenever(usbDevice1.deviceClass).thenReturn(0)
        whenever(usbDevice1.interfaceCount).thenReturn(1)
        whenever(usbDevice1.getInterface(0)).thenReturn(usbInterface1)
        whenever(usbInterface1.interfaceClass).thenReturn(3) // HID
        whenever(usbInterface1.interfaceSubclass).thenReturn(1) // Boot Interface
        whenever(usbInterface1.interfaceProtocol).thenReturn(2) // Mouse

        helper.newDeviceIntent(createDeviceIntent(usbDevice1))

        val description = helper.getDeviceDescription(usbDevice1)
        assertEquals(UsbIconType.MOUSE, description.iconType)
        assertEquals(R.string.usb_known_interface_mouse, description.supportingTextResId)
    }

    @Test
    fun testGetDeviceDescription_keyboard() {
        whenever(usbDevice1.deviceClass).thenReturn(0)
        whenever(usbDevice1.interfaceCount).thenReturn(1)
        whenever(usbDevice1.getInterface(0)).thenReturn(usbInterface1)
        whenever(usbInterface1.interfaceClass).thenReturn(3) // HID
        whenever(usbInterface1.interfaceSubclass).thenReturn(1) // Boot Interface
        whenever(usbInterface1.interfaceProtocol).thenReturn(1) // Keyboard

        helper.newDeviceIntent(createDeviceIntent(usbDevice1))

        val description = helper.getDeviceDescription(usbDevice1)
        assertEquals(UsbIconType.KEYBOARD, description.iconType)
        assertEquals(R.string.usb_known_interface_keyboard, description.supportingTextResId)
    }

    @Test
    fun testGetDeviceDescription_composite() {
        whenever(usbDevice1.deviceClass).thenReturn(0)
        whenever(usbDevice1.interfaceCount).thenReturn(2)
        whenever(usbDevice1.getInterface(0)).thenReturn(usbInterface1)
        whenever(usbDevice1.getInterface(1)).thenReturn(usbInterface2)

        whenever(usbInterface1.interfaceClass).thenReturn(3) // HID
        whenever(usbInterface1.interfaceSubclass).thenReturn(1)
        whenever(usbInterface1.interfaceProtocol).thenReturn(2) // Mouse

        whenever(usbInterface2.interfaceClass).thenReturn(3) // HID
        whenever(usbInterface2.interfaceSubclass).thenReturn(1)
        whenever(usbInterface2.interfaceProtocol).thenReturn(1) // Keyboard

        helper.newDeviceIntent(createDeviceIntent(usbDevice1))

        val description = helper.getDeviceDescription(usbDevice1)
        assertEquals(UsbIconType.GENERIC_USB, description.iconType)
        assertEquals(R.string.usb_known_interface_composite, description.supportingTextResId)
    }

    @Test
    fun testGetDeviceDescription_deviceClassStorage() {
        whenever(usbDevice1.deviceClass).thenReturn(0x08) // Storage
        whenever(usbDevice1.interfaceCount).thenReturn(0)

        helper.newDeviceIntent(createDeviceIntent(usbDevice1))

        val description = helper.getDeviceDescription(usbDevice1)
        assertEquals(UsbIconType.GENERIC_USB, description.iconType)
        assertEquals(R.string.usb_known_interface_storage, description.supportingTextResId)
    }

    @Test
    fun testGetDeviceDescription_interfaceClassStorage() {
        whenever(usbDevice1.deviceClass).thenReturn(0)
        whenever(usbDevice1.interfaceCount).thenReturn(1)
        whenever(usbDevice1.getInterface(0)).thenReturn(usbInterface1)
        whenever(usbInterface1.interfaceClass).thenReturn(0x08) // Storage

        helper.newDeviceIntent(createDeviceIntent(usbDevice1))

        val description = helper.getDeviceDescription(usbDevice1)
        assertEquals(UsbIconType.STORAGE, description.iconType)
        assertEquals(R.string.usb_known_interface_storage, description.supportingTextResId)
    }

    @Test
    fun testSaveAndRestoreState() {
        val serialReader =
            object : IUsbSerialReader.Stub() {
                override fun getSerial(packageName: String): String {
                    return "123456"
                }
            }

        val usbInterface1 = UsbInterface(0, 0, "audio_if", 0x01, 0, 0)
        usbInterface1.setEndpoints(emptyArray<Parcelable>())

        val usbInterface2 = UsbInterface(1, 0, "hid_if", 0x03, 0x01, 0x01) // Keyboard
        usbInterface2.setEndpoints(emptyArray<Parcelable>())

        val config = UsbConfiguration(0, "config1", 0, 0)
        config.setInterfaces(arrayOf(usbInterface1, usbInterface2))

        val realDevice =
            UsbDevice.Builder(
                    "device1",
                    123, // vendor
                    456, // product
                    0, // class
                    0, // subclass
                    0, // protocol
                    "mfg",
                    "prod",
                    "1.0",
                    arrayOf(config),
                    "123456", // serial
                    false, // audio playback
                    false, // audio capture
                    false, // midi
                    false, // video playback
                    false, // video capture
                )
                .build(serialReader)

        val intent = createDeviceIntent(realDevice)
        intent.putExtra(UsbAuthorizationHelper.EXTRA_UNTRUSTED, true)
        helper.newDeviceIntent(intent)

        // Verify initial state
        assertTrue(helper.isUntrusted)
        val initialDevices = helper.devices
        assertEquals(1, initialDevices.size)
        val initialKnownInterfaces = helper.getKnownInterfacesForDevice(realDevice)
        assertEquals(2, initialKnownInterfaces?.size)

        // Save state
        val bundle = Bundle()
        helper.saveState(bundle)

        // Create a new helper instance
        val newHelper =
            UsbAuthorizationHelper(
                context.resources,
                usbManager,
                globalSettings,
                broadcastDispatcher,
                alertUpdater,
                parentActivity,
            )

        // Restore state
        newHelper.restoreState(bundle)

        // Verify restored state
        assertTrue(newHelper.isUntrusted)
        val restoredDevices = newHelper.devices
        assertEquals(1, restoredDevices.size)
        assertEquals(realDevice.deviceName, restoredDevices[0].deviceName)

        val restoredKnownInterfaces = newHelper.getKnownInterfacesForDevice(restoredDevices[0])
        assertNotNull(restoredKnownInterfaces)
        assertEquals(2, restoredKnownInterfaces?.size)
        assertTrue(restoredKnownInterfaces?.contains(KnownInterfaceType.AUDIO) == true)
        assertTrue(restoredKnownInterfaces?.contains(KnownInterfaceType.KEYBOARD) == true)
    }

    private fun createDeviceIntent(device: UsbDevice): Intent {
        val intent = Intent()
        intent.putExtra(UsbManager.EXTRA_DEVICE, device)
        return intent
    }
}

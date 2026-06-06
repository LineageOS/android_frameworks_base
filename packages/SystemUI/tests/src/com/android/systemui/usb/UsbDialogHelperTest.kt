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
 * limitations under the License
 */

package com.android.systemui.usb

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.hardware.usb.flags.Flags.FLAG_ENABLE_PERSISTENT_USB_DEVICE_PERMISSIONS
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import java.lang.AutoCloseable
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever

/** UsbDialogHelperTest */
@RunWith(AndroidJUnit4::class)
@SmallTest
class UsbDialogHelperTest : SysuiTestCase() {
    companion object {
        private const val EXTRA_PACKAGE: String = "com.android.systemui"
        private const val EXTRA_PACKAGE_LABEL: String = "System UI"
        private const val EXTRA_UID: Int = 1
    }

    @Mock private lateinit var usbDevice: UsbDevice
    @Mock private lateinit var usbAccessory: UsbAccessory

    private lateinit var openMocks: AutoCloseable

    private fun createUsbDialogHelper(
        usbDevice: UsbDevice? = null,
        usbAccessory: UsbAccessory? = null,
    ): UsbDialogHelper {
        val intent =
            Intent().apply {
                putExtra(UsbManager.EXTRA_DEVICE, usbDevice)
                putExtra(UsbManager.EXTRA_ACCESSORY, usbAccessory)
                putExtra(UsbManager.EXTRA_PACKAGE, EXTRA_PACKAGE)
                putExtra(Intent.EXTRA_UID, EXTRA_UID)
            }

        return UsbDialogHelper(mContext, intent)
    }

    @Before
    fun setUp() {
        openMocks = MockitoAnnotations.openMocks(this)

        val packageManager = spy(mContext.packageManager)
        val appInfo = mock<ApplicationInfo>()
        whenever(packageManager.getApplicationInfo(eq(EXTRA_PACKAGE), anyInt())).thenReturn(appInfo)
        whenever(appInfo.loadSafeLabel(eq(packageManager), anyFloat(), anyInt()))
            .thenReturn(EXTRA_PACKAGE_LABEL)

        mContext.setMockPackageManager(packageManager)
    }

    @After
    fun tearDown() {
        openMocks.close()
    }

    @Test
    fun testGetDeviceDescriptionUsbDeviceWithProductName() {
        val usbDeviceProductName = "UsbProductName"

        whenever(usbDevice.productName).thenReturn(usbDeviceProductName)

        val usbDialogHelper = createUsbDialogHelper(usbDevice = usbDevice)
        assertThat(usbDialogHelper.deviceDescription).isEqualTo(usbDeviceProductName)
    }

    @Test
    @DisableFlags(FLAG_ENABLE_PERSISTENT_USB_DEVICE_PERMISSIONS)
    fun testGetDeviceDescriptionUsbDeviceWithDeviceName() {
        val usbDeviceName = "UsbDeviceName"

        whenever(usbDevice.productName).thenReturn(null)
        whenever(usbDevice.deviceName).thenReturn(usbDeviceName)

        val usbDialogHelper = createUsbDialogHelper(usbDevice = usbDevice)
        assertThat(usbDialogHelper.deviceDescription).isEqualTo(usbDeviceName)
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PERSISTENT_USB_DEVICE_PERMISSIONS)
    fun testGetDeviceDescriptionUsbDeviceWithManufacturerName() {
        val usbDeviceManufacturerName = "UsbManufacturerName"

        whenever(usbDevice.productName).thenReturn(null)
        whenever(usbDevice.manufacturerName).thenReturn(usbDeviceManufacturerName)

        val expectedDescription =
            mContext.getString(
                R.string.usb_device_name_unknown_with_manufacturer_name,
                usbDeviceManufacturerName,
            )

        val usbDialogHelper = createUsbDialogHelper(usbDevice = usbDevice)
        assertThat(usbDialogHelper.deviceDescription).isEqualTo(expectedDescription)
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PERSISTENT_USB_DEVICE_PERMISSIONS)
    fun testGetDeviceDescriptionUsbDeviceWithVendorAndProductId() {
        val usbDeviceVendorId = 10 // 0x000A
        val usbDeviceProductId = 11 // 0x000B

        whenever(usbDevice.productName).thenReturn(null)
        whenever(usbDevice.manufacturerName).thenReturn(null)
        whenever(usbDevice.vendorId).thenReturn(usbDeviceVendorId)
        whenever(usbDevice.productId).thenReturn(usbDeviceProductId)

        val expectedDescription =
            mContext.getString(
                R.string.usb_device_name_unknown_with_vendor_id_and_product_id,
                usbDeviceVendorId,
                usbDeviceProductId,
            )

        val usbDialogHelper = createUsbDialogHelper(usbDevice = usbDevice)
        assertThat(usbDialogHelper.deviceDescription).isEqualTo(expectedDescription)
        assertThat(usbDialogHelper.deviceDescription).contains("[000A:000B]")
    }

    @Test
    fun testGetDeviceDescriptionUsbAccessoryWithDescription() {
        val usbAccessoryDescription = "UsbAccessoryDescription"

        whenever(usbAccessory.description).thenReturn(usbAccessoryDescription)

        val usbDialogHelper = createUsbDialogHelper(usbAccessory = usbAccessory)
        assertThat(usbDialogHelper.deviceDescription).isEqualTo(usbAccessoryDescription)
    }

    @Test
    fun testGetDeviceDescriptionUsbAccessoryWithManufacturerAndModel() {
        val usbAccessoryManufacturer = "UsbAccessoryManufacturer"
        val usbAccessoryModel = "UsbAccessoryModel"

        whenever(usbAccessory.description).thenReturn(null)
        whenever(usbAccessory.manufacturer).thenReturn(usbAccessoryManufacturer)
        whenever(usbAccessory.model).thenReturn(usbAccessoryModel)

        val expectedDescription = "$usbAccessoryManufacturer $usbAccessoryModel"

        val usbDialogHelper = createUsbDialogHelper(usbAccessory = usbAccessory)
        assertThat(usbDialogHelper.deviceDescription).isEqualTo(expectedDescription)
    }
}

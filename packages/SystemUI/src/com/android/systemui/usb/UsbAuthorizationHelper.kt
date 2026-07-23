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
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.hardware.usb.IUsbManager
import android.hardware.usb.UsbAuthorizationStatus
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.os.RemoteException
import android.provider.Settings
import android.util.ArrayMap
import android.util.ArraySet
import android.util.Log
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.res.R
import com.android.systemui.util.settings.GlobalSettings
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/** Helper class for {@link UsbAuthorizationActivity}. */
class UsbAuthorizationHelper
@AssistedInject
constructor(
    @Main private val resources: Resources,
    private val usbService: IUsbManager?,
    private val settings: GlobalSettings,
    private val broadcastDispatcher: BroadcastDispatcher,
    @Assisted private val updater: AlertUpdater,
    @Assisted private val parentActivity: Activity,
) {
    companion object {
        // Constant string for untrusted field in intent
        const val EXTRA_UNTRUSTED = "untrusted"
        const val EXTRA_DEVICE_DETACH = "detached"
        private val TAG = UsbAuthorizationHelper::class.java.simpleName

        private const val HID_SUBCLASS_BOOT_INTERFACE = 0x01
        private const val HID_PROTOCOL_KEYBOARD = 0x01
        private const val HID_PROTOCOL_MOUSE = 0x02
    }

    // Devices that need to be authorized, along with their known interfaces
    private val pendingDevices = ArrayMap<String, Pair<UsbDevice, ArraySet<KnownInterfaceType>>>()

    // Name of the current host (or model name as back-up)
    val hostDeviceName: String

    val devices: List<UsbDevice>
        get() = pendingDevices.values.map { it.first }

    fun getKnownInterfacesForDevice(device: UsbDevice): Set<KnownInterfaceType>? {
        return pendingDevices[device.deviceName]?.second
    }

    val isUntrusted: Boolean
        get() = untrusted

    // Not untrusted until we receive at least one untrusted intent
    private var untrusted = false

    // Listen to device detached broadcasts.
    private var detachReceiver: UsbDetachReceiver? = null

    // Did we finish sending responses for all pending devices?
    private var responseSent = false

    @AssistedFactory
    interface Factory {
        fun create(updater: AlertUpdater, parentActivity: Activity): UsbAuthorizationHelper
    }

    init {
        hostDeviceName = settings.getString(Settings.Global.DEVICE_NAME) ?: android.os.Build.MODEL
    }

    // Broadcast receiver to listen for USB detach events.
    inner class UsbDetachReceiver : BroadcastReceiver() {
        fun register() {
            val filter = IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED)
            broadcastDispatcher.registerReceiver(this, filter)
        }

        override fun onReceive(context: Context, intent: Intent) {
            handleDetachBroadcasts(intent)
        }
    }

    fun handleDetachBroadcasts(intent: Intent) {
        // We only handle USB device detached intents.
        val action = intent.action
        if (UsbManager.ACTION_USB_DEVICE_DETACHED != action) {
            return
        }

        val device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        if (device == null) {
            return
        }

        detachDeviceAndUpdate(device)
    }

    fun detachDeviceAndUpdate(device: UsbDevice) {
        val removed = pendingDevices.remove(device.deviceName)

        // If we removed anything, update the alert (if any items are remaining).
        if (removed != null) {
            Log.d(
                TAG,
                "Detach device: " + device.deviceName + ", remaining = " + pendingDevices.size,
            )
            if (pendingDevices.size > 0) {
                updater.updateAlert()
            }
        }

        // It's possible for the very first intent to be a detach so finish the activity immediately
        // if there are no pending devices.
        if (pendingDevices.size == 0) {
            parentActivity.finish()
        }
    }

    fun getProductNameString(device: UsbDevice): String {
        val name = device.productName
        if (name.isNullOrBlank()) {
            return resources.getString(
                R.string.usb_authorization_unknown_device,
                device.vendorId,
                device.productId,
            )
        }
        return name
    }

    val title: String
        get() {
            return resources.getString(
                if (pendingDevices.size > 1) R.string.usb_authorization_title_multi
                else R.string.usb_authorization_title
            )
        }

    val message: String
        get() {
            return if (untrusted) {
                if (pendingDevices.size > 1) {
                    resources.getString(
                        R.string.usb_authorization_message_multi_untrusted,
                        hostDeviceName,
                    )
                } else {
                    resources.getString(
                        R.string.usb_authorization_message_untrusted,
                        hostDeviceName,
                    )
                }
            } else {
                if (pendingDevices.size > 1) {
                    resources.getString(R.string.usb_authorization_message_multi, hostDeviceName)
                } else {
                    resources.getString(R.string.usb_authorization_message, hostDeviceName)
                }
            }
        }

    // Add new device to pending list or throw an exception if the device is missing from the
    // intent.
    fun newDeviceIntent(intent: Intent) {
        val device: UsbDevice =
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                ?: throw IllegalStateException("Device missing from intent")

        // If we didn't get untrusted extra, assume it's false. The "untrusted" extra is used
        // to indicate that we are asking for a device to be allowed ahead of a user unlock or
        // login.
        //
        // If we have any untrusted intents, the entire dialog becomes untrusted.
        val extra_untrusted: Boolean = intent.getBooleanExtra(EXTRA_UNTRUSTED, false)
        untrusted = untrusted || extra_untrusted

        val detached: Boolean = intent.getBooleanExtra(EXTRA_DEVICE_DETACH, false)

        if (detached) {
            detachDeviceAndUpdate(device)
        } else {
            // Add new device to be authorized when we press allow.
            pendingDevices.put(device.deviceName, Pair(device, getKnownInterfaces(device)))

            if (detachReceiver == null) {
                detachReceiver = UsbDetachReceiver()
                detachReceiver?.register()
            }

            Log.d(
                TAG,
                "New device added: " + device.deviceName + ", untrusted = " + extra_untrusted,
            )
        }
    }

    fun complete() {
        if (!responseSent) {
            sendResponse(UsbAuthorizationStatus.DENIED)
        }

        detachReceiver?.let {
            broadcastDispatcher.unregisterReceiver(it)
            detachReceiver = null
        }
    }

    fun sendResponse(status: Int) {
        pendingDevices.forEach { _, pair -> setAuthorizationResponse(pair.first, status) }
        responseSent = true
    }

    private fun setAuthorizationResponse(device: UsbDevice, authorizationStatus: Int) {
        Log.d(TAG, "Sending response for " + device.deviceName + " = " + authorizationStatus)
        try {
            usbService?.setAuthorizationResponse(
                device,
                authorizationStatus,
                /* isPersistent= */ true,
            )
        } catch (e: RemoteException) {
            Log.e(TAG, "IUsbService connection failed", e)
        }
    }

    private fun getKnownInterfaces(device: UsbDevice): ArraySet<KnownInterfaceType> {
        val knownTypes = ArraySet<KnownInterfaceType>()
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            val clazz = iface.interfaceClass
            val subclass = iface.interfaceSubclass
            val protocol = iface.interfaceProtocol

            when (clazz) {
                0x01 -> knownTypes.add(KnownInterfaceType.AUDIO)
                0x03 -> {
                    if (subclass == HID_SUBCLASS_BOOT_INTERFACE) {
                        if (protocol == HID_PROTOCOL_KEYBOARD) {
                            knownTypes.add(KnownInterfaceType.KEYBOARD)
                        } else if (protocol == HID_PROTOCOL_MOUSE) {
                            knownTypes.add(KnownInterfaceType.MOUSE)
                        }
                    }
                }
                0x07 -> knownTypes.add(KnownInterfaceType.PRINTER)
                0x08 -> knownTypes.add(KnownInterfaceType.STORAGE)
                0x0e -> knownTypes.add(KnownInterfaceType.WEBCAM)
            }
        }
        return knownTypes
    }

    fun getDeviceDescription(device: UsbDevice): DeviceDescription {
        val knownInterfaces = getKnownInterfacesForDevice(device) ?: emptySet()
        val deviceClass = device.deviceClass

        // When device class is 0, we generally depend on the interfaces to describe the device. If
        // there is a single known interface or interface class, we use it directly. Otherwise, it
        // is considered a composite device.
        //
        // If we have a non-zero device class, we prefer to use a single known interface type if one
        // exists or use the class type for the device.
        if (knownInterfaces.size == 1) {
            val type = knownInterfaces.first()
            return DeviceDescription(
                getIconForKnownInterface(type),
                getStringForKnownInterface(type),
            )
        } else if (deviceClass == 0 && device.interfaceCount == 1) {
            val ifaceClass = device.getInterface(0).interfaceClass
            return DeviceDescription(UsbIconType.GENERIC_USB, getUsbClassNameResId(ifaceClass))
        } else if (deviceClass == 0 && device.interfaceCount > 1) {
            return DeviceDescription(
                UsbIconType.GENERIC_USB,
                R.string.usb_known_interface_composite,
            )
        } else {
            return DeviceDescription(UsbIconType.GENERIC_USB, getUsbClassNameResId(deviceClass))
        }
    }

    private fun getIconForKnownInterface(type: KnownInterfaceType): UsbIconType {
        return when (type) {
            KnownInterfaceType.AUDIO -> UsbIconType.AUDIO
            KnownInterfaceType.KEYBOARD -> UsbIconType.KEYBOARD
            KnownInterfaceType.MOUSE -> UsbIconType.MOUSE
            KnownInterfaceType.PRINTER -> UsbIconType.PRINTER
            KnownInterfaceType.STORAGE -> UsbIconType.STORAGE
            KnownInterfaceType.WEBCAM -> UsbIconType.WEBCAM
        }
    }

    private fun getStringForKnownInterface(type: KnownInterfaceType): Int {
        return when (type) {
            KnownInterfaceType.AUDIO -> R.string.usb_known_interface_audio
            KnownInterfaceType.KEYBOARD -> R.string.usb_known_interface_keyboard
            KnownInterfaceType.MOUSE -> R.string.usb_known_interface_mouse
            KnownInterfaceType.PRINTER -> R.string.usb_known_interface_printer
            KnownInterfaceType.STORAGE -> R.string.usb_known_interface_storage
            KnownInterfaceType.WEBCAM -> R.string.usb_known_interface_webcam
        }
    }

    private fun getUsbClassNameResId(classId: Int): Int {
        return when (classId) {
            0x01 -> R.string.usb_known_interface_audio
            0x02 -> R.string.usb_known_interface_communications
            0x03 -> R.string.usb_known_interface_hid
            0x05 -> R.string.usb_known_interface_physical
            0x06 -> R.string.usb_known_interface_image
            0x07 -> R.string.usb_known_interface_printer
            0x08 -> R.string.usb_known_interface_storage
            0x09 -> R.string.usb_known_interface_hub
            0x0a -> R.string.usb_known_interface_cdc_data
            0x0b -> R.string.usb_known_interface_smart_card
            0x0d -> R.string.usb_known_interface_content_security
            0x0e -> R.string.usb_known_interface_video
            0x0f -> R.string.usb_known_interface_personal_healthcare
            0x10 -> R.string.usb_known_interface_audio_video
            0x11 -> R.string.usb_known_interface_billboard
            0x12 -> R.string.usb_known_interface_type_c_bridge
            0x3c -> R.string.usb_known_interface_i3c
            0xdc -> R.string.usb_known_interface_diagnostic
            0xe0 -> R.string.usb_known_interface_wireless_controller
            0xef -> R.string.usb_known_interface_miscellaneous
            0xfe -> R.string.usb_known_interface_application_specific
            0xff -> R.string.usb_known_interface_vendor_specific
            else -> R.string.usb_known_interface_generic
        }
    }

    fun saveState(outState: Bundle) {
        outState.putBoolean("untrusted", untrusted)
        val devicesList = ArrayList(pendingDevices.values.map { it.first })
        outState.putParcelableArrayList("devices", devicesList)
    }

    fun restoreState(savedState: Bundle) {
        untrusted = savedState.getBoolean("untrusted", false)
        val restoredDevices = savedState.getParcelableArrayList("devices", UsbDevice::class.java)
        if (restoredDevices != null) {
            pendingDevices.clear()
            restoredDevices.forEach { device ->
                val knownInterfaces = getKnownInterfaces(device)
                pendingDevices[device.deviceName] = Pair(device, knownInterfaces)
            }
        }
        updater.updateAlert()
    }
}

enum class KnownInterfaceType {
    AUDIO,
    KEYBOARD,
    MOUSE,
    PRINTER,
    STORAGE,
    WEBCAM,
}

enum class UsbIconType {
    AUDIO,
    KEYBOARD,
    MOUSE,
    PRINTER,
    STORAGE,
    WEBCAM,
    GENERIC_USB,
}

data class DeviceDescription(val iconType: UsbIconType, val supportingTextResId: Int)

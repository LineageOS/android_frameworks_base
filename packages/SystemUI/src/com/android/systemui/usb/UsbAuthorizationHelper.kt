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
import android.os.RemoteException
import android.provider.Settings
import android.util.ArrayMap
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
    }

    // Devices that need to be authorized
    private val pendingDevices = ArrayMap<String, UsbDevice>()

    // Name of the current host (or model name as back-up)
    val hostDeviceName: String

    val devices: List<UsbDevice>
        get() = pendingDevices.values.toList()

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
            pendingDevices.put(device.deviceName, device)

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
        pendingDevices.forEach { _, device -> setAuthorizationResponse(device, status) }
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
}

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

package com.android.systemui.hid

import android.hardware.hid.HidDevice
import android.hardware.hid.HidPermissionResult
import android.hardware.hid.IHidPermissionCallback
import android.os.Bundle
import android.os.RemoteException
import android.util.Log
import android.view.LayoutInflater
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import com.android.internal.app.AlertActivity
import com.android.systemui.res.R

/** Dialog shown when a package requests access to a HID device. */
class HidPermissionActivity : AlertActivity() {
    private var mCallback: IHidPermissionCallback? = null
    private var mCallbackSent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!com.android.hardware.input.Flags.hidApi()) {
            Log.w(TAG, "HID API feature flag is disabled. Ignoring permission request.")
            finish()
            return
        }

        if (launchedFromUid != android.os.Process.SYSTEM_UID) {
            Log.w(TAG, "Caller UID $launchedFromUid is not SYSTEM_UID. Failing early.")
            finish()
            return
        }

        val appName = intent.getStringExtra(EXTRA_APP_NAME)
        val deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME)
        val transport = intent.getIntExtra(EXTRA_TRANSPORT, HidDevice.TRANSPORT_UNKNOWN)

        if (appName.isNullOrEmpty() || deviceName.isNullOrEmpty()) {
            Log.w(TAG, "Missing required inputs (app name or device name). Failing early.")
            finish()
            return
        }

        val bundle = intent.getBundleExtra(EXTRA_BINDER_BUNDLE)
        val callbackBinder = bundle?.getBinder(EXTRA_CALLBACK)
        mCallback = IHidPermissionCallback.Stub.asInterface(callbackBinder)

        if (mCallback == null) {
            Log.w(TAG, "Missing required callback. Failing early.")
            finish()
            return
        }

        // Inflate custom USB-like dialog layout
        val view = LayoutInflater.from(this).inflate(R.layout.hid_permission_dialog, null)

        // Bind header icon based on transport type
        val iconView = view.findViewById<ImageView>(R.id.hid_device_dialog_icon)
        when (transport) {
            HidDevice.TRANSPORT_USB ->
                iconView.setImageResource(com.android.internal.R.drawable.ic_usb_48dp)
            HidDevice.TRANSPORT_BLUETOOTH ->
                iconView.setImageResource(com.android.internal.R.drawable.ic_settings_bluetooth)
            else -> iconView.setImageResource(com.android.internal.R.drawable.ic_perm_device_info)
        }

        // Bind header title containing AppName
        val titleView = view.findViewById<TextView>(R.id.hid_device_dialog_title)
        titleView?.text = getString(R.string.hid_permission_dialog_title, appName)
        titleView?.isAccessibilityHeading = true

        // Bind sub-title message containing AppName and direct access warnings
        val messageView = view.findViewById<TextView>(R.id.hid_device_dialog_message)
        messageView.text = getString(R.string.hid_permission_dialog_message, appName)

        // Bind device name to the custom white-background card
        val deviceNameView = view.findViewById<TextView>(R.id.device_name)
        deviceNameView.text = deviceName

        // Setup click listeners for the three platform buttons
        val alwaysAllowButton =
            view.findViewById<Button>(R.id.hid_device_dialog_always_allow_button)
        alwaysAllowButton.setOnClickListener {
            sendPermissionDialogResponse(HidPermissionResult.GRANTED_ALWAYS)
            finish()
        }

        val allowOnceButton =
            view.findViewById<Button>(R.id.hid_device_dialog_allow_only_this_time_button)
        allowOnceButton.setOnClickListener {
            sendPermissionDialogResponse(HidPermissionResult.GRANTED_ONCE)
            finish()
        }

        val denyButton = view.findViewById<Button>(R.id.hid_device_dialog_deny_button)
        denyButton.setOnClickListener {
            sendPermissionDialogResponse(HidPermissionResult.DENIED)
            finish()
        }

        val ap = mAlertParams
        ap.mView = view

        setupAlert()
    }

    private fun sendPermissionDialogResponse(result: Int) {
        if (mCallbackSent) return
        mCallbackSent = true

        mCallback?.let { callback ->
            try {
                callback.onPermissionResult(result)
            } catch (e: RemoteException) {
                Log.e(TAG, "Failed to deliver permission result: $result", e)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Only send fallback denial if the user is actually dismissing the activity
        if (isFinishing) {
            sendPermissionDialogResponse(HidPermissionResult.DENIED)
        }
    }

    companion object {
        private const val TAG = "HidPermissionActivity"
        const val EXTRA_APP_NAME = "extra_app_name"
        const val EXTRA_DEVICE_NAME = "extra_device_name"
        const val EXTRA_TRANSPORT = "extra_transport"
        const val EXTRA_BINDER_BUNDLE = "extra_binder_bundle"
        const val EXTRA_CALLBACK = "extra_callback"
    }
}

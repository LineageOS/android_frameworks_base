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
import android.content.Intent
import android.hardware.usb.UsbAuthorizationStatus
import android.hardware.usb.UsbDevice
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.compose.PlatformButton
import com.android.compose.PlatformOutlinedButton
import com.android.compose.dialog.AlertDialogContent
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.create
import javax.inject.Inject

interface AlertUpdater {
    // Updates the contents of the alert
    fun updateAlert()
}

/**
 * Dialog shown when the system requires authorization of a specific USB device.
 *
 * Class is kept open for ease of testing.
 */
open class UsbAuthorizationActivity
@Inject
constructor(
    private val factory: UsbAuthorizationHelper.Factory,
    private val dialogFactory: SystemUIDialogFactory,
) : Activity(), AlertUpdater {

    // Helper for this activity. Can be null until created with create Intent.
    private var helper: UsbAuthorizationHelper? = null

    private val items = mutableStateListOf<UsbDevice>()
    private var titleText by mutableStateOf("")
    private var messageText by mutableStateOf("")
    private var sysDialog: SystemUIDialog? = null

    override fun updateAlert() {
        items.clear()
        helper?.let {
            items.addAll(it.devices)
            titleText = it.title
            messageText = it.message
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overridePendingTransition(0, 0)
        setShowWhenLocked(true)

        // Helps avoid unnecessary transition animations
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)

        try {
            helper = factory.create(this, this)
            helper?.newDeviceIntent(intent)
            updateAlert()
            showDialog()
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Failed to create activity with intent: ", e)
            helper = null
            finish()
        }
    }

    private fun showDialog() {
        if (sysDialog != null) return

        sysDialog =
            dialogFactory.create(
                context = this,
                theme = R.style.Theme_Usb_Dialog,
                dismissOnDeviceLock = false,
                refreshBackgroundOnThemeChange = true,
                dialogDelegate =
                    object : com.android.systemui.statusbar.phone.DialogDelegate<SystemUIDialog> {
                        override fun onCreate(dialog: SystemUIDialog, savedInstanceState: Bundle?) {
                            super.onCreate(dialog, savedInstanceState)
                            dialog.window?.addSystemFlags(
                                WindowManager.LayoutParams
                                    .SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS
                            )
                        }

                        override fun beforeDismiss(dialog: SystemUIDialog) {
                            // Dismissing the dialog should usually finish the activity. The
                            // exception is when the activity is torn down first (i.e. configuration
                            // change). Check for that condition (dialog is not null) before
                            // finishing.
                            sysDialog?.let { finish() }
                        }

                        override fun getWidth(dialog: SystemUIDialog): Int {
                            return ViewGroup.LayoutParams.WRAP_CONTENT
                        }
                    },
            ) { dialog ->
                AlertDialogContent(
                    modifier = Modifier.widthIn(min = 356.dp, max = 520.dp).heightIn(max = 488.dp),
                    scrollable = false,
                    title = { Text(titleText) },
                    content = {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                        ) {
                            Text(text = messageText, modifier = Modifier.padding(bottom = 12.dp))
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)),
                            ) {
                                items.forEach { device ->
                                    Box(
                                        modifier =
                                            Modifier.fillMaxWidth()
                                                .height(48.dp)
                                                .background(
                                                    color =
                                                        MaterialTheme.colorScheme.surfaceContainer,
                                                    shape = RoundedCornerShape(4.dp),
                                                )
                                                .padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        Text(
                                            text = helper?.getProductNameString(device) ?: "",
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                    }
                                }
                            }
                        }
                    },
                    icon = {
                        Icon(
                            painter =
                                painterResource(
                                    id = com.android.internal.R.drawable.stat_sys_data_usb
                                ),
                            contentDescription = null,
                        )
                    },
                    positiveButton = {
                        PlatformButton(
                            onClick = {
                                helper?.sendResponse(UsbAuthorizationStatus.AUTHORIZED)
                                dialog.dismiss()
                                finish()
                            }
                        ) {
                            Text(stringResource(id = R.string.usb_authorization_allow))
                        }
                    },
                    negativeButton = {
                        PlatformOutlinedButton(
                            onClick = {
                                helper?.sendResponse(UsbAuthorizationStatus.DENIED)
                                dialog.dismiss()
                                finish()
                            }
                        ) {
                            Text(stringResource(id = R.string.usb_authorization_deny))
                        }
                    },
                )
            }

        sysDialog?.setCanceledOnTouchOutside(false)
        sysDialog?.show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        try {
            helper?.newDeviceIntent(intent)
            updateAlert()
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Failed to process new intent: ", e)
            finish()
        }
    }

    override fun onResume() {
        super.onResume()

        updateAlert()
        showDialog()
    }

    override fun onStop() {
        // Normally, we will finish the activity when we dismiss the dialog. However, when the
        // activity needs to be rebuilt (i.e. configuration change), we will explicitly dismiss the
        // dialog first. Make a local copy before dismissing so we don't finish the activity by
        // mistake.
        val localdialog = sysDialog
        sysDialog = null
        localdialog?.dismiss()

        if (isFinishing) {
            helper?.complete()
        }
        super.onStop()
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        private val TAG = UsbAuthorizationActivity::class.java.simpleName
    }
}

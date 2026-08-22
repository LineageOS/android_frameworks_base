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
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Headset
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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

        // Helps avoid unnecessary transition animations
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)

        try {
            helper = factory.create(this, this)
            if (savedInstanceState != null) {
                helper?.restoreState(savedInstanceState)
            } else {
                helper?.newDeviceIntent(intent)
            }
            updateAlert()
            showDialog()
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Failed to create activity with intent: ", e)
            helper = null
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        helper?.saveState(outState)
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
                    modifier =
                        Modifier.widthIn(
                                min = dimensionResource(R.dimen.usb_auth_dialog_min_width),
                                max = dimensionResource(R.dimen.usb_auth_dialog_max_width),
                            )
                            .heightIn(max = dimensionResource(R.dimen.usb_auth_dialog_max_height)),
                    scrollable = false,
                    contentBottomPadding =
                        dimensionResource(R.dimen.usb_auth_dialog_content_bottom_padding),
                    title = { Text(titleText) },
                    content = {
                        Column {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                            ) {
                                Text(
                                    text = messageText,
                                    modifier =
                                        Modifier.padding(
                                            bottom =
                                                dimensionResource(
                                                    R.dimen
                                                        .usb_auth_dialog_message_text_bottom_padding
                                                )
                                        ),
                                )
                                Column(
                                    verticalArrangement =
                                        Arrangement.spacedBy(
                                            dimensionResource(
                                                R.dimen.usb_auth_dialog_listview_vertical_spacing
                                            )
                                        ),
                                    modifier =
                                        Modifier.fillMaxWidth()
                                            .clip(
                                                RoundedCornerShape(
                                                    dimensionResource(
                                                        R.dimen
                                                            .usb_auth_dialog_listview_corner_radius
                                                    )
                                                )
                                            ),
                                ) {
                                    items.forEach { device -> makeItemRow(device) }
                                }
                            }
                            if (helper?.isUntrusted == true) {
                                Spacer(
                                    modifier =
                                        Modifier.height(
                                            dimensionResource(
                                                R.dimen.usb_auth_dialog_untrusted_spacer2
                                            )
                                        )
                                )
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.Start,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Info,
                                        contentDescription = null,
                                    )
                                    Spacer(
                                        modifier =
                                            Modifier.height(
                                                dimensionResource(
                                                    R.dimen.usb_auth_dialog_untrusted_spacer1
                                                )
                                            )
                                    )
                                    Text(
                                        text =
                                            if (items.size == 1) {
                                                stringResource(R.string.usb_untrusted_info_single)
                                            } else {
                                                stringResource(R.string.usb_untrusted_info_multi)
                                            },
                                        style = MaterialTheme.typography.bodySmall,
                                        textAlign = TextAlign.Start,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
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

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun makeItemRow(device: UsbDevice) {
        // Use the deviceName as the key (since it is unique) instead of the item position.
        key(device.deviceName) {
            val deviceDescription =
                helper?.getDeviceDescription(device)
                    ?: DeviceDescription(
                        UsbIconType.GENERIC_USB,
                        R.string.usb_known_interface_generic,
                    )

            val icon = getIconForUsbIconType(deviceDescription.iconType)
            val supportingText = stringResource(id = deviceDescription.supportingTextResId)
            val primaryText = helper?.getProductNameString(device) ?: ""

            val interactionSource = remember { MutableInteractionSource() }
            val isHovered by interactionSource.collectIsHoveredAsState()

            val backgroundColor =
                if (isHovered) {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.11f)
                } else {
                    MaterialTheme.colorScheme.surfaceBright
                }

            val tooltipState = rememberTooltipState()
            TooltipBox(
                positionProvider =
                    TooltipDefaults.rememberTooltipPositionProvider(
                        positioning = TooltipAnchorPosition.Above
                    ),
                tooltip = { PlainTooltip { Text(supportingText) } },
                state = tooltipState,
            ) {
                Row(
                    modifier =
                        Modifier.fillMaxWidth()
                            .height(dimensionResource(R.dimen.usb_auth_dialog_listitem_height))
                            .background(
                                color = backgroundColor,
                                shape =
                                    RoundedCornerShape(
                                        dimensionResource(
                                            R.dimen.usb_auth_dialog_listitem_corner_radius
                                        )
                                    ),
                            )
                            .hoverable(interactionSource)
                            .semantics(mergeDescendants = true) {}
                            .padding(
                                horizontal =
                                    dimensionResource(
                                        R.dimen.usb_auth_dialog_listitem_horizontal_padding
                                    )
                            ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement =
                        Arrangement.spacedBy(
                            dimensionResource(R.dimen.usb_auth_dialog_listitem_horizontal_spacing)
                        ),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = supportingText,
                        modifier =
                            Modifier.size(dimensionResource(R.dimen.usb_auth_dialog_icon_size))
                                .clip(CircleShape),
                    )
                    Text(
                        text = primaryText,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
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

    private fun getIconForUsbIconType(type: UsbIconType): ImageVector {
        return when (type) {
            UsbIconType.AUDIO -> Icons.Outlined.Headset
            UsbIconType.KEYBOARD -> Icons.Outlined.Keyboard
            UsbIconType.MOUSE -> Icons.Outlined.Mouse
            UsbIconType.PRINTER -> Icons.Outlined.Print
            UsbIconType.STORAGE -> Icons.Outlined.SdCard
            UsbIconType.WEBCAM -> Icons.Outlined.Videocam
            UsbIconType.GENERIC_USB -> Icons.Outlined.Usb
        }
    }

    companion object {
        private val TAG = UsbAuthorizationActivity::class.java.simpleName
    }
}

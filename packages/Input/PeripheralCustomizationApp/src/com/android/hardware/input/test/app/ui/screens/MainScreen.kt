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

package com.android.hardware.input.test.app.ui.screens

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.input.AppAction
import android.hardware.input.InputManager
import android.hardware.input.KeyCustomizationTrigger
import android.hardware.input.SystemAction
import android.net.Uri
import android.os.Process
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import com.android.hardware.input.test.app.CustomizableTriggers
import com.android.hardware.input.test.app.R
import com.android.hardware.input.test.app.model.ActionOption
import com.android.hardware.input.test.app.model.AppActionConfig
import com.android.hardware.input.test.app.model.InputDeviceInfo
import com.android.hardware.input.test.app.model.Mapping
import com.android.hardware.input.test.app.model.TriggerOption
import com.android.hardware.input.test.app.ui.theme.AppStyles

/** Represents the available screens in the application for type-safe navigation. */
sealed class Screen(val route: String) {
    object Devices : Screen("devices")

    object Details : Screen("details")

    object Trigger : Screen("trigger")

    object Action : Screen("action")
}

private const val TAG = "PeripheralCustomizationTestApp"

@Composable
fun MainScreen() {
    val context = LocalContext.current
    val inputManager = remember { context.getSystemService(Context.INPUT_SERVICE) as InputManager }

    var deviceUpdateTrigger by remember { mutableStateOf(0) }
    var currentScreen by remember { mutableStateOf<Screen>(Screen.Devices) }
    var selectedDevice by remember { mutableStateOf<InputDeviceInfo?>(null) }
    var selectedTrigger by remember { mutableStateOf<TriggerOption?>(null) }
    var mappings by remember { mutableStateOf(listOf<Mapping>()) }
    var showPermissionDialog by remember { mutableStateOf(false) }

    val hasPermission = { ctx: Context ->
        val appOps = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode =
            appOps.checkOpRawNoThrow(
                "android:manage_peripheral_customization",
                Process.myUid(),
                ctx.packageName,
                ctx.attributionTag,
            )
        mode == AppOpsManager.MODE_ALLOWED
    }

    val windowInfo = LocalWindowInfo.current

    LaunchedEffect(windowInfo.isWindowFocused) {
        if (windowInfo.isWindowFocused) {
            val permitted = hasPermission(context)
            if (currentScreen == Screen.Devices && selectedDevice != null && permitted) {
                currentScreen = Screen.Details
            }
        }
    }

    DisposableEffect(Unit) {
        val listener =
            object : InputManager.InputDeviceListener {
                override fun onInputDeviceAdded(id: Int) {
                    deviceUpdateTrigger++
                }

                override fun onInputDeviceRemoved(id: Int) {
                    deviceUpdateTrigger++
                }

                override fun onInputDeviceChanged(id: Int) {
                    deviceUpdateTrigger++
                }
            }
        inputManager.registerInputDeviceListener(listener, null)
        onDispose { inputManager.unregisterInputDeviceListener(listener) }
    }

    val availableDevices =
        remember(currentScreen, deviceUpdateTrigger) {
            inputManager.inputDeviceIds.asIterable().mapNotNull { id ->
                val device = inputManager.getInputDevice(id) ?: return@mapNotNull null
                if (device.isVirtual) return@mapNotNull null
                if (!device.isExternal) return@mapNotNull null
                if (device.vendorId == 0 || device.productId == 0) return@mapNotNull null
                val sources = device.sources
                val hasKeyboard =
                    (sources and android.view.InputDevice.SOURCE_KEYBOARD) ==
                        android.view.InputDevice.SOURCE_KEYBOARD
                if (hasKeyboard) {
                    InputDeviceInfo(
                        id,
                        device.vendorId,
                        device.productId,
                        device.name,
                        InputDeviceInfo.DeviceType.KEYBOARD,
                    )
                } else {
                    null
                }
            }
        }

    val registerPeripheralCustomization: (ActionOption, AppActionConfig?) -> Unit =
        { actionOption, config ->
            val device = selectedDevice
            val trigger = selectedTrigger

            if (device != null && trigger != null) {
                try {
                    val inputTrigger = KeyCustomizationTrigger(trigger.keyCode)
                    val inputAction =
                        when (actionOption) {
                            is ActionOption.CustomApp -> {
                                if (config == null) {
                                    throw IllegalArgumentException(
                                        "AppActionConfig is required for CustomApp action"
                                    )
                                }
                                val component =
                                    ComponentName(config.packageName, config.activityName)
                                val action =
                                    if (!config.intentAction.isNullOrEmpty()) {
                                        config.intentAction
                                    } else if (!config.intentData.isNullOrEmpty()) {
                                        android.content.Intent.ACTION_VIEW
                                    } else {
                                        android.content.Intent.ACTION_MAIN
                                    }
                                AppAction.Builder(component, action)
                                    .setData(config.intentData?.let { Uri.parse(it) })
                                    .build()
                            }
                            is ActionOption.System -> {
                                SystemAction(actionOption.actionType)
                            }
                        }

                    inputManager.addPeripheralCustomization(
                        device.vendorId,
                        device.productId,
                        inputTrigger,
                        inputAction,
                    )
                    Toast.makeText(
                            context,
                            context.getString(R.string.mapping_saved),
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                } catch (e: Exception) {
                    Toast.makeText(
                            context,
                            context.getString(R.string.failed_save_mapping),
                            Toast.LENGTH_LONG,
                        )
                        .show()
                }
            }
        }

    val removeCustomization: (Mapping) -> Unit = { mapping ->
        val device = selectedDevice
        val keyCode =
            CustomizableTriggers.getAllTriggerOptions(context)
                .find { it.label == mapping.triggerLabel }
                ?.keyCode ?: -1

        if (device != null && keyCode != -1) {
            try {
                val inputTrigger = KeyCustomizationTrigger(keyCode)

                inputManager.removePeripheralCustomization(
                    device.vendorId,
                    device.productId,
                    inputTrigger,
                )

                mappings = mappings.filterNot { it == mapping }
                Toast.makeText(
                        context,
                        context.getString(R.string.mapping_deleted),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            } catch (t: Exception) {
                Log.e(TAG, "Failed to remove customization for key: ${mapping.triggerLabel}", t)
                Toast.makeText(
                        context,
                        context.getString(R.string.failed_delete_mapping),
                        Toast.LENGTH_LONG,
                    )
                    .show()
            }
        } else {
            // If the device is null or the keyCode is invalid, we can't call the system API,
            // but we should still remove the mapping from the UI state to reflect the user's
            // intention to delete it.
            mappings = mappings.filterNot { it == mapping }
        }
    }

    val removeAllCustomizations: () -> Unit = {
        val device = selectedDevice
        if (device != null) {
            try {
                inputManager.removeAllPeripheralCustomizations(device.vendorId, device.productId)
                mappings = mappings.filterNot { it.device == device }
                Toast.makeText(context, "All Customizations Removed", Toast.LENGTH_SHORT).show()
            } catch (t: Exception) {
                Log.e(TAG, "Failed to remove all customizations for device: ${device.name}", t)
                Toast.makeText(
                        context,
                        context.getString(R.string.failed_clear_mappings),
                        Toast.LENGTH_LONG,
                    )
                    .show()
            }
        }
    }

    val availableActions = remember { CustomizableTriggers.getAllActionOptions(context) }

    Surface(modifier = Modifier.fillMaxSize(), color = AppStyles.BackgroundColor()) {
        when (currentScreen) {
            Screen.Devices ->
                DeviceScreen(
                    deviceList = availableDevices,
                    onDeviceClick = {
                        selectedDevice = it
                        if (hasPermission(context)) {
                            currentScreen = Screen.Details
                        } else {
                            showPermissionDialog = true
                        }
                    },
                )

            Screen.Details ->
                DetailScreen(
                    device = selectedDevice,
                    mappings = mappings.filter { it.device == selectedDevice },
                    onAdd = {
                        val isDeviceConnected =
                            inputManager.getInputDevice(selectedDevice?.id ?: -1) != null
                        if (isDeviceConnected) {
                            currentScreen = Screen.Trigger
                        } else {
                            Toast.makeText(
                                    context,
                                    context.getString(R.string.device_disconnected),
                                    Toast.LENGTH_SHORT,
                                )
                                .show()
                            currentScreen = Screen.Devices
                        }
                    },
                    onBack = { currentScreen = Screen.Devices },
                    onDelete = removeCustomization,
                    onDeleteAll = removeAllCustomizations,
                )

            Screen.Trigger -> {
                val supportedTriggers =
                    remember(selectedDevice) {
                        val allTriggers = CustomizableTriggers.getAllTriggerOptions(context)
                        val device = selectedDevice

                        if (device != null) {
                            allTriggers.filter { trigger ->
                                try {
                                    inputManager.isKeyAllowedForCustomization(
                                        device.vendorId,
                                        device.productId,
                                        trigger.keyCode,
                                    )
                                } catch (t: Exception) {
                                    Log.e(
                                        TAG,
                                        "Failed to check customization support for key: ${trigger.label}",
                                        t,
                                    )
                                    false
                                }
                            }
                        } else {
                            allTriggers
                        }
                    }

                TriggerScreen(
                    availableTriggers = supportedTriggers,
                    selectedTrigger = selectedTrigger,
                    onTriggerSelected = { selectedTrigger = it },
                    onNext = { currentScreen = Screen.Action },
                    onBack = { currentScreen = Screen.Details },
                )
            }

            Screen.Action ->
                ActionScreen(
                    supportedActions = availableActions,
                    onSave = { action: ActionOption, config: AppActionConfig? ->
                        val currentTriggerLabel =
                            selectedTrigger?.label ?: context.getString(R.string.unknown_trigger)

                        registerPeripheralCustomization(action, config)

                        val actionLabel =
                            when (action) {
                                is ActionOption.CustomApp -> {
                                    if (config != null) {
                                        "Launch " + config.packageName.substringAfterLast('.')
                                    } else {
                                        action.label
                                    }
                                }
                                is ActionOption.System -> {
                                    action.label
                                }
                            }

                        val newMapping =
                            Mapping(
                                device = selectedDevice!!,
                                triggerLabel = currentTriggerLabel,
                                actionLabel = actionLabel,
                            )
                        mappings =
                            mappings.filterNot {
                                it.device == selectedDevice &&
                                    it.triggerLabel == currentTriggerLabel
                            } + newMapping

                        currentScreen = Screen.Details
                    },
                    onBack = { currentScreen = Screen.Trigger },
                )
        }

        if (showPermissionDialog) {
            val appName = context.applicationInfo.loadLabel(context.packageManager).toString()
            val deviceName = selectedDevice?.name ?: "Unknown Device"
            AlertDialog(
                onDismissRequest = {
                    showPermissionDialog = false
                    selectedDevice = null
                },
                title = { Text("$appName needs access to your $deviceName") },
                text = {
                    Text(
                        "$appName needs permission to change how your input devices behave. You can turn on access in Settings."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showPermissionDialog = false
                            val intent =
                                Intent("android.settings.MANAGE_PERIPHERAL_CUSTOMIZATION").apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                            context.startActivity(intent)
                        }
                    ) {
                        Text("Settings")
                    }
                },
                dismissButton = {
                    Button(
                        onClick = {
                            showPermissionDialog = false
                            selectedDevice = null
                        }
                    ) {
                        Text("Cancel")
                    }
                },
            )
        }
    }
}

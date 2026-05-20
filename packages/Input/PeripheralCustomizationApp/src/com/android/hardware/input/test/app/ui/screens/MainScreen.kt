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
import android.content.Context
import android.content.Intent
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
import com.android.hardware.input.test.app.model.ActionOption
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
            if (selectedDevice != null && permitted) {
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

    val registerPeripheralCustomization: (ActionOption) -> Unit = { actionOption ->
        val device = selectedDevice
        val trigger = selectedTrigger

        if (device != null && trigger != null) {
            try {
                val inputTrigger = KeyCustomizationTrigger(trigger.keyCode)
                val inputAction = SystemAction(actionOption.actionType)
                inputManager.addPeripheralCustomization(
                    device.vendorId,
                    device.productId,
                    inputTrigger,
                    inputAction,
                )
                Toast.makeText(context, "Mapping Saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to save mapping", Toast.LENGTH_LONG).show()
            }
        } else {
            Log.w("InputCustomization", "Mapping failed: Device or Trigger is null")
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
                    onAdd = { currentScreen = Screen.Trigger },
                    onBack = { currentScreen = Screen.Devices },
                    onDelete = {
                        Toast.makeText(context, "Remove not yet implemented", Toast.LENGTH_SHORT)
                            .show()
                    },
                )

            Screen.Trigger -> {
                val supportedTriggers =
                    remember(selectedDevice) {
                        val allTriggers = CustomizableTriggers.getAllTriggerOptions(context)
                        val device = selectedDevice

                        if (device != null) {
                            allTriggers.filter { trigger ->
                                inputManager.isKeyAllowedForCustomization(
                                    device.vendorId,
                                    device.productId,
                                    trigger.keyCode,
                                )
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
                    onSave = { action: ActionOption, _ ->
                        val currentTriggerLabel = selectedTrigger?.label ?: "Unknown"

                        registerPeripheralCustomization(action)

                        val newMapping =
                            Mapping(
                                device = selectedDevice!!,
                                triggerLabel = currentTriggerLabel,
                                actionLabel = action.label,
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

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

package com.android.hardware.input.test.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.viewmodel.compose.viewModel
import com.android.hardware.input.test.app.PeripheralCustomizationViewModel
import com.android.hardware.input.test.app.model.ActionOption
import com.android.hardware.input.test.app.model.AppActionConfig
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
    val viewModel: PeripheralCustomizationViewModel = viewModel()
    val windowInfo = LocalWindowInfo.current

    LaunchedEffect(windowInfo.isWindowFocused) {
        if (windowInfo.isWindowFocused) {
            viewModel.checkPermissionAndNavigate()
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = AppStyles.BackgroundColor()) {
        when (viewModel.currentScreen) {
            Screen.Devices ->
                DeviceScreen(
                    deviceList = viewModel.availableDevices,
                    onDeviceClick = { viewModel.selectDevice(it) },
                )

            Screen.Details ->
                DetailScreen(
                    device = viewModel.selectedDevice,
                    mappings = viewModel.mappings.filter { it.device == viewModel.selectedDevice },
                    onAdd = { viewModel.onAddClicked() },
                    onBack = { viewModel.navigateBack() },
                    onDelete = { viewModel.removeCustomization(it) },
                    onDeleteAll = { viewModel.removeAllCustomizations() },
                )

            Screen.Trigger -> {
                TriggerScreen(
                    availableTriggers = viewModel.supportedTriggers,
                    selectedTrigger = viewModel.selectedTrigger,
                    onTriggerSelected = { viewModel.selectTrigger(it) },
                    onNext = { viewModel.navigateTo(Screen.Action) },
                    onBack = { viewModel.navigateBack() },
                )
            }

            Screen.Action ->
                ActionScreen(
                    supportedActions = viewModel.availableActions,
                    onSave = { action: ActionOption, config: AppActionConfig? ->
                        viewModel.registerPeripheralCustomization(action, config)
                    },
                    onBack = { viewModel.navigateBack() },
                )
        }

        if (viewModel.showPermissionDialog) {
            val appName = context.applicationInfo.loadLabel(context.packageManager).toString()
            val deviceName = viewModel.selectedDevice?.name ?: "Unknown Device"
            AlertDialog(
                onDismissRequest = { viewModel.dismissPermissionDialog(clearDevice = true) },
                title = { Text("$appName needs access to your $deviceName") },
                text = {
                    Text(
                        "$appName needs permission to change how your input devices behave. You can turn on access in Settings."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.dismissPermissionDialog(clearDevice = false)
                            val intent =
                                Intent(Settings.ACTION_MANAGE_PERIPHERAL_CUSTOMIZATION).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                            context.startActivity(intent)
                        }
                    ) {
                        Text("Settings")
                    }
                },
                dismissButton = {
                    Button(onClick = { viewModel.dismissPermissionDialog(clearDevice = true) }) {
                        Text("Cancel")
                    }
                },
            )
        }
    }
}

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

package com.android.hardware.hid.test.app

import android.content.Context
import android.hardware.hid.HidDevice
import android.hardware.hid.HidEventListener
import android.hardware.hid.HidManager
import android.hardware.hid.Report
import android.os.Bundle
import android.os.OutcomeReceiver
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HidApiActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hidManager = getSystemService(HidManager::class.java)

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    HidDeviceList(hidManager)
                }
            }
        }
    }
}

enum class DeviceState {
    CLOSED,
    OPENING,
    OPENED,
}

@Composable
fun StatusIcon(state: DeviceState) {
    val color =
        when (state) {
            DeviceState.CLOSED -> Color.Red
            DeviceState.OPENING -> Color.Yellow
            DeviceState.OPENED -> Color.Green
        }
    Box(modifier = Modifier.size(16.dp).clip(CircleShape).background(color))
}

@Composable
fun HidDeviceList(hidManager: HidManager?) {
    val devices = remember { mutableStateListOf<HidDevice>() }
    val errorMessage = remember { mutableStateOf<String?>(null) }
    val refreshTrigger = remember { mutableStateOf(0) }
    val deviceStates = remember { mutableStateMapOf<HidDevice, DeviceState>() }
    val deviceErrors = remember { mutableStateMapOf<HidDevice, String?>() }
    val deviceInputReports = remember { mutableStateMapOf<HidDevice, String?>() }
    val coroutineScope = rememberCoroutineScope()
    val clearJobs = remember { mutableMapOf<HidDevice, Job>() }

    val context = LocalContext.current

    LaunchedEffect(hidManager, refreshTrigger.value) {
        withContext(Dispatchers.IO) {
            if (hidManager != null) {
                try {
                    val fetchedDevices = hidManager.getDevices()
                    withContext(Dispatchers.Main) {
                        devices.clear()
                        devices.addAll(fetchedDevices)
                        errorMessage.value = null

                        // Retain existing states and remove stale ones
                        val currentKeys = deviceStates.keys.toList()
                        for (key in currentKeys) {
                            if (!fetchedDevices.contains(key)) {
                                deviceStates.remove(key)
                                deviceErrors.remove(key)
                                deviceInputReports.remove(key)
                                clearJobs[key]?.cancel()
                                clearJobs.remove(key)
                            }
                        }
                        for (device in fetchedDevices) {
                            if (!deviceStates.containsKey(device)) {
                                deviceStates[device] =
                                    if (device.isOpen) DeviceState.OPENED else DeviceState.CLOSED
                                deviceErrors[device] = null
                            }
                        }
                    }
                } catch (e: SecurityException) {
                    withContext(Dispatchers.Main) {
                        errorMessage.value = "Permission ACCESS_HID not granted."
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        errorMessage.value = "Failed to retrieve devices: ${e.message}"
                    }
                }
            }
        }
    }

    Column(modifier = Modifier.padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Connected HID Devices",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { heading() },
            )
            Button(onClick = { refreshTrigger.value++ }) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Refresh",
                    modifier = Modifier.padding(end = 4.dp),
                )
                Text(text = "Refresh")
            }
        }

        if (errorMessage.value != null) {
            Text(text = errorMessage.value!!, color = MaterialTheme.colorScheme.error)
        } else if (devices.isEmpty()) {
            Text(text = "No devices found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn {
                items(devices) { device ->
                    val state = deviceStates[device] ?: DeviceState.CLOSED
                    val error = deviceErrors[device]
                    val inputReport = deviceInputReports[device]
                    HidDeviceRow(
                        device = device,
                        state = state,
                        error = error,
                        inputReport = inputReport,
                        onClick = {
                            toggleDeviceConnection(
                                context,
                                device,
                                deviceStates,
                                deviceErrors,
                                deviceInputReports,
                                coroutineScope,
                                clearJobs,
                            )
                        },
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}

private fun toggleDeviceConnection(
    context: Context,
    device: HidDevice,
    deviceStates: MutableMap<HidDevice, DeviceState>,
    deviceErrors: MutableMap<HidDevice, String?>,
    deviceInputReports: MutableMap<HidDevice, String?>,
    coroutineScope: CoroutineScope,
    clearJobs: MutableMap<HidDevice, Job>,
) {
    val currentState = deviceStates[device] ?: DeviceState.CLOSED
    when (currentState) {
        DeviceState.CLOSED -> {
            deviceStates[device] = DeviceState.OPENING
            deviceErrors[device] = null
            try {
                device.open(
                    context.mainExecutor,
                    object : OutcomeReceiver<HidDevice, Exception> {
                        override fun onResult(result: HidDevice) {
                            deviceStates[device] = DeviceState.OPENED
                            Toast.makeText(
                                    context,
                                    "Device opened successfully",
                                    Toast.LENGTH_SHORT,
                                )
                                .show()
                            registerHidListener(
                                context,
                                device,
                                deviceStates,
                                deviceErrors,
                                deviceInputReports,
                                coroutineScope,
                                clearJobs,
                            )
                        }

                        override fun onError(error: Exception) {
                            deviceStates[device] = DeviceState.CLOSED
                            deviceErrors[device] = error.message ?: "Unknown error"
                            Toast.makeText(context, "Failed to open device", Toast.LENGTH_SHORT)
                                .show()
                        }
                    },
                )
            } catch (e: Exception) {
                deviceStates[device] = DeviceState.CLOSED
                deviceErrors[device] = e.message ?: "Error"
                Toast.makeText(context, "Error launching open", Toast.LENGTH_SHORT).show()
            }
        }
        DeviceState.OPENED -> {
            try {
                clearJobs[device]?.cancel()
                clearJobs.remove(device)
                deviceInputReports.remove(device)

                device.close()
                deviceStates[device] = DeviceState.CLOSED
                deviceErrors[device] = null
                Toast.makeText(context, "Device closed", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                deviceStates[device] = DeviceState.CLOSED
                deviceErrors[device] = null
                Toast.makeText(context, "Failed to close: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
        DeviceState.OPENING -> {
            // Do nothing while opening
        }
    }
}

private fun registerHidListener(
    context: Context,
    device: HidDevice,
    deviceStates: MutableMap<HidDevice, DeviceState>,
    deviceErrors: MutableMap<HidDevice, String?>,
    deviceInputReports: MutableMap<HidDevice, String?>,
    coroutineScope: CoroutineScope,
    clearJobs: MutableMap<HidDevice, Job>,
) {
    try {
        Log.d("HidTestApp", "Calling registerEventListener for ${device.name}")
        device.registerEventListener(
            context.mainExecutor,
            object : HidEventListener {
                override fun onInputReport(report: Report) {
                    val buffer = report.data
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    val hexString = bytes.joinToString(" ") { "%02x".format(it) }
                    Log.d("HidTestApp", "onInputReport: received ${bytes.size} bytes: $hexString")

                    deviceInputReports[device] = hexString

                    clearJobs[device]?.cancel()
                    clearJobs[device] = coroutineScope.launch {
                        delay(500)
                        Log.d(
                            "HidTestApp",
                            "Clearing input report for ${device.name} after timeout",
                        )
                        deviceInputReports[device] = null
                    }
                }

                override fun onDisconnected() {
                    Log.d("HidTestApp", "onDisconnected for ${device.name}")
                    deviceStates[device] = DeviceState.CLOSED
                    deviceInputReports.remove(device)
                    clearJobs[device]?.cancel()
                    clearJobs.remove(device)
                    Toast.makeText(context, "Device disconnected", Toast.LENGTH_SHORT).show()
                }

                override fun onError(cause: Exception) {
                    Log.e("HidTestApp", "onError for ${device.name}", cause)
                    deviceErrors[device] = cause.message ?: "Listener error"
                    Toast.makeText(context, "Listener error: ${cause.message}", Toast.LENGTH_SHORT)
                        .show()
                }
            },
        )
        Log.d("HidTestApp", "registerEventListener call finished")
    } catch (e: Exception) {
        Log.e("HidTestApp", "Failed to register listener", e)
        deviceErrors[device] = "Failed to register listener: ${e.message}"
        Toast.makeText(context, "Failed to register listener", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun HidDeviceRow(
    device: HidDevice,
    state: DeviceState,
    error: String?,
    inputReport: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StatusIcon(state)
        Column(modifier = Modifier.weight(3f)) {
            Text(text = "Name: ${device.name}", color = MaterialTheme.colorScheme.onBackground)
            Text(
                text = "Vendor ID: %04x".format(device.vendorId),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Product ID: %04x".format(device.productId),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Transport: ${HidDevice.transportToString(device.transport)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Physical Address: ${device.physicalAddress}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Unique ID: ${device.uniqueId}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (error != null) {
                Text(
                    text = "Error: $error",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        if (inputReport != null) {
            Text(
                text = inputReport,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(2f).padding(end = 8.dp),
            )
        }
    }
}

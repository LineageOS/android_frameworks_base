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

import android.hardware.hid.HidDevice
import android.hardware.hid.HidManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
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

@Composable
fun HidDeviceList(hidManager: HidManager?) {
    val devices = remember { mutableStateListOf<HidDevice>() }
    val errorMessage = remember { mutableStateOf<String?>(null) }
    val refreshTrigger = remember { mutableStateOf(0) }

    LaunchedEffect(hidManager, refreshTrigger.value) {
        withContext(Dispatchers.IO) {
            if (hidManager != null) {
                try {
                    val fetchedDevices = hidManager.getDevices()
                    withContext(Dispatchers.Main) {
                        devices.clear()
                        devices.addAll(fetchedDevices)
                        errorMessage.value = null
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
                    HidDeviceRow(device)
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun HidDeviceRow(device: HidDevice) {
    Column {
        Text(text = "Name: ${device.name}", color = MaterialTheme.colorScheme.onBackground)
        Text(
            text = "Vendor ID: ${device.vendorId}",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Product ID: ${device.productId}",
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
    }
}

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

package com.android.hardware.input.test.app

import android.app.AppOpsManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.hardware.input.AppCustomizationAction
import android.hardware.input.ButtonCustomizationTrigger
import android.hardware.input.CustomizationAction
import android.hardware.input.InputManager
import android.hardware.input.KeyCustomizationTrigger
import android.hardware.input.SimpleCustomizationAction
import android.net.Uri
import android.os.Process
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.android.hardware.input.test.app.model.ActionOption
import com.android.hardware.input.test.app.model.AppActionConfig
import com.android.hardware.input.test.app.model.InputDeviceInfo
import com.android.hardware.input.test.app.model.Mapping
import com.android.hardware.input.test.app.model.TriggerOption
import com.android.hardware.input.test.app.ui.screens.Screen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PeripheralCustomizationViewModel(application: Application) : AndroidViewModel(application) {
    private val context = application.applicationContext
    private val inputManager = context.getSystemService(Context.INPUT_SERVICE) as InputManager

    companion object {
        private const val TAG = "PeripheralCustomizationVM"
    }

    private var loadTriggersJob: Job? = null
    private var refreshMappingsJob: Job? = null

    // UI States
    var currentScreen by mutableStateOf<Screen>(Screen.Devices)
        private set

    var selectedDevice by mutableStateOf<InputDeviceInfo?>(null)
        private set

    var selectedTrigger by mutableStateOf<TriggerOption?>(null)
        private set

    var mappings by mutableStateOf<List<Mapping>>(emptyList())
        private set

    var showPermissionDialog by mutableStateOf(false)

    var supportedTriggers by mutableStateOf<List<TriggerOption>>(emptyList())
        private set

    var availableDevices by mutableStateOf<List<InputDeviceInfo>>(emptyList())
        private set

    val availableActions = CustomizableTriggers.getAllActionOptions(context)

    private val deviceListener =
        object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(id: Int) {
                updateAvailableDevices()
            }

            override fun onInputDeviceRemoved(id: Int) {
                updateAvailableDevices()
                // If selected device is disconnected, navigate back
                if (selectedDevice?.id == id) {
                    selectedDevice = null
                    currentScreen = Screen.Devices
                    showToast(context.getString(R.string.device_disconnected), Toast.LENGTH_SHORT)
                }
            }

            override fun onInputDeviceChanged(id: Int) {
                updateAvailableDevices()
                // Reload triggers if the selected device changed
                if (selectedDevice?.id == id) {
                    selectedDevice?.let {
                        loadSupportedTriggers(it)
                        refreshMappingsFromSystem()
                    }
                }
            }
        }

    init {
        inputManager.registerInputDeviceListener(deviceListener, null)
        updateAvailableDevices()
    }

    override fun onCleared() {
        super.onCleared()
        inputManager.unregisterInputDeviceListener(deviceListener)
    }

    private fun updateAvailableDevices() {
        availableDevices =
            inputManager.inputDeviceIds.asIterable().mapNotNull { id ->
                val device = inputManager.getInputDevice(id) ?: return@mapNotNull null
                if (device.isVirtual) return@mapNotNull null
                if (!device.isExternal) return@mapNotNull null
                if (device.vendorId == 0 || device.productId == 0) return@mapNotNull null
                val sources = device.sources
                val hasKeyboard =
                    (sources and android.view.InputDevice.SOURCE_KEYBOARD) ==
                        android.view.InputDevice.SOURCE_KEYBOARD
                val hasMouse =
                    (sources and android.view.InputDevice.SOURCE_MOUSE) ==
                        android.view.InputDevice.SOURCE_MOUSE
                val hasTouchpad =
                    (sources and android.view.InputDevice.SOURCE_TOUCHPAD) ==
                        android.view.InputDevice.SOURCE_TOUCHPAD

                if (hasMouse && !hasTouchpad) {
                    InputDeviceInfo(
                        id,
                        device.vendorId,
                        device.productId,
                        device.name,
                        InputDeviceInfo.DeviceType.MOUSE,
                    )
                } else if (hasKeyboard) {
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

    fun selectDevice(device: InputDeviceInfo) {
        selectedDevice = device
        if (hasPermission()) {
            currentScreen = Screen.Details
            loadSupportedTriggers(device)
            refreshMappingsFromSystem()
        } else {
            showPermissionDialog = true
        }
    }

    private fun loadSupportedTriggers(device: InputDeviceInfo) {
        loadTriggersJob?.cancel()
        loadTriggersJob =
            viewModelScope.launch(Dispatchers.IO) {
                val allTriggers = CustomizableTriggers.getTriggerOptionsForDevice(context, device)
                val filtered = allTriggers.filter { trigger ->
                    if (!isActive) return@filter false
                    try {
                        if (trigger.type == TriggerOption.TriggerType.MOUSE) {
                            inputManager.isButtonAllowedForCustomization(
                                device.vendorId,
                                device.productId,
                                trigger.keyCode,
                            )
                        } else {
                            inputManager.isKeyAllowedForCustomization(
                                device.vendorId,
                                device.productId,
                                trigger.keyCode,
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Exception) {
                        Log.w(
                            TAG,
                            "Failed to check customization support for trigger ${trigger.label}: ${t.message}",
                        )
                        false
                    }
                }
                if (isActive) {
                    withContext(Dispatchers.Main) { supportedTriggers = filtered }
                }
            }
    }

    fun dismissPermissionDialog(clearDevice: Boolean = true) {
        showPermissionDialog = false
        if (clearDevice) {
            selectedDevice = null
        }
    }

    fun checkPermissionAndNavigate() {
        if (hasPermission() && currentScreen == Screen.Devices && selectedDevice != null) {
            currentScreen = Screen.Details
            selectedDevice?.let {
                loadSupportedTriggers(it)
                refreshMappingsFromSystem()
            }
        }
    }

    fun selectTrigger(trigger: TriggerOption) {
        selectedTrigger = trigger
        checkExistingMapping(trigger)
    }

    private fun checkExistingMapping(triggerOption: TriggerOption) {
        val device = selectedDevice ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val trigger =
                    if (triggerOption.type == TriggerOption.TriggerType.MOUSE) {
                        ButtonCustomizationTrigger(triggerOption.keyCode)
                    } else {
                        KeyCustomizationTrigger(triggerOption.keyCode)
                    }
                val existingAction =
                    inputManager.getPeripheralCustomization(
                        device.vendorId,
                        device.productId,
                        trigger,
                    )
                if (existingAction != null) {
                    val actionName = getReadableAction(existingAction)
                    withContext(Dispatchers.Main) {
                        showToast(
                            "Note: ${triggerOption.label} is already mapped to $actionName",
                            Toast.LENGTH_SHORT,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to check existing mapping: ${e.message}")
            }
        }
    }

    fun navigateTo(screen: Screen) {
        currentScreen = screen
    }

    fun navigateBack() {
        currentScreen =
            when (currentScreen) {
                Screen.Details -> Screen.Devices
                Screen.Trigger -> Screen.Details
                Screen.Action -> Screen.Trigger
                else -> Screen.Devices
            }
        if (currentScreen == Screen.Details) {
            refreshMappingsFromSystem()
        }
    }

    fun onAddClicked() {
        val device = selectedDevice ?: return
        val isDeviceConnected = inputManager.getInputDevice(device.id) != null
        if (isDeviceConnected) {
            currentScreen = Screen.Trigger
        } else {
            showToast(context.getString(R.string.device_disconnected), Toast.LENGTH_SHORT)
            selectedDevice = null
            currentScreen = Screen.Devices
        }
    }

    // Toast spam prevention
    private var currentToast: Toast? = null

    private fun showToast(text: String, duration: Int) {
        currentToast?.cancel()
        val newToast = Toast.makeText(context, text, duration)
        newToast.show()
        currentToast = newToast
    }

    fun refreshMappingsFromSystem() {
        val device = selectedDevice ?: return
        refreshMappingsJob?.cancel()
        refreshMappingsJob =
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val systemMappings =
                        inputManager.getAllPeripheralCustomizations(
                            device.vendorId,
                            device.productId,
                        )
                    if (!isActive) return@launch
                    val mapped = systemMappings.map { (trigger, action) ->
                        val triggerLabel =
                            when (trigger) {
                                is KeyCustomizationTrigger ->
                                    CustomizableTriggers.getKeyCodeName(context, trigger.keyCode)
                                is ButtonCustomizationTrigger -> {
                                    CustomizableTriggers.getTriggerOptionsForDevice(context, device)
                                        .find {
                                            it.keyCode == trigger.getButtonCode() &&
                                                it.type == TriggerOption.TriggerType.MOUSE
                                        }
                                        ?.label ?: "Button ${trigger.getButtonCode()}"
                                }
                                else -> context.getString(R.string.unknown_trigger)
                            }
                        Mapping(
                            device = device,
                            triggerLabel = triggerLabel,
                            actionLabel = getReadableAction(action),
                        )
                    }
                    if (isActive) {
                        withContext(Dispatchers.Main) { mappings = mapped }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to refresh mappings from system: ${e.message}")
                }
            }
    }

    private fun getReadableAction(action: CustomizationAction): String {
        if (action is SimpleCustomizationAction) {
            return availableActions
                .filterIsInstance<ActionOption.System>()
                .find { it.actionType == action.getType() }
                ?.label ?: context.getString(R.string.unknown_action)
        }
        return context.getString(R.string.unknown_action)
    }

    fun registerPeripheralCustomization(actionOption: ActionOption, config: AppActionConfig?) {
        val device = selectedDevice ?: return
        val trigger = selectedTrigger ?: return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val inputTrigger =
                    if (trigger.type == TriggerOption.TriggerType.MOUSE) {
                        ButtonCustomizationTrigger(trigger.keyCode)
                    } else {
                        KeyCustomizationTrigger(trigger.keyCode)
                    }
                val inputAction =
                    when (actionOption) {
                        is ActionOption.CustomApp -> {
                            if (config == null) {
                                throw IllegalArgumentException(
                                    "AppActionConfig is required for CustomApp action"
                                )
                            }
                            val component = ComponentName(config.packageName, config.activityName)
                            val action =
                                if (!config.intentAction.isNullOrEmpty()) {
                                    config.intentAction
                                } else if (!config.intentData.isNullOrEmpty()) {
                                    android.content.Intent.ACTION_VIEW
                                } else {
                                    android.content.Intent.ACTION_MAIN
                                }
                            AppCustomizationAction.Builder(component, action)
                                .setData(config.intentData?.let { Uri.parse(it) })
                                .build()
                        }
                        is ActionOption.System -> {
                            SimpleCustomizationAction(actionOption.actionType)
                        }
                    }

                inputManager.addPeripheralCustomization(
                    device.vendorId,
                    device.productId,
                    inputTrigger,
                    inputAction,
                )

                val actionLabel =
                    when (actionOption) {
                        is ActionOption.CustomApp -> {
                            if (config != null) {
                                "Launch " + config.packageName.substringAfterLast('.')
                            } else {
                                actionOption.label
                            }
                        }
                        is ActionOption.System -> {
                            actionOption.label
                        }
                    }

                val newMapping =
                    Mapping(
                        device = device,
                        triggerLabel = trigger.label,
                        actionLabel = actionLabel,
                    )

                withContext(Dispatchers.Main) {
                    mappings =
                        mappings.filterNot {
                            it.device == device && it.triggerLabel == trigger.label
                        } + newMapping
                    showToast(context.getString(R.string.mapping_saved), Toast.LENGTH_SHORT)
                    currentScreen = Screen.Details
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save customization", e)
                withContext(Dispatchers.Main) {
                    showToast(context.getString(R.string.failed_save_mapping), Toast.LENGTH_LONG)
                }
            }
        }
    }

    fun removeCustomization(mapping: Mapping) {
        val device = selectedDevice ?: return
        val triggerOption =
            CustomizableTriggers.getTriggerOptionsForDevice(context, device).find {
                it.label == mapping.triggerLabel
            }

        if (triggerOption != null) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val inputTrigger =
                        if (triggerOption.type == TriggerOption.TriggerType.MOUSE) {
                            ButtonCustomizationTrigger(triggerOption.keyCode)
                        } else {
                            KeyCustomizationTrigger(triggerOption.keyCode)
                        }
                    inputManager.removePeripheralCustomization(
                        device.vendorId,
                        device.productId,
                        inputTrigger,
                    )
                    withContext(Dispatchers.Main) {
                        mappings = mappings.filterNot { it == mapping }
                        showToast(context.getString(R.string.mapping_deleted), Toast.LENGTH_SHORT)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Exception) {
                    Log.e(TAG, "Failed to remove customization for key: ${mapping.triggerLabel}", t)
                    withContext(Dispatchers.Main) {
                        showToast(
                            context.getString(R.string.failed_delete_mapping),
                            Toast.LENGTH_LONG,
                        )
                    }
                }
            }
        } else {
            // Remove from UI state anyway
            mappings = mappings.filterNot { it == mapping }
        }
    }

    fun removeAllCustomizations() {
        val device = selectedDevice ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                inputManager.removeAllPeripheralCustomizations(device.vendorId, device.productId)
                withContext(Dispatchers.Main) {
                    mappings = mappings.filterNot { it.device == device }
                    showToast("All Customizations Removed", Toast.LENGTH_SHORT)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Exception) {
                Log.e(TAG, "Failed to remove all customizations for device: ${device.name}", t)
                withContext(Dispatchers.Main) {
                    showToast(context.getString(R.string.failed_clear_mappings), Toast.LENGTH_LONG)
                }
            }
        }
    }

    private fun hasPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode =
            appOps.checkOpRawNoThrow(
                "android:manage_peripheral_customization",
                Process.myUid(),
                context.packageName,
                context.attributionTag,
            )
        return mode == AppOpsManager.MODE_ALLOWED
    }
}

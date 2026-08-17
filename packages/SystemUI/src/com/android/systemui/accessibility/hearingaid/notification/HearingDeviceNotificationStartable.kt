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

package com.android.systemui.accessibility.hearingaid.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.AudioInputControl
import android.bluetooth.BluetoothCsipSetCoordinator
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHapPresetInfo
import android.bluetooth.BluetoothProfile
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import android.view.View
import androidx.annotation.MainThread
import androidx.annotation.VisibleForTesting
import com.android.internal.logging.UiEventLogger
import com.android.settingslib.Utils
import com.android.settingslib.bluetooth.BluetoothUtils
import com.android.settingslib.bluetooth.CachedBluetoothDevice
import com.android.settingslib.bluetooth.HearingAidInfo.DeviceSide.SIDE_LEFT
import com.android.settingslib.bluetooth.HearingAidInfo.DeviceSide.SIDE_RIGHT
import com.android.settingslib.bluetooth.LocalBluetoothManager
import com.android.settingslib.bluetooth.hearingdevices.AmbientVolumeController
import com.android.settingslib.bluetooth.hearingdevices.PresetController
import com.android.systemui.CoreStartable
import com.android.systemui.Flags
import com.android.systemui.accessibility.hearingaid.HearingDevicesUiEvent
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.dagger.qualifiers.MainImmediate
import com.android.systemui.res.R
import com.android.systemui.statusbar.policy.bluetooth.data.repository.BluetoothRepository
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/** Monitor hearing devices status and show notifications. */
@SysUISingleton
class HearingDeviceNotificationStartable
@Inject
constructor(
    private val context: Context,
    private val bluetoothRepository: BluetoothRepository,
    private val broadcastDispatcher: BroadcastDispatcher,
    private val notificationManager: NotificationManager,
    private val dismissController: HearingDeviceNotificationDismissController,
    @Main private val mainExecutor: Executor,
    @MainImmediate private val mainScope: CoroutineScope,
    private val localBluetoothManager: LocalBluetoothManager?,
    private val uiLogger: UiEventLogger,
) :
    CoreStartable,
    CachedBluetoothDevice.Callback,
    PresetController.PresetControlCallback,
    AmbientVolumeController.AmbientVolumeControlCallback {

    private var targetDevice: CachedBluetoothDevice? = null
    private val trackedDevices = mutableSetOf<CachedBluetoothDevice>()
    private val registeredVcpDevices = mutableSetOf<BluetoothDevice>()
    @VisibleForTesting var presetController: PresetController? = null
    @VisibleForTesting var ambientVolumeController: AmbientVolumeController? = null
    private var displayState: DisplayState = DisplayState.STATUS
    private var feedbackText: String? = null
    private var resetToStatusJob: Job? = null
    private var refreshJob: Job? = null
    private var ambientAdjustJob: Job? = null
    private var presetAdjustJob: Job? = null
    private var ambientTargetDevice: TargetDevice = TargetDevice.UNIFIED
    private var presetTargetDevice: TargetDevice = TargetDevice.UNIFIED
    private val localAmbientVolume = mutableMapOf<String, Int>()
    private val localAmbientMuted = mutableMapOf<String, Boolean>()
    private val localActivePreset = mutableMapOf<String, Int>()

    enum class DisplayState {
        STATUS,
        FEEDBACK,
    }

    private data class NotificationState(
        val title: String,
        val text: String,
        val actions: List<String>,
        val percentage: Int?,
    )

    private var lastNotificationState: NotificationState? = null

    private enum class TargetDevice {
        UNIFIED,
        LEFT,
        RIGHT,
        LEFT_AND_RIGHT,
    }

    override fun start() {
        if (!Flags.hearingDeviceControlNotification()) {
            Log.d(TAG, "Hearing device control notification flag is disabled, not starting.")
            return
        }
        createNotificationChannel()
        localBluetoothManager?.let { manager ->
            if (presetController == null) {
                presetController =
                    PresetController(manager.profileManager, this).apply {
                        registerCallback(mainExecutor)
                    }
            }
            if (ambientVolumeController == null) {
                ambientVolumeController = AmbientVolumeController(manager.profileManager, this)
            }
        }

        mainScope.launch {
            val dismissalFlow =
                getBroadcastFlow().filter { it.action == ACTION_DISMISS_NOTIFICATION }
            merge(dismissalFlow, bluetoothRepository.connectedDevices).collect {
                checkConnectedDevices(bluetoothRepository.connectedDevices.value)
            }
        }
    }

    private fun getBroadcastFlow(): Flow<Intent> {
        val intentFilter =
            IntentFilter().apply {
                addAction(ACTION_DISMISS_NOTIFICATION)
                addAction(ACTION_PRESET_NEXT)
                addAction(ACTION_PRESET_NEXT_LEFT)
                addAction(ACTION_PRESET_NEXT_RIGHT)
                addAction(ACTION_AMBIENT_TOGGLE)
                addAction(ACTION_AMBIENT_DOWN)
                addAction(ACTION_AMBIENT_UP)
                addAction(Intent.ACTION_SCREEN_ON)
            }
        return broadcastDispatcher
            .broadcastFlow(intentFilter, UserHandle.ALL, Context.RECEIVER_NOT_EXPORTED) { intent, _
                ->
                intent
            }
            .onEach { intent ->
                val address = intent.getStringExtra(KEY_BLUETOOTH_ADDRESS)
                when (intent.action) {
                    ACTION_DISMISS_NOTIFICATION -> {
                        uiLogger.log(HearingDevicesUiEvent.HEARING_DEVICE_NOTIFICATION_DISMISSED)
                        address?.let { dismissController.dismissNotification(it) }
                    }
                    ACTION_PRESET_NEXT -> {
                        uiLogger.log(
                            HearingDevicesUiEvent.HEARING_DEVICE_NOTIFICATION_PRESET_NEXT_CLICKED
                        )
                        handlePresetNext(TargetDevice.UNIFIED)
                    }
                    ACTION_PRESET_NEXT_LEFT -> {
                        uiLogger.log(
                            HearingDevicesUiEvent
                                .HEARING_DEVICE_NOTIFICATION_PRESET_NEXT_LEFT_CLICKED
                        )
                        handlePresetNext(TargetDevice.LEFT)
                    }
                    ACTION_PRESET_NEXT_RIGHT -> {
                        uiLogger.log(
                            HearingDevicesUiEvent
                                .HEARING_DEVICE_NOTIFICATION_PRESET_NEXT_RIGHT_CLICKED
                        )
                        handlePresetNext(TargetDevice.RIGHT)
                    }
                    ACTION_AMBIENT_TOGGLE -> {
                        uiLogger.log(
                            HearingDevicesUiEvent.HEARING_DEVICE_NOTIFICATION_AMBIENT_TOGGLE_CLICKED
                        )
                        handleAmbientToggle()
                    }
                    ACTION_AMBIENT_DOWN -> {
                        handleAmbientAdjust(-1)
                    }
                    ACTION_AMBIENT_UP -> {
                        handleAmbientAdjust(1)
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        Log.i(TAG, "Screen turned on, refreshing notification")
                        refreshNotificationImmediately()
                    }
                }
            }
    }

    override fun onDeviceAttributesChanged() {
        checkConnectedDevices(bluetoothRepository.connectedDevices.value)
    }

    @MainThread
    private fun checkConnectedDevices(devices: List<CachedBluetoothDevice>) {
        val targetDevice = findTargetDevice(devices)
        this.targetDevice = targetDevice
        if (targetDevice != null) {
            updateTrackedDevices(targetDevice)
            updateNotification(targetDevice)
        } else {
            clearTrackedDevices()
            cancelNotification()
        }
    }

    private fun findTargetDevice(devices: List<CachedBluetoothDevice>): CachedBluetoothDevice? {
        val hearingDevices = devices.filter { it.isHearingDevice }
        // Prefer the active device, otherwise take the first connected hearing device.
        val activeHearingDevices = hearingDevices.filter {
            it.isActiveDevice(BluetoothProfile.HEARING_AID) ||
                it.isActiveDevice(BluetoothProfile.LE_AUDIO)
        }
        return activeHearingDevices.firstOrNull() ?: hearingDevices.firstOrNull()
    }

    private fun updateTrackedDevices(targetDevice: CachedBluetoothDevice) {
        val currentDevices = targetDevice.associatedDevices.filter { it.isConnected }.toSet()
        val devicesToRemove = trackedDevices - currentDevices
        val devicesToAdd = currentDevices - trackedDevices
        devicesToRemove.forEach { device ->
            device.unregisterCallback(this)
            if (registeredVcpDevices.contains(device.device)) {
                registeredVcpDevices.remove(device.device)
                ambientVolumeController?.unregisterCallback(device.device)
            }
            trackedDevices.remove(device)
            dismissController.removeDevice(device.address)
        }
        devicesToAdd.forEach { device ->
            device.registerCallback(mainExecutor, this)
            trackedDevices.add(device)
        }
        trackedDevices.forEach { cachedDevice ->
            val bluetoothDevice = cachedDevice.device
            val registered = registeredVcpDevices.contains(bluetoothDevice)
            if (!registered) {
                val available =
                    ambientVolumeController?.isAmbientControlAvailable(bluetoothDevice) ?: false
                if (available) {
                    ambientVolumeController?.registerCallback(mainExecutor, bluetoothDevice)
                    registeredVcpDevices.add(bluetoothDevice)
                    refreshNotification(delayMs = 1200L)
                }
            }
        }
    }

    private fun clearTrackedDevices() {
        targetDevice = null
        trackedDevices.forEach { device ->
            device.unregisterCallback(this)
            if (registeredVcpDevices.contains(device.device)) {
                ambientVolumeController?.unregisterCallback(device.device)
            }
        }
        trackedDevices.clear()
        registeredVcpDevices.clear()
        localAmbientVolume.clear()
        localAmbientMuted.clear()
        localActivePreset.clear()
        ambientAdjustJob?.cancel()
        presetAdjustJob?.cancel()
        dismissController.reset()
        lastNotificationState = null
    }

    private fun updateNotification(device: CachedBluetoothDevice) {
        val batteryLevel = getLowestBatteryLevel(device) ?: BluetoothDevice.BATTERY_LEVEL_UNKNOWN
        if (
            isValidForNotification(device) &&
                dismissController.updateAndCheckNotification(device.address, batteryLevel)
        ) {
            postNotification(device)
        } else {
            cancelNotification()
        }
    }

    private fun refreshNotification(delayMs: Long = REFRESH_DELAY_MS) {
        refreshJob?.cancel()
        refreshJob = mainScope.launch {
            delay(delayMs)
            targetDevice?.let { updateNotification(it) }
        }
    }

    private fun refreshNotificationImmediately() {
        refreshJob?.cancel()
        targetDevice?.let { updateNotification(it) }
    }

    private fun isValidForNotification(device: CachedBluetoothDevice): Boolean {
        val supportsPreset =
            presetController?.let { controller ->
                trackedDevices.any { controller.isConnectedToHap(it.device) }
            } ?: false
        val supportsAmbient =
            ambientVolumeController?.let { controller ->
                trackedDevices.any { controller.isAmbientControlAvailable(it.device) }
            } ?: false
        return device.isConnected && (supportsPreset || supportsAmbient)
    }

    private fun postNotification(device: CachedBluetoothDevice) {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!powerManager.isInteractive) {
            Log.d(TAG, "postNotification: Screen is not interactive, deferring notify")
            return
        }

        val cachedDevices = trackedDevices

        // Checks preset feature status
        val presetCachedDevices = cachedDevices.filter {
            presetController?.isConnectedToHap(it.device) == true
        }
        val supportsPreset = presetCachedDevices.isNotEmpty()
        val isPresetIdentical = isPresetListsIdentical(presetCachedDevices.map { it.device })
        presetTargetDevice =
            if (isPresetIdentical) {
                TargetDevice.UNIFIED
            } else {
                TargetDevice.LEFT_AND_RIGHT
            }
        val isPresetBilateral =
            presetCachedDevices.any { it.getDeviceSide() == SIDE_LEFT } &&
                presetCachedDevices.any { it.getDeviceSide() == SIDE_RIGHT }

        // Checks ambient volume feature status
        val ambientCachedDevices = cachedDevices.filter {
            ambientVolumeController?.isAmbientControlAvailable(it.device) == true
        }
        val supportsAmbient = ambientCachedDevices.isNotEmpty()
        val isAmbientIdentical = isAmbientIdentical(ambientCachedDevices)
        val isAmbientBilateral =
            ambientCachedDevices.any { it.getDeviceSide() == SIDE_LEFT } &&
                ambientCachedDevices.any { it.getDeviceSide() == SIDE_RIGHT }
        val isAmbientToggleActive = supportsAmbient && isAmbientBilateral && !isAmbientIdentical
        if (isAmbientIdentical) {
            ambientTargetDevice = TargetDevice.UNIFIED
        } else if (ambientTargetDevice == TargetDevice.UNIFIED) {
            ambientTargetDevice = TargetDevice.LEFT
        }

        // Compose the action buttons according to current feature statuses
        val actionList = mutableListOf<String>()
        if (supportsAmbient) {
            if (isAmbientBilateral && !isAmbientIdentical) {
                actionList.add(ACTION_AMBIENT_TOGGLE)
            } else if (supportsPreset && isPresetIdentical) {
                actionList.add(ACTION_PRESET_NEXT)
            }
            actionList.add(ACTION_AMBIENT_DOWN)
            actionList.add(ACTION_AMBIENT_UP)
        } else if (supportsPreset) {
            if (isPresetIdentical) {
                actionList.add(ACTION_PRESET_NEXT)
            } else if (isPresetBilateral) {
                actionList.add(ACTION_PRESET_NEXT_LEFT)
                actionList.add(ACTION_PRESET_NEXT_RIGHT)
            }
        }
        if (actionList.isEmpty()) {
            cancelNotification()
            return
        }

        val textMessage =
            when {
                displayState == DisplayState.FEEDBACK -> {
                    feedbackText ?: ""
                }
                else -> {
                    val batteryMessage = getBatteryMessage(device, isAmbientToggleActive)
                    val statusMessage = getStatusMessage(device)
                    if (batteryMessage.isEmpty()) {
                        statusMessage
                    } else {
                        "$batteryMessage • $statusMessage"
                    }
                }
            }

        var percentage: Int? = null
        if (supportsAmbient) {
            ambientVolumeController?.let { controller ->
                val targetDevice =
                    ambientCachedDevices
                        .find {
                            when (ambientTargetDevice) {
                                TargetDevice.LEFT -> it.getDeviceSide() == SIDE_LEFT
                                TargetDevice.RIGHT -> it.getDeviceSide() == SIDE_RIGHT
                                else -> false
                            }
                        }
                        ?.device ?: ambientCachedDevices.first().device
                val min = controller.getAmbientMin(targetDevice)
                val max = controller.getAmbientMax(targetDevice)
                val isMuted =
                    localAmbientMuted[targetDevice.address]
                        ?: (controller.getMute(targetDevice) == AudioInputControl.MUTE_MUTED)
                percentage =
                    if (isMuted) {
                        0
                    } else {
                        val current =
                            localAmbientVolume[targetDevice.address]
                                ?: controller.getAmbient(targetDevice)
                        if (max > min) Math.round(((current - min) * 100f) / (max - min)) else 0
                    }
            }
        }

        val currentState =
            NotificationState(
                title = device.name,
                text = textMessage,
                actions = actionList.toList(),
                percentage = percentage,
            )
        if (lastNotificationState == null) {
            uiLogger.log(HearingDevicesUiEvent.HEARING_DEVICE_NOTIFICATION_SHOWN)
        }

        if (currentState == lastNotificationState) {
            Log.d(TAG, "postNotification: Content identical, skipping notify")
            return
        }
        lastNotificationState = currentState

        val builder =
            Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_hearing_aid)
                .setContentTitle(device.name)
                .setContentText(textMessage)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setCategory(Notification.CATEGORY_SYSTEM)
                .setOnlyAlertOnce(true)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(getDeviceDetailsPendingIntent(device.address))
                .setDeleteIntent(
                    getPendingBroadcastIntent(device.address, ACTION_DISMISS_NOTIFICATION)
                )
                .addExtras(
                    Bundle().apply {
                        putString(
                            Notification.EXTRA_SUBSTITUTE_APP_NAME,
                            context.getString(com.android.internal.R.string.android_system_label),
                        )
                        putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, true)
                        putInt(
                            Notification.EXTRA_TEXT_LIVE_REGION,
                            View.ACCESSIBILITY_LIVE_REGION_POLITE,
                        )
                    }
                )

        getLargeIcon(device)?.let { largeIcon -> builder.setLargeIcon(largeIcon) }

        getLowestBatteryLevel(device)?.let { lowestBattery ->
            builder.setShortCriticalText("$lowestBattery%")
        }

        if (supportsAmbient) {
            percentage?.let {
                val accentColor = Utils.getColorAccentDefaultColor(context)
                val startIcon =
                    Icon.createWithResource(context, R.drawable.ic_speaker_mute)
                        .setTint(accentColor)
                val endIcon =
                    Icon.createWithResource(context, R.drawable.ic_speaker_on).setTint(accentColor)
                builder.setStyle(
                    Notification.ProgressStyle()
                        .setProgress(it)
                        .setProgressStartIcon(startIcon)
                        .setProgressEndIcon(endIcon)
                )
            }
        }

        // Setup the buttons layout according to how many action buttons added
        actionList.forEach { action -> builder.addAction(device.address, action, actionList.size) }

        val notification =
            builder.build().apply {
                flags = flags or (Notification.FLAG_NO_CLEAR or Notification.FLAG_ONGOING_EVENT)
            }
        notificationManager.notify(TAG, NOTIFICATION_ID, notification)
    }

    private fun cancelNotification() {
        notificationManager.cancel(TAG, NOTIFICATION_ID)
        lastNotificationState = null
    }

    private fun createNotificationChannel() {
        val channel =
            NotificationChannel(
                    CHANNEL_ID,
                    context.getString(
                        R.string.accessibility_hearing_device_notification_channel_name
                    ),
                    NotificationManager.IMPORTANCE_HIGH,
                )
                .apply { lockscreenVisibility = Notification.VISIBILITY_PRIVATE }
        // NotificationManager.createNotificationChannel will only create a new channel if it's not
        // already present. Repeated calls with the same CHANNEL_ID are ignored.
        notificationManager.createNotificationChannel(channel)
    }

    private fun handlePresetNext(target: TargetDevice) {
        val presetController = presetController ?: return
        val presetDevices = trackedDevices.filter { presetController.isConnectedToHap(it.device) }
        val targetDevices =
            when (target) {
                TargetDevice.LEFT -> presetDevices.filter { it.getDeviceSide() == SIDE_LEFT }
                TargetDevice.RIGHT -> presetDevices.filter { it.getDeviceSide() == SIDE_RIGHT }
                else -> presetDevices
            }
        if (targetDevices.isEmpty()) return

        val nextPreset = getNextPreset(targetDevices.first().device)
        if (nextPreset == null) {
            showFeedback(context.getString(R.string.hearing_devices_presets_error))
            return
        }
        if (nextPreset.name.isNotEmpty()) {
            val feedbackResId =
                when (target) {
                    TargetDevice.LEFT -> R.string.accessibility_hearing_device_preset_left_feedback
                    TargetDevice.RIGHT ->
                        R.string.accessibility_hearing_device_preset_right_feedback
                    else -> R.string.accessibility_hearing_device_preset_change_feedback
                }
            showFeedback(context.getString(feedbackResId, nextPreset.name))
        }

        for (device in targetDevices) {
            localActivePreset[device.address] = nextPreset.index
        }

        presetAdjustJob?.cancel()
        presetAdjustJob = mainScope.launch {
            delay(PRESET_ADJUST_DEBOUNCE_MS)
            selectPresetForDevices(targetDevices.map { it.device }, nextPreset.index)
        }
    }

    private fun handleAmbientToggle() {
        ambientTargetDevice =
            when (ambientTargetDevice) {
                TargetDevice.LEFT -> TargetDevice.RIGHT
                else -> TargetDevice.LEFT
            }
        refreshNotification()
    }

    private fun handleAmbientAdjust(direction: Int) {
        val controller = ambientVolumeController ?: return

        val event =
            if (direction > 0) {
                when (ambientTargetDevice) {
                    TargetDevice.LEFT ->
                        HearingDevicesUiEvent.HEARING_DEVICE_NOTIFICATION_AMBIENT_UP_LEFT
                    TargetDevice.RIGHT ->
                        HearingDevicesUiEvent.HEARING_DEVICE_NOTIFICATION_AMBIENT_UP_RIGHT
                    else -> HearingDevicesUiEvent.HEARING_DEVICE_NOTIFICATION_AMBIENT_UP_UNIFIED
                }
            } else {
                when (ambientTargetDevice) {
                    TargetDevice.LEFT ->
                        HearingDevicesUiEvent.HEARING_DEVICE_NOTIFICATION_AMBIENT_DOWN_LEFT
                    TargetDevice.RIGHT ->
                        HearingDevicesUiEvent.HEARING_DEVICE_NOTIFICATION_AMBIENT_DOWN_RIGHT
                    else -> HearingDevicesUiEvent.HEARING_DEVICE_NOTIFICATION_AMBIENT_DOWN_UNIFIED
                }
            }
        uiLogger.log(event)

        val targetDevices =
            when (ambientTargetDevice) {
                TargetDevice.LEFT -> trackedDevices.filter { it.getDeviceSide() == SIDE_LEFT }
                TargetDevice.RIGHT -> trackedDevices.filter { it.getDeviceSide() == SIDE_RIGHT }
                else -> trackedDevices
            }
        if (targetDevices.isEmpty()) return

        var percentage: Int? = null
        for (device in targetDevices) {
            val min = controller.getAmbientMin(device.device)
            val max = controller.getAmbientMax(device.device)
            val current = localAmbientVolume[device.address] ?: controller.getAmbient(device.device)
            val step = maxOf(1, (max - min) * 5 / 100)
            val targetVolume = (current + (direction * step)).coerceIn(min, max)
            localAmbientVolume[device.address] = targetVolume
            if (percentage == null) {
                percentage = if (max > min) ((targetVolume - min) * 100) / (max - min) else 0
            }
        }

        for (device in targetDevices) {
            localAmbientMuted[device.address] = false
        }

        val feedbackResId =
            when (ambientTargetDevice) {
                TargetDevice.LEFT -> R.string.accessibility_hearing_device_ambient_left_feedback
                TargetDevice.RIGHT -> R.string.accessibility_hearing_device_ambient_right_feedback
                else -> R.string.accessibility_hearing_device_ambient_change_feedback
            }
        // show the ui feedback first for better user experience
        showFeedback(context.getString(feedbackResId, percentage))

        ambientAdjustJob?.cancel()
        ambientAdjustJob = mainScope.launch {
            delay(AMBIENT_ADJUST_DEBOUNCE_MS)

            var needDelay = false
            for (device in targetDevices) {
                if (controller.getMute(device.device) == AudioInputControl.MUTE_MUTED) {
                    controller.setMuted(device.device, false)
                    needDelay = true
                }
            }

            if (needDelay) {
                delay(BT_COMMAND_DELAY_MS)
            }

            for (device in targetDevices) {
                localAmbientVolume[device.address]?.let { volume ->
                    controller.setAmbient(device.device, volume)
                }
            }
        }
    }

    private fun selectPresetForDevices(devices: Collection<BluetoothDevice>, presetIndex: Int) {
        val controller = presetController ?: return
        for (device in devices) {
            val supportSynchronized = controller.supportsSynchronizedPresets(device)
            val groupId = controller.getHapGroupId(device)
            if (supportSynchronized && groupId != BluetoothCsipSetCoordinator.GROUP_ID_INVALID) {
                controller.selectPresetForGroup(groupId, presetIndex)
                break // Group change applies to both, exit loop
            } else {
                controller.selectPreset(device, presetIndex)
            }
        }
    }

    private fun getNextPreset(device: BluetoothDevice): BluetoothHapPresetInfo? {
        val controller = presetController ?: return null
        val allPresets = controller.getPresetInfos(device)
        if (allPresets.isEmpty()) return null

        val currentPresetIndex =
            localActivePreset[device.address] ?: controller.getActivePreset(device)
        val currentIndex = allPresets.indexOfFirst { it.index == currentPresetIndex }

        val nextIndex =
            if (currentIndex == -1 || currentIndex == allPresets.lastIndex) {
                0
            } else {
                currentIndex + 1
            }
        return allPresets[nextIndex]
    }

    private fun isPresetListsIdentical(devices: Collection<BluetoothDevice>): Boolean {
        val controller = presetController ?: return false
        if (devices.size <= 1) return true
        val firstPresets =
            controller.getPresetInfos(devices.first()).associate { it.index to it.name }
        return devices.drop(1).all { device ->
            val presets = controller.getPresetInfos(device).associate { it.index to it.name }
            presets == firstPresets
        }
    }

    private fun isAmbientIdentical(devices: Collection<CachedBluetoothDevice>): Boolean {
        val controller = ambientVolumeController ?: return true
        val ambientDevices = devices.filter { controller.isAmbientControlAvailable(it.device) }
        if (ambientDevices.size <= 1) return true

        val first = ambientDevices.first()
        val firstMin = controller.getAmbientMin(first.device)
        val firstMax = controller.getAmbientMax(first.device)
        val firstVal = controller.getAmbient(first.device)
        val firstMute = controller.getMute(first.device) == AudioInputControl.MUTE_MUTED

        return ambientDevices.drop(1).all {
            controller.getAmbientMin(it.device) == firstMin &&
                controller.getAmbientMax(it.device) == firstMax &&
                controller.getAmbient(it.device) == firstVal &&
                (controller.getMute(it.device) == AudioInputControl.MUTE_MUTED) == firstMute
        }
    }

    private fun showFeedback(text: String) {
        showFeedback(text, true)
    }

    private fun showFeedback(text: String, immediate: Boolean) {
        feedbackText = text
        displayState = DisplayState.FEEDBACK
        resetToStatusJob?.cancel()
        resetToStatusJob = mainScope.launch {
            delay(FEEDBACK_TEXT_DURATION_MS)
            displayState = DisplayState.STATUS
            feedbackText = null
            localAmbientVolume.clear()
            localAmbientMuted.clear()
            localActivePreset.clear()
            refreshNotification()
        }
        if (immediate) {
            refreshNotificationImmediately()
        } else {
            refreshNotification()
        }
    }

    private fun Notification.Builder.addAction(address: String, action: String, actionsCount: Int) {
        val titleResId =
            when (action) {
                ACTION_PRESET_NEXT -> R.string.accessibility_hearing_device_preset_change
                ACTION_PRESET_NEXT_LEFT -> R.string.accessibility_hearing_device_preset_left
                ACTION_PRESET_NEXT_RIGHT -> R.string.accessibility_hearing_device_preset_right
                ACTION_AMBIENT_DOWN -> R.string.accessibility_hearing_device_ambient_down
                ACTION_AMBIENT_UP -> R.string.accessibility_hearing_device_ambient_up
                ACTION_AMBIENT_TOGGLE -> {
                    if (ambientTargetDevice == TargetDevice.LEFT) {
                        R.string.accessibility_hearing_device_ambient_left
                    } else {
                        R.string.accessibility_hearing_device_ambient_right
                    }
                }
                else -> R.string.accessibility_hearing_device_preset_change
            }
        val iconResId =
            when (action) {
                ACTION_AMBIENT_DOWN -> R.drawable.ic_remove
                ACTION_AMBIENT_UP -> R.drawable.ic_add
                ACTION_AMBIENT_TOGGLE -> {
                    if (ambientTargetDevice == TargetDevice.LEFT) {
                        R.drawable.ic_hearing_aid
                    } else {
                        R.drawable.ic_hearing_aid_right
                    }
                }
                else -> R.drawable.ic_hearing_device_preset
            }
        val styleHint =
            when (action) {
                ACTION_AMBIENT_DOWN,
                ACTION_AMBIENT_UP,
                ACTION_AMBIENT_TOGGLE -> Notification.Action.STYLE_ICON_ONLY
                else -> {
                    if (actionsCount < 3) {
                        Notification.Action.STYLE_ICON_AND_TEXT
                    } else {
                        Notification.Action.STYLE_ICON_ONLY
                    }
                }
            }
        addAction(
            Notification.Action.Builder(
                    Icon.createWithResource(context, iconResId),
                    context.getString(titleResId),
                    getPendingBroadcastIntent(address, action),
                )
                .setStyleHint(styleHint)
                .build()
        )
    }

    @VisibleForTesting
    fun getDeviceDetailsPendingIntent(address: String): PendingIntent? {
        val intent =
            Intent(ACTION_BLUETOOTH_DEVICE_DETAILS).apply {
                setPackage(context.getSettingsPackageName())
                putExtra(
                    EXTRA_SHOW_FRAGMENT_ARGUMENTS,
                    Bundle().apply { putString(KEY_BLUETOOTH_ADDRESS, address) },
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }

        return PendingIntent.getActivityAsUser(
            context,
            address.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            null,
            UserHandle.CURRENT,
        )
    }

    private fun getLowestBatteryLevel(device: CachedBluetoothDevice): Int? {
        val batteryLevels = mutableListOf<Int>()

        device.batteryLevelsInfo?.let { info ->
            val leftLevel = info.leftBatteryLevel
            val rightLevel = info.rightBatteryLevel
            if (leftLevel != BluetoothDevice.BATTERY_LEVEL_UNKNOWN) {
                batteryLevels.add(leftLevel)
            }
            if (rightLevel != BluetoothDevice.BATTERY_LEVEL_UNKNOWN) {
                batteryLevels.add(rightLevel)
            }
        }

        trackedDevices.forEach { trackedDevice ->
            val level = trackedDevice.batteryLevel
            if (level != BluetoothDevice.BATTERY_LEVEL_UNKNOWN) {
                batteryLevels.add(level)
            }
        }

        return batteryLevels.minOrNull()
    }

    private fun getLargeIcon(device: CachedBluetoothDevice): Icon? {
        val bluetoothDevice = device.device
        val iconUri =
            BluetoothUtils.getUriMetaData(bluetoothDevice, BluetoothDevice.METADATA_MAIN_ICON)
                ?: return null
        if (!context.isValidUri(iconUri)) {
            Log.w(TAG, "Rejected unsafe icon URI: $iconUri")
            return null
        }
        try {
            context.contentResolver.takePersistableUriPermission(
                iconUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (e: SecurityException) {
            Log.e(TAG, "Failed to take persistable permission for: $iconUri", e)
        }
        try {
            val source = ImageDecoder.createSource(context.contentResolver, iconUri)
            val bitmap =
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            return Icon.createWithBitmap(bitmap)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get bitmap for: $iconUri", e)
        }
        return null
    }

    private fun getPendingBroadcastIntent(address: String, action: String): PendingIntent {
        val intent =
            Intent(action).apply {
                setPackage(context.packageName)
                putExtra(KEY_BLUETOOTH_ADDRESS, address)
            }
        return PendingIntent.getBroadcast(
            context,
            address.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun getBatteryMessage(
        device: CachedBluetoothDevice,
        isAmbientToggleActive: Boolean = false,
    ): String {
        device.batteryLevelsInfo?.let { info ->
            val leftLevel = info.leftBatteryLevel
            val rightLevel = info.rightBatteryLevel
            val isLeftValid = leftLevel != BluetoothDevice.BATTERY_LEVEL_UNKNOWN
            val isRightValid = rightLevel != BluetoothDevice.BATTERY_LEVEL_UNKNOWN

            if (isAmbientToggleActive) {
                if (ambientTargetDevice == TargetDevice.LEFT && isLeftValid) {
                    return context.getString(
                        R.string.accessibility_hearing_device_left_battery_level,
                        Utils.formatPercentage(leftLevel),
                    )
                } else if (ambientTargetDevice == TargetDevice.RIGHT && isRightValid) {
                    return context.getString(
                        R.string.accessibility_hearing_device_right_battery_level,
                        Utils.formatPercentage(rightLevel),
                    )
                }
            }

            when {
                isLeftValid && isRightValid ->
                    return context.getString(
                        R.string.accessibility_hearing_device_left_right_battery_level,
                        Utils.formatPercentage(leftLevel),
                        Utils.formatPercentage(rightLevel),
                    )
                isLeftValid ->
                    return context.getString(
                        R.string.accessibility_hearing_device_left_battery_level,
                        Utils.formatPercentage(leftLevel),
                    )
                isRightValid ->
                    return context.getString(
                        R.string.accessibility_hearing_device_right_battery_level,
                        Utils.formatPercentage(rightLevel),
                    )
                else -> {
                    // Do nothing, return the message from fallback
                }
            }
        }

        // Fallback to single battery level if no valid left/right levels
        val batteryLevel = device.batteryLevel
        return if (batteryLevel == BluetoothDevice.BATTERY_LEVEL_UNKNOWN) {
            ""
        } else {
            context.getString(
                R.string.accessibility_hearing_device_battery_level,
                Utils.formatPercentage(batteryLevel),
            )
        }
    }

    private fun getStatusMessage(device: CachedBluetoothDevice): String {
        val isActive =
            device.isActiveDevice(BluetoothProfile.HEARING_AID) ||
                device.isActiveDevice(BluetoothProfile.LE_AUDIO)
        return if (isActive) {
            context.getString(R.string.quick_settings_hearing_devices_connected)
        } else {
            context.getString(R.string.quick_settings_bluetooth_device_connected)
        }
    }

    // PresetController.PresetControlCallback
    override fun onHapClientServiceConnected() {
        mainScope.launch { checkConnectedDevices(bluetoothRepository.connectedDevices.value) }
    }

    override fun onPresetChangedFromRemote(device: BluetoothDevice, presetIndex: Int) {
        Log.i(TAG, "onPresetChangedFromRemote: device=${device.address}, presetIndex=$presetIndex")
        mainScope.launch {
            val cachedDevice = trackedDevices.find { it.device == device } ?: return@launch

            // Skip remote feedback if showing local tap feedback to prevent flickers
            if (displayState == DisplayState.FEEDBACK) {
                refreshNotification()
                return@launch
            }

            val presetController = presetController ?: return@launch
            val allPresets = presetController.getPresetInfos(device)
            val activePreset = allPresets.find { it.index == presetIndex }
            if (activePreset != null && activePreset.name.isNotEmpty()) {
                val feedbackResId =
                    if (presetTargetDevice == TargetDevice.UNIFIED) {
                        R.string.accessibility_hearing_device_preset_change_feedback
                    } else {
                        when (cachedDevice.getDeviceSide()) {
                            SIDE_LEFT -> R.string.accessibility_hearing_device_preset_left_feedback
                            SIDE_RIGHT ->
                                R.string.accessibility_hearing_device_preset_right_feedback
                            else -> R.string.accessibility_hearing_device_preset_change_feedback
                        }
                    }
                showFeedback(context.getString(feedbackResId, activePreset.name), false)
            }
        }
    }

    override fun onPresetInfoChangedFromRemote(
        device: BluetoothDevice,
        presetInfos: List<BluetoothHapPresetInfo>,
    ) {
        mainScope.launch { refreshNotification() }
    }

    override fun onPresetGroupSelectionFailedFromRemote(hapGroupId: Int) {
        Log.w(TAG, "onPresetGroupSelectionFailedFromRemote: groupId=$hapGroupId")
    }

    override fun onCommandFailedFromRemote() {
        Log.w(TAG, "onCommandFailedFromRemote")
    }

    // AmbientVolumeController.AmbientVolumeControlCallback
    override fun onVolumeControlServiceConnected() {
        mainScope.launch { checkConnectedDevices(bluetoothRepository.connectedDevices.value) }
    }

    override fun onAmbientChanged(device: BluetoothDevice, gainSettings: Int) {
        Log.i(TAG, "onAmbientChanged: device=${device.address}, gainSettings=$gainSettings")
        mainScope.launch {
            val cachedDevice = trackedDevices.find { it.device == device } ?: return@launch
            localAmbientVolume.remove(device.address)
            // Skip remote feedback if showing local tap feedback to prevent flickers
            if (displayState == DisplayState.FEEDBACK) {
                refreshNotification()
                return@launch
            }

            val controller = ambientVolumeController ?: return@launch
            val min = controller.getAmbientMin(device)
            val max = controller.getAmbientMax(device)
            val percentage = if (max > min) ((gainSettings - min) * 100) / (max - min) else 0

            val feedbackResId =
                if (ambientTargetDevice == TargetDevice.UNIFIED) {
                    R.string.accessibility_hearing_device_ambient_change_feedback
                } else {
                    when (cachedDevice.getDeviceSide()) {
                        SIDE_LEFT -> R.string.accessibility_hearing_device_ambient_left_feedback
                        SIDE_RIGHT -> R.string.accessibility_hearing_device_ambient_right_feedback
                        else -> R.string.accessibility_hearing_device_ambient_change_feedback
                    }
                }
            showFeedback(context.getString(feedbackResId, percentage), false)
        }
    }

    override fun onMuteChanged(device: BluetoothDevice, mute: Int) {
        Log.i(TAG, "onMuteChanged: device=${device.address}, mute=$mute")
        mainScope.launch {
            val cachedDevice = trackedDevices.find { it.device == device } ?: return@launch
            localAmbientMuted.remove(cachedDevice.address)
            refreshNotification()
        }
    }

    override fun onCommandFailed(device: BluetoothDevice) {
        Log.w(TAG, "onCommandFailed: device=${device.address}")
    }

    companion object {
        private const val TAG = "HearingDeviceNotificationStartable"
        private const val CHANNEL_ID = "hearing_device_status"
        private const val NOTIFICATION_ID = 101

        private const val EXTRA_SHOW_FRAGMENT_ARGUMENTS = ":settings:show_fragment_args"
        private const val KEY_BLUETOOTH_ADDRESS = "device_address"

        private const val ACTION_BLUETOOTH_DEVICE_DETAILS =
            "com.android.settings.BLUETOOTH_DEVICE_DETAIL_SETTINGS"
        private const val ACTION_DISMISS_NOTIFICATION =
            "com.android.systemui.accessibility.hearingaid.DISMISS_NOTIFICATION"
        private const val ACTION_PRESET_NEXT =
            "com.android.systemui.accessibility.hearingaid.notification.PRESET_NEXT"
        private const val ACTION_PRESET_NEXT_LEFT =
            "com.android.systemui.accessibility.hearingaid.notification.PRESET_NEXT_LEFT"
        private const val ACTION_PRESET_NEXT_RIGHT =
            "com.android.systemui.accessibility.hearingaid.notification.PRESET_NEXT_RIGHT"
        private const val ACTION_AMBIENT_TOGGLE =
            "com.android.systemui.accessibility.hearingaid.notification.AMBIENT_TOGGLE"
        private const val ACTION_AMBIENT_DOWN =
            "com.android.systemui.accessibility.hearingaid.notification.AMBIENT_DOWN"
        private const val ACTION_AMBIENT_UP =
            "com.android.systemui.accessibility.hearingaid.notification.AMBIENT_UP"

        private const val FEEDBACK_TEXT_DURATION_MS = 2000L
        private const val REFRESH_DELAY_MS = 500L

        @VisibleForTesting const val AMBIENT_ADJUST_DEBOUNCE_MS = 300L
        @VisibleForTesting const val PRESET_ADJUST_DEBOUNCE_MS = 300L
        @VisibleForTesting const val BT_COMMAND_DELAY_MS = 1000L
    }

    private fun Context.getSettingsPackageName(): String {
        val intent = Intent(Settings.ACTION_SETTINGS)
        val resolveInfo =
            packageManager.resolveActivity(
                intent,
                PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY,
            )
        return resolveInfo?.activityInfo?.packageName ?: "com.android.settings"
    }

    private fun Context.isValidUri(uri: Uri): Boolean {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            return false
        }

        val authority = uri.authority ?: return false
        val providerInfo =
            context.packageManager.resolveContentProvider(authority, 0) ?: return false
        val appInfo = providerInfo.applicationInfo ?: return false

        return (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
            (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }
}

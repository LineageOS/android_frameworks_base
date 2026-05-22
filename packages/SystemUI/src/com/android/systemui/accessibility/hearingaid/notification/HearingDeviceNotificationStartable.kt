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
import android.bluetooth.BluetoothCsipSetCoordinator
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHapPresetInfo
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.UserHandle
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.VisibleForTesting
import com.android.settingslib.Utils
import com.android.settingslib.bluetooth.CachedBluetoothDevice
import com.android.settingslib.bluetooth.HearingAidInfo.DeviceSide.SIDE_LEFT
import com.android.settingslib.bluetooth.HearingAidInfo.DeviceSide.SIDE_RIGHT
import com.android.settingslib.bluetooth.LocalBluetoothManager
import com.android.settingslib.bluetooth.hearingdevices.AmbientVolumeController
import com.android.settingslib.bluetooth.hearingdevices.PresetController
import com.android.systemui.CoreStartable
import com.android.systemui.Flags
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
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
    @Application private val applicationScope: CoroutineScope,
    private val localBluetoothManager: LocalBluetoothManager?,
) : CoreStartable, CachedBluetoothDevice.Callback, PresetController.PresetControlCallback {

    private var targetDevice: CachedBluetoothDevice? = null
    private val trackedDevices = mutableSetOf<CachedBluetoothDevice>()
    @VisibleForTesting var presetController: PresetController? = null
    @VisibleForTesting var ambientVolumeController: AmbientVolumeController? = null
    private var displayState: DisplayState = DisplayState.STATUS
    private var feedbackText: String? = null
    private var resetToStatusJob: Job? = null

    enum class DisplayState {
        STATUS,
        FEEDBACK,
    }

    private enum class TargetDevice {
        UNIFIED,
        LEFT,
        RIGHT,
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
                ambientVolumeController = AmbientVolumeController(manager.profileManager, null)
            }
        }

        applicationScope.launch {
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
                        address?.let { dismissController.dismissNotification(it) }
                    }
                    ACTION_PRESET_NEXT -> {
                        handlePresetNext(TargetDevice.UNIFIED)
                    }
                    ACTION_PRESET_NEXT_LEFT -> {
                        handlePresetNext(TargetDevice.LEFT)
                    }
                    ACTION_PRESET_NEXT_RIGHT -> {
                        handlePresetNext(TargetDevice.RIGHT)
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
        val activeHearingDevices =
            hearingDevices.filter {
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
            trackedDevices.remove(device)
            dismissController.removeDevice(device.address)
        }
        devicesToAdd.forEach { device ->
            device.registerCallback(mainExecutor, this)
            trackedDevices.add(device)
        }
    }

    private fun clearTrackedDevices() {
        targetDevice = null
        trackedDevices.forEach { it.unregisterCallback(this) }
        trackedDevices.clear()
        dismissController.reset()
    }

    private fun updateNotification(device: CachedBluetoothDevice) {
        if (
            isValidForNotification(device) &&
                dismissController.updateAndCheckNotification(device.address, device.batteryLevel)
        ) {
            postNotification(device)
        } else {
            cancelNotification()
        }
    }

    private fun refreshNotification() {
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
        val cachedDevices = trackedDevices
        val presetCachedDevices =
            cachedDevices.filter { presetController?.isConnectedToHap(it.device) == true }
        val supportsPreset = presetCachedDevices.isNotEmpty()
        val isPresetIdentical = isPresetListsIdentical(presetCachedDevices.map { it.device })
        val isPresetBilateral =
            presetCachedDevices.any { it.getDeviceSide() == SIDE_LEFT } &&
                presetCachedDevices.any { it.getDeviceSide() == SIDE_RIGHT }

        val textMessage =
            when {
                displayState == DisplayState.FEEDBACK -> {
                    feedbackText ?: ""
                }
                else -> {
                    val batteryMessage = getBatteryMessage(device)
                    val statusMessage = getStatusMessage(device)
                    if (batteryMessage.isEmpty()) {
                        statusMessage
                    } else {
                        "$batteryMessage • $statusMessage"
                    }
                }
            }

        val builder =
            Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(com.android.internal.R.drawable.ic_bt_hearing_aid)
                .setContentTitle(device.name)
                .setContentText(textMessage)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setCategory(Notification.CATEGORY_SYSTEM)
                .setOnlyAlertOnce(true)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setOngoing(true)
                .setAutoCancel(false)
                .setDeleteIntent(getPendingBroadcastIntent(device, ACTION_DISMISS_NOTIFICATION))
                .addExtras(
                    Bundle().apply {
                        putString(
                            Notification.EXTRA_SUBSTITUTE_APP_NAME,
                            context.getString(com.android.internal.R.string.android_system_label),
                        )
                        putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, true)
                    }
                )

        if (supportsPreset) {
            if (isPresetIdentical) {
                builder.addAction(device, ACTION_PRESET_NEXT)
            } else if (isPresetBilateral) {
                builder.addAction(device, ACTION_PRESET_NEXT_LEFT)
                builder.addAction(device, ACTION_PRESET_NEXT_RIGHT)
            }
        }

        val notification =
            builder.build().apply {
                flags = flags or (Notification.FLAG_NO_CLEAR or Notification.FLAG_ONGOING_EVENT)
            }
        if (notification.actions.isNullOrEmpty()) {
            cancelNotification()
            return
        }

        notificationManager.notify(TAG, NOTIFICATION_ID, notification)
    }

    private fun cancelNotification() {
        notificationManager.cancel(TAG, NOTIFICATION_ID)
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
                TargetDevice.UNIFIED -> presetDevices
                TargetDevice.LEFT -> presetDevices.filter { it.getDeviceSide() == SIDE_LEFT }
                TargetDevice.RIGHT -> presetDevices.filter { it.getDeviceSide() == SIDE_RIGHT }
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
                    TargetDevice.UNIFIED ->
                        R.string.accessibility_hearing_device_preset_change_feedback
                    TargetDevice.LEFT -> R.string.accessibility_hearing_device_preset_left_feedback
                    TargetDevice.RIGHT ->
                        R.string.accessibility_hearing_device_preset_right_feedback
                }
            showFeedback(context.getString(feedbackResId, nextPreset.name))
        }
        selectPresetForDevices(targetDevices.map { it.device }, nextPreset.index)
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

        val currentPresetIndex = controller.getActivePreset(device)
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

    private fun showFeedback(text: String) {
        feedbackText = text
        displayState = DisplayState.FEEDBACK
        resetToStatusJob?.cancel()
        resetToStatusJob =
            applicationScope.launch {
                delay(FEEDBACK_TEXT_DURATION_MS)
                displayState = DisplayState.STATUS
                feedbackText = null
                refreshNotification()
            }
        refreshNotification()
    }

    private fun Notification.Builder.addAction(device: CachedBluetoothDevice, action: String) {
        val titleResId =
            when (action) {
                ACTION_PRESET_NEXT -> R.string.accessibility_hearing_device_preset_change
                ACTION_PRESET_NEXT_LEFT -> R.string.accessibility_hearing_device_preset_left
                ACTION_PRESET_NEXT_RIGHT -> R.string.accessibility_hearing_device_preset_right
                else -> R.string.accessibility_hearing_device_preset_change
            }
        val iconResId = R.drawable.ic_hearing_device_preset
        addAction(
            Notification.Action.Builder(
                    Icon.createWithResource(context, iconResId),
                    context.getString(titleResId),
                    getPendingBroadcastIntent(device, action),
                )
                .build()
        )
    }

    @VisibleForTesting
    fun getDeviceDetailsPendingIntent(device: CachedBluetoothDevice): PendingIntent? {
        val intent =
            Intent(ACTION_BLUETOOTH_DEVICE_DETAILS).apply {
                putExtra(
                    EXTRA_SHOW_FRAGMENT_ARGUMENTS,
                    Bundle().apply { putString(KEY_BLUETOOTH_ADDRESS, device.address) },
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }

        return PendingIntent.getActivityAsUser(
            context,
            device.address.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            null,
            UserHandle.CURRENT,
        )
    }

    private fun getPendingBroadcastIntent(
        device: CachedBluetoothDevice,
        action: String,
    ): PendingIntent {
        val intent =
            Intent(action).apply {
                setPackage(context.packageName)
                putExtra(KEY_BLUETOOTH_ADDRESS, device.address)
            }
        return PendingIntent.getBroadcast(
            context,
            device.address.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun getBatteryMessage(device: CachedBluetoothDevice): String {
        device.batteryLevelsInfo?.let { info ->
            val leftLevel = info.leftBatteryLevel
            val rightLevel = info.rightBatteryLevel
            val isLeftValid = leftLevel != BluetoothDevice.BATTERY_LEVEL_UNKNOWN
            val isRightValid = rightLevel != BluetoothDevice.BATTERY_LEVEL_UNKNOWN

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
        mainScope.launch {
            // Skip remote feedback if showing local tap feedback to prevent flickers
            if (displayState == DisplayState.FEEDBACK) {
                refreshNotification()
                return@launch
            }

            val targetDevice = targetDevice ?: return@launch
            val presetController = presetController ?: return@launch
            val allPresets = presetController.getPresetInfos(device)
            val activePreset = allPresets.find { it.index == presetIndex }
            if (activePreset != null && activePreset.name.isNotEmpty()) {
                val cachedDevice = trackedDevices.find { it.device == device } ?: targetDevice
                val feedbackResId =
                    when (cachedDevice.getDeviceSide()) {
                        SIDE_LEFT -> R.string.accessibility_hearing_device_preset_left_feedback
                        SIDE_RIGHT -> R.string.accessibility_hearing_device_preset_right_feedback
                        else -> R.string.accessibility_hearing_device_preset_change_feedback
                    }
                showFeedback(context.getString(feedbackResId, activePreset.name))
            }
        }
    }

    override fun onPresetInfoChangedFromRemote(
        device: BluetoothDevice,
        presetInfos: List<BluetoothHapPresetInfo>,
    ) {
        mainScope.launch { refreshNotification() }
    }

    override fun onPresetGroupSelectionFailedFromRemote(hapGroupId: Int) {}

    override fun onCommandFailedFromRemote() {}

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

        private const val FEEDBACK_TEXT_DURATION_MS = 2000L
    }
}

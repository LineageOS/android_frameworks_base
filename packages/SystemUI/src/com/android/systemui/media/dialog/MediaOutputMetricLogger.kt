/*
 * Copyright (C) 2020 The Android Open Source Project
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
package com.android.systemui.media.dialog

import android.app.settings.mediaoutput.MediaOutputEnum
import android.app.settings.mediaoutput.MediaOutputEnum.SUGGESTION_PROVIDER_DEVICE_SUGGESTIONS_API_APP
import android.app.settings.mediaoutput.MediaOutputEnum.SUGGESTION_PROVIDER_DEVICE_SUGGESTIONS_API_OTHER
import android.app.settings.mediaoutput.MediaOutputEnum.SUGGESTION_PROVIDER_ROUTE_LISTING_PREFERENCE
import android.content.Context
import android.content.pm.ApplicationInfo
import android.media.MediaRoute2ProviderService.REASON_INVALID_COMMAND
import android.media.MediaRoute2ProviderService.REASON_NETWORK_ERROR
import android.media.MediaRoute2ProviderService.REASON_REJECTED
import android.media.MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE
import android.media.MediaRoute2ProviderService.REASON_UNKNOWN_ERROR
import android.util.Log
import com.android.settingslib.media.MediaDevice
import com.android.settingslib.media.MediaDevice.MediaDeviceType.TYPE_3POINT5_MM_AUDIO_DEVICE
import com.android.settingslib.media.MediaDevice.MediaDeviceType.TYPE_BLUETOOTH_DEVICE
import com.android.settingslib.media.MediaDevice.MediaDeviceType.TYPE_CAST_DEVICE
import com.android.settingslib.media.MediaDevice.MediaDeviceType.TYPE_CAST_GROUP_DEVICE
import com.android.settingslib.media.MediaDevice.MediaDeviceType.TYPE_PHONE_DEVICE
import com.android.settingslib.media.MediaDevice.MediaDeviceType.TYPE_REMOTE_AUDIO_VIDEO_RECEIVER
import com.android.settingslib.media.MediaDevice.MediaDeviceType.TYPE_USB_C_AUDIO_DEVICE
import com.android.settingslib.media.MediaDevice.SUGGESTION_PROVIDER_DEVICE_SUGGESTION_APP
import com.android.settingslib.media.MediaDevice.SUGGESTION_PROVIDER_DEVICE_SUGGESTION_OTHER
import com.android.settingslib.media.MediaDevice.SUGGESTION_PROVIDER_RLP
import com.android.settingslib.media.MediaDevice.SUGGESTION_PROVIDER_UNSPECIFIED
import com.android.systemui.media.dialog.MediaItem.DeviceMediaItem
import com.android.systemui.media.dialog.data.model.MediaDeviceModel
import com.android.systemui.shared.system.SysUiStatsLog

/** Metric logger for media output features. */
class MediaOutputMetricLogger(
    private val mContext: Context,
    private val mPackageName: String?,
    private val analyticsInstanceId: Int = 0,
) {
    private var mSourceDevice: DeviceLogEntity? = null
    private var mTargetDevice: DeviceLogEntity? = null
    private var mWiredDeviceCount = 0
    private var mConnectedBluetoothDeviceCount = 0
    private var mRemoteDeviceCount = 0
    private var mAppliedDeviceCountWithinRemoteGroup = 0

    private data class DeviceLogEntity(
        val deviceType: Int,
        val isSuggestedDevice: Boolean,
        val suggestionProvider: Int,
        val isConnected: Boolean,
        val hasOngoingSession: Boolean,
    )

    private fun MediaDevice.toDeviceLogEntity() =
        DeviceLogEntity(
            deviceType = this.deviceType,
            isSuggestedDevice = this.isSuggestedDevice,
            suggestionProvider = this.suggestionProvider,
            isConnected = this.isConnected,
            hasOngoingSession = this.hasOngoingSession(),
        )

    private fun MediaDeviceModel.toDeviceLogEntity() =
        DeviceLogEntity(
            deviceType = this.deviceType,
            isSuggestedDevice = this.isSuggestedDevice,
            suggestionProvider = this.suggestionProvider,
            isConnected = this.isConnected,
            hasOngoingSession = this.hasOngoingSession,
        )

    /**
     * Update the endpoints of a content switching operation. This method should be called before a
     * switching operation, so the metric logger can track source and target devices.
     *
     * @param source the current connected media device, might be null if nothing is connected
     * @param target the target media device for content switching to
     */
    fun updateOutputEndPoints(source: MediaDevice?, target: MediaDevice) {
        updateOutputEndPointsInternal(source?.toDeviceLogEntity(), target.toDeviceLogEntity())
    }

    /**
     * Update the endpoints of a content switching operation. This method should be called before a
     * switching operation, so the metric logger can track source and target devices.
     *
     * @param source the current connected media device model, might be null if nothing is connected
     * @param target the target media device model for content switching to
     */
    fun updateOutputEndPoints(source: MediaDeviceModel?, target: MediaDeviceModel) {
        updateOutputEndPointsInternal(source?.toDeviceLogEntity(), target.toDeviceLogEntity())
    }

    private fun updateOutputEndPointsInternal(source: DeviceLogEntity?, target: DeviceLogEntity) {
        mSourceDevice = source
        mTargetDevice = target

        if (DEBUG) {
            Log.d(TAG, "updateOutputEndPoints - source: $source, target: $target")
        }
    }

    /**
     * Do the metric logging of content switching success.
     *
     * @param selectedDeviceType string representation of the target media device
     * @param deviceItemList media item list for device count updating
     */
    @JvmName("logOutputItemSuccessMediaItem")
    fun logOutputItemSuccess(selectedDeviceType: String, deviceItemList: List<MediaItem>) {
        val entities =
            deviceItemList.filterIsInstance<DeviceMediaItem>().map {
                it.mediaDevice.toDeviceLogEntity()
            }
        logOutputItemSuccessInternal(selectedDeviceType, entities)
    }

    /**
     * Do the metric logging of content switching success.
     *
     * @param selectedDeviceType string representation of the target media device model
     * @param mediaDeviceModelList device list for device count updating
     */
    fun logOutputItemSuccess(
        selectedDeviceType: String,
        mediaDeviceModelList: List<MediaDeviceModel>,
    ) {
        val entities = mediaDeviceModelList.map { it.toDeviceLogEntity() }
        logOutputItemSuccessInternal(selectedDeviceType, entities)
    }

    private fun logOutputItemSuccessInternal(
        selectedDeviceType: String,
        deviceLogEntryList: List<DeviceLogEntity>,
    ) {
        if (DEBUG) {
            Log.d(TAG, "logOutputSuccess - selected device: $selectedDeviceType")
        }

        if (mSourceDevice == null && mTargetDevice == null) {
            return
        }

        updateLoggingCountInternal(deviceLogEntryList)

        SysUiStatsLog.write(
            SysUiStatsLog.MEDIAOUTPUT_OP_SWITCH_REPORTED,
            getLoggingDeviceType(mSourceDevice, true),
            getLoggingDeviceType(mTargetDevice, false),
            SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__RESULT__OK,
            SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SUBRESULT__NO_ERROR,
            getLoggingPackageName(),
            mWiredDeviceCount,
            mConnectedBluetoothDeviceCount,
            mRemoteDeviceCount,
            mAppliedDeviceCountWithinRemoteGroup,
            mTargetDevice?.isSuggestedDevice ?: false,
            mTargetDevice?.hasOngoingSession ?: false,
            getLoggingSuggestionProvider(mTargetDevice?.suggestionProvider),
            analyticsInstanceId,
        )
    }

    /**
     * Do the metric logging of volume adjustment.
     *
     * @param source the device being adjusted
     */
    fun logInteractionAdjustVolume(source: MediaDevice) {
        logInteractionAdjustVolumeInternal(source.toDeviceLogEntity())
    }

    /**
     * Do the metric logging of volume adjustment.
     *
     * @param source the device model being adjusted
     */
    fun logInteractionAdjustVolume(source: MediaDeviceModel) {
        logInteractionAdjustVolumeInternal(source.toDeviceLogEntity())
    }

    private fun logInteractionAdjustVolumeInternal(source: DeviceLogEntity) {
        if (DEBUG) {
            Log.d(TAG, "logInteraction - AdjustVolume")
        }
        logInteraction(
            SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__INTERACTION_TYPE__ADJUST_VOLUME,
            source,
        )
    }

    /**
     * Do the metric logging of transfer playback.
     *
     * @param target the device being switched to
     */
    fun logInteractionTransferPlayback(target: MediaDevice) {
        logInteractionTransferPlaybackInternal(target.toDeviceLogEntity())
    }

    /**
     * Do the metric logging of transfer playback.
     *
     * @param target the device model being switched to
     */
    fun logInteractionTransferPlayback(target: MediaDeviceModel) {
        logInteractionTransferPlaybackInternal(target.toDeviceLogEntity())
    }

    private fun logInteractionTransferPlaybackInternal(target: DeviceLogEntity) {
        if (DEBUG) Log.d(TAG, "logInteraction - TransferPlayback")
        logInteraction(
            SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__INTERACTION_TYPE__TRANSFER_PLAYBACK,
            target,
        )
    }

    /** Do the metric logging of tapping metadata. */
    fun logInteractionTapMetadata() {
        if (DEBUG) Log.d(TAG, "logInteraction - TapMetadata")
        logInteraction(
            SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__INTERACTION_TYPE__TAP_METADATA
        )
    }

    /** Do the metric logging of tapping connect new device button. */
    fun logInteractionConnectNewDevice() {
        if (DEBUG) Log.d(TAG, "logInteraction - ConnectNewDevice")
        logInteraction(
            SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__INTERACTION_TYPE__CONNECT_NEW_DEVICE
        )
    }

    /** Do the metric logging of tapping audio sharing button. */
    fun logInteractionShareAudio() {
        if (DEBUG) Log.d(TAG, "logInteraction - ShareAudio")
        logInteraction(
            SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__INTERACTION_TYPE__SHARE_AUDIO
        )
    }

    /** Do the metric logging of clicking the Missing Permissions link. */
    fun logInteractionResolveMissingPermissions() {
        if (DEBUG) Log.d(TAG, "logInteraction - ResolveMissingPermissions")
        logInteraction(
            SysUiStatsLog
                .MEDIA_OUTPUT_OP_INTERACTION_REPORTED__INTERACTION_TYPE__RESOLVE_MISSING_PERMISSIONS
        )
    }

    /** Do the metric logging of clicking the Done button. */
    fun logInteractionDismissWithButton() {
        if (DEBUG) Log.d(TAG, "logInteraction - DismissWithButton")
        logInteraction(
            SysUiStatsLog
                .MEDIA_OUTPUT_OP_INTERACTION_REPORTED__INTERACTION_TYPE__DISMISS_WITH_BUTTON
        )
    }

    /** Do the metric logging of stop sharing. */
    fun logInteractionStopSharing() {
        if (DEBUG) {
            Log.d(TAG, "logInteraction - Stop sharing")
        }
        logInteraction(
            SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__INTERACTION_TYPE__STOP_SHARING
        )
    }

    /** Do the metric logging of stop casting. */
    fun logInteractionStopCasting() {
        if (DEBUG) {
            Log.d(TAG, "logInteraction - Stop casting")
        }
        logInteraction(
            SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__INTERACTION_TYPE__STOP_CASTING
        )
    }

    /** Do the metric logging of device expansion. */
    fun logInteractionExpansion(source: MediaDevice) {
        logInteractionExpansionInternal(source.toDeviceLogEntity())
    }

    /** Do the metric logging of device expansion. */
    fun logInteractionExpansion(source: MediaDeviceModel) {
        logInteractionExpansionInternal(source.toDeviceLogEntity())
    }

    private fun logInteractionExpansionInternal(source: DeviceLogEntity) {
        if (DEBUG) {
            Log.d(TAG, "logInteraction - Expansion")
        }
        logInteraction(
            SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__INTERACTION_TYPE__EXPANSION,
            source,
        )
    }

    /** Do the metric logging of device contraction. */
    fun logInteractionContraction(source: MediaDevice) {
        logInteractionContractionInternal(source.toDeviceLogEntity())
    }

    /** Do the metric logging of device contraction. */
    fun logInteractionContraction(source: MediaDeviceModel) {
        logInteractionContractionInternal(source.toDeviceLogEntity())
    }

    private fun logInteractionContractionInternal(source: DeviceLogEntity) {
        if (DEBUG) {
            Log.d(TAG, "logInteraction - Contraction")
        }
        logInteraction(
            SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__INTERACTION_TYPE__CONTRACTION,
            source,
        )
    }

    private fun logInteraction(interactionType: Int, device: DeviceLogEntity? = null) {
        SysUiStatsLog.write(
            SysUiStatsLog.MEDIAOUTPUT_OP_INTERACTION_REPORT,
            interactionType,
            getInteractionDeviceType(device),
            getLoggingPackageName(),
            device?.isSuggestedDevice ?: false,
            getLoggingSuggestionProvider(device?.suggestionProvider),
            analyticsInstanceId,
        )
    }

    /**
     * Do the metric logging of content switching failure.
     *
     * @param deviceItemList media item list for device count updating
     * @param reason the reason of content switching failure
     */
    @JvmName("logOutputItemFailureMediaItem")
    fun logOutputItemFailure(deviceItemList: List<MediaItem>, reason: Int) {
        val entities =
            deviceItemList.filterIsInstance<DeviceMediaItem>().map {
                it.mediaDevice.toDeviceLogEntity()
            }
        logOutputItemFailureInternal(entities, reason)
    }

    /**
     * Do the metric logging of content switching failure.
     *
     * @param mediaDeviceModelList media device model list for device count updating
     * @param reason the reason of content switching failure
     */
    fun logOutputItemFailure(mediaDeviceModelList: List<MediaDeviceModel>, reason: Int) {
        val entities = mediaDeviceModelList.map { it.toDeviceLogEntity() }
        logOutputItemFailureInternal(entities, reason)
    }

    private fun logOutputItemFailureInternal(
        deviceLogEntryList: List<DeviceLogEntity>,
        reason: Int,
    ) {
        if (DEBUG) {
            Log.e(TAG, "logRequestFailed - $reason")
        }

        if (mSourceDevice == null && mTargetDevice == null) {
            return
        }

        updateLoggingCountInternal(deviceLogEntryList)

        SysUiStatsLog.write(
            SysUiStatsLog.MEDIAOUTPUT_OP_SWITCH_REPORTED,
            getLoggingDeviceType(mSourceDevice, true),
            getLoggingDeviceType(mTargetDevice, false),
            SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__RESULT__ERROR,
            getLoggingSwitchOpSubResult(reason),
            getLoggingPackageName(),
            mWiredDeviceCount,
            mConnectedBluetoothDeviceCount,
            mRemoteDeviceCount,
            mAppliedDeviceCountWithinRemoteGroup,
            mTargetDevice?.isSuggestedDevice ?: false,
            mTargetDevice?.hasOngoingSession ?: false,
            getLoggingSuggestionProvider(mTargetDevice?.suggestionProvider),
            analyticsInstanceId,
        )
    }

    private fun updateLoggingCountInternal(deviceLogEntryList: List<DeviceLogEntity>) {
        mRemoteDeviceCount = 0
        mConnectedBluetoothDeviceCount = 0
        mWiredDeviceCount = 0
        mAppliedDeviceCountWithinRemoteGroup = 0

        val connectedEntities = deviceLogEntryList.filter { it.isConnected }

        for (item in connectedEntities) {
            when (item.deviceType) {
                TYPE_3POINT5_MM_AUDIO_DEVICE,
                TYPE_USB_C_AUDIO_DEVICE -> mWiredDeviceCount++
                TYPE_BLUETOOTH_DEVICE -> mConnectedBluetoothDeviceCount++
                TYPE_CAST_DEVICE,
                TYPE_CAST_GROUP_DEVICE -> mRemoteDeviceCount++
                else -> {}
            }
        }

        if (DEBUG) {
            Log.d(
                TAG,
                "connected devices: wired: $mWiredDeviceCount" +
                    " bluetooth: $mConnectedBluetoothDeviceCount" +
                    " remote: $mRemoteDeviceCount",
            )
        }
    }

    private fun getLoggingDeviceType(device: DeviceLogEntity?, isSourceDevice: Boolean): Int {
        if (device == null) {
            return if (isSourceDevice)
                SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SOURCE__UNKNOWN_TYPE
            else SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__TARGET__UNKNOWN_TYPE
        }
        return when (device.deviceType) {
            TYPE_PHONE_DEVICE ->
                if (isSourceDevice)
                    SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SOURCE__BUILTIN_SPEAKER
                else SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__TARGET__BUILTIN_SPEAKER

            TYPE_3POINT5_MM_AUDIO_DEVICE ->
                if (isSourceDevice)
                    SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SOURCE__WIRED_3POINT5_MM_AUDIO
                else SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__TARGET__WIRED_3POINT5_MM_AUDIO

            TYPE_USB_C_AUDIO_DEVICE ->
                if (isSourceDevice)
                    SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SOURCE__USB_C_AUDIO
                else SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__TARGET__USB_C_AUDIO

            TYPE_BLUETOOTH_DEVICE ->
                if (isSourceDevice) SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SOURCE__BLUETOOTH
                else SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__TARGET__BLUETOOTH

            TYPE_CAST_DEVICE ->
                if (isSourceDevice)
                    SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SOURCE__REMOTE_SINGLE
                else SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__TARGET__REMOTE_SINGLE

            TYPE_CAST_GROUP_DEVICE ->
                if (isSourceDevice)
                    SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SOURCE__REMOTE_GROUP
                else SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__TARGET__REMOTE_GROUP

            TYPE_REMOTE_AUDIO_VIDEO_RECEIVER ->
                if (isSourceDevice) SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SOURCE__AVR
                else SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__TARGET__AVR

            else ->
                if (isSourceDevice)
                    SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SOURCE__UNKNOWN_TYPE
                else SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__TARGET__UNKNOWN_TYPE
        }
    }

    private fun getInteractionDeviceType(device: DeviceLogEntity?): Int {
        if (device == null) {
            return SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__TARGET__UNKNOWN_TYPE
        }
        return when (device.deviceType) {
            TYPE_PHONE_DEVICE ->
                SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__TARGET__BUILTIN_SPEAKER
            TYPE_3POINT5_MM_AUDIO_DEVICE ->
                SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__TARGET__WIRED_3POINT5_MM_AUDIO

            TYPE_USB_C_AUDIO_DEVICE ->
                SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__TARGET__USB_C_AUDIO
            TYPE_BLUETOOTH_DEVICE ->
                SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__TARGET__BLUETOOTH
            TYPE_CAST_DEVICE ->
                SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__TARGET__REMOTE_SINGLE
            TYPE_CAST_GROUP_DEVICE ->
                SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__TARGET__REMOTE_GROUP
            else -> SysUiStatsLog.MEDIA_OUTPUT_OP_INTERACTION_REPORTED__TARGET__UNKNOWN_TYPE
        }
    }

    private fun getLoggingSwitchOpSubResult(reason: Int): Int {
        return when (reason) {
            REASON_REJECTED -> SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SUBRESULT__REJECTED
            REASON_NETWORK_ERROR ->
                SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SUBRESULT__NETWORK_ERROR
            REASON_ROUTE_NOT_AVAILABLE ->
                SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SUBRESULT__ROUTE_NOT_AVAILABLE

            REASON_INVALID_COMMAND ->
                SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SUBRESULT__INVALID_COMMAND
            REASON_UNKNOWN_ERROR ->
                SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SUBRESULT__UNKNOWN_ERROR
            else -> SysUiStatsLog.MEDIA_OUTPUT_OP_SWITCH_REPORTED__SUBRESULT__UNKNOWN_ERROR
        }
    }

    private fun getLoggingPackageName(): String {
        if (mPackageName == null || mPackageName.isEmpty()) return ""

        try {
            val applicationInfo =
                mContext.getPackageManager().getApplicationInfo(mPackageName, /* flags= */ 0)
            if (
                (applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                    (applicationInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            ) {
                return mPackageName
            }
        } catch (_: Exception) {
            Log.e(TAG, "$mPackageName is invalid.")
        }
        return ""
    }

    companion object {
        private const val TAG = "MediaOutputMetricLogger"
        private val DEBUG = Log.isLoggable(TAG, Log.DEBUG)

        private fun getLoggingSuggestionProvider(
            @MediaDevice.SuggestionProvider suggestionProvider: Int?
        ): Int {
            if (suggestionProvider == null) {
                return MediaOutputEnum.SUGGESTION_PROVIDER_UNSPECIFIED
            }

            return when (suggestionProvider) {
                SUGGESTION_PROVIDER_UNSPECIFIED -> MediaOutputEnum.SUGGESTION_PROVIDER_UNSPECIFIED
                SUGGESTION_PROVIDER_RLP -> SUGGESTION_PROVIDER_ROUTE_LISTING_PREFERENCE
                SUGGESTION_PROVIDER_DEVICE_SUGGESTION_APP ->
                    SUGGESTION_PROVIDER_DEVICE_SUGGESTIONS_API_APP
                SUGGESTION_PROVIDER_DEVICE_SUGGESTION_OTHER ->
                    SUGGESTION_PROVIDER_DEVICE_SUGGESTIONS_API_OTHER
                else ->
                    throw IllegalArgumentException(
                        "Unknown suggestion provider: $suggestionProvider"
                    )
            }
        }
    }
}

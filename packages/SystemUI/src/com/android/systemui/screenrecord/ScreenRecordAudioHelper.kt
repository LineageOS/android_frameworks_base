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

package com.android.systemui.screenrecord

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import androidx.annotation.WorkerThread

/** Helper class to route screen recording audio to a preferred Bluetooth SCO device. */
class ScreenRecordAudioHelper(private val audioManager: AudioManager) {
    private var isCommunicationDeviceSet = false

    /**
     * Set the communication device to Bluetooth SCO if a BT SCO device is preferred for MIC preset.
     */
    @WorkerThread
    fun setupBtScoIfNeeded() {
        val prefDevices =
            audioManager.getPreferredDevicesForCapturePreset(MediaRecorder.AudioSource.MIC)
        val isBt = prefDevices.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
        if (isBt) {
            val info =
                audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                }
            if (info != null) {
                audioManager.setCommunicationDevice(info)
                isCommunicationDeviceSet = true
            }
        }
    }

    /** Clear the communication device if it was previously set by this helper. */
    @WorkerThread
    fun clearBtScoIfNeeded() {
        if (isCommunicationDeviceSet) {
            audioManager.clearCommunicationDevice()
            isCommunicationDeviceSet = false
        }
    }
}

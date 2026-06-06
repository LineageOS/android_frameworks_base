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

package com.android.systemui.volume.shared

import android.media.AudioDeviceInfo
import com.android.settingslib.media.MediaDevice
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.volume.domain.model.AudioOutputDevice
import com.android.systemui.volume.domain.model.logTypeString

interface CurrentAudioDeviceLogger {

    fun onCurrentAudioDeviceChanged(
        audioOutputDevice: AudioOutputDevice?,
        audioInfo: AudioDeviceInfo?,
    )

    fun onCurrentAudioDeviceChanged(
        audioOutputDevice: AudioOutputDevice?,
        mediaDevice: MediaDevice?,
    )

    fun onCurrentAudioDeviceChanged(audioOutputDevice: AudioOutputDevice?)
}

/** Designed to be used via [VolumeLogger]. */
class CurrentAudioDeviceLoggerImpl(private val logBuffer: LogBuffer, private val tag: String) :
    CurrentAudioDeviceLogger {

    override fun onCurrentAudioDeviceChanged(
        audioOutputDevice: AudioOutputDevice?,
        audioInfo: AudioDeviceInfo?,
    ) {
        if (audioInfo == null || audioOutputDevice == null) {
            logBuffer.log(tag, LogLevel.DEBUG, {}, { "Output device (info): none" })
            return
        }
        logBuffer.log(
            tag,
            LogLevel.DEBUG,
            {
                str1 = audioOutputDevice.logTypeString()
                str2 = audioOutputDevice.name
                str3 = audioInfo.address
                int1 = audioInfo.type
            },
            { "Output device (info): $str1 $str2 $str3 type=$int1" },
        )
    }

    override fun onCurrentAudioDeviceChanged(
        audioOutputDevice: AudioOutputDevice?,
        mediaDevice: MediaDevice?,
    ) {
        if (mediaDevice == null || audioOutputDevice == null) {
            logBuffer.log(tag, LogLevel.DEBUG, {}, { "Output device (media): none" })
            return
        }
        logBuffer.log(
            tag,
            LogLevel.DEBUG,
            {
                str1 = audioOutputDevice.logTypeString()
                str2 = audioOutputDevice.name
                int1 = mediaDevice.deviceType
            },
            { "Output device (media): $str1 $str2 type=$int1" },
        )
    }

    override fun onCurrentAudioDeviceChanged(audioOutputDevice: AudioOutputDevice?) {
        if (audioOutputDevice == null) {
            logBuffer.log(tag, LogLevel.DEBUG, {}, { "Output device: none" })
            return
        }
        logBuffer.log(
            tag,
            LogLevel.DEBUG,
            {
                str1 = audioOutputDevice.logTypeString()
                str2 = audioOutputDevice.name
            },
            { "Output device: $str1 $str2" },
        )
    }
}
